package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.BlockType
import com.example.domain.model.DocumentPageData
import com.example.domain.model.DocumentSummary
import com.example.domain.model.PipelineStage
import com.example.domain.model.ProcessingProgress
import com.example.domain.model.WordToken
import com.example.domain.model.WordVerificationStatus
import com.example.ui.components.DocumentOverlayCanvas
import com.example.ui.components.WordCropInspectorSheet
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LocalOcrColors
import com.example.ui.theme.LowConfidenceAmber
import com.example.ui.theme.UnreadableSlate
import com.example.ui.theme.VerifiedGreen

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartOcrStudioScreen(
    summary: DocumentSummary?,
    pages: List<DocumentPageData>,
    progress: ProcessingProgress,
    pipelineNotice: String?,
    activeVoiceWordId: String?,
    initialPageIndex: Int = 0,
    initialHighlightWordId: String? = null,
    onResumePdf: (String) -> Unit,
    onCancelProcessing: () -> Unit,
    onDismissNotice: () -> Unit,
    onAcceptSuggestion: (WordToken) -> Unit,
    onRejectKeepOriginal: (WordToken) -> Unit,
    onManualEdit: (WordToken, String) -> Unit,
    onOpenVoiceReader: () -> Unit,
    onOpenErrorReview: () -> Unit,
    onOpenExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    var currentPageIdx by remember(summary?.id, initialPageIndex) { mutableIntStateOf(initialPageIndex) }
    val safePageIdx = currentPageIdx.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val currentPage = pages.getOrNull(safePageIdx)

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Document View, 1 = Text Editor View
    var showEnhanced by remember { mutableStateOf(true) }
    var inspectedWord by remember(summary?.id, initialHighlightWordId) {
        mutableStateOf(
            if (initialHighlightWordId != null) {
                pages.flatMap { it.lines }.flatMap { it.words }.firstOrNull { it.id == initialHighlightWordId }
            } else null
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header + Quick Studio Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summary?.title ?: "Smart OCR Studio",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (summary != null) {
                    Text(
                        text = "${summary.detectedLanguage.uppercase()} • ${summary.verifiedWordCount} verified • ${summary.errorWordCount + summary.lowConfidenceCount + summary.unreadableWordCount} flagged",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row {
                IconButton(onClick = onOpenErrorReview, modifier = Modifier.testTag("studio_error_review_btn")) {
                    Icon(Icons.Default.FactCheck, contentDescription = "Error review")
                }
                IconButton(onClick = onOpenVoiceReader, modifier = Modifier.testTag("studio_voice_reader_btn")) {
                    Icon(Icons.Default.GraphicEq, contentDescription = "Voice reader")
                }
                IconButton(onClick = onOpenExport, modifier = Modifier.testTag("studio_export_btn")) {
                    Icon(Icons.Default.IosShare, contentDescription = "Export and share")
                }
            }
        }

        if (progress.stage != PipelineStage.IDLE && progress.stage != PipelineStage.COMPLETED) {
            PipelineProgressBanner(progress = progress, onCancel = onCancelProcessing)
        }

        if (summary != null && !summary.isProcessingComplete && progress.stage != PipelineStage.PRIMARY_OCR) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Processed ${summary.processedPages}/${summary.pageCount} pages",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(onClick = { onResumePdf(summary.id) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Resume")
                    }
                }
            }
        }

        if (!pipelineNotice.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onDismissNotice() }
            ) {
                Text(
                    text = pipelineNotice,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        if (currentPage == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Waiting for processed page...", style = MaterialTheme.typography.bodyMedium)
            }
            return@Column
        }

        // Page Switcher & Synchronized View Tabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { if (safePageIdx > 0) currentPageIdx = safePageIdx - 1 },
                    enabled = safePageIdx > 0
                ) {
                    Icon(Icons.AutoMirrored.Filled.NavigateBefore, contentDescription = "Previous page")
                }
                Text(
                    "Page ${safePageIdx + 1}/${pages.size}",
                    style = MaterialTheme.typography.labelMedium
                )
                IconButton(
                    onClick = { if (safePageIdx < pages.lastIndex) currentPageIdx = safePageIdx + 1 },
                    enabled = safePageIdx < pages.lastIndex
                ) {
                    Icon(Icons.AutoMirrored.Filled.NavigateNext, contentDescription = "Next page")
                }
            }

            SingleChoiceSegmentedButtonRow {
                SegmentedButton(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("Document") }
                SegmentedButton(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("Text Editor") }
            }
        }

        // Color Legend
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendDot(VerifiedGreen, "Verified")
            LegendDot(LowConfidenceAmber, "Low Conf")
            LegendDot(ErrorCrimson, "Error")
            LegendDot(UnreadableSlate, "Unclear")
        }

        if (activeTab == 0) {
            // DOCUMENT VIEW
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Quality: ${currentPage.qualityMetrics.qualityVerdict}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                AssistChip(
                    onClick = { showEnhanced = !showEnhanced },
                    label = { Text(if (showEnhanced) "Enhanced View" else "Original View") }
                )
            }

            DocumentOverlayCanvas(
                page = currentPage,
                showEnhancedImage = showEnhanced,
                selectedWordId = inspectedWord?.id,
                activeVoiceWordId = activeVoiceWordId,
                onWordTap = { word -> inspectedWord = word },
                modifier = Modifier.weight(1f)
            )
            Text(
                "Tip: Pinch to zoom, double-tap to inspect, or tap any highlighted box to verify/edit.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            // TEXT EDITOR VIEW (Synchronized word chips -> click opens original image crop!)
            val ocrColors = LocalOcrColors.current
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(currentPage.lines, key = { it.id }) { line ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        tonalElevation = if (line.blockType == BlockType.HEADING) 2.dp else 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                when (line.blockType) {
                                    BlockType.HEADING -> Icon(Icons.Default.Title, contentDescription = "Heading", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                    BlockType.TABLE_ROW -> Icon(Icons.Default.TableChart, contentDescription = "Table row", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                                    else -> Unit
                                }
                                Text(
                                    text = "${line.blockType.label} • L${line.lineIndex + 1}" + if (line.columnIndex > 0) " • Col ${line.columnIndex}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (line.isDuplicateSuspected) {
                                    Icon(Icons.Default.WarningAmber, contentDescription = "Possible duplicate line", modifier = Modifier.size(14.dp), tint = LowConfidenceAmber)
                                    Text("Duplicate?", style = MaterialTheme.typography.labelSmall, color = LowConfidenceAmber)
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                line.words.forEach { word ->
                                    val (bg, fg) = when {
                                        word.id == activeVoiceWordId -> ocrColors.voiceHighlight.copy(alpha = 0.25f) to MaterialTheme.colorScheme.primary
                                        word.status == WordVerificationStatus.VERIFIED -> ocrColors.verifiedContainer.copy(alpha = 0.45f) to ocrColors.verifiedText
                                        word.status == WordVerificationStatus.LOW_CONFIDENCE -> ocrColors.lowConfidenceContainer to ocrColors.lowConfidenceText
                                        word.status == WordVerificationStatus.POSSIBLE_ERROR -> ocrColors.errorContainer to ocrColors.errorText
                                        else -> ocrColors.unreadableContainer to ocrColors.unreadableText
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(bg)
                                            .clickable { inspectedWord = word }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = word.text,
                                            color = fg,
                                            style = if (line.blockType == BlockType.HEADING) {
                                                MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                            } else {
                                                MaterialTheme.typography.bodyMedium
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    inspectedWord?.let { word ->
        val pageForWord = pages.getOrNull(word.pageIndex) ?: currentPage
        if (pageForWord != null) {
            WordCropInspectorSheet(
                word = word,
                originalImagePath = pageForWord.originalImagePath,
                onDismiss = { inspectedWord = null },
                onAcceptSuggestion = onAcceptSuggestion,
                onRejectKeepOriginal = onRejectKeepOriginal,
                onManualEdit = onManualEdit
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
