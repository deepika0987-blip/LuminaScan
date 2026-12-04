package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.DocumentSourceType
import com.example.domain.model.DocumentSummary
import com.example.engine.pdf.ExportFormat
import com.example.ui.theme.LowConfidenceAmber
import com.example.ui.viewmodel.ExportUiState

@Composable
fun DocumentLibraryScreen(
    documents: List<DocumentSummary>,
    onOpenStudio: (String) -> Unit,
    onOpenVoice: (String) -> Unit,
    onOpenReview: (String) -> Unit,
    onOpenAnalysis: (String) -> Unit,
    onOpenExport: (String) -> Unit,
    onResumePdf: (String) -> Unit,
    onDeleteDocument: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }

    val filtered = remember(documents, searchQuery, filter) {
        documents.filter { doc ->
            val matchesQuery = searchQuery.isBlank() || doc.title.contains(searchQuery, ignoreCase = true)
            val matchesFilter = when (filter) {
                "PDFs" -> doc.sourceType in setOf(DocumentSourceType.PDF_MIXED, DocumentSourceType.PDF_SCANNED, DocumentSourceType.PDF_SELECTABLE)
                "Scans" -> doc.sourceType in setOf(DocumentSourceType.CAMERA_SCAN, DocumentSourceType.GALLERY_IMAGE)
                "Needs Review" -> (doc.errorWordCount + doc.lowConfidenceCount + doc.unreadableWordCount) > 0
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Document Library", style = MaterialTheme.typography.headlineMedium)

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search documents...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("library_search_input")
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "PDFs", "Scans", "Needs Review").forEach { tab ->
                FilterChip(
                    selected = filter == tab,
                    onClick = { filter = tab },
                    label = { Text(tab) }
                )
            }
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_empty_library_1796377263893),
                        contentDescription = "Empty document library illustration",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentScale = ContentScale.Fit
                    )
                    Text("No Documents Yet", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Scan a document, pick an image, or import a PDF from Home to start OCR & voice reading.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filtered, key = { it.id }) { doc ->
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                    Icon(
                                        if (doc.pdfFilePath != null) Icons.Default.PictureAsPdf else Icons.Default.Description,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column {
                                        Text(doc.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${doc.sourceType.label} • ${doc.pageCount} pg • ${doc.detectedLanguage.uppercase()} • ${(doc.averageConfidence * 100).toInt()}% conf",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(onClick = { onDeleteDocument(doc.id) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete document")
                                }
                            }

                            val pending = doc.errorWordCount + doc.lowConfidenceCount + doc.unreadableWordCount
                            Text(
                                "${doc.verifiedWordCount} verified • $pending flagged (${doc.unreadableWordCount} unclear)",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (pending > 0) LowConfidenceAmber else MaterialTheme.colorScheme.primary
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(onClick = { onOpenStudio(doc.id) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("OCR")
                                }
                                FilledTonalButton(onClick = { onOpenVoice(doc.id) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Voice")
                                }
                                IconButton(onClick = { onOpenReview(doc.id) }) {
                                    Icon(Icons.Default.FactCheck, contentDescription = "Review errors")
                                }
                                IconButton(onClick = { onOpenAnalysis(doc.id) }) {
                                    Icon(Icons.Default.Analytics, contentDescription = "Analyze document")
                                }
                                IconButton(onClick = { onOpenExport(doc.id) }) {
                                    Icon(Icons.Default.IosShare, contentDescription = "Export and share")
                                }
                            }

                            if (!doc.isProcessingComplete) {
                                OutlinedButton(onClick = { onResumePdf(doc.id) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Resume Incomplete PDF (${doc.processedPages}/${doc.pageCount} pages)")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExportShareScreen(
    summary: DocumentSummary?,
    exportState: ExportUiState,
    onExportToUri: (android.net.Uri, ExportFormat) -> Unit,
    onShareFile: (ExportFormat, (Intent) -> Unit) -> Unit,
    onDismissMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedFormat by remember { mutableStateOf(ExportFormat.PDF) }

    val createDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(selectedFormat.mimeType)
    ) { uri ->
        if (uri != null) {
            onExportToUri(uri, selectedFormat)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Export & Share", style = MaterialTheme.typography.headlineMedium)

        if (summary == null) {
            Text("Select a document from the library to export.", style = MaterialTheme.typography.bodyMedium)
            return@Column
        }

        ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(summary.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${summary.pageCount} pages • ${summary.detectedLanguage.uppercase()} • ${summary.verifiedWordCount} verified words",
                    style = MaterialTheme.typography.bodySmall
                )
                val unverified = summary.errorWordCount + summary.lowConfidenceCount + summary.unreadableWordCount
                if (unverified > 0) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(10.dp)) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Text(
                                "$unverified unverified/unclear words remain. Unrecognized regions are clearly marked [Unclear Text].",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Select Export Format", style = MaterialTheme.typography.titleSmall)
                ExportFormat.entries.forEach { format ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedFormat == format,
                            onClick = { selectedFormat = format }
                        )
                        Column {
                            Text(format.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            val desc = when (format) {
                                ExportFormat.TXT -> "Clean UTF-8 text preserving headings, tables, and [Unclear Text] tags"
                                ExportFormat.DOCX -> "Microsoft Word OOXML package with headings and structured paragraphs"
                                ExportFormat.PDF -> "Multi-page PDF with embedded enhanced scan + searchable text layer"
                            }
                            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        if (exportState.isExporting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (!exportState.message.isNullOrBlank()) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(exportState.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = onDismissMessage) { Text("OK") }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    val fileName = "${summary.title.replace(' ', '_')}.${selectedFormat.extension}"
                    createDocLauncher.launch(fileName)
                },
                enabled = !exportState.isExporting,
                modifier = Modifier
                    .weight(1f)
                    .testTag("save_export_button")
            ) {
                Icon(Icons.Default.Download, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Save File")
            }

            FilledTonalButton(
                onClick = {
                    onShareFile(selectedFormat) { shareIntent ->
                        context.startActivity(Intent.createChooser(shareIntent, "Share ${summary.title}"))
                    }
                },
                enabled = !exportState.isExporting,
                modifier = Modifier
                    .weight(1f)
                    .testTag("share_export_button")
            ) {
                Icon(Icons.Default.Share, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Share")
            }
        }
    }
}
