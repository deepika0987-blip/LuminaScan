package com.example.engine.ocr

import android.graphics.Bitmap
import com.example.domain.model.DocumentQualityMetrics
import com.example.domain.model.NormalizedRect
import com.example.domain.model.OcrLine
import com.example.domain.model.SpeedOptimizationMode
import com.example.domain.model.WordToken
import com.example.domain.model.WordVerificationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class ErrorDetectionEngine(
    private val localOcrEngine: LocalOcrEngine
) {
    private data class FastLumMap(val width: Int, val height: Int, val lum: FloatArray)

    private data class PreAnalyzedLine(
        val line: OcrLine,
        val heuristics: List<Pair<String, String>?>
    )

    suspend fun verifyAndDetectErrors(
        originalBitmap: Bitmap,
        enhancedBitmap: Bitmap,
        lines: List<OcrLine>,
        qualityMetrics: DocumentQualityMetrics,
        speedMode: SpeedOptimizationMode = SpeedOptimizationMode.AI_TURBO
    ): List<OcrLine> = coroutineScope {
        if (lines.isEmpty()) return@coroutineScope emptyList()

        // Compute one fast 320px luminance grid instead of calling bitmap.getPixel() per word
        val lumMap = buildFastLumMap(originalBitmap)

        // Step 1: Fast local quality & pattern anomaly scoring (sub-millisecond)
        val initialPass = lines.map { line ->
            val pre = line.words.map { word -> preAnalyzeWord(word, qualityMetrics, lumMap) }
            PreAnalyzedLine(
                line = line.copy(words = pre.map { it.first }),
                heuristics = pre.map { it.second }
            )
        }

        // Step 2: Group uncertain words by line and run at most top-N line crops in parallel
        val maxLineReScans = when (speedMode) {
            SpeedOptimizationMode.AI_TURBO -> 4
            SpeedOptimizationMode.BALANCED -> 7
            SpeedOptimizationMode.DEEP_ACCURACY -> 14
        }

        val suspectLines = initialPass
            .filter { item ->
                item.line.words.indices.any { idx ->
                    item.heuristics[idx] != null && item.line.words[idx].status != WordVerificationStatus.UNREADABLE
                }
            }
            .sortedBy { item -> item.line.words.minOfOrNull { it.confidence } ?: 1f }
            .take(maxLineReScans)

        val secondaryLineResults: Map<String, List<String>> = suspectLines.map { item ->
            val line = item.line
            async(Dispatchers.Default) {
                val hasDevanagari = line.rawText.any { it in '\u0900'..'\u097F' }
                val crop = extractPaddedUpscaledCrop(originalBitmap, line.boundingBox)
                val tokens = if (crop != null) {
                    val rec = localOcrEngine.recognizeCrop(crop, preferDevanagari = hasDevanagari)
                    crop.recycle()
                    rec.split(Regex("\\s+")).filter { it.isNotBlank() }
                } else emptyList()
                line.id to tokens
            }
        }.awaitAll().toMap()

        // Step 3: Finalize word tokens cleanly without silently overwriting original OCR text
        initialPass.map { item ->
            val line = item.line
            val secTokens = secondaryLineResults[line.id].orEmpty()
            val verifiedWords = line.words.mapIndexed { idx, prelimWord ->
                finalizeWord(
                    word = prelimWord,
                    heuristic = item.heuristics[idx],
                    secToken = secTokens.getOrNull(idx),
                    qualityMetrics = qualityMetrics
                )
            }
            val displayLine = verifiedWords.joinToString(" ") { it.text }
            val lineConf = if (verifiedWords.isNotEmpty()) {
                verifiedWords.map { it.confidence }.average().toFloat()
            } else line.confidence

            line.copy(
                words = verifiedWords,
                displayText = displayLine,
                confidence = lineConf
            )
        }
    }

    private fun preAnalyzeWord(
        word: WordToken,
        qualityMetrics: DocumentQualityMetrics,
        lumMap: FastLumMap
    ): Pair<WordToken, Pair<String, String>?> {
        val original = word.originalOcrText
        val localContrast = inspectFastContrast(lumMap, word.boundingBox)

        var adjustedConf = word.confidence
        if (qualityMetrics.isBlurry) adjustedConf *= 0.90f
        if (qualityMetrics.isFaded) adjustedConf *= 0.92f
        if (localContrast < 0.16f) adjustedConf *= 0.78f

        val alnumCount = original.count { it.isLetterOrDigit() || it in '\u0900'..'\u097F' }
        if ((localContrast < 0.08f && adjustedConf < 0.45f) ||
            (original.length >= 2 && alnumCount == 0 && !original.all { it in ".,;:!?-—()[]\"'" })
        ) {
            return word.copy(
                text = "[Unclear Text]",
                suggestedText = null,
                confidence = adjustedConf.coerceIn(0f, 0.35f),
                status = WordVerificationStatus.UNREADABLE,
                correctionReason = "Severe blur or damaged ink in region; marked [Unclear Text] instead of guessing.",
                isUnclear = true
            ) to null
        }

        val heuristic = detectOcrPatternSuggestion(original)
        val needsCheck = adjustedConf < 0.78f || heuristic != null
        val updated = word.copy(confidence = adjustedConf)
        return updated to (if (needsCheck) (heuristic ?: ("" to "")) else null)
    }

    private fun finalizeWord(
        word: WordToken,
        heuristic: Pair<String, String>?,
        secToken: String?,
        qualityMetrics: DocumentQualityMetrics
    ): WordToken {
        if (word.status == WordVerificationStatus.UNREADABLE) return word

        val original = word.originalOcrText
        val adjustedConf = word.confidence
        val hasHeuristic = heuristic != null && heuristic.first.isNotEmpty()
        val secClean = secToken?.trim().orEmpty()
        val disagree = secClean.isNotEmpty() &&
            !secClean.equals(original, ignoreCase = false) &&
            LocalOcrEngine.levenshteinSimilarity(secClean, original) < 0.85f

        return when {
            hasHeuristic -> {
                val (candidate, reason) = heuristic!!
                word.copy(
                    text = original,
                    suggestedText = candidate,
                    secondaryReading = secClean.ifEmpty { null },
                    confidence = adjustedConf.coerceAtMost(0.68f),
                    status = WordVerificationStatus.POSSIBLE_ERROR,
                    correctionReason = reason
                )
            }
            disagree -> {
                val sim = LocalOcrEngine.levenshteinSimilarity(secClean, original)
                val status = if (sim < 0.55f) WordVerificationStatus.POSSIBLE_ERROR else WordVerificationStatus.LOW_CONFIDENCE
                word.copy(
                    text = original,
                    suggestedText = secClean,
                    secondaryReading = secClean,
                    confidence = (adjustedConf * 0.85f).coerceIn(0.25f, 0.74f),
                    status = status,
                    correctionReason = "Pass 1 ('$original') and padded-crop Pass 2 ('$secClean') disagree."
                )
            }
            adjustedConf < 0.78f -> {
                word.copy(
                    text = original,
                    suggestedText = null,
                    secondaryReading = secClean.ifEmpty { null },
                    confidence = adjustedConf,
                    status = WordVerificationStatus.LOW_CONFIDENCE,
                    correctionReason = "Low visual clarity in ${if (qualityMetrics.isBlurry) "blurry" else "faded"} region (${(adjustedConf * 100).roundToInt()}%)."
                )
            }
            else -> {
                word.copy(
                    text = original,
                    confidence = adjustedConf.coerceAtLeast(0.84f),
                    status = WordVerificationStatus.VERIFIED,
                    correctionReason = null
                )
            }
        }
    }

    private fun detectOcrPatternSuggestion(token: String): Pair<String, String>? {
        if (token.length < 2) return null
        val hasLetters = token.any { it in 'a'..'z' || it in 'A'..'Z' }
        val hasDigits = token.any { it.isDigit() }
        val hasLower = token.any { it in 'a'..'z' }
        if (hasLetters && hasDigits && hasLower && !token.matches(Regex(".*\\d+(st|nd|rd|th)$"))) {
            val fixed = buildString {
                token.forEachIndexed { i, ch ->
                    when (ch) {
                        '0' -> append(if (i == 0 && token.first().isUpperCase()) 'O' else 'o')
                        '1' -> append('l')
                        '5' -> append('s')
                        '8' -> append('B')
                        else -> append(ch)
                    }
                }
            }
            if (fixed != token) {
                return fixed to "Digit-letter OCR confusion detected inside word ('$token' → '$fixed')."
            }
        }

        if (token.contains("vv") && !token.startsWith("http")) {
            val fixed = token.replace("vv", "w")
            return fixed to "Double-v ('vv') often misread for 'w' in low-res scans."
        }

        if (token.first() in '\u093E'..'\u094D') {
            return token to "Detached Devanagari vowel sign detected; inspect cropped ink region."
        }

        if (hasLetters && (token.contains('|') || token.contains('['))) {
            val fixed = token.replace('|', 'l').replace("[", "")
            return fixed to "Stray vertical bar or artifact inside word."
        }

        return null
    }

    private fun buildFastLumMap(bitmap: Bitmap): FastLumMap {
        val targetMax = 320
        val scale = min(1f, targetMax.toFloat() / max(bitmap.width, bitmap.height))
        val w = max(16, (bitmap.width * scale).roundToInt())
        val h = max(16, (bitmap.height * scale).roundToInt())
        val small = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, w, h, true) else bitmap
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()
        val lum = FloatArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            lum[i] = 0.299f * ((c ushr 16) and 0xFF) + 0.587f * ((c ushr 8) and 0xFF) + 0.114f * (c and 0xFF)
        }
        return FastLumMap(w, h, lum)
    }

    private fun inspectFastContrast(map: FastLumMap, box: NormalizedRect): Float {
        val x0 = (box.left * map.width).roundToInt().coerceIn(0, map.width - 1)
        val y0 = (box.top * map.height).roundToInt().coerceIn(0, map.height - 1)
        val x1 = (box.right * map.width).roundToInt().coerceIn(x0 + 1, map.width)
        val y1 = (box.bottom * map.height).roundToInt().coerceIn(y0 + 1, map.height)

        var minL = 255f
        var maxL = 0f
        for (y in y0 until y1) {
            val row = y * map.width
            for (x in x0 until x1) {
                val l = map.lum[row + x]
                if (l < minL) minL = l
                if (l > maxL) maxL = l
            }
        }
        return ((maxL - minL) / 220f).coerceIn(0f, 1f)
    }

    private fun extractPaddedUpscaledCrop(bitmap: Bitmap, box: NormalizedRect): Bitmap? {
        val padX = box.width * 0.08f
        val padY = box.height * 0.35f
        val x0 = ((box.left - padX) * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 2)
        val y0 = ((box.top - padY) * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 2)
        val x1 = ((box.right + padX) * bitmap.width).roundToInt().coerceIn(x0 + 2, bitmap.width)
        val y1 = ((box.bottom + padY) * bitmap.height).roundToInt().coerceIn(y0 + 2, bitmap.height)
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 4 || ch < 4) return null
        val rawCrop = Bitmap.createBitmap(bitmap, x0, y0, cw, ch)
        val targetW = (cw * 1.5f).roundToInt().coerceIn(80, 1200)
        val targetH = (ch * 1.5f).roundToInt().coerceIn(48, 360)
        val upscaled = Bitmap.createScaledBitmap(rawCrop, targetW, targetH, true)
        if (upscaled !== rawCrop) rawCrop.recycle()
        return upscaled
    }
}
