package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.DocumentPageData
import com.example.domain.model.WordToken
import com.example.domain.model.WordVerificationStatus
import com.example.ui.components.WordCropInspectorSheet
import com.example.ui.theme.LocalOcrColors
import kotlin.math.roundToInt

@Composable
fun ErrorReviewScreen(
    pages: List<DocumentPageData>,
    onAcceptSuggestion: (WordToken) -> Unit,
    onRejectKeepOriginal: (WordToken) -> Unit,
    onManualEdit: (WordToken, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val flaggedItems = remember(pages) {
        pages.flatMap { page ->
            page.lines.flatMap { line ->
                line.words.filter { it.status != WordVerificationStatus.VERIFIED }
                    .map { word -> word to page.originalImagePath }
            }
        }
    }

    var editingItem by remember { mutableStateOf<Pair<WordToken, String>?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("OCR Error & Confidence Review", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Uncertain words are never silently overwritten. Inspect the original crop and accept, reject, or edit.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (flaggedItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = LocalOcrColors.current.verifiedText
                    )
                    Text("All Words Verified!", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "No low-confidence or corrupted words remaining in this document.",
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
                items(flaggedItems, key = { it.first.id }) { (word, imagePath) ->
                    ErrorReviewCard(
                        word = word,
                        originalImagePath = imagePath,
                        onAccept = { onAcceptSuggestion(word) },
                        onReject = { onRejectKeepOriginal(word) },
                        onInspectEdit = { editingItem = word to imagePath }
                    )
                }
            }
        }
    }

    editingItem?.let { (word, path) ->
        WordCropInspectorSheet(
            word = word,
            originalImagePath = path,
            onDismiss = { editingItem = null },
            onAcceptSuggestion = onAcceptSuggestion,
            onRejectKeepOriginal = onRejectKeepOriginal,
            onManualEdit = onManualEdit
        )
    }
}

@Composable
private fun ErrorReviewCard(
    word: WordToken,
    originalImagePath: String,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onInspectEdit: () -> Unit
) {
    val ocrColors = LocalOcrColors.current
    val (bg, fg) = when (word.status) {
        WordVerificationStatus.LOW_CONFIDENCE -> ocrColors.lowConfidenceContainer to ocrColors.lowConfidenceText
        WordVerificationStatus.POSSIBLE_ERROR -> ocrColors.errorContainer to ocrColors.errorText
        WordVerificationStatus.UNREADABLE -> ocrColors.unreadableContainer to ocrColors.unreadableText
        WordVerificationStatus.VERIFIED -> ocrColors.verifiedContainer to ocrColors.verifiedText
    }

    val cropBmp = remember(originalImagePath, word.id) {
        val full = BitmapFactory.decodeFile(originalImagePath) ?: return@remember null
        val padX = word.boundingBox.width * 0.55f
        val padY = word.boundingBox.height * 0.8f
        val x0 = ((word.boundingBox.left - padX) * full.width).roundToInt().coerceIn(0, full.width - 2)
        val y0 = ((word.boundingBox.top - padY) * full.height).roundToInt().coerceIn(0, full.height - 2)
        val x1 = ((word.boundingBox.right + padX) * full.width).roundToInt().coerceIn(x0 + 2, full.width)
        val y1 = ((word.boundingBox.bottom + padY) * full.height).roundToInt().coerceIn(y0 + 2, full.height)
        val c = Bitmap.createBitmap(full, x0, y0, x1 - x0, y1 - y0)
        full.recycle()
        c
    }

    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        "${word.status.label} • ${(word.confidence * 100).roundToInt()}%",
                        color = fg,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Text("Page ${word.pageIndex + 1} • Line ${word.lineIndex + 1}", style = MaterialTheme.typography.labelSmall)
            }

            if (cropBmp != null) {
                Image(
                    bitmap = cropBmp.asImageBitmap(),
                    contentDescription = "Original crop for ${word.originalOcrText}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp),
                    contentScale = ContentScale.Fit
                )
            }

            Text("Original OCR: ${word.originalOcrText}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (!word.suggestedText.isNullOrBlank()) {
                Text("Suggested: ${word.suggestedText}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
            if (!word.correctionReason.isNullOrBlank()) {
                Text(word.correctionReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!word.suggestedText.isNullOrBlank()) {
                    Button(onClick = onAccept, modifier = Modifier.weight(1f).testTag("review_accept_${word.id}")) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Accept")
                    }
                }
                OutlinedButton(onClick = onReject, modifier = Modifier.weight(1f).testTag("review_reject_${word.id}")) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Keep")
                }
                FilledTonalButton(onClick = onInspectEdit, modifier = Modifier.testTag("review_edit_${word.id}")) {
                    Icon(Icons.Default.Edit, contentDescription = "Manual edit", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
