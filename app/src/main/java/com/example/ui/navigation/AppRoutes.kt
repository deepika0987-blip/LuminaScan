package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object ScanRoute

@Serializable
data object ImportPdfRoute

@Serializable
data object ImageToTextRoute

@Serializable
data class SmartOcrRoute(
    val documentId: String,
    val initialPageIndex: Int = 0,
    val highlightWordId: String? = null
)

@Serializable
data class ErrorReviewRoute(val documentId: String? = null)

@Serializable
data class VoiceReaderRoute(val documentId: String)

@Serializable
data object LibraryRoute

@Serializable
data object OfflineModelsRoute

@Serializable
data object CloudAiSettingsRoute

@Serializable
data object LanguageSettingsRoute

@Serializable
data class ExportShareRoute(val documentId: String)

@Serializable
data class DocAnalysisRoute(val documentId: String? = null)

@Serializable
data object SmartSearchRoute
