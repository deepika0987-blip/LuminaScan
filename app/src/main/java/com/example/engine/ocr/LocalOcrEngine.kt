package com.example.engine.ocr

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.domain.model.BlockType
import com.example.domain.model.NormalizedRect
import com.example.domain.model.OcrLine
import com.example.domain.model.ScriptPreference
import com.example.domain.model.WordToken
import com.example.domain.model.WordVerificationStatus
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class RawOcrWord(
    val text: String,
    val confidence: Float,
    val boundingBox: NormalizedRect
)

data class RawOcrLine(
    val text: String,
    val confidence: Float,
    val boundingBox: NormalizedRect,
    val words: List<RawOcrWord>
)

class LocalOcrEngine {

    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val devanagariRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    private val languageIdentifier by lazy {
        LanguageIdentification.getClient()
    }

    suspend fun recognizeLines(
        bitmap: Bitmap,
        scriptPreference: ScriptPreference
    ): List<RawOcrLine> = coroutineScope {
        val w = bitmap.width.toFloat().coerceAtLeast(1f)
        val h = bitmap.height.toFloat().coerceAtLeast(1f)
        val input = InputImage.fromBitmap(bitmap, 0)

        when (scriptPreference) {
            ScriptPreference.LATIN -> extractLines(runLatin(input), w, h)
            ScriptPreference.DEVANAGARI -> extractLines(runDevanagari(input), w, h)
            ScriptPreference.AUTO, ScriptPreference.BILINGUAL -> {
                val latinDeferred = async { runLatin(input) }
                val devanagariDeferred = async { runDevanagari(input) }
                val latinText = latinDeferred.await()
                val devanagariText = devanagariDeferred.await()
                mergeDualScriptLines(
                    latinLines = extractLines(latinText, w, h),
                    devanagariLines = extractLines(devanagariText, w, h)
                )
            }
        }
    }

    suspend fun recognizeCrop(
        cropBitmap: Bitmap,
        preferDevanagari: Boolean
    ): String {
        val input = InputImage.fromBitmap(cropBitmap, 0)
        return try {
            val result = if (preferDevanagari) {
                runDevanagari(input)
            } else {
                runLatin(input)
            }
            result.text.trim()
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun detectLanguage(text: String): String {
        if (text.isBlank()) return "und"
        val devanagariCount = text.count { it in '\u0900'..'\u097F' }
        val latinCount = text.count { it in 'A'..'Z' || it in 'a'..'z' }
        if (devanagariCount > 4 && devanagariCount > latinCount / 2) {
            return if (latinCount > devanagariCount / 2) "hi-en" else "hi"
        }
        return suspendCancellableCoroutine { cont ->
            languageIdentifier.identifyLanguage(text.take(800))
                .addOnSuccessListener { langCode ->
                    val code = if (langCode == "und") {
                        if (latinCount > 0) "en" else "und"
                    } else langCode
                    if (cont.isActive) cont.resume(code)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(if (latinCount > 0) "en" else "und")
                }
        }
    }

    fun structureLinesIntoReadingOrder(
        pageIndex: Int,
        rawLines: List<RawOcrLine>
    ): List<OcrLine> {
        if (rawLines.isEmpty()) return emptyList()

        // Determine if layout has multiple columns by checking X-band distribution
        val leftCol = rawLines.filter { it.boundingBox.right <= 0.50f }
        val rightCol = rawLines.filter { it.boundingBox.left >= 0.48f }
        val isMultiColumn = leftCol.size >= 3 && rightCol.size >= 3

        val orderedWithColumn: List<Pair<Int, RawOcrLine>> = if (isMultiColumn) {
            val spanningTop = rawLines.filter { it.boundingBox.left < 0.35f && it.boundingBox.right > 0.65f && it.boundingBox.top < 0.25f }
                .sortedBy { it.boundingBox.top }
                .map { 0 to it }
            val remaining = rawLines.filterNot { line -> spanningTop.any { it.second === line } }
            val col1 = remaining.filter { (it.boundingBox.left + it.boundingBox.right) * 0.5f < 0.5f }
                .sortedBy { it.boundingBox.top }
                .map { 1 to it }
            val col2 = remaining.filter { (it.boundingBox.left + it.boundingBox.right) * 0.5f >= 0.5f }
                .sortedBy { it.boundingBox.top }
                .map { 2 to it }
            spanningTop + col1 + col2
        } else {
            rawLines.sortedWith(compareBy({ (it.boundingBox.top * 40).toInt() }, { it.boundingBox.left }))
                .map { 0 to it }
        }

        val heights = orderedWithColumn.map { it.second.boundingBox.height }.sorted()
        val medianHeight = heights[heights.size / 2].coerceAtLeast(0.012f)

        val result = ArrayList<OcrLine>(orderedWithColumn.size)
        var currentBlockIdx = 0
        var prevBottom = 0f
        var prevCol = -1
        var prevNormalizedText = ""

        orderedWithColumn.forEachIndexed { lineIdx, (colIdx, raw) ->
            val gap = raw.boundingBox.top - prevBottom
            if (colIdx != prevCol || gap > medianHeight * 1.4f) {
                currentBlockIdx++
            }
            prevBottom = raw.boundingBox.bottom
            prevCol = colIdx

            // Check table row (wide internal horizontal gap between words)
            var hasTableGap = false
            for (wi in 0 until raw.words.size - 1) {
                val wordGap = raw.words[wi + 1].boundingBox.left - raw.words[wi].boundingBox.right
                if (wordGap > 0.08f) {
                    hasTableGap = true
                    break
                }
            }

            val blockType = when {
                hasTableGap -> BlockType.TABLE_ROW
                raw.boundingBox.height >= medianHeight * 1.28f && raw.text.length <= 72 -> BlockType.HEADING
                raw.words.size in 1..6 && raw.text == raw.text.uppercase() && raw.text.any { it.isLetter() } -> BlockType.HEADING
                colIdx > 0 -> BlockType.COLUMN_ITEM
                else -> BlockType.PARAGRAPH
            }

            val cleanNorm = raw.text.lowercase().replace(Regex("\\s+"), " ").trim()
            val isDuplicate = cleanNorm.length > 10 && prevNormalizedText.isNotEmpty() &&
                levenshteinSimilarity(cleanNorm, prevNormalizedText) > 0.88f
            prevNormalizedText = cleanNorm

            val words = raw.words.mapIndexed { wordIdx, rw ->
                WordToken(
                    id = "p${pageIndex}_l${lineIdx}_w${wordIdx}",
                    pageIndex = pageIndex,
                    lineIndex = lineIdx,
                    wordIndex = wordIdx,
                    text = rw.text,
                    originalOcrText = rw.text,
                    suggestedText = null,
                    confidence = rw.confidence,
                    status = if (rw.confidence >= 0.82f) WordVerificationStatus.VERIFIED else WordVerificationStatus.LOW_CONFIDENCE,
                    correctionReason = null,
                    boundingBox = rw.boundingBox
                )
            }

            result.add(
                OcrLine(
                    id = "p${pageIndex}_l${lineIdx}",
                    pageIndex = pageIndex,
                    lineIndex = lineIdx,
                    blockIndex = currentBlockIdx,
                    blockType = blockType,
                    columnIndex = colIdx,
                    rawText = raw.text,
                    displayText = raw.text,
                    boundingBox = raw.boundingBox,
                    words = words,
                    confidence = raw.confidence,
                    isDuplicateSuspected = isDuplicate
                )
            )
        }
        return result
    }

    private suspend fun runLatin(image: InputImage): Text = suspendCancellableCoroutine { cont ->
        latinRecognizer.process(image)
            .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
            .addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    }

    private suspend fun runDevanagari(image: InputImage): Text = suspendCancellableCoroutine { cont ->
        devanagariRecognizer.process(image)
            .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
            .addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    }

    private fun extractLines(text: Text, imgW: Float, imgH: Float): List<RawOcrLine> {
        val lines = mutableListOf<RawOcrLine>()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox ?: continue
                val normLineBox = box.toNormalized(imgW, imgH)
                val words = line.elements.mapNotNull { el ->
                    val elBox = el.boundingBox ?: return@mapNotNull null
                    val conf = (el.confidence ?: 0.82f).coerceIn(0f, 1f)
                    RawOcrWord(
                        text = el.text,
                        confidence = conf,
                        boundingBox = elBox.toNormalized(imgW, imgH)
                    )
                }
                val lineConf = if (words.isNotEmpty()) {
                    words.map { it.confidence }.average().toFloat()
                } else {
                    (line.confidence ?: 0.80f).coerceIn(0f, 1f)
                }
                if (line.text.isNotBlank()) {
                    lines.add(
                        RawOcrLine(
                            text = line.text.trim(),
                            confidence = lineConf,
                            boundingBox = normLineBox,
                            words = words
                        )
                    )
                }
            }
        }
        return lines
    }

    private fun mergeDualScriptLines(
        latinLines: List<RawOcrLine>,
        devanagariLines: List<RawOcrLine>
    ): List<RawOcrLine> {
        if (devanagariLines.isEmpty()) return latinLines
        if (latinLines.isEmpty()) return devanagariLines

        val merged = mutableListOf<RawOcrLine>()
        val usedDev = BooleanArray(devanagariLines.size)

        for (lat in latinLines) {
            var bestIdx = -1
            var bestIoU = 0f
            devanagariLines.forEachIndexed { idx, dev ->
                if (!usedDev[idx]) {
                    val iou = intersectionOverUnion(lat.boundingBox, dev.boundingBox)
                    if (iou > 0.35f && iou > bestIoU) {
                        bestIoU = iou
                        bestIdx = idx
                    }
                }
            }
            if (bestIdx >= 0) {
                usedDev[bestIdx] = true
                val dev = devanagariLines[bestIdx]
                val devGlyphs = dev.text.count { it in '\u0900'..'\u097F' }
                val latGlyphs = lat.text.count { it.isLetterOrDigit() }
                // Pick Devanagari if it actually recognized Hindi script, else Latin
                merged.add(if (devGlyphs >= 2 && devGlyphs >= latGlyphs * 0.4f) dev else lat)
            } else {
                merged.add(lat)
            }
        }
        devanagariLines.forEachIndexed { idx, dev ->
            if (!usedDev[idx]) merged.add(dev)
        }
        return merged
    }

    private fun Rect.toNormalized(w: Float, h: Float): NormalizedRect = NormalizedRect(
        left = (left / w).coerceIn(0f, 1f),
        top = (top / h).coerceIn(0f, 1f),
        right = (right / w).coerceIn(0f, 1f),
        bottom = (bottom / h).coerceIn(0f, 1f)
    )

    private fun intersectionOverUnion(a: NormalizedRect, b: NormalizedRect): Float {
        val ix0 = max(a.left, b.left)
        val iy0 = max(a.top, b.top)
        val ix1 = min(a.right, b.right)
        val iy1 = min(a.bottom, b.bottom)
        if (ix1 <= ix0 || iy1 <= iy0) return 0f
        val inter = (ix1 - ix0) * (iy1 - iy0)
        val union = a.width * a.height + b.width * b.height - inter
        return if (union > 0f) inter / union else 0f
    }

    companion object {
        fun levenshteinSimilarity(a: String, b: String): Float {
            if (a == b) return 1f
            if (a.isEmpty() || b.isEmpty()) return 0f
            val dp = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                var prev = dp[0]
                dp[0] = i
                for (j in 1..b.length) {
                    val temp = dp[j]
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                    prev = temp
                }
            }
            val dist = dp[b.length]
            return 1f - dist.toFloat() / max(a.length, b.length)
        }
    }
}
