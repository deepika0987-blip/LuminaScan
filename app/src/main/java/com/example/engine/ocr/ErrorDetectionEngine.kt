package com.example.engine.ocr

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.DocumentQualityMetrics
import com.example.domain.model.NormalizedRect
import com.example.domain.model.OcrLine
import com.example.domain.model.WordToken
import com.example.domain.model.WordVerificationStatus
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class ErrorDetectionEngine(
    private val localOcrEngine: LocalOcrEngine
) {
    suspend fun verifyAndDetectErrors(
        originalBitmap: Bitmap,
        enhancedBitmap: Bitmap,
        lines: List<OcrLine>,
        qualityMetrics: DocumentQualityMetrics
    ): List<OcrLine> {
        val verifiedLines = ArrayList<OcrLine>(lines.size)
        for (line in lines) {
            val verifiedWords = ArrayList<WordToken>(line.words.size)
            val prevLineText = verifiedLines.lastOrNull()?.displayText.orEmpty()

            for ((idx, word) in line.words.withIndex()) {
                val leftCtx = line.words.getOrNull(idx - 1)?.text.orEmpty()
                val rightCtx = line.words.getOrNull(idx + 1)?.text.orEmpty()
                val verified = analyzeWord(
                    originalBitmap = originalBitmap,
                    enhancedBitmap = enhancedBitmap,
                    word = word,
                    context = "$leftCtx ${word.text} $rightCtx $prevLineText",
                    qualityMetrics = qualityMetrics
                )
                verifiedWords.add(verified)
            }

            val displayLine = verifiedWords.joinToString(" ") { it.text }
            val lineConf = if (verifiedWords.isNotEmpty()) {
                verifiedWords.map { it.confidence }.average().toFloat()
            } else line.confidence

            verifiedLines.add(
                line.copy(
                    words = verifiedWords,
                    displayText = displayLine,
                    confidence = lineConf
                )
            )
        }
        return verifiedLines
    }

    private suspend fun analyzeWord(
        originalBitmap: Bitmap,
        enhancedBitmap: Bitmap,
        word: WordToken,
        context: String,
        qualityMetrics: DocumentQualityMetrics
    ): WordToken {
        val original = word.originalOcrText
        val hasDevanagari = original.any { it in '\u0900'..'\u097F' }
        val localStats = inspectCropQuality(originalBitmap, word.boundingBox)

        // Penalize confidence if enhancement had to reconstruct heavily or crop is weak
        var adjustedConf = word.confidence
        if (qualityMetrics.isBlurry) adjustedConf *= 0.90f
        if (qualityMetrics.isFaded) adjustedConf *= 0.92f
        if (localStats.contrast < 0.16f) adjustedConf *= 0.78f

        // Check unreadable symbol garbage or severely destroyed crop
        val alnumCount = original.count { it.isLetterOrDigit() || it in '\u0900'..'\u097F' }
        if ((localStats.contrast < 0.08f && adjustedConf < 0.45f) ||
            (original.length >= 2 && alnumCount == 0 && !original.all { it in ".,;:!?-—()[]\"'" })
        ) {
            return word.copy(
                text = "[Unclear Text]",
                suggestedText = null,
                confidence = adjustedConf.coerceIn(0f, 0.35f),
                status = WordVerificationStatus.UNREADABLE,
                correctionReason = "Severe blur or damaged ink in region; marked [Unclear Text] instead of guessing.",
                isUnclear = true
            )
        }

        // Heuristic OCR pattern anomaly detection
        val heuristic = detectOcrPatternSuggestion(original)
        val needsSecondPass = adjustedConf < 0.78f || heuristic != null

        var secondaryReading: String? = null
        if (needsSecondPass) {
            val crop = extractPaddedUpscaledCrop(originalBitmap, word.boundingBox)
            if (crop != null) {
                secondaryReading = localOcrEngine.recognizeCrop(crop, preferDevanagari = hasDevanagari)
                crop.recycle()
            }
        }

        // Compare primary and secondary readings
        val secClean = secondaryReading?.trim().orEmpty()
        val disagree = secClean.isNotEmpty() &&
            !secClean.equals(original, ignoreCase = false) &&
            LocalOcrEngine.levenshteinSimilarity(secClean, original) < 0.85f

        return when {
            heuristic != null -> {
                val (candidate, reason) = heuristic
                word.copy(
                    text = original, // NEVER silently replace original text!
                    suggestedText = candidate,
                    secondaryReading = secClean.ifEmpty { null },
                    confidence = adjustedConf.coerceAtMost(0.68f),
                    status = WordVerificationStatus.POSSIBLE_ERROR,
                    correctionReason = reason
                )
            }
            disagree -> {
                // Both OCR passes disagree: highlight red/yellow depending on severity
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

        // 1. Digits mixed inside alphabetic word (not pure numbers, dates, codes like PDF/2026)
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

        // 2. Common 'rn' -> 'm' or 'vv' -> 'w' confusions when isolated or suspicious
        if (token.contains("vv") && !token.startsWith("http")) {
            val fixed = token.replace("vv", "w")
            return fixed to "Double-v ('vv') often misread for 'w' in low-res scans."
        }

        // 3. Orphaned Devanagari matra at start of word (invalid Hindi syllable start)
        if (token.first() in '\u093E'..'\u094D') {
            return token to "Detached Devanagari vowel sign detected; inspect cropped ink region."
        }

        // 4. Stray pipe/bracket inside alphabetic word
        if (hasLetters && (token.contains('|') || token.contains('['))) {
            val fixed = token.replace('|', 'l').replace("[", "")
            return fixed to "Stray vertical bar or artifact inside word."
        }

        return null
    }

    private data class CropStats(val contrast: Float)

    private fun inspectCropQuality(bitmap: Bitmap, box: NormalizedRect): CropStats {
        val x0 = (box.left * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
        val y0 = (box.top * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)
        val x1 = (box.right * bitmap.width).roundToInt().coerceIn(x0 + 1, bitmap.width)
        val y1 = (box.bottom * bitmap.height).roundToInt().coerceIn(y0 + 1, bitmap.height)

        var minL = 255f
        var maxL = 0f
        val stepX = max(1, (x1 - x0) / 16)
        val stepY = max(1, (y1 - y0) / 12)
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val c = bitmap.getPixel(x, y)
                val l = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
                if (l < minL) minL = l
                if (l > maxL) maxL = l
                x += stepX
            }
            y += stepY
        }
        return CropStats(((maxL - minL) / 220f).coerceIn(0f, 1f))
    }

    private fun extractPaddedUpscaledCrop(bitmap: Bitmap, box: NormalizedRect): Bitmap? {
        val padX = box.width * 0.18f
        val padY = box.height * 0.35f
        val x0 = ((box.left - padX) * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 2)
        val y0 = ((box.top - padY) * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 2)
        val x1 = ((box.right + padX) * bitmap.width).roundToInt().coerceIn(x0 + 2, bitmap.width)
        val y1 = ((box.bottom + padY) * bitmap.height).roundToInt().coerceIn(y0 + 2, bitmap.height)
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 4 || ch < 4) return null
        val rawCrop = Bitmap.createBitmap(bitmap, x0, y0, cw, ch)
        val upscaled = Bitmap.createScaledBitmap(rawCrop, (cw * 2).coerceAtLeast(64), (ch * 2).coerceAtLeast(48), true)
        if (upscaled !== rawCrop) rawCrop.recycle()
        return upscaled
    }
}
