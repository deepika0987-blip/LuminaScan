package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class OcrEngineMode(val label: String, val subtitle: String) {
    AUTO("Auto Smart", "Uses offline ML Kit locally; escalates to configured cloud AI only when permitted and needed"),
    OFFLINE("Offline Only", "100% on-device OCR & voice. Private documents never leave your device"),
    ONLINE_AI("Cloud AI Compare", "Multi-pass local OCR + user-configured Vision AI comparison")
}

@Serializable
enum class DocumentSourceType(val label: String) {
    CAMERA_SCAN("Camera Scan"),
    GALLERY_IMAGE("Image Import"),
    PDF_SELECTABLE("Selectable PDF"),
    PDF_SCANNED("Scanned PDF"),
    PDF_MIXED("Hybrid PDF")
}

@Serializable
enum class WordVerificationStatus(val label: String) {
    VERIFIED("Verified"),
    LOW_CONFIDENCE("Low Confidence"),
    POSSIBLE_ERROR("Possible Error"),
    UNREADABLE("Unreadable")
}

@Serializable
enum class BlockType(val label: String) {
    HEADING("Heading"),
    PARAGRAPH("Paragraph"),
    TABLE_ROW("Table"),
    COLUMN_ITEM("Column"),
    CAPTION("Caption")
}

@Serializable
enum class ScriptPreference(val code: String, val label: String) {
    AUTO("auto", "Auto Detect (English + Hindi + Latin)"),
    LATIN("en", "English & Latin Scripts"),
    DEVANAGARI("hi", "Hindi & Devanagari Scripts"),
    BILINGUAL("hi-en", "Bilingual Hindi + English")
}

@Serializable
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0.001f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.001f)
}

@Serializable
data class DocumentQualityMetrics(
    val sharpnessScore: Float,
    val contrastScore: Float,
    val noiseLevel: Float,
    val shadowGradient: Float,
    val estimatedSkewDeg: Float,
    val resolutionWidth: Int,
    val resolutionHeight: Int,
    val qualityVerdict: String,
    val isBlurry: Boolean,
    val isFaded: Boolean,
    val hasShadow: Boolean,
    val isTilted: Boolean,
    val isLowRes: Boolean,
    val appliedEnhancements: List<String>
)

@Serializable
data class WordToken(
    val id: String,
    val pageIndex: Int,
    val lineIndex: Int,
    val wordIndex: Int,
    val text: String,
    val originalOcrText: String,
    val suggestedText: String?,
    val confidence: Float,
    val status: WordVerificationStatus,
    val correctionReason: String?,
    val boundingBox: NormalizedRect,
    val secondaryReading: String? = null,
    val aiSuggestedReading: String? = null,
    val isUnclear: Boolean = false
)

@Serializable
data class OcrLine(
    val id: String,
    val pageIndex: Int,
    val lineIndex: Int,
    val blockIndex: Int,
    val blockType: BlockType,
    val columnIndex: Int,
    val rawText: String,
    val displayText: String,
    val boundingBox: NormalizedRect,
    val words: List<WordToken>,
    val confidence: Float,
    val isDuplicateSuspected: Boolean = false
)

@Serializable
data class DocumentPageData(
    val pageIndex: Int,
    val originalImagePath: String,
    val enhancedImagePath: String,
    val width: Int,
    val height: Int,
    val isSelectablePdfText: Boolean,
    val detectedLanguage: String,
    val qualityMetrics: DocumentQualityMetrics,
    val lines: List<OcrLine>,
    val fullText: String
)

@Serializable
data class DocumentSummary(
    val id: String,
    val title: String,
    val sourceType: DocumentSourceType,
    val pageCount: Int,
    val processedPages: Int,
    val detectedLanguage: String,
    val engineUsed: OcrEngineMode,
    val averageConfidence: Float,
    val verifiedWordCount: Int,
    val lowConfidenceCount: Int,
    val errorWordCount: Int,
    val unreadableWordCount: Int,
    val lastReadPageIndex: Int,
    val lastReadSentenceIndex: Int,
    val thumbnailPath: String?,
    val pdfFilePath: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val isProcessingComplete: Boolean
)

@Serializable
data class OfflineLanguagePack(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val scriptFamily: String,
    val sizeMb: Int,
    val isBundled: Boolean,
    val isDownloaded: Boolean,
    val downloadProgress: Int = if (isDownloaded) 100 else 0,
    val ttsSupported: Boolean = true
)

@Serializable
data class AiProviderConfig(
    val engineMode: OcrEngineMode = OcrEngineMode.AUTO,
    val providerName: String = "Offline Local Engine (No Cloud Key)",
    val endpointUrl: String = "",
    val apiKey: String = "",
    val modelId: String = "",
    val askPermissionBeforeUpload: Boolean = true,
    val cloudComparisonEnabled: Boolean = false,
    val preferOnlineVoiceWhenAvailable: Boolean = true,
    val scriptPreference: ScriptPreference = ScriptPreference.AUTO,
    val autoDetectLanguage: Boolean = true,
    val ttsSpeed: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsVolume: Float = 1.0f,
    val preferredVoiceName: String = "",
    val preferredTtsLanguage: String = "auto"
)

enum class PipelineStage(val title: String, val stepNumber: Int, val totalSteps: Int) {
    IDLE("Ready", 0, 8),
    QUALITY_ANALYSIS("Analyzing document quality", 1, 8),
    IMAGE_ENHANCEMENT("Enhancing image & deskewing", 2, 8),
    PRIMARY_OCR("Running primary OCR", 3, 8),
    CONFIDENCE_ANALYSIS("Scoring word confidence", 4, 8),
    SECONDARY_OCR("Re-scanning low-confidence crops", 5, 8),
    CLOUD_COMPARISON("Comparing with configured AI", 6, 8),
    ERROR_DETECTION("Detecting errors & reading order", 7, 8),
    COMPLETED("Document ready", 8, 8),
    CANCELLED("Processing paused", 0, 8),
    ERROR("Processing failed", 0, 8)
}

data class ProcessingProgress(
    val stage: PipelineStage = PipelineStage.IDLE,
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val detailMessage: String = ""
)
