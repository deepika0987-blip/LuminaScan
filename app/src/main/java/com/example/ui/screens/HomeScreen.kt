package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AiProviderConfig
import com.example.domain.model.DocumentSourceType
import com.example.domain.model.DocumentSummary
import com.example.domain.model.PipelineStage
import com.example.domain.model.ProcessingProgress
import com.example.ui.theme.VerifiedGreen

@Composable
fun HomeScreen(
    config: AiProviderConfig,
    recentDocuments: List<DocumentSummary>,
    progress: ProcessingProgress,
    onQuickPdfUpload: (Uri, String) -> Unit,
    onQuickImageUpload: (Uri, String, DocumentSourceType) -> Unit,
    onQuickExternalFileAnalyze: (Uri) -> Unit,
    onCancelProcessing: () -> Unit,
    onScanClick: () -> Unit,
    onImportPdfClick: () -> Unit,
    onImageToTextClick: () -> Unit,
    onErrorReviewClick: () -> Unit,
    onAnalysisClick: () -> Unit,
    onSmartSearchClick: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onOpenVoiceReader: (String) -> Unit,
    onOfflineModelsClick: () -> Unit,
    onCloudSettingsClick: () -> Unit,
    onLanguageSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val totalPendingIssues = recentDocuments.sumOf { it.errorWordCount + it.lowConfidenceCount + it.unreadableWordCount }
    val continueDoc = recentDocuments.firstOrNull()

    val anyFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = getDisplayName(context, uri) ?: "Document"
            val mime = context.contentResolver.getType(uri).orEmpty()
            when {
                mime == "application/pdf" || name.endsWith(".pdf", ignoreCase = true) ->
                    onQuickPdfUpload(uri, name.substringBeforeLast('.'))
                mime.startsWith("image/") ||
                    name.endsWith(".jpg", true) ||
                    name.endsWith(".jpeg", true) ||
                    name.endsWith(".png", true) ||
                    name.endsWith(".webp", true) ||
                    name.endsWith(".bmp", true) ->
                    onQuickImageUpload(uri, name.substringBeforeLast('.'), DocumentSourceType.GALLERY_IMAGE)
                else ->
                    onQuickExternalFileAnalyze(uri)
            }
        }
    }

    val quickPhotoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val name = getDisplayName(context, uri)?.substringBeforeLast('.') ?: "Photo_${System.currentTimeMillis() % 10000}"
            onQuickImageUpload(uri, name, DocumentSourceType.GALLERY_IMAGE)
        }
    }

    val isBusy = progress.stage != PipelineStage.IDLE &&
        progress.stage != PipelineStage.COMPLETED &&
        progress.stage != PipelineStage.CANCELLED &&
        progress.stage != PipelineStage.ERROR

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Simple Classic Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "LuminaScan",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "OCR, PDF Reader & Voice Assistant",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = config.engineMode.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = VerifiedGreen,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Classic Upload Any File / Doc Box
        item {
            Surface(
                color = Color.White,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        Icons.Default.UploadFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Upload File or Document",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Choose any PDF, photo, scan, or text file to extract, analyze & listen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = {
                            anyFilePicker.launch(arrayOf("*/*"))
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("home_upload_any_file_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose File (PDF / Image / Doc)")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onScanClick,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_scan_button")
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Camera")
                        }
                        OutlinedButton(
                            onClick = {
                                quickPhotoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_quick_photo_button")
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Photo")
                        }
                    }
                }
            }
        }

        if (isBusy) {
            item {
                PipelineProgressBanner(progress = progress, onCancel = onCancelProcessing)
            }
        }

        // Classic Quick Tools List
        item {
            Text(
                text = "Tools",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Surface(
                color = Color.White,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    ClassicMenuRow(
                        icon = Icons.Default.PictureAsPdf,
                        title = "Import & Inspect PDF",
                        subtitle = "Page-by-page selectable or scanned PDF OCR",
                        testTag = "home_import_pdf_button",
                        onClick = onImportPdfClick
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    ClassicMenuRow(
                        icon = Icons.Default.Image,
                        title = "Image Enhancer & OCR",
                        subtitle = "Before/after deblur, shadow removal & deskew",
                        testTag = "home_image_to_text_button",
                        onClick = onImageToTextClick
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    ClassicMenuRow(
                        icon = Icons.Default.ManageSearch,
                        title = "Smart Search & Match",
                        subtitle = "Fuzzy & exact search across all documents",
                        testTag = "home_smart_search_button",
                        onClick = onSmartSearchClick
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    ClassicMenuRow(
                        icon = Icons.Default.Analytics,
                        title = "Analyze Docs & Files",
                        subtitle = "Score, entities & Yes/No checks",
                        testTag = "home_analysis_button",
                        onClick = onAnalysisClick
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    ClassicMenuRow(
                        icon = Icons.Default.FactCheck,
                        title = "OCR Error Review",
                        subtitle = if (totalPendingIssues > 0) "$totalPendingIssues uncertain words need review" else "Verify OCR crops",
                        testTag = "home_error_review_button",
                        onClick = onErrorReviewClick
                    )
                }
            }
        }

        // Classic Recent Documents List
        if (recentDocuments.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Files",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (continueDoc != null) {
                        OutlinedButton(
                            onClick = { onOpenVoiceReader(continueDoc.id) },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("continue_voice_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Listen Latest")
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = Color.White,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        recentDocuments.take(5).forEachIndexed { idx, doc ->
                            if (idx > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenDocument(doc.id) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        if (doc.pdfFilePath != null) Icons.Default.PictureAsPdf else Icons.Default.Description,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            doc.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${doc.pageCount} pg • ${doc.detectedLanguage.uppercase()} • ${(doc.averageConfidence * 100).toInt()}%",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(onClick = { onOpenVoiceReader(doc.id) }) {
                                    Icon(Icons.Default.GraphicEq, contentDescription = "Read aloud")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Classic Compact Settings Row
        item {
            Text(
                text = "Preferences",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Surface(
                color = Color.White,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    ClassicMenuRow(
                        icon = Icons.Default.DownloadForOffline,
                        title = "Offline Models & Voices",
                        subtitle = "English, Hindi & regional packs",
                        testTag = "chip_offline_models",
                        onClick = onOfflineModelsClick
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    ClassicMenuRow(
                        icon = Icons.Default.Language,
                        title = "Language & Script Settings",
                        subtitle = config.scriptPreference.label,
                        testTag = "chip_language_settings",
                        onClick = onLanguageSettingsClick
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    ClassicMenuRow(
                        icon = Icons.Default.CloudQueue,
                        title = "OCR Engine & Privacy Mode",
                        subtitle = config.engineMode.label,
                        testTag = "chip_cloud_settings",
                        onClick = onCloudSettingsClick
                    )
                }
            }
        }
    }
}

@Composable
private fun ClassicMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun getDisplayName(context: Context, uri: Uri): String? {
    return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
    }
}
