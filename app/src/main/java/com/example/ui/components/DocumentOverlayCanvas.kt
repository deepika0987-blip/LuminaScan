package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.DocumentPageData
import com.example.domain.model.WordToken
import com.example.domain.model.WordVerificationStatus
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LocalOcrColors
import com.example.ui.theme.LowConfidenceAmber
import com.example.ui.theme.UnreadableSlate
import com.example.ui.theme.VerifiedGreen
import com.example.ui.theme.VoiceActiveBlue
import kotlin.math.roundToInt

@Composable
fun DocumentOverlayCanvas(
    page: DocumentPageData,
    showEnhancedImage: Boolean,
    selectedWordId: String?,
    activeVoiceWordId: String?,
    onWordTap: (WordToken) -> Unit,
    modifier: Modifier = Modifier
) {
    val imagePath = if (showEnhancedImage) page.enhancedImagePath else page.originalImagePath
    val bitmap = remember(imagePath) {
        BitmapFactory.decodeFile(imagePath)
    }
    val allWords = remember(page.lines) { page.lines.flatMap { it.words } }

    var scale by remember(page.pageIndex) { mutableFloatStateOf(1f) }
    var offset by remember(page.pageIndex) { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
        scale = nextScale
        offset = if (nextScale > 1f) offset + panChange else Offset.Zero
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap == null) {
            Text("Preview unavailable", style = MaterialTheme.typography.bodyMedium)
        } else {
            val aspect = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)).coerceIn(0.4f, 1.8f)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .transformable(state = transformState)
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
                    .pointerInput(allWords) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.4f
                                }
                            },
                            onTap = { tapOffset ->
                                val nx = (tapOffset.x / size.width).coerceIn(0f, 1f)
                                val ny = (tapOffset.y / size.height).coerceIn(0f, 1f)
                                val hit = allWords.firstOrNull { w ->
                                    nx in w.boundingBox.left..w.boundingBox.right &&
                                        ny in w.boundingBox.top..w.boundingBox.bottom
                                }
                                if (hit != null) onWordTap(hit)
                            }
                        )
                    }
            ) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Document page ${page.pageIndex + 1}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds
                )

                Canvas(modifier = Modifier.fillMaxSize()) {
                    allWords.forEach { word ->
                        val box = word.boundingBox
                        val left = box.left * size.width
                        val top = box.top * size.height
                        val w = box.width * size.width
                        val h = box.height * size.height

                        val isVoiceActive = word.id == activeVoiceWordId
                        val isSelected = word.id == selectedWordId
                        val baseColor = when (word.status) {
                            WordVerificationStatus.VERIFIED -> VerifiedGreen
                            WordVerificationStatus.LOW_CONFIDENCE -> LowConfidenceAmber
                            WordVerificationStatus.POSSIBLE_ERROR -> ErrorCrimson
                            WordVerificationStatus.UNREADABLE -> UnreadableSlate
                        }

                        if (isVoiceActive) {
                            drawRect(
                                color = VoiceActiveBlue.copy(alpha = 0.34f),
                                topLeft = Offset(left - 2f, top - 2f),
                                size = Size(w + 4f, h + 4f)
                            )
                            drawRect(
                                color = VoiceActiveBlue,
                                topLeft = Offset(left - 2f, top - 2f),
                                size = Size(w + 4f, h + 4f),
                                style = Stroke(width = 3.5f)
                            )
                        } else if (word.status != WordVerificationStatus.VERIFIED || isSelected) {
                            drawRect(
                                color = baseColor.copy(alpha = if (isSelected) 0.32f else 0.18f),
                                topLeft = Offset(left, top),
                                size = Size(w, h)
                            )
                            drawRect(
                                color = baseColor,
                                topLeft = Offset(left, top),
                                size = Size(w, h),
                                style = Stroke(width = if (isSelected) 3.5f else 1.8f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordCropInspectorSheet(
    word: WordToken,
    originalImagePath: String,
    onDismiss: () -> Unit,
    onAcceptSuggestion: (WordToken) -> Unit,
    onRejectKeepOriginal: (WordToken) -> Unit,
    onManualEdit: (WordToken, String) -> Unit
) {
    var manualText by remember(word.id) { mutableStateOf(word.suggestedText ?: word.text) }
    val cropBitmap = remember(originalImagePath, word.id) {
        val full = BitmapFactory.decodeFile(originalImagePath) ?: return@remember null
        val padX = word.boundingBox.width * 0.65f
        val padY = word.boundingBox.height * 0.9f
        val x0 = ((word.boundingBox.left - padX) * full.width).roundToInt().coerceIn(0, full.width - 2)
        val y0 = ((word.boundingBox.top - padY) * full.height).roundToInt().coerceIn(0, full.height - 2)
        val x1 = ((word.boundingBox.right + padX) * full.width).roundToInt().coerceIn(x0 + 2, full.width)
        val y1 = ((word.boundingBox.bottom + padY) * full.height).roundToInt().coerceIn(y0 + 2, full.height)
        val crop = Bitmap.createBitmap(full, x0, y0, x1 - x0, y1 - y0)
        full.recycle()
        crop
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ZoomIn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Original Region Inspector", style = MaterialTheme.typography.titleLarge)
            }

            if (cropBitmap != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Image(
                        bitmap = cropBitmap.asImageBitmap(),
                        contentDescription = "Zoomed original image crop for ${word.originalOcrText}",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .padding(8.dp),
                        contentScale = ContentScale.Fit
                    )
                }
            }

            val ocrColors = LocalOcrColors.current
            val (badgeBg, badgeFg) = when (word.status) {
                WordVerificationStatus.VERIFIED -> ocrColors.verifiedContainer to ocrColors.verifiedText
                WordVerificationStatus.LOW_CONFIDENCE -> ocrColors.lowConfidenceContainer to ocrColors.lowConfidenceText
                WordVerificationStatus.POSSIBLE_ERROR -> ocrColors.errorContainer to ocrColors.errorText
                WordVerificationStatus.UNREADABLE -> ocrColors.unreadableContainer to ocrColors.unreadableText
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = badgeBg, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = "${word.status.label} • ${(word.confidence * 100).roundToInt()}% conf",
                        color = badgeFg,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = "Page ${word.pageIndex + 1} • Line ${word.lineIndex + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Original OCR Reading: ${word.originalOcrText}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                if (!word.secondaryReading.isNullOrBlank()) {
                    Text("Pass 2 Crop Reading: ${word.secondaryReading}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!word.suggestedText.isNullOrBlank()) {
                    Text("Suggested Correction: ${word.suggestedText}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                if (!word.correctionReason.isNullOrBlank()) {
                    Text(word.correctionReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            OutlinedTextField(
                value = manualText,
                onValueChange = { manualText = it },
                label = { Text("Manual Correction") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("manual_correction_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!word.suggestedText.isNullOrBlank()) {
                    Button(
                        onClick = { onAcceptSuggestion(word); onDismiss() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("accept_suggestion_button")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Accept")
                    }
                }
                OutlinedButton(
                    onClick = { onRejectKeepOriginal(word); onDismiss() },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reject_suggestion_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Keep Original")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = { onManualEdit(word, manualText); onDismiss() },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_manual_edit_button")
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Save Edit")
                }
                OutlinedButton(
                    onClick = { onManualEdit(word, "[Unclear Text]"); onDismiss() },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.Gray),
                    modifier = Modifier.testTag("mark_unclear_button")
                ) {
                    Icon(Icons.Default.HelpOutline, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("[Unclear]")
                }
            }
        }
    }
}
