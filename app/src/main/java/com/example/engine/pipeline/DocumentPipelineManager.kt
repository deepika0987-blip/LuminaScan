package com.example.engine.pipeline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.data.local.DocumentRepository
import com.example.domain.model.AiProviderConfig
import com.example.domain.model.DocumentPageData
import com.example.domain.model.DocumentQualityMetrics
import com.example.domain.model.DocumentSourceType
import com.example.domain.model.DocumentSummary
import com.example.domain.model.OcrEngineMode
import com.example.domain.model.PipelineStage
import com.example.domain.model.ProcessingProgress
import com.example.domain.model.SpeedOptimizationMode
import com.example.domain.model.WordVerificationStatus
import com.example.engine.enhancement.ImageEnhancementEngine
import com.example.engine.ocr.AiRepository
import com.example.engine.ocr.ErrorDetectionEngine
import com.example.engine.ocr.LocalOcrEngine
import com.example.engine.pdf.PdfProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.roundToInt

class DocumentPipelineManager(
    private val context: Context,
    private val repository: DocumentRepository,
    private val enhancementEngine: ImageEnhancementEngine,
    private val localOcrEngine: LocalOcrEngine,
    private val errorDetectionEngine: ErrorDetectionEngine,
    private val aiRepository: AiRepository,
    private val pdfProcessor: PdfProcessor
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var activeJob: Job? = null

    private val _progress = MutableStateFlow(ProcessingProgress())
    val progress: StateFlow<ProcessingProgress> = _progress.asStateFlow()

    private val _lastNotice = MutableStateFlow<String?>(null)
    val lastNotice: StateFlow<String?> = _lastNotice.asStateFlow()

    fun clearNotice() {
        _lastNotice.value = null
    }

    fun cancelProcessing() {
        activeJob?.cancel()
        activeJob = null
        _progress.value = ProcessingProgress(
            stage = PipelineStage.CANCELLED,
            detailMessage = "Processing paused. Saved pages can be resumed anytime."
        )
    }

    fun processImageUri(
        uri: Uri,
        title: String,
        sourceType: DocumentSourceType,
        config: AiProviderConfig,
        cloudUploadPermitted: Boolean,
        onComplete: (String) -> Unit
    ) {
        activeJob?.cancel()
        activeJob = scope.launch {
            val startMs = System.currentTimeMillis()
            val docId = UUID.randomUUID().toString()
            try {
                val maxDecode = if (config.speedMode == SpeedOptimizationMode.DEEP_ACCURACY) 2100 else 1600
                val bitmap = loadBitmapFromUri(uri, maxDecode)
                processSingleBitmapInternal(docId, bitmap, title, sourceType, config, cloudUploadPermitted, startMs)
                bitmap.recycle()
                withContext(Dispatchers.Main) { onComplete(docId) }
            } catch (_: CancellationException) {
                _progress.value = ProcessingProgress(stage = PipelineStage.CANCELLED, detailMessage = "Cancelled.")
            } catch (e: Exception) {
                _progress.value = ProcessingProgress(stage = PipelineStage.ERROR, detailMessage = e.localizedMessage ?: "Failed to process image.")
            }
        }
    }

    fun processBitmap(
        bitmap: Bitmap,
        title: String,
        sourceType: DocumentSourceType,
        config: AiProviderConfig,
        cloudUploadPermitted: Boolean,
        onComplete: (String) -> Unit
    ) {
        activeJob?.cancel()
        activeJob = scope.launch {
            val startMs = System.currentTimeMillis()
            val docId = UUID.randomUUID().toString()
            try {
                processSingleBitmapInternal(docId, bitmap, title, sourceType, config, cloudUploadPermitted, startMs)
                withContext(Dispatchers.Main) { onComplete(docId) }
            } catch (_: CancellationException) {
                _progress.value = ProcessingProgress(stage = PipelineStage.CANCELLED, detailMessage = "Cancelled.")
            } catch (e: Exception) {
                _progress.value = ProcessingProgress(stage = PipelineStage.ERROR, detailMessage = e.localizedMessage ?: "Failed to process scan.")
            }
        }
    }

    fun processBatchImagesAsSingleDoc(
        uris: List<Uri>,
        title: String,
        config: AiProviderConfig,
        cloudUploadPermitted: Boolean,
        onComplete: (String) -> Unit
    ) {
        if (uris.isEmpty()) return
        activeJob?.cancel()
        activeJob = scope.launch {
            val startMs = System.currentTimeMillis()
            val docId = UUID.randomUUID().toString()
            val total = uris.size
            try {
                val initialSummary = DocumentSummary(
                    id = docId,
                    title = title,
                    sourceType = DocumentSourceType.GALLERY_IMAGE,
                    pageCount = total,
                    processedPages = 0,
                    detectedLanguage = "auto",
                    engineUsed = config.engineMode,
                    averageConfidence = 0f,
                    verifiedWordCount = 0,
                    lowConfidenceCount = 0,
                    errorWordCount = 0,
                    unreadableWordCount = 0,
                    lastReadPageIndex = 0,
                    lastReadSentenceIndex = 0,
                    thumbnailPath = null,
                    pdfFilePath = null,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    isProcessingComplete = false
                )
                repository.saveDocument(initialSummary)

                val semaphore = Semaphore(2)
                val completedCount = AtomicInteger(0)
                val maxDecode = if (config.speedMode == SpeedOptimizationMode.DEEP_ACCURACY) 2000 else 1500

                val pages = coroutineScope {
                    uris.mapIndexed { pageIdx, uri ->
                        async(Dispatchers.Default) {
                            semaphore.withPermit {
                                val bmp = loadBitmapFromUri(uri, maxDecode)
                                val pageData = runFullOcrOnBitmap(
                                    docId = docId,
                                    pageIndex = pageIdx,
                                    original = bmp,
                                    config = config,
                                    cloudUploadPermitted = cloudUploadPermitted,
                                    totalPages = total
                                )
                                bmp.recycle()
                                repository.savePage(docId, pageData)
                                val done = completedCount.incrementAndGet()
                                _progress.value = ProcessingProgress(
                                    stage = PipelineStage.PRIMARY_OCR,
                                    currentPage = done,
                                    totalPages = total,
                                    detailMessage = "Batch processed $done/$total photos...",
                                    elapsedMs = System.currentTimeMillis() - startMs
                                )
                                pageData
                            }
                        }
                    }.awaitAll()
                }.sortedBy { it.pageIndex }

                val firstThumb = pages.firstOrNull()?.enhancedImagePath
                val latestDoc = repository.getDocument(docId)
                if (latestDoc != null) {
                    repository.saveDocument(
                        latestDoc.copy(
                            processedPages = pages.size,
                            thumbnailPath = firstThumb,
                            isProcessingComplete = true,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    repository.recomputeDocumentStats(docId)
                }

                val elapsed = System.currentTimeMillis() - startMs
                val secStr = String.format("%.1fs", elapsed / 1000f)
                _lastNotice.value = "Batch OCR finished $total photos in $secStr."
                _progress.value = ProcessingProgress(
                    stage = PipelineStage.COMPLETED,
                    currentPage = total,
                    totalPages = total,
                    detailMessage = "Batch complete ($total pages in $secStr).",
                    elapsedMs = elapsed
                )
                withContext(Dispatchers.Main) { onComplete(docId) }
            } catch (_: CancellationException) {
                _progress.value = ProcessingProgress(stage = PipelineStage.CANCELLED, detailMessage = "Batch cancelled; completed pages saved.")
            } catch (e: Exception) {
                _progress.value = ProcessingProgress(stage = PipelineStage.ERROR, detailMessage = e.localizedMessage ?: "Batch processing failed.")
            }
        }
    }

    fun processBatchFiles(
        uris: List<Uri>,
        config: AiProviderConfig,
        cloudUploadPermitted: Boolean,
        onAllComplete: (String?) -> Unit
    ) {
        if (uris.isEmpty()) return
        activeJob?.cancel()
        activeJob = scope.launch {
            val startMs = System.currentTimeMillis()
            val total = uris.size
            var lastDocId: String? = null
            try {
                val maxDecode = if (config.speedMode == SpeedOptimizationMode.DEEP_ACCURACY) 2000 else 1500
                uris.forEachIndexed { idx, uri ->
                    val name = queryFileName(uri) ?: "Batch_File_${idx + 1}"
                    val mime = context.contentResolver.getType(uri).orEmpty()
                    val docId = UUID.randomUUID().toString()
                    _progress.value = ProcessingProgress(
                        stage = PipelineStage.QUALITY_ANALYSIS,
                        currentPage = idx + 1,
                        totalPages = total,
                        detailMessage = "Batch item ${idx + 1}/$total: $name",
                        elapsedMs = System.currentTimeMillis() - startMs
                    )
                    if (mime == "application/pdf" || name.endsWith(".pdf", ignoreCase = true)) {
                        val docDir = repository.getDocumentDir(docId)
                        val pdfFile = File(docDir, "source.pdf")
                        val meta = pdfProcessor.copyPdfToStorage(uri, pdfFile)
                        repository.saveDocument(
                            DocumentSummary(
                                id = docId,
                                title = name.substringBeforeLast('.'),
                                sourceType = DocumentSourceType.PDF_SCANNED,
                                pageCount = meta.pageCount,
                                processedPages = 0,
                                detectedLanguage = "auto",
                                engineUsed = config.engineMode,
                                averageConfidence = 0f,
                                verifiedWordCount = 0,
                                lowConfidenceCount = 0,
                                errorWordCount = 0,
                                unreadableWordCount = 0,
                                lastReadPageIndex = 0,
                                lastReadSentenceIndex = 0,
                                thumbnailPath = null,
                                pdfFilePath = pdfFile.absolutePath,
                                createdAt = System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis(),
                                isProcessingComplete = false
                            )
                        )
                        processPdfPagesRange(docId, pdfFile, meta.pageCount, config, cloudUploadPermitted, startMs)
                    } else {
                        val bmp = loadBitmapFromUri(uri, maxDecode)
                        processSingleBitmapInternal(
                            docId = docId,
                            original = bmp,
                            title = name.substringBeforeLast('.'),
                            sourceType = DocumentSourceType.GALLERY_IMAGE,
                            config = config,
                            cloudUploadPermitted = cloudUploadPermitted,
                            startMs = startMs
                        )
                        bmp.recycle()
                    }
                    lastDocId = docId
                }

                val elapsed = System.currentTimeMillis() - startMs
                val secStr = String.format("%.1fs", elapsed / 1000f)
                _lastNotice.value = "Batch processed $total files in $secStr."
                _progress.value = ProcessingProgress(
                    stage = PipelineStage.COMPLETED,
                    currentPage = total,
                    totalPages = total,
                    detailMessage = "All $total batch files ready ($secStr).",
                    elapsedMs = elapsed
                )
                withContext(Dispatchers.Main) { onAllComplete(lastDocId) }
            } catch (_: CancellationException) {
                _progress.value = ProcessingProgress(stage = PipelineStage.CANCELLED, detailMessage = "Batch paused.")
            } catch (e: Exception) {
                _progress.value = ProcessingProgress(stage = PipelineStage.ERROR, detailMessage = e.localizedMessage ?: "Batch failed.")
            }
        }
    }

    fun processPdfUri(
        uri: Uri,
        title: String,
        config: AiProviderConfig,
        cloudUploadPermitted: Boolean,
        onComplete: (String) -> Unit
    ) {
        activeJob?.cancel()
        activeJob = scope.launch {
            val startMs = System.currentTimeMillis()
            val docId = UUID.randomUUID().toString()
            try {
                val docDir = repository.getDocumentDir(docId)
                val pdfFile = File(docDir, "source.pdf")
                val meta = pdfProcessor.copyPdfToStorage(uri, pdfFile)

                val initialSummary = DocumentSummary(
                    id = docId,
                    title = title,
                    sourceType = DocumentSourceType.PDF_SCANNED,
                    pageCount = meta.pageCount,
                    processedPages = 0,
                    detectedLanguage = "auto",
                    engineUsed = config.engineMode,
                    averageConfidence = 0f,
                    verifiedWordCount = 0,
                    lowConfidenceCount = 0,
                    errorWordCount = 0,
                    unreadableWordCount = 0,
                    lastReadPageIndex = 0,
                    lastReadSentenceIndex = 0,
                    thumbnailPath = null,
                    pdfFilePath = pdfFile.absolutePath,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    isProcessingComplete = false
                )
                repository.saveDocument(initialSummary)

                processPdfPagesRange(docId, pdfFile, meta.pageCount, config, cloudUploadPermitted, startMs)
                withContext(Dispatchers.Main) { onComplete(docId) }
            } catch (_: CancellationException) {
                _progress.value = ProcessingProgress(stage = PipelineStage.CANCELLED, detailMessage = "PDF processing paused; completed pages saved.")
            } catch (e: Exception) {
                _progress.value = ProcessingProgress(stage = PipelineStage.ERROR, detailMessage = e.localizedMessage ?: "PDF processing failed.")
            }
        }
    }

    fun resumePdfProcessing(
        docId: String,
        config: AiProviderConfig,
        cloudUploadPermitted: Boolean
    ) {
        activeJob?.cancel()
        activeJob = scope.launch {
            val startMs = System.currentTimeMillis()
            val summary = repository.getDocument(docId) ?: return@launch
            val pdfPath = summary.pdfFilePath ?: return@launch
            val pdfFile = File(pdfPath)
            if (!pdfFile.exists()) return@launch
            try {
                processPdfPagesRange(docId, pdfFile, summary.pageCount, config, cloudUploadPermitted, startMs)
            } catch (_: CancellationException) {
                _progress.value = ProcessingProgress(stage = PipelineStage.CANCELLED, detailMessage = "Paused.")
            } catch (e: Exception) {
                _progress.value = ProcessingProgress(stage = PipelineStage.ERROR, detailMessage = e.localizedMessage ?: "Resume failed.")
            }
        }
    }

    private suspend fun processPdfPagesRange(
        docId: String,
        pdfFile: File,
        pageCount: Int,
        config: AiProviderConfig,
        cloudUploadPermitted: Boolean,
        startMs: Long
    ) {
        val existingPages = repository.getPages(docId).associateBy { it.pageIndex }
        var selectablePages = 0
        var scannedPages = 0
        var firstThumb: String? = repository.getDocument(docId)?.thumbnailPath

        for (pageIdx in 0 until pageCount) {
            if (existingPages.containsKey(pageIdx)) {
                if (existingPages[pageIdx]?.isSelectablePdfText == true) selectablePages++ else scannedPages++
                continue
            }

            _progress.value = ProcessingProgress(
                PipelineStage.QUALITY_ANALYSIS,
                pageIdx + 1,
                pageCount,
                "Extracting PDF page ${pageIdx + 1}/$pageCount",
                elapsedMs = System.currentTimeMillis() - startMs
            )
            val extracted = pdfProcessor.extractPage(pdfFile, pageIdx)

            val pageData: DocumentPageData = if (extracted.hasSelectableText) {
                selectablePages++
                val structured = localOcrEngine.structureLinesIntoReadingOrder(pageIdx, extracted.selectableLines)
                val fullText = structured.joinToString("\n") { it.displayText }
                val lang = if (config.autoDetectLanguage) localOcrEngine.detectLanguage(fullText) else config.scriptPreference.code
                val (origPath, enhPath) = repository.savePageBitmaps(docId, pageIdx, extracted.bitmap, extracted.bitmap)
                if (firstThumb == null) firstThumb = origPath
                val cleanMetrics = DocumentQualityMetrics(
                    sharpnessScore = 1f, contrastScore = 1f, noiseLevel = 0f, shadowGradient = 0f,
                    estimatedSkewDeg = 0f, resolutionWidth = extracted.bitmap.width, resolutionHeight = extracted.bitmap.height,
                    qualityVerdict = "Native Selectable PDF Text", isBlurry = false, isFaded = false,
                    hasShadow = false, isTilted = false, isLowRes = false, appliedEnhancements = listOf("Direct PDF Text Layer")
                )
                extracted.bitmap.recycle()
                DocumentPageData(pageIdx, origPath, enhPath, cleanMetrics.resolutionWidth, cleanMetrics.resolutionHeight, true, lang, cleanMetrics, structured, fullText)
            } else {
                scannedPages++
                runFullOcrOnBitmap(docId, pageIdx, extracted.bitmap, config, cloudUploadPermitted, pageCount).also {
                    if (firstThumb == null) firstThumb = it.enhancedImagePath
                    extracted.bitmap.recycle()
                }
            }

            repository.savePage(docId, pageData)
            val allSaved = repository.getPages(docId)
            val currentDoc = repository.getDocument(docId)
            if (currentDoc != null) {
                val source = when {
                    selectablePages > 0 && scannedPages > 0 -> DocumentSourceType.PDF_MIXED
                    selectablePages > 0 -> DocumentSourceType.PDF_SELECTABLE
                    else -> DocumentSourceType.PDF_SCANNED
                }
                repository.saveDocument(
                    currentDoc.copy(
                        sourceType = source,
                        processedPages = allSaved.size,
                        thumbnailPath = firstThumb,
                        isProcessingComplete = allSaved.size >= pageCount,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                repository.recomputeDocumentStats(docId)
            }
        }
        val elapsed = System.currentTimeMillis() - startMs
        val secStr = String.format("%.1fs", elapsed / 1000f)
        _progress.value = ProcessingProgress(
            PipelineStage.COMPLETED,
            pageCount,
            pageCount,
            "All $pageCount pages ready in $secStr.",
            elapsedMs = elapsed
        )
    }

    private suspend fun processSingleBitmapInternal(
        docId: String,
        original: Bitmap,
        title: String,
        sourceType: DocumentSourceType,
        config: AiProviderConfig,
        cloudUploadPermitted: Boolean,
        startMs: Long
    ) {
        val pageData = runFullOcrOnBitmap(docId, 0, original, config, cloudUploadPermitted, 1)
        val words = pageData.lines.flatMap { it.words }
        val summary = DocumentSummary(
            id = docId,
            title = title,
            sourceType = sourceType,
            pageCount = 1,
            processedPages = 1,
            detectedLanguage = pageData.detectedLanguage,
            engineUsed = config.engineMode,
            averageConfidence = if (words.isEmpty()) 1f else words.map { it.confidence }.average().toFloat(),
            verifiedWordCount = words.count { it.status == WordVerificationStatus.VERIFIED },
            lowConfidenceCount = words.count { it.status == WordVerificationStatus.LOW_CONFIDENCE },
            errorWordCount = words.count { it.status == WordVerificationStatus.POSSIBLE_ERROR },
            unreadableWordCount = words.count { it.status == WordVerificationStatus.UNREADABLE },
            lastReadPageIndex = 0,
            lastReadSentenceIndex = 0,
            thumbnailPath = pageData.enhancedImagePath,
            pdfFilePath = null,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            isProcessingComplete = true
        )
        repository.saveDocument(summary)
        repository.savePage(docId, pageData)
        val elapsed = System.currentTimeMillis() - startMs
        val secStr = String.format("%.1fs", elapsed / 1000f)
        _progress.value = ProcessingProgress(
            PipelineStage.COMPLETED,
            1,
            1,
            "Document processed in $secStr (${config.speedMode.label}).",
            elapsedMs = elapsed
        )
    }

    private suspend fun runFullOcrOnBitmap(
        docId: String,
        pageIndex: Int,
        original: Bitmap,
        config: AiProviderConfig,
        cloudUploadPermitted: Boolean,
        totalPages: Int
    ): DocumentPageData {
        _progress.value = ProcessingProgress(PipelineStage.QUALITY_ANALYSIS, pageIndex + 1, totalPages, "AI analyzing scan quality & lighting...")
        _progress.value = ProcessingProgress(PipelineStage.IMAGE_ENHANCEMENT, pageIndex + 1, totalPages, "Applying ${config.speedMode.label} enhancement...")
        val enhancedRes = enhancementEngine.analyzeAndEnhance(original, config.speedMode)

        _progress.value = ProcessingProgress(
            PipelineStage.PRIMARY_OCR,
            pageIndex + 1,
            totalPages,
            if (config.engineMode == OcrEngineMode.ONLINE_AI) "Connecting to online OCR & dual-script engine..."
            else "Running parallel dual-script OCR..."
        )

        val onlineLines = if (config.engineMode != OcrEngineMode.OFFLINE && cloudUploadPermitted && aiRepository.isCloudConfigured(config)) {
            aiRepository.recognizePageOnline(config, enhancedRes.enhancedBitmap, config.scriptPreference)
        } else null

        val rawLines = onlineLines ?: localOcrEngine.recognizeLines(enhancedRes.enhancedBitmap, config.scriptPreference)
        val structured = localOcrEngine.structureLinesIntoReadingOrder(pageIndex, rawLines)

        _progress.value = ProcessingProgress(PipelineStage.SECONDARY_OCR, pageIndex + 1, totalPages, "Verifying confidence & anomalies in parallel...")
        var verifiedLines = errorDetectionEngine.verifyAndDetectErrors(
            originalBitmap = original,
            enhancedBitmap = enhancedRes.enhancedBitmap,
            lines = structured,
            qualityMetrics = enhancedRes.metrics,
            speedMode = config.speedMode
        )

        val preliminaryText = verifiedLines.joinToString("\n") { it.displayText }
        val detectedLang = if (config.autoDetectLanguage) localOcrEngine.detectLanguage(preliminaryText) else config.scriptPreference.code

        val flagged = verifiedLines.flatMap { it.words }.filter {
            it.status == WordVerificationStatus.LOW_CONFIDENCE || it.status == WordVerificationStatus.POSSIBLE_ERROR
        }

        if (config.engineMode != OcrEngineMode.OFFLINE && (config.onlineProofreadEnabled || flagged.isNotEmpty())) {
            _progress.value = ProcessingProgress(PipelineStage.CLOUD_COMPARISON, pageIndex + 1, totalPages, "Checking text online via Internet AI Proofread...")
            val effectiveConfig = if (!cloudUploadPermitted) config.copy(cloudComparisonEnabled = false) else config
            val aiOutcome = aiRepository.compareLowConfidenceWords(
                config = effectiveConfig,
                pageBitmap = original,
                lines = verifiedLines,
                flaggedWords = flagged,
                surroundingText = preliminaryText,
                detectedLanguage = detectedLang
            )
            _lastNotice.value = aiOutcome.statusNotice
            if (aiOutcome.updatedWords.isNotEmpty()) {
                verifiedLines = verifiedLines.map { line ->
                    val updatedWords = line.words.map { w ->
                        val aiHit = aiOutcome.updatedWords[w.id]
                        if (aiHit != null) {
                            val (sug, reason) = aiHit
                            w.copy(
                                suggestedText = sug,
                                aiSuggestedReading = sug,
                                status = if (w.status == WordVerificationStatus.VERIFIED) WordVerificationStatus.LOW_CONFIDENCE else w.status,
                                correctionReason = reason,
                                isUnclear = sug == "[Unclear Text]"
                            )
                        } else w
                    }
                    line.copy(words = updatedWords)
                }
            }
        }

        _progress.value = ProcessingProgress(PipelineStage.ERROR_DETECTION, pageIndex + 1, totalPages, "Saving page coordinates...")
        val (origPath, enhPath) = repository.savePageBitmaps(docId, pageIndex, original, enhancedRes.enhancedBitmap)
        val enhW = enhancedRes.enhancedBitmap.width
        val enhH = enhancedRes.enhancedBitmap.height
        enhancedRes.enhancedBitmap.recycle()

        val finalFullText = verifiedLines.joinToString("\n") { it.displayText }
        return DocumentPageData(
            pageIndex = pageIndex,
            originalImagePath = origPath,
            enhancedImagePath = enhPath,
            width = enhW,
            height = enhH,
            isSelectablePdfText = false,
            detectedLanguage = detectedLang,
            qualityMetrics = enhancedRes.metrics,
            lines = verifiedLines,
            fullText = finalFullText
        )
    }

    private suspend fun loadBitmapFromUri(uri: Uri, maxDim: Int): Bitmap = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val src = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
                val w = info.size.width
                val h = info.size.height
                val largest = max(w, h)
                if (largest > maxDim && largest > 0) {
                    val scale = maxDim.toFloat() / largest
                    decoder.setTargetSize(
                        (w * scale).roundToInt().coerceAtLeast(1),
                        (h * scale).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            var inSample = 1
            val largest = max(bounds.outWidth, bounds.outHeight)
            while (largest / inSample > maxDim * 2) {
                inSample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = inSample
                inMutable = true
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: throw IllegalStateException("Cannot decode selected image.")
        }
    }

    private fun queryFileName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }
}
