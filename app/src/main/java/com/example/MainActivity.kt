package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.navigation.CloudAiSettingsRoute
import com.example.ui.navigation.DocAnalysisRoute
import com.example.ui.navigation.ErrorReviewRoute
import com.example.ui.navigation.ExportShareRoute
import com.example.ui.navigation.HomeRoute
import com.example.ui.navigation.ImageToTextRoute
import com.example.ui.navigation.ImportPdfRoute
import com.example.ui.navigation.LanguageSettingsRoute
import com.example.ui.navigation.LibraryRoute
import com.example.ui.navigation.OfflineModelsRoute
import com.example.ui.navigation.ScanRoute
import com.example.ui.navigation.SmartOcrRoute
import com.example.ui.navigation.SmartSearchRoute
import com.example.ui.navigation.VoiceReaderRoute
import com.example.ui.screens.CloudAiSettingsScreen
import com.example.ui.screens.DocumentAnalysisScreen
import com.example.ui.screens.DocumentLibraryScreen
import com.example.ui.screens.ErrorReviewScreen
import com.example.ui.screens.ExportShareScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImageToTextScreen
import com.example.ui.screens.ImportPdfScreen
import com.example.ui.screens.LanguageSettingsScreen
import com.example.ui.screens.OfflineModelsScreen
import com.example.ui.screens.ScanDocumentScreen
import com.example.ui.screens.SmartOcrStudioScreen
import com.example.ui.screens.SmartSearchScreen
import com.example.ui.screens.VoiceReaderScreen
import com.example.ui.theme.LuminaScanTheme
import com.example.ui.viewmodel.StudioViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.WHITE,
                android.graphics.Color.WHITE
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.WHITE,
                android.graphics.Color.WHITE
            )
        )
        setContent {
            LuminaScanTheme {
                LuminaScanAppRoot()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LuminaScanAppRoot(
    viewModel: StudioViewModel = viewModel()
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val config by viewModel.config.collectAsStateWithLifecycle()
    val library by viewModel.library.collectAsStateWithLifecycle()
    val languagePacks by viewModel.languagePacks.collectAsStateWithLifecycle()
    val progress by viewModel.processingProgress.collectAsStateWithLifecycle()
    val pipelineNotice by viewModel.pipelineNotice.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val showCloudDialog by viewModel.showCloudPermissionDialog.collectAsStateWithLifecycle()

    val isTopLevel = currentDestination?.let { dest ->
        dest.hasRoute<HomeRoute>() ||
            dest.hasRoute<ScanRoute>() ||
            dest.hasRoute<LibraryRoute>() ||
            dest.hasRoute<CloudAiSettingsRoute>()
    } ?: true

    val navItems = listOf(
        Triple(HomeRoute, "Home", Pair(Icons.Filled.Home, Icons.Outlined.Home)),
        Triple(ScanRoute, "Scan", Pair(Icons.Filled.DocumentScanner, Icons.Outlined.DocumentScanner)),
        Triple(LibraryRoute, "Library", Pair(Icons.Filled.FolderOpen, Icons.Outlined.FolderOpen)),
        Triple(CloudAiSettingsRoute, "Settings", Pair(Icons.Filled.Tune, Icons.Outlined.Tune))
    )

    if (showCloudDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.confirmCloudUploadPermission(false) },
            title = { Text("Cloud AI Upload Permission") },
            text = {
                Text("Allow LuminaScan to send cropped uncertain regions to your configured AI provider (${config.providerName})? Private documents stay offline if declined.")
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmCloudUploadPermission(true) },
                    modifier = Modifier.testTag("allow_cloud_upload_button")
                ) {
                    Text("Allow Upload")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { viewModel.confirmCloudUploadPermission(false) },
                    modifier = Modifier.testTag("stay_offline_button")
                ) {
                    Text("Keep Offline")
                }
            }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 680.dp

        Scaffold(
            containerColor = Color.White,
            topBar = {
                if (!isTopLevel) {
                    Column {
                        TopAppBar(
                            title = { Text("LuminaScan") },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.White,
                                titleContentColor = MaterialTheme.colorScheme.onBackground,
                                navigationIconContentColor = MaterialTheme.colorScheme.onBackground
                            ),
                            navigationIcon = {
                                IconButton(onClick = { navController.popBackStack() }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                                }
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    }
                }
            },
            bottomBar = {
                if (!useRail) {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                        NavigationBar(containerColor = Color.White) {
                            navItems.forEach { (route, label, icons) ->
                                val selected = currentDestination?.hasRoute(route::class) == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(route) {
                                            popUpTo(HomeRoute) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            if (selected) icons.first else icons.second,
                                            contentDescription = label
                                        )
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("nav_${label.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(containerColor = Color.White) {
                        navItems.forEach { (route, label, icons) ->
                            val selected = currentDestination?.hasRoute(route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(route) {
                                        popUpTo(HomeRoute) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(if (selected) icons.first else icons.second, contentDescription = label) },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier.weight(1f)
                ) {
                    composable<HomeRoute> {
                        HomeScreen(
                            config = config,
                            isOnline = viewModel.isNetworkAvailable(),
                            recentDocuments = library,
                            progress = progress,
                            onQuickPdfUpload = { uri, title ->
                                viewModel.startPdfProcessing(uri, title) { newDocId ->
                                    navController.navigate(SmartOcrRoute(newDocId))
                                }
                            },
                            onQuickImageUpload = { uri, title, src ->
                                viewModel.startImageProcessing(uri, title, src) { newDocId ->
                                    navController.navigate(SmartOcrRoute(newDocId))
                                }
                            },
                            onQuickExternalFileAnalyze = { uri ->
                                viewModel.analyzeExternalFileUri(uri)
                                navController.navigate(DocAnalysisRoute(null))
                            },
                            onBatchImagesCombined = { uris, title ->
                                viewModel.startBatchImagesCombined(uris, title) { newDocId ->
                                    navController.navigate(SmartOcrRoute(newDocId))
                                }
                            },
                            onBatchMixedFiles = { uris ->
                                viewModel.startBatchMixedFiles(uris) { lastDocId ->
                                    if (lastDocId != null) {
                                        navController.navigate(SmartOcrRoute(lastDocId))
                                    } else {
                                        navController.navigate(LibraryRoute)
                                    }
                                }
                            },
                            onToggleSpeedMode = { mode -> viewModel.updateSpeedMode(mode) },
                            onCancelProcessing = { viewModel.cancelProcessing() },
                            onScanClick = { navController.navigate(ScanRoute) },
                            onImportPdfClick = { navController.navigate(ImportPdfRoute) },
                            onImageToTextClick = { navController.navigate(ImageToTextRoute) },
                            onErrorReviewClick = {
                                val docWithErrors = library.firstOrNull { (it.errorWordCount + it.lowConfidenceCount + it.unreadableWordCount) > 0 }?.id
                                    ?: library.firstOrNull()?.id
                                navController.navigate(ErrorReviewRoute(docWithErrors))
                            },
                            onAnalysisClick = { navController.navigate(DocAnalysisRoute(library.firstOrNull()?.id)) },
                            onSmartSearchClick = { navController.navigate(SmartSearchRoute) },
                            onOpenDocument = { docId -> navController.navigate(SmartOcrRoute(docId)) },
                            onOpenVoiceReader = { docId -> navController.navigate(VoiceReaderRoute(docId)) },
                            onOfflineModelsClick = { navController.navigate(OfflineModelsRoute) },
                            onCloudSettingsClick = { navController.navigate(CloudAiSettingsRoute) },
                            onLanguageSettingsClick = { navController.navigate(LanguageSettingsRoute) }
                        )
                    }

                    composable<ScanRoute> {
                        ScanDocumentScreen(
                            progress = progress,
                            onBitmapCaptured = { bmp, title ->
                                viewModel.startCameraBitmapProcessing(bmp, title) { newDocId ->
                                    navController.navigate(SmartOcrRoute(newDocId))
                                }
                            },
                            onGalleryFallback = { navController.navigate(ImageToTextRoute) },
                            onCancelProcessing = { viewModel.cancelProcessing() }
                        )
                    }

                    composable<ImportPdfRoute> {
                        ImportPdfScreen(
                            progress = progress,
                            onPdfSelected = { uri, title ->
                                viewModel.startPdfProcessing(uri, title) { newDocId ->
                                    navController.navigate(SmartOcrRoute(newDocId))
                                }
                            },
                            onCancelProcessing = { viewModel.cancelProcessing() }
                        )
                    }

                    composable<ImageToTextRoute> {
                        ImageToTextScreen(
                            progress = progress,
                            onImageReadyForOcr = { uri, title, src ->
                                viewModel.startImageProcessing(uri, title, src) { newDocId ->
                                    navController.navigate(SmartOcrRoute(newDocId))
                                }
                            },
                            onBatchPhotosSelected = { uris, title ->
                                viewModel.startBatchImagesCombined(uris, title) { newDocId ->
                                    navController.navigate(SmartOcrRoute(newDocId))
                                }
                            },
                            onCancelProcessing = { viewModel.cancelProcessing() }
                        )
                    }

                    composable<SmartOcrRoute> { entry ->
                        val args = entry.toRoute<SmartOcrRoute>()
                        val summary by viewModel.observeDocument(args.documentId).collectAsStateWithLifecycle(null)
                        val pages by viewModel.observePages(args.documentId).collectAsStateWithLifecycle(emptyList())
                        SmartOcrStudioScreen(
                            summary = summary,
                            pages = pages,
                            progress = progress,
                            pipelineNotice = pipelineNotice,
                            activeVoiceWordId = voiceState.activeWordId,
                            initialPageIndex = args.initialPageIndex,
                            initialHighlightWordId = args.highlightWordId,
                            onResumePdf = { viewModel.resumePdf(it) },
                            onCancelProcessing = { viewModel.cancelProcessing() },
                            onDismissNotice = { viewModel.clearPipelineNotice() },
                            onAcceptSuggestion = { viewModel.acceptSuggestion(args.documentId, it) },
                            onRejectKeepOriginal = { viewModel.rejectSuggestionKeepOriginal(args.documentId, it) },
                            onManualEdit = { word, text -> viewModel.manuallyEditWord(args.documentId, word, text) },
                            onOpenVoiceReader = { navController.navigate(VoiceReaderRoute(args.documentId)) },
                            onOpenErrorReview = { navController.navigate(ErrorReviewRoute(args.documentId)) },
                            onOpenExport = { navController.navigate(ExportShareRoute(args.documentId)) }
                        )
                    }

                    composable<ErrorReviewRoute> { entry ->
                        val args = entry.toRoute<ErrorReviewRoute>()
                        val targetId = args.documentId ?: library.firstOrNull()?.id.orEmpty()
                        val pages by viewModel.observePages(targetId).collectAsStateWithLifecycle(emptyList())
                        ErrorReviewScreen(
                            pages = pages,
                            onAcceptSuggestion = { viewModel.acceptSuggestion(targetId, it) },
                            onRejectKeepOriginal = { viewModel.rejectSuggestionKeepOriginal(targetId, it) },
                            onManualEdit = { word, text -> viewModel.manuallyEditWord(targetId, word, text) }
                        )
                    }

                    composable<VoiceReaderRoute> { entry ->
                        val args = entry.toRoute<VoiceReaderRoute>()
                        val summary by viewModel.observeDocument(args.documentId).collectAsStateWithLifecycle(null)
                        val pages by viewModel.observePages(args.documentId).collectAsStateWithLifecycle(emptyList())
                        LaunchedEffect(args.documentId, pages.size) {
                            if (pages.isNotEmpty()) {
                                viewModel.loadDocumentInVoiceReader(args.documentId)
                            }
                        }
                        VoiceReaderScreen(
                            summary = summary,
                            pages = pages,
                            voiceState = voiceState,
                            onPlayResume = { viewModel.voiceController.playOrResume() },
                            onPause = { viewModel.voiceController.pause() },
                            onStop = { viewModel.voiceController.stop() },
                            onNextSentence = { viewModel.voiceController.nextSentence() },
                            onPrevSentence = { viewModel.voiceController.previousSentence() },
                            onNextPage = { viewModel.voiceController.nextPage() },
                            onPrevPage = { viewModel.voiceController.previousPage() },
                            onTapSentence = { idx -> viewModel.voiceController.speakSpecificSentence(idx) },
                            onSpeedChange = { spd -> viewModel.voiceController.updateSpeed(spd) },
                            onVolumeChange = { vol -> viewModel.voiceController.updateVolume(vol) },
                            onSelectVoice = { vid -> viewModel.voiceController.selectVoice(vid) }
                        )
                    }

                    composable<LibraryRoute> {
                        DocumentLibraryScreen(
                            documents = library,
                            onOpenStudio = { navController.navigate(SmartOcrRoute(it)) },
                            onOpenVoice = { navController.navigate(VoiceReaderRoute(it)) },
                            onOpenReview = { navController.navigate(ErrorReviewRoute(it)) },
                            onOpenAnalysis = { navController.navigate(DocAnalysisRoute(it)) },
                            onOpenExport = { navController.navigate(ExportShareRoute(it)) },
                            onResumePdf = { viewModel.resumePdf(it) },
                            onDeleteDocument = { viewModel.deleteDocument(it) }
                        )
                    }

                    composable<DocAnalysisRoute> { entry ->
                        val args = entry.toRoute<DocAnalysisRoute>()
                        val report by viewModel.analysisReport.collectAsStateWithLifecycle()
                        val isAnalyzing by viewModel.isAnalyzingFile.collectAsStateWithLifecycle()
                        DocumentAnalysisScreen(
                            initialDocId = args.documentId,
                            documents = library,
                            report = report,
                            isAnalyzing = isAnalyzing,
                            onAnalyzeLibraryDoc = { viewModel.analyzeLibraryDocument(it) },
                            onAnalyzeExternalFile = { viewModel.analyzeExternalFileUri(it) }
                        )
                    }

                    composable<SmartSearchRoute> {
                        val query by viewModel.searchQuery.collectAsStateWithLifecycle()
                        val mode by viewModel.searchMode.collectAsStateWithLifecycle()
                        val hits by viewModel.searchHits.collectAsStateWithLifecycle()
                        val crossDoc by viewModel.crossDocReport.collectAsStateWithLifecycle()
                        SmartSearchScreen(
                            documents = library,
                            query = query,
                            mode = mode,
                            hits = hits,
                            crossDocReport = crossDoc,
                            onQueryChange = { viewModel.updateSearchQuery(it) },
                            onModeChange = { viewModel.updateSearchMode(it) },
                            onOpenMatchInStudio = { docId, pageIdx, wordId ->
                                navController.navigate(SmartOcrRoute(docId, pageIdx, wordId))
                            },
                            onCompareDocs = { a, b -> viewModel.compareTwoDocuments(a, b) }
                        )
                    }

                    composable<OfflineModelsRoute> {
                        OfflineModelsScreen(
                            packs = languagePacks,
                            onDownloadPack = { viewModel.downloadLanguagePack(it) },
                            onRemovePack = { viewModel.removeLanguagePack(it) }
                        )
                    }

                    composable<CloudAiSettingsRoute> {
                        CloudAiSettingsScreen(
                            config = config,
                            isOnline = viewModel.isNetworkAvailable(),
                            onModeChange = { viewModel.updateEngineMode(it) },
                            onSaveProvider = { speedMode, providerType, name, url, key, model, ask, enabled, onlineProof, voice ->
                                viewModel.updateAiProviderConfig(
                                    speedMode = speedMode,
                                    providerType = providerType,
                                    providerName = name,
                                    endpointUrl = url,
                                    apiKey = key,
                                    modelId = model,
                                    askPermissionBeforeUpload = ask,
                                    cloudComparisonEnabled = enabled,
                                    onlineProofreadEnabled = onlineProof,
                                    preferOnlineVoice = voice
                                )
                            }
                        )
                    }

                    composable<LanguageSettingsRoute> {
                        LanguageSettingsScreen(
                            config = config,
                            onSaveLanguageSettings = { script, auto, ttsLang ->
                                viewModel.updateLanguageSettings(script, auto, ttsLang)
                            }
                        )
                    }

                    composable<ExportShareRoute> { entry ->
                        val args = entry.toRoute<ExportShareRoute>()
                        val summary by viewModel.observeDocument(args.documentId).collectAsStateWithLifecycle(null)
                        ExportShareScreen(
                            summary = summary,
                            exportState = exportState,
                            onExportToUri = { uri, fmt -> viewModel.exportToUri(args.documentId, uri, fmt) },
                            onShareFile = { fmt, cb -> viewModel.shareExport(args.documentId, fmt, cb) },
                            onDismissMessage = { viewModel.clearExportMessage() }
                        )
                    }
                }
            }
        }
    }
}
