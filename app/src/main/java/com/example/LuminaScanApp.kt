package com.example

import android.app.Application
import com.example.data.local.AppDatabase
import com.example.data.local.DocumentRepository
import com.example.data.local.PreferencesRepository
import com.example.engine.analysis.DocumentAnalysisAndSearchEngine
import com.example.engine.enhancement.ImageEnhancementEngine
import com.example.engine.ocr.AiRepository
import com.example.engine.ocr.ErrorDetectionEngine
import com.example.engine.ocr.HybridAiRepository
import com.example.engine.ocr.LocalOcrEngine
import com.example.engine.pdf.DocumentExporter
import com.example.engine.pdf.PdfProcessor
import com.example.engine.pipeline.DocumentPipelineManager
import com.example.engine.tts.VoiceReaderController
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class AppContainer(application: Application) {
    val database: AppDatabase by lazy { AppDatabase.getInstance(application) }
    val preferencesRepository: PreferencesRepository by lazy { PreferencesRepository(application) }
    val documentRepository: DocumentRepository by lazy { DocumentRepository(application, database.documentDao()) }
    val enhancementEngine: ImageEnhancementEngine by lazy { ImageEnhancementEngine() }
    val localOcrEngine: LocalOcrEngine by lazy { LocalOcrEngine() }
    val errorDetectionEngine: ErrorDetectionEngine by lazy { ErrorDetectionEngine(localOcrEngine) }
    val aiRepository: AiRepository by lazy { HybridAiRepository(application) }
    val pdfProcessor: PdfProcessor by lazy { PdfProcessor(application) }
    val documentExporter: DocumentExporter by lazy { DocumentExporter(application) }
    val voiceController: VoiceReaderController by lazy { VoiceReaderController(application) }
    val analysisEngine: DocumentAnalysisAndSearchEngine by lazy { DocumentAnalysisAndSearchEngine(application) }
    val pipelineManager: DocumentPipelineManager by lazy {
        DocumentPipelineManager(
            context = application,
            repository = documentRepository,
            enhancementEngine = enhancementEngine,
            localOcrEngine = localOcrEngine,
            errorDetectionEngine = errorDetectionEngine,
            aiRepository = aiRepository,
            pdfProcessor = pdfProcessor
        )
    }
}

class LuminaScanApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        container = AppContainer(this)
    }
}
