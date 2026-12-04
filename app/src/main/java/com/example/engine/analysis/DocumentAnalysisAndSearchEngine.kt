package com.example.engine.analysis

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.domain.model.BlockType
import com.example.domain.model.DocumentPageData
import com.example.domain.model.DocumentSummary
import com.example.domain.model.NormalizedRect
import com.example.domain.model.WordVerificationStatus
import com.example.engine.ocr.LocalOcrEngine
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

data class DecisionCheck(
    val title: String,
    val passed: Boolean,
    val detail: String
)

data class DocumentAnalysisReport(
    val title: String,
    val category: String,
    val overallScore: Int,
    val ocrIntegrityScore: Int,
    val qualityScore: Int,
    val structureScore: Int,
    val wordCount: Int,
    val lineCount: Int,
    val headingCount: Int,
    val tableRowCount: Int,
    val unclearCount: Int,
    val estimatedReadMinutes: Int,
    val latinPercent: Int,
    val devanagariPercent: Int,
    val digitPercent: Int,
    val headings: List<String>,
    val emails: List<String>,
    val phones: List<String>,
    val urls: List<String>,
    val dates: List<String>,
    val currencyAmounts: List<String>,
    val topKeywords: List<Pair<String, Int>>,
    val decisionChecks: List<DecisionCheck>
)

enum class SearchMatchMode(val label: String) {
    SMART_FUZZY("Smart Fuzzy + Exact"),
    EXACT("Exact Phrase"),
    ALL_KEYWORDS("All Keywords")
}

data class SearchMatchHit(
    val id: String,
    val documentId: String,
    val documentTitle: String,
    val pageIndex: Int,
    val lineIndex: Int,
    val matchedWordId: String?,
    val matchedTerms: List<String>,
    val snippet: String,
    val matchScore: Int,
    val matchTypeLabel: String,
    val confidence: Float,
    val boundingBox: NormalizedRect?
)

data class CrossDocMatchReport(
    val docATitle: String,
    val docBTitle: String,
    val similarityPercent: Int,
    val sharedKeywords: List<String>,
    val onlyInAKeywords: List<String>,
    val onlyInBKeywords: List<String>,
    val verdict: String
)

class DocumentAnalysisAndSearchEngine(private val context: Context) {

    private val stopWords = setOf(
        "the", "and", "for", "that", "this", "with", "from", "are", "was", "were",
        "have", "has", "had", "not", "but", "you", "your", "all", "can", "will",
        "one", "two", "into", "out", "use", "any", "our", "also", "been", "more",
        "है", "हैं", "और", "का", "के", "की", "में", "से", "को", "पर", "यह", "वह", "एक"
    )

    fun analyzeProcessedDocument(
        summary: DocumentSummary,
        pages: List<DocumentPageData>
    ): DocumentAnalysisReport {
        val fullText = pages.joinToString("\n") { it.fullText }
        val allLines = pages.flatMap { it.lines }
        val allWords = allLines.flatMap { it.words }

        val headingLines = allLines.filter { it.blockType == BlockType.HEADING }.map { it.displayText }.distinct()
        val tableRows = allLines.count { it.blockType == BlockType.TABLE_ROW }
        val unclearCount = allWords.count { it.isUnclear || it.status == WordVerificationStatus.UNREADABLE }
        val verifiedCount = allWords.count { it.status == WordVerificationStatus.VERIFIED }
        val flaggedCount = allWords.count { it.status == WordVerificationStatus.POSSIBLE_ERROR || it.status == WordVerificationStatus.LOW_CONFIDENCE }

        val ocrIntegrityScore = if (allWords.isEmpty()) 0 else {
            ((verifiedCount.toFloat() / allWords.size) * 70f + summary.averageConfidence * 30f).roundToInt().coerceIn(0, 100)
        }
        val avgSharp = pages.map { it.qualityMetrics.sharpnessScore }.average().toFloat().takeIf { !it.isNaN() } ?: 0.8f
        val avgContrast = pages.map { it.qualityMetrics.contrastScore }.average().toFloat().takeIf { !it.isNaN() } ?: 0.8f
        val qualityScore = (((avgSharp + avgContrast) * 0.5f) * 100f).roundToInt().coerceIn(0, 100)
        val structureScore = (55 + min(25, headingLines.size * 5) + min(20, tableRows * 4)).coerceIn(0, 100)
        val overallScore = ((ocrIntegrityScore * 0.5f) + (qualityScore * 0.25f) + (structureScore * 0.25f)).roundToInt().coerceIn(0, 100)

        return buildReportFromText(
            title = summary.title,
            fullText = fullText,
            wordCount = allWords.size.takeIf { it > 0 } ?: countTokens(fullText),
            lineCount = allLines.size.takeIf { it > 0 } ?: fullText.lines().count { it.isNotBlank() },
            headingLines = headingLines,
            tableRowCount = tableRows,
            unclearCount = unclearCount,
            flaggedCount = flaggedCount,
            ocrIntegrityScore = ocrIntegrityScore,
            qualityScore = qualityScore,
            structureScore = structureScore,
            overallScore = overallScore
        )
    }

    suspend fun analyzeExternalFile(uri: Uri): DocumentAnalysisReport = withContext(Dispatchers.IO) {
        val fileName = queryFileName(uri) ?: "External_File"
        val mime = context.contentResolver.getType(uri).orEmpty()
        val rawText = if (mime == "application/pdf" || fileName.endsWith(".pdf", ignoreCase = true)) {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                PDDocument.load(stream).use { doc ->
                    PDFTextStripper().getText(doc)
                }
            }.orEmpty()
        } else {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
        }

        val lines = rawText.lines().filter { it.isNotBlank() }
        val headings = lines.filter { it.length in 4..64 && (it == it.uppercase() || it.startsWith("#")) }.take(12)
        val tableRows = lines.count { it.contains('\t') || it.count { c -> c == ',' || c == '|' } >= 2 }
        val tokenCount = countTokens(rawText)
        val structureScore = (60 + min(20, headings.size * 4) + min(20, tableRows * 3)).coerceIn(0, 100)

        buildReportFromText(
            title = fileName,
            fullText = rawText,
            wordCount = tokenCount,
            lineCount = lines.size,
            headingLines = headings,
            tableRowCount = tableRows,
            unclearCount = 0,
            flaggedCount = 0,
            ocrIntegrityScore = if (tokenCount > 0) 98 else 0,
            qualityScore = if (tokenCount > 0) 100 else 0,
            structureScore = structureScore,
            overallScore = if (tokenCount > 0) ((98 + 100 + structureScore) / 3) else 0
        )
    }

    fun searchAndMatch(
        query: String,
        mode: SearchMatchMode,
        documents: List<DocumentSummary>,
        pagesByDoc: Map<String, List<DocumentPageData>>
    ): List<SearchMatchHit> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val queryLower = cleanQuery.lowercase()
        val queryTerms = queryLower.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (queryTerms.isEmpty()) return emptyList()

        val docMap = documents.associateBy { it.id }
        val hits = mutableListOf<SearchMatchHit>()

        pagesByDoc.forEach { (docId, pages) ->
            val docTitle = docMap[docId]?.title ?: "Document"
            pages.forEach { page ->
                page.lines.forEach { line ->
                    val lineLower = line.displayText.lowercase()
                    when (mode) {
                        SearchMatchMode.EXACT -> {
                            if (lineLower.contains(queryLower)) {
                                val matchedWord = line.words.firstOrNull { w ->
                                    queryTerms.any { term -> w.text.lowercase().contains(term) }
                                }
                                hits.add(
                                    SearchMatchHit(
                                        id = "${docId}_${line.id}",
                                        documentId = docId,
                                        documentTitle = docTitle,
                                        pageIndex = page.pageIndex,
                                        lineIndex = line.lineIndex,
                                        matchedWordId = matchedWord?.id,
                                        matchedTerms = listOf(cleanQuery),
                                        snippet = line.displayText,
                                        matchScore = 100,
                                        matchTypeLabel = "Exact Match",
                                        confidence = line.confidence,
                                        boundingBox = matchedWord?.boundingBox ?: line.boundingBox
                                    )
                                )
                            }
                        }
                        SearchMatchMode.ALL_KEYWORDS -> {
                            val allPresent = queryTerms.all { term -> lineLower.contains(term) }
                            if (allPresent) {
                                val matchedWord = line.words.firstOrNull { w ->
                                    queryTerms.any { term -> w.text.lowercase().contains(term) }
                                }
                                hits.add(
                                    SearchMatchHit(
                                        id = "${docId}_${line.id}",
                                        documentId = docId,
                                        documentTitle = docTitle,
                                        pageIndex = page.pageIndex,
                                        lineIndex = line.lineIndex,
                                        matchedWordId = matchedWord?.id,
                                        matchedTerms = queryTerms,
                                        snippet = line.displayText,
                                        matchScore = 95,
                                        matchTypeLabel = "All Terms",
                                        confidence = line.confidence,
                                        boundingBox = matchedWord?.boundingBox ?: line.boundingBox
                                    )
                                )
                            }
                        }
                        SearchMatchMode.SMART_FUZZY -> {
                            if (lineLower.contains(queryLower)) {
                                val matchedWord = line.words.firstOrNull { w ->
                                    queryTerms.any { term -> w.text.lowercase().contains(term) }
                                }
                                hits.add(
                                    SearchMatchHit(
                                        id = "${docId}_${line.id}",
                                        documentId = docId,
                                        documentTitle = docTitle,
                                        pageIndex = page.pageIndex,
                                        lineIndex = line.lineIndex,
                                        matchedWordId = matchedWord?.id,
                                        matchedTerms = queryTerms,
                                        snippet = line.displayText,
                                        matchScore = 100,
                                        matchTypeLabel = "Exact Match",
                                        confidence = line.confidence,
                                        boundingBox = matchedWord?.boundingBox ?: line.boundingBox
                                    )
                                )
                            } else {
                                var bestSim = 0f
                                var bestWordId: String? = null
                                var bestBox: NormalizedRect? = null
                                val matchedTokens = mutableSetOf<String>()

                                for (term in queryTerms) {
                                    for (word in line.words) {
                                        val wClean = word.text.lowercase().trim('.', ',', ';', ':', '!', '?', '"', '\'')
                                        if (wClean.isEmpty()) continue
                                        val sim = if (wClean.contains(term)) {
                                            0.92f
                                        } else if (term.length >= 3 && wClean.length >= 3) {
                                            LocalOcrEngine.levenshteinSimilarity(term, wClean)
                                        } else 0f

                                        if (sim >= 0.70f) {
                                            matchedTokens.add(word.text)
                                            if (sim > bestSim) {
                                                bestSim = sim
                                                bestWordId = word.id
                                                bestBox = word.boundingBox
                                            }
                                        }
                                    }
                                }

                                if (matchedTokens.isNotEmpty()) {
                                    val coverage = matchedTokens.size.toFloat() / queryTerms.size
                                    val score = ((bestSim * 0.7f + coverage.coerceAtMost(1f) * 0.3f) * 100f).roundToInt().coerceIn(50, 99)
                                    hits.add(
                                        SearchMatchHit(
                                            id = "${docId}_${line.id}",
                                            documentId = docId,
                                            documentTitle = docTitle,
                                            pageIndex = page.pageIndex,
                                            lineIndex = line.lineIndex,
                                            matchedWordId = bestWordId,
                                            matchedTerms = matchedTokens.toList(),
                                            snippet = line.displayText,
                                            matchScore = score,
                                            matchTypeLabel = if (bestSim >= 0.90f) "Partial Match" else "Fuzzy OCR Match",
                                            confidence = line.confidence,
                                            boundingBox = bestBox ?: line.boundingBox
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        return hits.sortedWith(compareByDescending<SearchMatchHit> { it.matchScore }.thenByDescending { it.confidence })
    }

    fun compareDocuments(
        docA: DocumentSummary,
        pagesA: List<DocumentPageData>,
        docB: DocumentSummary,
        pagesB: List<DocumentPageData>
    ): CrossDocMatchReport {
        val kwA = extractKeywordSet(pagesA.joinToString(" ") { it.fullText })
        val kwB = extractKeywordSet(pagesB.joinToString(" ") { it.fullText })
        val shared = kwA.intersect(kwB).sorted()
        val union = kwA.union(kwB)
        val sim = if (union.isEmpty()) 0 else ((shared.size.toFloat() / union.size) * 100f).roundToInt().coerceIn(0, 100)
        val verdict = when {
            sim >= 65 -> "Strong Content Overlap"
            sim >= 30 -> "Moderate Topic Overlap"
            sim > 0 -> "Low Overlap"
            else -> "No Shared Keywords"
        }
        return CrossDocMatchReport(
            docATitle = docA.title,
            docBTitle = docB.title,
            similarityPercent = sim,
            sharedKeywords = shared.take(15),
            onlyInAKeywords = kwA.minus(kwB).take(10).toList(),
            onlyInBKeywords = kwB.minus(kwA).take(10).toList(),
            verdict = verdict
        )
    }

    private fun buildReportFromText(
        title: String,
        fullText: String,
        wordCount: Int,
        lineCount: Int,
        headingLines: List<String>,
        tableRowCount: Int,
        unclearCount: Int,
        flaggedCount: Int,
        ocrIntegrityScore: Int,
        qualityScore: Int,
        structureScore: Int,
        overallScore: Int
    ): DocumentAnalysisReport {
        val emailRegex = Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}")
        val phoneRegex = Regex("(?:\\+?\\d{1,3}[\\s-]?)?(?:\\(?\\d{3,5}\\)?[\\s-]?)\\d{3,5}[\\s-]?\\d{3,5}")
        val urlRegex = Regex("https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+")
        val dateRegex = Regex("\\b\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}\\b|\\b(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\\s+\\d{1,2},?\\s+\\d{4}\\b", RegexOption.IGNORE_CASE)
        val currencyRegex = Regex("(?:₹|Rs\\.?|\\$|€|£)\\s?\\d[\\d,]*(?:\\.\\d{1,2})?")

        val emails = emailRegex.findAll(fullText).map { it.value }.distinct().take(10).toList()
        val phones = phoneRegex.findAll(fullText).map { it.value.trim() }.filter { it.count(Char::isDigit) >= 8 }.distinct().take(10).toList()
        val urls = urlRegex.findAll(fullText).map { it.value }.distinct().take(10).toList()
        val dates = dateRegex.findAll(fullText).map { it.value }.distinct().take(10).toList()
        val amounts = currencyRegex.findAll(fullText).map { it.value }.distinct().take(10).toList()

        val nonSpaceChars = fullText.filter { !it.isWhitespace() }
        val totalChars = nonSpaceChars.length.coerceAtLeast(1)
        val latinPct = (nonSpaceChars.count { it in 'A'..'Z' || it in 'a'..'z' } * 100f / totalChars).roundToInt()
        val devPct = (nonSpaceChars.count { it in '\u0900'..'\u097F' } * 100f / totalChars).roundToInt()
        val digitPct = (nonSpaceChars.count { it.isDigit() } * 100f / totalChars).roundToInt()

        val freq = mutableMapOf<String, Int>()
        Regex("[\\p{L}\\p{M}]{3,}").findAll(fullText.lowercase()).forEach { match ->
            val w = match.value
            if (w !in stopWords) freq[w] = (freq[w] ?: 0) + 1
        }
        val topKeywords = freq.entries.sortedByDescending { it.value }.take(10).map { it.key to it.value }

        val lower = fullText.lowercase()
        val category = when {
            amounts.isNotEmpty() && (lower.contains("invoice") || lower.contains("total") || lower.contains("gst") || lower.contains("tax") || lower.contains("receipt")) ->
                "Invoice & Financial Record"
            lower.contains("agreement") || lower.contains("clause") || lower.contains("hereby") || lower.contains("party") || lower.contains("contract") ->
                "Legal & Contract"
            devPct > 25 ->
                "Hindi / Bilingual Document"
            tableRowCount >= 3 ->
                "Tabular Report & Form"
            lower.contains("chapter") || lower.contains("abstract") || lower.contains("summary") || lower.contains("question") ->
                "Academic & Study Material"
            else -> "General Document"
        }

        val checks = listOf(
            DecisionCheck(
                title = "Ready for Clean Export",
                passed = unclearCount == 0 && flaggedCount <= 2 && ocrIntegrityScore >= 75,
                detail = if (unclearCount == 0 && flaggedCount <= 2) "High integrity ($ocrIntegrityScore%); safe to export." else "$flaggedCount flagged and $unclearCount unclear tokens need review."
            ),
            DecisionCheck(
                title = "Contains Financial / Amount Data",
                passed = amounts.isNotEmpty(),
                detail = if (amounts.isNotEmpty()) "Detected ${amounts.size} currency value(s): ${amounts.take(3).joinToString(", ")}" else "No currency amounts detected."
            ),
            DecisionCheck(
                title = "Contains Contact Metadata",
                passed = emails.isNotEmpty() || phones.isNotEmpty(),
                detail = "${emails.size} email(s), ${phones.size} phone number(s) found."
            ),
            DecisionCheck(
                title = "Structured Headings or Tables",
                passed = headingLines.isNotEmpty() || tableRowCount > 0,
                detail = "${headingLines.size} heading(s), $tableRowCount table row(s)."
            ),
            DecisionCheck(
                title = "Requires Manual OCR Review",
                passed = unclearCount > 0 || flaggedCount > 0,
                detail = if (unclearCount + flaggedCount > 0) "${unclearCount + flaggedCount} items queued for verification." else "No manual edits needed."
            )
        )

        return DocumentAnalysisReport(
            title = title,
            category = category,
            overallScore = overallScore,
            ocrIntegrityScore = ocrIntegrityScore,
            qualityScore = qualityScore,
            structureScore = structureScore,
            wordCount = wordCount,
            lineCount = lineCount,
            headingCount = headingLines.size,
            tableRowCount = tableRowCount,
            unclearCount = unclearCount,
            estimatedReadMinutes = ((wordCount / 150.0).roundToInt()).coerceAtLeast(1),
            latinPercent = latinPct,
            devanagariPercent = devPct,
            digitPercent = digitPct,
            headings = headingLines.take(8),
            emails = emails,
            phones = phones,
            urls = urls,
            dates = dates,
            currencyAmounts = amounts,
            topKeywords = topKeywords,
            decisionChecks = checks
        )
    }

    private fun extractKeywordSet(text: String): Set<String> =
        Regex("[\\p{L}\\p{M}]{3,}").findAll(text.lowercase())
            .map { it.value }
            .filter { it !in stopWords }
            .toSet()

    private fun countTokens(text: String): Int =
        text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

    private fun queryFileName(uri: Uri): String? =
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
}
