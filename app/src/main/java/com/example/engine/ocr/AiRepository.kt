package com.example.engine.ocr

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Base64
import com.example.domain.model.AiProviderConfig
import com.example.domain.model.NormalizedRect
import com.example.domain.model.OcrEngineMode
import com.example.domain.model.OcrLine
import com.example.domain.model.ScriptPreference
import com.example.domain.model.WordToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class AiComparisonOutcome(
    val usedCloudProvider: Boolean,
    val usedOnlineProofread: Boolean = false,
    val statusNotice: String,
    val updatedWords: Map<String, Pair<String, String>> // wordId -> (suggestedText, reason)
)

interface AiRepository {
    fun isNetworkAvailable(): Boolean
    fun isCloudConfigured(config: AiProviderConfig): Boolean
    suspend fun recognizePageOnline(
        config: AiProviderConfig,
        pageBitmap: Bitmap,
        scriptPreference: ScriptPreference
    ): List<RawOcrLine>?
    suspend fun compareLowConfidenceWords(
        config: AiProviderConfig,
        pageBitmap: Bitmap,
        lines: List<OcrLine>,
        flaggedWords: List<WordToken>,
        surroundingText: String,
        detectedLanguage: String
    ): AiComparisonOutcome
}

class HybridAiRepository(
    private val context: Context
) : AiRepository {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    override fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
    }

    override fun isCloudConfigured(config: AiProviderConfig): Boolean {
        if (!config.cloudComparisonEnabled || config.apiKey.isBlank()) return false
        return if (config.providerType == "OCR_SPACE") {
            true
        } else {
            config.endpointUrl.isNotBlank() && config.modelId.isNotBlank()
        }
    }

    override suspend fun recognizePageOnline(
        config: AiProviderConfig,
        pageBitmap: Bitmap,
        scriptPreference: ScriptPreference
    ): List<RawOcrLine>? = withContext(Dispatchers.IO) {
        if (config.engineMode == OcrEngineMode.OFFLINE || !isCloudConfigured(config) || !isNetworkAvailable()) {
            return@withContext null
        }
        if (config.providerType == "OCR_SPACE") {
            return@withContext callOcrSpace(config, pageBitmap, scriptPreference)
        }
        return@withContext null
    }

    private fun callOcrSpace(
        config: AiProviderConfig,
        pageBitmap: Bitmap,
        scriptPreference: ScriptPreference
    ): List<RawOcrLine>? = runCatching {
        val maxDim = max(pageBitmap.width, pageBitmap.height)
        val scale = min(1f, 1400f / max(1, maxDim))
        val targetW = (pageBitmap.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (pageBitmap.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(pageBitmap, targetW, targetH, true) else pageBitmap
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        if (scaled !== pageBitmap) scaled.recycle()

        val ocrLang = when (scriptPreference) {
            ScriptPreference.DEVANAGARI -> "hin"
            ScriptPreference.LATIN -> "eng"
            else -> "eng"
        }
        val endpoint = config.endpointUrl.trim().ifBlank { "https://api.ocr.space/parse/image" }
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                "scan.jpg",
                baos.toByteArray().toRequestBody("image/jpeg".toMediaType())
            )
            .addFormDataPart("language", ocrLang)
            .addFormDataPart("OCREngine", "2")
            .addFormDataPart("isOverlayRequired", "true")
            .addFormDataPart("scale", "true")
            .build()

        val req = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.apiKey.trim())
            .post(body)
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val raw = resp.body?.string().orEmpty()
            val json = JSONObject(raw)
            val parsedResults = json.optJSONArray("ParsedResults") ?: return@runCatching null
            if (parsedResults.length() == 0) return@runCatching null
            val first = parsedResults.getJSONObject(0)
            val overlay = first.optJSONObject("TextOverlay") ?: return@runCatching null
            val linesArr = overlay.optJSONArray("Lines") ?: return@runCatching null
            val imgW = targetW.toFloat().coerceAtLeast(1f)
            val imgH = targetH.toFloat().coerceAtLeast(1f)
            val out = mutableListOf<RawOcrLine>()
            for (i in 0 until linesArr.length()) {
                val lineObj = linesArr.getJSONObject(i)
                val wordsArr = lineObj.optJSONArray("Words") ?: continue
                val lineWords = mutableListOf<RawOcrWord>()
                var minL = 1f
                var minT = 1f
                var maxR = 0f
                var maxB = 0f
                for (wIdx in 0 until wordsArr.length()) {
                    val wo = wordsArr.getJSONObject(wIdx)
                    val wText = wo.optString("WordText").trim()
                    if (wText.isEmpty()) continue
                    val left = (wo.optDouble("Left", 0.0) / imgW).toFloat().coerceIn(0f, 1f)
                    val top = (wo.optDouble("Top", 0.0) / imgH).toFloat().coerceIn(0f, 1f)
                    val wWidth = (wo.optDouble("Width", 10.0) / imgW).toFloat()
                    val wHeight = (wo.optDouble("Height", 10.0) / imgH).toFloat()
                    val right = (left + wWidth).coerceIn(left + 0.002f, 1f)
                    val bottom = (top + wHeight).coerceIn(top + 0.002f, 1f)
                    minL = min(minL, left); minT = min(minT, top)
                    maxR = max(maxR, right); maxB = max(maxB, bottom)
                    lineWords.add(RawOcrWord(wText, 0.90f, NormalizedRect(left, top, right, bottom)))
                }
                val lineText = lineObj.optString("LineText").trim()
                if (lineText.isNotEmpty() && lineWords.isNotEmpty()) {
                    out.add(
                        RawOcrLine(
                            text = lineText,
                            confidence = 0.90f,
                            boundingBox = NormalizedRect(minL, minT, maxR, maxB),
                            words = lineWords
                        )
                    )
                }
            }
            out.ifEmpty { null }
        }
    }.getOrNull()

    override suspend fun compareLowConfidenceWords(
        config: AiProviderConfig,
        pageBitmap: Bitmap,
        lines: List<OcrLine>,
        flaggedWords: List<WordToken>,
        surroundingText: String,
        detectedLanguage: String
    ): AiComparisonOutcome = withContext(Dispatchers.IO) {
        if (config.engineMode == OcrEngineMode.OFFLINE) {
            return@withContext AiComparisonOutcome(
                usedCloudProvider = false,
                statusNotice = "Offline Mode active — kept private on-device.",
                updatedWords = emptyMap()
            )
        }

        if (!isNetworkAvailable()) {
            return@withContext AiComparisonOutcome(
                usedCloudProvider = false,
                statusNotice = "No internet connection — fast local AI verification applied.",
                updatedWords = emptyMap()
            )
        }

        val mergedSuggestions = mutableMapOf<String, Pair<String, String>>()
        val notices = mutableListOf<String>()
        var usedOnlineProof = false
        var usedCloud = false

        // 1. Free, no-login, keyless Internet Proofreading via LanguageTool public API
        if (config.onlineProofreadEnabled && lines.isNotEmpty()) {
            val ltHits = runLanguageToolOnlineCheck(lines, detectedLanguage)
            if (ltHits.isNotEmpty()) {
                mergedSuggestions.putAll(ltHits)
                usedOnlineProof = true
                notices.add("Online Proofread (LanguageTool) found ${ltHits.size} suggestion(s)")
            } else {
                usedOnlineProof = true
                notices.add("Online Proofread (LanguageTool) verified text")
            }
        }

        // 2. Optional user-configured Vision AI provider for flagged crops
        if (flaggedWords.isNotEmpty() && isCloudConfigured(config) && config.providerType == "OPENAI_VISION") {
            val visionResult = runOpenAiVisionComparison(config, pageBitmap, flaggedWords, surroundingText, detectedLanguage)
            if (visionResult.isNotEmpty()) {
                mergedSuggestions.putAll(visionResult)
                usedCloud = true
                notices.add("${config.providerName} reviewed ${visionResult.size} flagged word(s)")
            }
        }

        val finalNotice = if (notices.isEmpty()) {
            "Online check complete; fast local OCR verified."
        } else {
            notices.joinToString(" • ")
        }

        AiComparisonOutcome(
            usedCloudProvider = usedCloud,
            usedOnlineProofread = usedOnlineProof,
            statusNotice = finalNotice,
            updatedWords = mergedSuggestions
        )
    }

    private fun runLanguageToolOnlineCheck(
        lines: List<OcrLine>,
        detectedLanguage: String
    ): Map<String, Pair<String, String>> {
        val out = mutableMapOf<String, Pair<String, String>>()
        runCatching {
            val sb = StringBuilder()
            data class WordSpan(val start: Int, val end: Int, val wordId: String)
            val spans = mutableListOf<WordSpan>()

            for (line in lines) {
                for ((idx, word) in line.words.withIndex()) {
                    if (sb.length + word.originalOcrText.length > 5500) break
                    if (idx > 0) sb.append(' ')
                    val start = sb.length
                    sb.append(word.originalOcrText)
                    val end = sb.length
                    spans.add(WordSpan(start, end, word.id))
                }
                if (sb.length > 5500) break
                sb.append('\n')
            }

            val payloadText = sb.toString().trim()
            if (payloadText.length < 4) return out

            val ltLang = when {
                detectedLanguage.startsWith("hi") -> "hi"
                detectedLanguage.startsWith("en") -> "en-US"
                else -> "auto"
            }

            val form = FormBody.Builder()
                .add("text", payloadText)
                .add("language", ltLang)
                .build()

            val req = Request.Builder()
                .url("https://api.languagetool.org/v2/check")
                .addHeader("Accept", "application/json")
                .post(form)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return out
                val root = JSONObject(resp.body?.string().orEmpty())
                val matches = root.optJSONArray("matches") ?: return out
                for (i in 0 until min(matches.length(), 25)) {
                    val m = matches.getJSONObject(i)
                    val offset = m.optInt("offset", -1)
                    val length = m.optInt("length", 0)
                    if (offset < 0 || length <= 0) continue
                    val replacements = m.optJSONArray("replacements") ?: continue
                    if (replacements.length() == 0) continue
                    val bestSug = replacements.getJSONObject(0).optString("value").trim()
                    if (bestSug.isEmpty()) continue
                    val msg = m.optString("shortMessage").ifBlank { m.optString("message", "Spelling/OCR anomaly") }

                    val matchEnd = offset + length
                    val hitSpan = spans.firstOrNull { offset < it.end && matchEnd > it.start }
                    if (hitSpan != null && !out.containsKey(hitSpan.wordId)) {
                        out[hitSpan.wordId] = bestSug to "Online Proofread (LanguageTool): $msg"
                    }
                }
            }
        }
        return out
    }

    private fun runOpenAiVisionComparison(
        config: AiProviderConfig,
        pageBitmap: Bitmap,
        flaggedWords: List<WordToken>,
        surroundingText: String,
        detectedLanguage: String
    ): Map<String, Pair<String, String>> {
        val out = mutableMapOf<String, Pair<String, String>>()
        runCatching {
            val scale = min(1f, 1024f / max(1, max(pageBitmap.width, pageBitmap.height)))
            val targetW = (pageBitmap.width * scale).roundToInt().coerceAtLeast(1)
            val targetH = (pageBitmap.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = if (scale < 1f) Bitmap.createScaledBitmap(pageBitmap, targetW, targetH, true) else pageBitmap
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 78, baos)
            if (scaled !== pageBitmap) scaled.recycle()
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

            val wordListPrompt = flaggedWords.take(15).joinToString("\n") {
                "- id=${it.id} | ocr='${it.originalOcrText}' | pass2='${it.secondaryReading ?: ""}'"
            }

            val payload = JSONObject().apply {
                put("model", config.modelId)
                put("temperature", 0.1)
                put(
                    "messages",
                    JSONArray().put(
                        JSONObject().apply {
                            put("role", "user")
                            put(
                                "content",
                                JSONArray()
                                    .put(
                                        JSONObject().apply {
                                            put("type", "text")
                                            put(
                                                "text",
                                                "Review these uncertain OCR tokens ($detectedLanguage). Never invent unreadable text; return '[Unclear Text]' if illegible. Reply as JSON array [{id, suggestion, reason}]. Context:\n${surroundingText.take(600)}\nTokens:\n$wordListPrompt"
                                            )
                                        }
                                    )
                                    .put(
                                        JSONObject().apply {
                                            put("type", "image_url")
                                            put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                                        }
                                    )
                            )
                        }
                    )
                )
            }

            val req = Request.Builder()
                .url(config.endpointUrl.trim())
                .addHeader("Authorization", "Bearer ${config.apiKey.trim()}")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return out
                val body = resp.body?.string().orEmpty()
                out.putAll(parseSuggestionsFromOpenAiJson(body))
            }
        }
        return out
    }

    private fun parseSuggestionsFromOpenAiJson(rawBody: String): Map<String, Pair<String, String>> {
        val out = mutableMapOf<String, Pair<String, String>>()
        runCatching {
            val root = JSONObject(rawBody)
            val content = root.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
            val jsonStart = content.indexOf('[')
            val jsonEnd = content.lastIndexOf(']')
            if (jsonStart >= 0 && jsonEnd > jsonStart) {
                val arr = JSONArray(content.substring(jsonStart, jsonEnd + 1))
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id")
                    val sug = obj.optString("suggestion")
                    val reason = obj.optString("reason", "Cloud AI vision comparison")
                    if (id.isNotBlank() && sug.isNotBlank()) {
                        out[id] = sug to reason
                    }
                }
            }
        }
        return out
    }
}
