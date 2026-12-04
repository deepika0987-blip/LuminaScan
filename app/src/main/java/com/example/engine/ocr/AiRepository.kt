package com.example.engine.ocr

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Base64
import com.example.domain.model.AiProviderConfig
import com.example.domain.model.OcrEngineMode
import com.example.domain.model.WordToken
import com.example.domain.model.WordVerificationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class AiComparisonOutcome(
    val usedCloudProvider: Boolean,
    val statusNotice: String,
    val updatedWords: Map<String, Pair<String, String>> // wordId -> (suggestedText, reason)
)

interface AiRepository {
    fun isNetworkAvailable(): Boolean
    fun isCloudConfigured(config: AiProviderConfig): Boolean
    suspend fun compareLowConfidenceWords(
        config: AiProviderConfig,
        pageBitmap: Bitmap,
        flaggedWords: List<WordToken>,
        surroundingText: String,
        detectedLanguage: String
    ): AiComparisonOutcome
}

class HybridAiRepository(
    private val context: Context
) : AiRepository {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun isCloudConfigured(config: AiProviderConfig): Boolean =
        config.cloudComparisonEnabled &&
            config.endpointUrl.isNotBlank() &&
            config.apiKey.isNotBlank() &&
            config.modelId.isNotBlank()

    override suspend fun compareLowConfidenceWords(
        config: AiProviderConfig,
        pageBitmap: Bitmap,
        flaggedWords: List<WordToken>,
        surroundingText: String,
        detectedLanguage: String
    ): AiComparisonOutcome = withContext(Dispatchers.IO) {
        if (flaggedWords.isEmpty()) {
            return@withContext AiComparisonOutcome(
                usedCloudProvider = false,
                statusNotice = "All words passed local dual-pass verification.",
                updatedWords = emptyMap()
            )
        }

        if (config.engineMode == OcrEngineMode.OFFLINE || !isCloudConfigured(config) || !isNetworkAvailable()) {
            val reason = when {
                config.engineMode == OcrEngineMode.OFFLINE ->
                    "Offline Mode active — kept private on-device. Multi-pass ML Kit & local context rules applied."
                !isCloudConfigured(config) ->
                    "Cloud AI disabled (no custom provider key configured; Firebase Gemini skipped). Local multi-pass verification applied."
                else ->
                    "No internet connection — automatically switched to local offline verification."
            }
            return@withContext AiComparisonOutcome(
                usedCloudProvider = false,
                statusNotice = reason,
                updatedWords = emptyMap()
            )
        }

        // User explicitly configured an OpenAI-compatible Vision/Chat endpoint + key and granted permission
        try {
            val scaled = Bitmap.createScaledBitmap(
                pageBitmap,
                pageBitmap.width.coerceAtMost(1024),
                pageBitmap.height.coerceAtMost(1400),
                true
            )
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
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
                                                "Review these uncertain OCR tokens ($detectedLanguage). Never invent unreadable text; return '[Unclear Text]' if illegible. Reply as JSON array [{id, suggestion, reason}]. Context:\n${surroundingText.take(800)}\nTokens:\n$wordListPrompt"
                                            )
                                        }
                                    )
                                    .put(
                                        JSONObject().apply {
                                            put("type", "image_url")
                                            put(
                                                "image_url",
                                                JSONObject().put("url", "data:image/jpeg;base64,$b64")
                                            )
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
                if (!resp.isSuccessful) {
                    return@withContext AiComparisonOutcome(
                        usedCloudProvider = false,
                        statusNotice = "Configured cloud provider returned HTTP ${resp.code}; kept local OCR results.",
                        updatedWords = emptyMap()
                    )
                }
                val body = resp.body?.string().orEmpty()
                val parsed = parseSuggestionsFromOpenAiJson(body)
                AiComparisonOutcome(
                    usedCloudProvider = true,
                    statusNotice = "Compared ${parsed.size} uncertain tokens with ${config.providerName}.",
                    updatedWords = parsed
                )
            }
        } catch (e: Exception) {
            AiComparisonOutcome(
                usedCloudProvider = false,
                statusNotice = "Cloud comparison unavailable (${e.localizedMessage ?: "network error"}); kept local OCR.",
                updatedWords = emptyMap()
            )
        }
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
