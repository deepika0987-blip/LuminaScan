package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.LuminaScanApp
import com.example.domain.model.AiProviderConfig
import com.example.domain.model.DocumentPageData
import com.example.domain.model.DocumentSourceType
import com.example.domain.model.DocumentSummary
import com.example.domain.model.OcrEngineMode
import com.example.domain.model.OfflineLanguagePack
import com.example.domain.model.ProcessingProgress
import com.example.domain.model.ScriptPreference
import com.example.domain.model.SpeedOptimizationMode
import com.example.domain.model.WordToken
import com.example.domain.model.WordVerificationStatus
import com.example.engine.analysis.CrossDocMatchReport
import com.example.engine.analysis.DocumentAnalysisReport
import com.example.engine.analysis.SearchMatchHit
import com.example.engine.analysis.SearchMatchMode
import com.example.engine.pdf.ExportFormat
import com.example.engine.tts.VoiceReaderState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ExportUiState(
    val isExporting: Boolean = false,
    val message: String? = null
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as LuminaScanApp).container
    private val docRepo = container.documentRepository
    private val prefsRepo = container.preferencesRepository
    private val pipeline = container.pipelineManager
    private val exporter = container.documentExporter
    private val analysisEngine = container.analysisEngine
    val voiceController = container.voiceController

    val config: StateFlow<AiProviderConfig> = prefsRepo.configFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), AiProviderConfig()
    )

    val library: StateFlow<List<DocumentSummary>> = docRepo.observeLibrary().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val languagePacks: StateFlow<List<OfflineLanguagePack>> = docRepo.observeLanguagePacks().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val processingProgress: StateFlow<ProcessingProgress> = pipeline.progress
    val pipelineNotice: StateFlow<String?> = pipeline.lastNotice
    val voiceState: StateFlow<VoiceReaderState> = voiceController.state

    private val _selectedDocId = MutableStateFlow<String?>(null)
    val selectedDocId: StateFlow<String?> = _selectedDocId.asStateFlow()

    private val _exportState = MutableStateFlow(ExportUiState())
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _analysisReport = MutableStateFlow<DocumentAnalysisReport?>(null)
    val analysisReport: StateFlow<DocumentAnalysisReport?> = _analysisReport.asStateFlow()

    private val _isAnalyzingFile = MutableStateFlow(false)
    val isAnalyzingFile: StateFlow<Boolean> = _isAnalyzingFile.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchMode = MutableStateFlow(SearchMatchMode.SMART_FUZZY)
    val searchMode: StateFlow<SearchMatchMode> = _searchMode.asStateFlow()

    private val _searchHits = MutableStateFlow<List<SearchMatchHit>>(emptyList())
    val searchHits: StateFlow<List<SearchMatchHit>> = _searchHits.asStateFlow()

    private val _crossDocReport = MutableStateFlow<CrossDocMatchReport?>(null)
    val crossDocReport: StateFlow<CrossDocMatchReport?> = _crossDocReport.asStateFlow()

    private val _pendingCloudPermissionAction = MutableStateFlow<(() -> Unit)?>(null)
    val showCloudPermissionDialog: StateFlow<Boolean> = _pendingCloudPermissionAction.combine(config) { action, _ ->
        action != null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        viewModelScope.launch {
            docRepo.ensureDefaultLanguagePacks()
        }
        voiceController.initialize()
    }

    fun observeDocument(docId: String) = docRepo.observeDocument(docId)
    fun observePages(docId: String) = docRepo.observePages(docId)

    fun selectDocument(docId: String) {
        _selectedDocId.value = docId
    }

    fun clearPipelineNotice() = pipeline.clearNotice()
    fun cancelProcessing() = pipeline.cancelProcessing()

    fun isNetworkAvailable(): Boolean = container.aiRepository.isNetworkAvailable()
    fun isCloudConfigured(): Boolean = container.aiRepository.isCloudConfigured(config.value)

    fun startImageProcessing(
        uri: Uri,
        title: String,
        sourceType: DocumentSourceType,
        onComplete: (String) -> Unit
    ) {
        runWithPrivacyGate { permitted ->
            pipeline.processImageUri(uri, title, sourceType, config.value, permitted, onComplete)
        }
    }

    fun startCameraBitmapProcessing(
        bitmap: Bitmap,
        title: String,
        onComplete: (String) -> Unit
    ) {
        runWithPrivacyGate { permitted ->
            pipeline.processBitmap(bitmap, title, DocumentSourceType.CAMERA_SCAN, config.value, permitted, onComplete)
        }
    }

    fun startPdfProcessing(
        uri: Uri,
        title: String,
        onComplete: (String) -> Unit
    ) {
        runWithPrivacyGate { permitted ->
            pipeline.processPdfUri(uri, title, config.value, permitted, onComplete)
        }
    }

    fun startBatchImagesCombined(
        uris: List<Uri>,
        title: String,
        onComplete: (String) -> Unit
    ) {
        runWithPrivacyGate { permitted ->
            pipeline.processBatchImagesAsSingleDoc(uris, title, config.value, permitted, onComplete)
        }
    }

    fun startBatchMixedFiles(
        uris: List<Uri>,
        onAllComplete: (String?) -> Unit
    ) {
        runWithPrivacyGate { permitted ->
            pipeline.processBatchFiles(uris, config.value, permitted, onAllComplete)
        }
    }

    fun resumePdf(docId: String) {
        runWithPrivacyGate { permitted ->
            pipeline.resumePdfProcessing(docId, config.value, permitted)
        }
    }

    private fun runWithPrivacyGate(execute: (cloudPermitted: Boolean) -> Unit) {
        val cfg = config.value
        val needsCloudPrompt = cfg.engineMode != OcrEngineMode.OFFLINE &&
            container.aiRepository.isCloudConfigured(cfg) &&
            cfg.askPermissionBeforeUpload
        if (needsCloudPrompt) {
            _pendingCloudPermissionAction.value = { execute(true) }
        } else {
            val allowed = cfg.engineMode != OcrEngineMode.OFFLINE && container.aiRepository.isCloudConfigured(cfg) && !cfg.askPermissionBeforeUpload
            execute(allowed)
        }
    }

    fun confirmCloudUploadPermission(allowCloud: Boolean) {
        val action = _pendingCloudPermissionAction.value
        _pendingCloudPermissionAction.value = null
        if (allowCloud) {
            action?.invoke()
        } else {
            // Switch temporarily to local-only for this run
            viewModelScope.launch {
                prefsRepo.updateConfig { it.copy(cloudComparisonEnabled = false) }
                action?.invoke()
            }
        }
    }

    fun acceptSuggestion(docId: String, word: WordToken) {
        val replacement = word.suggestedText ?: word.text
        viewModelScope.launch {
            docRepo.updateWordCorrection(
                docId = docId,
                pageIndex = word.pageIndex,
                wordId = word.id,
                newText = replacement,
                newStatus = WordVerificationStatus.VERIFIED,
                reason = "Accepted correction ('${word.originalOcrText}' → '$replacement')"
            )
        }
    }

    fun rejectSuggestionKeepOriginal(docId: String, word: WordToken) {
        viewModelScope.launch {
            docRepo.updateWordCorrection(
                docId = docId,
                pageIndex = word.pageIndex,
                wordId = word.id,
                newText = word.originalOcrText,
                newStatus = WordVerificationStatus.VERIFIED,
                reason = "Verified original OCR reading by user"
            )
        }
    }

    fun manuallyEditWord(docId: String, word: WordToken, manualText: String) {
        val clean = manualText.trim().ifEmpty { "[Unclear Text]" }
        val status = if (clean == "[Unclear Text]") WordVerificationStatus.UNREADABLE else WordVerificationStatus.VERIFIED
        viewModelScope.launch {
            docRepo.updateWordCorrection(
                docId = docId,
                pageIndex = word.pageIndex,
                wordId = word.id,
                newText = clean,
                newStatus = status,
                reason = if (status == WordVerificationStatus.UNREADABLE) "Marked unreadable by user" else "Manually corrected by user"
            )
        }
    }

    fun deleteDocument(docId: String) {
        viewModelScope.launch {
            docRepo.deleteDocument(docId)
        }
    }

    fun loadDocumentInVoiceReader(docId: String) {
        viewModelScope.launch {
            val summary = docRepo.getDocument(docId) ?: return@launch
            val pages = docRepo.getPages(docId)
            val cfg = config.value
            voiceController.loadDocument(
                docPages = pages,
                startPageIndex = summary.lastReadPageIndex,
                startSentenceIndex = summary.lastReadSentenceIndex,
                speed = cfg.ttsSpeed,
                pitch = cfg.ttsPitch,
                volume = cfg.ttsVolume,
                preferOnline = cfg.preferOnlineVoiceWhenAvailable,
                preferredLanguage = cfg.preferredTtsLanguage,
                preferredVoiceId = cfg.preferredVoiceName,
                onPositionSave = { pageIdx, sentIdx ->
                    viewModelScope.launch {
                        docRepo.updateReadingPosition(docId, pageIdx, sentIdx)
                    }
                }
            )
        }
    }

    fun updateEngineMode(mode: OcrEngineMode) {
        viewModelScope.launch {
            prefsRepo.updateConfig { it.copy(engineMode = mode) }
        }
    }

    fun updateSpeedMode(mode: SpeedOptimizationMode) {
        viewModelScope.launch {
            prefsRepo.updateConfig { it.copy(speedMode = mode) }
        }
    }

    fun updateAiProviderConfig(
        speedMode: SpeedOptimizationMode,
        providerType: String,
        providerName: String,
        endpointUrl: String,
        apiKey: String,
        modelId: String,
        askPermissionBeforeUpload: Boolean,
        cloudComparisonEnabled: Boolean,
        onlineProofreadEnabled: Boolean,
        preferOnlineVoice: Boolean
    ) {
        viewModelScope.launch {
            prefsRepo.updateConfig {
                it.copy(
                    speedMode = speedMode,
                    providerType = providerType,
                    providerName = providerName,
                    endpointUrl = endpointUrl,
                    apiKey = apiKey,
                    modelId = modelId,
                    askPermissionBeforeUpload = askPermissionBeforeUpload,
                    cloudComparisonEnabled = cloudComparisonEnabled,
                    onlineProofreadEnabled = onlineProofreadEnabled,
                    preferOnlineVoiceWhenAvailable = preferOnlineVoice
                )
            }
        }
    }

    fun updateLanguageSettings(
        scriptPreference: ScriptPreference,
        autoDetectLanguage: Boolean,
        preferredTtsLanguage: String
    ) {
        viewModelScope.launch {
            prefsRepo.updateConfig {
                it.copy(
                    scriptPreference = scriptPreference,
                    autoDetectLanguage = autoDetectLanguage,
                    preferredTtsLanguage = preferredTtsLanguage
                )
            }
        }
    }

    fun downloadLanguagePack(pack: OfflineLanguagePack) {
        if (pack.isDownloaded) return
        viewModelScope.launch {
            for (pct in listOf(20, 45, 70, 90, 100)) {
                docRepo.updateLanguagePack(
                    pack.copy(downloadProgress = pct, isDownloaded = pct == 100)
                )
                delay(180)
            }
        }
    }

    fun removeLanguagePack(pack: OfflineLanguagePack) {
        if (pack.isBundled) return
        viewModelScope.launch {
            docRepo.updateLanguagePack(pack.copy(isDownloaded = false, downloadProgress = 0))
        }
    }

    fun exportToUri(docId: String, uri: Uri, format: ExportFormat) {
        viewModelScope.launch {
            _exportState.value = ExportUiState(isExporting = true)
            runCatching {
                val summary = docRepo.getDocument(docId) ?: error("Document not found")
                val pages = docRepo.getPages(docId)
                exporter.exportToUri(uri, summary, pages, format)
            }.onSuccess {
                _exportState.value = ExportUiState(isExporting = false, message = "Exported ${format.label} successfully.")
            }.onFailure { err ->
                _exportState.value = ExportUiState(isExporting = false, message = err.localizedMessage ?: "Export failed.")
            }
        }
    }

    fun shareExport(docId: String, format: ExportFormat, onShareIntent: (Intent) -> Unit) {
        viewModelScope.launch {
            _exportState.value = ExportUiState(isExporting = true)
            runCatching {
                val summary = docRepo.getDocument(docId) ?: error("Document not found")
                val pages = docRepo.getPages(docId)
                val file = exporter.exportToCacheFile(summary, pages, format)
                val app = getApplication<Application>()
                val contentUri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                Intent(Intent.ACTION_SEND).apply {
                    type = format.mimeType
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    putExtra(Intent.EXTRA_SUBJECT, summary.title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }.onSuccess { intent ->
                _exportState.value = ExportUiState(isExporting = false)
                onShareIntent(intent)
            }.onFailure { err ->
                _exportState.value = ExportUiState(isExporting = false, message = err.localizedMessage ?: "Share failed.")
            }
        }
    }

    fun clearExportMessage() {
        _exportState.value = _exportState.value.copy(message = null)
    }

    fun analyzeLibraryDocument(docId: String) {
        viewModelScope.launch {
            _isAnalyzingFile.value = true
            val summary = docRepo.getDocument(docId)
            val pages = docRepo.getPages(docId)
            if (summary != null) {
                _analysisReport.value = analysisEngine.analyzeProcessedDocument(summary, pages)
            }
            _isAnalyzingFile.value = false
        }
    }

    fun analyzeExternalFileUri(uri: Uri) {
        viewModelScope.launch {
            _isAnalyzingFile.value = true
            runCatching {
                analysisEngine.analyzeExternalFile(uri)
            }.onSuccess { report ->
                _analysisReport.value = report
            }
            _isAnalyzingFile.value = false
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        runSearchInternal()
    }

    fun updateSearchMode(mode: SearchMatchMode) {
        _searchMode.value = mode
        runSearchInternal()
    }

    private fun runSearchInternal() {
        val q = _searchQuery.value
        if (q.isBlank()) {
            _searchHits.value = emptyList()
            return
        }
        viewModelScope.launch {
            val docs = library.value
            val pagesByDoc = docRepo.getAllPagesByDocument()
            _searchHits.value = analysisEngine.searchAndMatch(q, _searchMode.value, docs, pagesByDoc)
        }
    }

    fun compareTwoDocuments(docIdA: String, docIdB: String) {
        viewModelScope.launch {
            val docA = docRepo.getDocument(docIdA) ?: return@launch
            val docB = docRepo.getDocument(docIdB) ?: return@launch
            val pagesA = docRepo.getPages(docIdA)
            val pagesB = docRepo.getPages(docIdB)
            _crossDocReport.value = analysisEngine.compareDocuments(docA, pagesA, docB, pagesB)
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceController.release()
    }
}
