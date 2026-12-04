package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import com.example.domain.model.DocumentPageData
import com.example.domain.model.DocumentQualityMetrics
import com.example.domain.model.DocumentSourceType
import com.example.domain.model.DocumentSummary
import com.example.domain.model.OcrEngineMode
import com.example.domain.model.OcrLine
import com.example.domain.model.OfflineLanguagePack
import com.example.domain.model.WordVerificationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

class DocumentRepository(
    private val context: Context,
    private val dao: DocumentDao
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val docsRootDir: File
        get() = File(context.filesDir, "documents").apply { if (!exists()) mkdirs() }

    fun observeLibrary(): Flow<List<DocumentSummary>> =
        dao.observeAllDocuments().map { list -> list.map { it.toSummary() } }

    fun observeDocument(docId: String): Flow<DocumentSummary?> =
        dao.observeDocument(docId).map { it?.toSummary() }

    fun observePages(docId: String): Flow<List<DocumentPageData>> =
        dao.observePagesForDocument(docId).map { entities -> entities.map { it.toDomain() } }

    suspend fun getPages(docId: String): List<DocumentPageData> =
        dao.getPagesForDocument(docId).map { it.toDomain() }

    suspend fun getAllPagesByDocument(): Map<String, List<DocumentPageData>> =
        dao.getAllPagesOnce().groupBy({ it.documentId }, { it.toDomain() })

    suspend fun getDocument(docId: String): DocumentSummary? =
        dao.getDocumentById(docId)?.toSummary()

    suspend fun saveDocument(summary: DocumentSummary) {
        dao.upsertDocument(summary.toEntity())
    }

    suspend fun savePage(docId: String, page: DocumentPageData) {
        dao.upsertPage(
            DocumentPageEntity(
                id = "${docId}_p${page.pageIndex}",
                documentId = docId,
                pageIndex = page.pageIndex,
                originalImagePath = page.originalImagePath,
                enhancedImagePath = page.enhancedImagePath,
                width = page.width,
                height = page.height,
                isSelectablePdfText = page.isSelectablePdfText,
                detectedLanguage = page.detectedLanguage,
                qualityMetricsJson = json.encodeToString(page.qualityMetrics),
                linesJson = json.encodeToString(page.lines),
                fullText = page.fullText
            )
        )
    }

    suspend fun updateWordCorrection(
        docId: String,
        pageIndex: Int,
        wordId: String,
        newText: String,
        newStatus: WordVerificationStatus,
        reason: String?
    ) {
        val pageEntity = dao.getPage(docId, pageIndex) ?: return
        val domainPage = pageEntity.toDomain()
        val updatedLines = domainPage.lines.map { line ->
            val updatedWords = line.words.map { w ->
                if (w.id == wordId) {
                    w.copy(
                        text = newText,
                        status = newStatus,
                        isUnclear = newStatus == WordVerificationStatus.UNREADABLE,
                        confidence = if (newStatus == WordVerificationStatus.VERIFIED) 1.0f else w.confidence,
                        correctionReason = reason ?: w.correctionReason
                    )
                } else w
            }
            val updatedDisplay = updatedWords.joinToString(" ") { it.text }
            line.copy(words = updatedWords, displayText = updatedDisplay)
        }
        val updatedFullText = updatedLines.joinToString("\n") { it.displayText }
        val updatedPage = domainPage.copy(lines = updatedLines, fullText = updatedFullText)
        savePage(docId, updatedPage)
        recomputeDocumentStats(docId)
    }

    suspend fun recomputeDocumentStats(docId: String) {
        val doc = dao.getDocumentById(docId) ?: return
        val pages = getPages(docId)
        val allWords = pages.flatMap { p -> p.lines.flatMap { it.words } }
        val verified = allWords.count { it.status == WordVerificationStatus.VERIFIED }
        val low = allWords.count { it.status == WordVerificationStatus.LOW_CONFIDENCE }
        val err = allWords.count { it.status == WordVerificationStatus.POSSIBLE_ERROR }
        val unclear = allWords.count { it.status == WordVerificationStatus.UNREADABLE }
        val avgConf = if (allWords.isEmpty()) 1.0f else allWords.map { it.confidence }.average().toFloat()
        val dominantLang = pages.groupingBy { it.detectedLanguage }.eachCount().maxByOrNull { it.value }?.key ?: doc.detectedLanguage
        dao.upsertDocument(
            doc.copy(
                detectedLanguage = dominantLang,
                averageConfidence = avgConf,
                verifiedWordCount = verified,
                lowConfidenceCount = low,
                errorWordCount = err,
                unreadableWordCount = unclear,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateReadingPosition(docId: String, pageIndex: Int, sentenceIndex: Int) {
        dao.updateReadingPosition(docId, pageIndex, sentenceIndex)
    }

    suspend fun deleteDocument(docId: String) {
        dao.deleteDocument(docId)
        withContext(Dispatchers.IO) {
            File(docsRootDir, docId).deleteRecursively()
        }
    }

    suspend fun savePageBitmaps(
        docId: String,
        pageIndex: Int,
        original: Bitmap,
        enhanced: Bitmap
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val docDir = File(docsRootDir, docId).apply { if (!exists()) mkdirs() }
        val origFile = File(docDir, "orig_$pageIndex.jpg")
        val enhFile = File(docDir, "enh_$pageIndex.jpg")
        kotlinx.coroutines.coroutineScope {
            val a = async {
                FileOutputStream(origFile).use { out ->
                    original.compress(Bitmap.CompressFormat.JPEG, 86, out)
                }
            }
            val b = async {
                FileOutputStream(enhFile).use { out ->
                    enhanced.compress(Bitmap.CompressFormat.JPEG, 88, out)
                }
            }
            a.await()
            b.await()
        }
        origFile.absolutePath to enhFile.absolutePath
    }

    fun getDocumentDir(docId: String): File =
        File(docsRootDir, docId).apply { if (!exists()) mkdirs() }

    fun observeLanguagePacks(): Flow<List<OfflineLanguagePack>> =
        dao.observeLanguagePacks().map { list ->
            list.map {
                OfflineLanguagePack(
                    code = it.code,
                    displayName = it.displayName,
                    nativeName = it.nativeName,
                    scriptFamily = it.scriptFamily,
                    sizeMb = it.sizeMb,
                    isBundled = it.isBundled,
                    isDownloaded = it.isDownloaded,
                    downloadProgress = it.downloadProgress,
                    ttsSupported = it.ttsSupported
                )
            }
        }

    suspend fun ensureDefaultLanguagePacks() {
        val existing = dao.getLanguagePacksOnce()
        if (existing.isNotEmpty()) return
        val defaults = listOf(
            LanguagePackEntity("en", "English", "English", "Latin (Bundled ML Kit)", 18, isBundled = true, isDownloaded = true, downloadProgress = 100, ttsSupported = true),
            LanguagePackEntity("hi", "Hindi", "हिन्दी", "Devanagari (Bundled ML Kit)", 22, isBundled = true, isDownloaded = true, downloadProgress = 100, ttsSupported = true),
            LanguagePackEntity("mr", "Marathi", "मराठी", "Devanagari (Bundled ML Kit)", 14, isBundled = true, isDownloaded = true, downloadProgress = 100, ttsSupported = true),
            LanguagePackEntity("ne", "Nepali", "नेपाली", "Devanagari (Bundled ML Kit)", 14, isBundled = true, isDownloaded = true, downloadProgress = 100, ttsSupported = true),
            LanguagePackEntity("sa", "Sanskrit", "संस्कृतम्", "Devanagari (Bundled ML Kit)", 14, isBundled = true, isDownloaded = true, downloadProgress = 100, ttsSupported = true),
            LanguagePackEntity("es", "Spanish", "Español", "Latin Lexicon Pack", 16, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("fr", "French", "Français", "Latin Lexicon Pack", 17, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("de", "German", "Deutsch", "Latin Lexicon Pack", 19, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("pt", "Portuguese", "Português", "Latin Lexicon Pack", 16, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("it", "Italian", "Italiano", "Latin Lexicon Pack", 15, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("bn", "Bengali", "বাংলা", "Indic Script Pack", 24, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("ta", "Tamil", "தமிழ்", "Indic Script Pack", 24, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("te", "Telugu", "తెలుగు", "Indic Script Pack", 24, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("gu", "Gujarati", "ગુજરાતી", "Indic Script Pack", 22, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("pa", "Punjabi", "ਪੰਜਾਬੀ", "Gurmukhi Script Pack", 22, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("ar", "Arabic", "العربية", "Arabic Script Pack", 26, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("zh", "Chinese", "中文", "CJK Script Pack", 32, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true),
            LanguagePackEntity("ja", "Japanese", "日本語", "CJK Script Pack", 29, isBundled = false, isDownloaded = false, downloadProgress = 0, ttsSupported = true)
        )
        dao.upsertLanguagePacks(defaults)
    }

    suspend fun updateLanguagePack(pack: OfflineLanguagePack) {
        dao.upsertLanguagePack(
            LanguagePackEntity(
                code = pack.code,
                displayName = pack.displayName,
                nativeName = pack.nativeName,
                scriptFamily = pack.scriptFamily,
                sizeMb = pack.sizeMb,
                isBundled = pack.isBundled,
                isDownloaded = pack.isDownloaded,
                downloadProgress = pack.downloadProgress,
                ttsSupported = pack.ttsSupported
            )
        )
    }

    private fun DocumentEntity.toSummary(): DocumentSummary = DocumentSummary(
        id = id,
        title = title,
        sourceType = runCatching { DocumentSourceType.valueOf(sourceType) }.getOrDefault(DocumentSourceType.GALLERY_IMAGE),
        pageCount = pageCount,
        processedPages = processedPages,
        detectedLanguage = detectedLanguage,
        engineUsed = runCatching { OcrEngineMode.valueOf(engineUsed) }.getOrDefault(OcrEngineMode.AUTO),
        averageConfidence = averageConfidence,
        verifiedWordCount = verifiedWordCount,
        lowConfidenceCount = lowConfidenceCount,
        errorWordCount = errorWordCount,
        unreadableWordCount = unreadableWordCount,
        lastReadPageIndex = lastReadPageIndex,
        lastReadSentenceIndex = lastReadSentenceIndex,
        thumbnailPath = thumbnailPath,
        pdfFilePath = pdfFilePath,
        createdAt = createdAt,
        updatedAt = updatedAt,
        isProcessingComplete = isProcessingComplete
    )

    private fun DocumentSummary.toEntity(): DocumentEntity = DocumentEntity(
        id = id,
        title = title,
        sourceType = sourceType.name,
        pageCount = pageCount,
        processedPages = processedPages,
        detectedLanguage = detectedLanguage,
        engineUsed = engineUsed.name,
        averageConfidence = averageConfidence,
        verifiedWordCount = verifiedWordCount,
        lowConfidenceCount = lowConfidenceCount,
        errorWordCount = errorWordCount,
        unreadableWordCount = unreadableWordCount,
        lastReadPageIndex = lastReadPageIndex,
        lastReadSentenceIndex = lastReadSentenceIndex,
        thumbnailPath = thumbnailPath,
        pdfFilePath = pdfFilePath,
        createdAt = createdAt,
        updatedAt = updatedAt,
        isProcessingComplete = isProcessingComplete
    )

    private fun DocumentPageEntity.toDomain(): DocumentPageData = DocumentPageData(
        pageIndex = pageIndex,
        originalImagePath = originalImagePath,
        enhancedImagePath = enhancedImagePath,
        width = width,
        height = height,
        isSelectablePdfText = isSelectablePdfText,
        detectedLanguage = detectedLanguage,
        qualityMetrics = json.decodeFromString<DocumentQualityMetrics>(qualityMetricsJson),
        lines = json.decodeFromString<List<OcrLine>>(linesJson),
        fullText = fullText
    )
}
