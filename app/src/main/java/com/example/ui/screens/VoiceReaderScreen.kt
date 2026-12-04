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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.DocumentPageData
import com.example.domain.model.DocumentSummary
import com.example.engine.tts.SpeechSentence
import com.example.engine.tts.VoiceOption
import com.example.engine.tts.VoiceReaderController
import com.example.engine.tts.VoiceReaderState
import com.example.ui.components.DocumentOverlayCanvas
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun VoiceReaderScreen(
    summary: DocumentSummary?,
    pages: List<DocumentPageData>,
    voiceState: VoiceReaderState,
    onPlayResume: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onNextSentence: () -> Unit,
    onPrevSentence: () -> Unit,
    onNextPage: () -> Unit,
    onPrevPage: () -> Unit,
    onTapSentence: (Int) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onSelectVoice: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentPage = pages.getOrNull(voiceState.currentPageIndex)
    val sentences = remember(currentPage, voiceState.currentPageIndex) {
        if (currentPage != null) VoiceReaderController.buildSentences(currentPage) else emptyList()
    }
    var showPagePreview by remember { mutableStateOf(true) }
    var showVoicePicker by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(voiceState.currentSentenceIndex, voiceState.currentPageIndex) {
        if (voiceState.currentSentenceIndex in sentences.indices) {
            listState.animateScrollToItem(voiceState.currentSentenceIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    summary?.title ?: "Voice Reader",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${voiceState.activeVoiceStatus} • Page ${voiceState.currentPageIndex + 1}/${voiceState.totalPages.coerceAtLeast(1)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row {
                IconButton(onClick = { showPagePreview = !showPagePreview }) {
                    Icon(
                        if (showPagePreview) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = "Toggle PDF page visual sync"
                    )
                }
                IconButton(
                    onClick = { showVoicePicker = true },
                    modifier = Modifier.testTag("open_voice_picker_button")
                ) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = "Select voice")
                }
            }
        }

        if (!voiceState.offlineFallbackBanner.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = voiceState.offlineFallbackBanner,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        // Synchronized PDF/Document Canvas Highlight
        if (showPagePreview && currentPage != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
            ) {
                DocumentOverlayCanvas(
                    page = currentPage,
                    showEnhancedImage = true,
                    selectedWordId = null,
                    activeVoiceWordId = voiceState.activeWordId,
                    onWordTap = { tappedWord ->
                        val targetSentence = sentences.indexOfFirst { sent ->
                            sent.wordSpans.any { it.wordId == tappedWord.id }
                        }
                        if (targetSentence >= 0) onTapSentence(targetSentence)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Synchronized Sentence-by-Sentence & Word-by-Word Transcript
        if (sentences.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("No readable text on this page.", style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(sentences, key = { idx, s -> "${s.pageIndex}_${s.sentenceIndex}_$idx" }) { idx, sentence ->
                    val isActiveSentence = idx == voiceState.currentSentenceIndex
                    SentenceReaderCard(
                        sentence = sentence,
                        isActiveSentence = isActiveSentence,
                        activeWordId = if (isActiveSentence) voiceState.activeWordId else null,
                        onClick = { onTapSentence(idx) }
                    )
                }
            }
        }

        // Transport & Audio Controls Card
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Page & Speed quick row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onPrevPage, enabled = voiceState.currentPageIndex > 0, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.AutoMirrored.Filled.NavigateBefore, contentDescription = "Previous page")
                        }
                        Text(
                            "P.${voiceState.currentPageIndex + 1}/${voiceState.totalPages.coerceAtLeast(1)}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        IconButton(onClick = onNextPage, enabled = voiceState.currentPageIndex + 1 < voiceState.totalPages, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.AutoMirrored.Filled.NavigateNext, contentDescription = "Next page")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(0.85f, 1.0f, 1.25f, 1.5f).forEach { spd ->
                            FilterChip(
                                selected = kotlin.math.abs(voiceState.speechSpeed - spd) < 0.08f,
                                onClick = { onSpeedChange(spd) },
                                label = { Text("${spd}x", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                // Volume Slider
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Volume", modifier = Modifier.size(18.dp))
                    Slider(
                        value = voiceState.speechVolume,
                        onValueChange = onVolumeChange,
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f)
                    )
                    Text("${(voiceState.speechVolume * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                }

                // Play / Pause / Stop / Skip Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onPrevSentence, modifier = Modifier.testTag("tts_prev_button")) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous sentence")
                    }
                    FilledIconButton(
                        onClick = { if (voiceState.isPlaying) onPause() else onPlayResume() },
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("tts_play_pause_button")
                    ) {
                        Icon(
                            if (voiceState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (voiceState.isPlaying) "Pause reading" else "Play reading",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    IconButton(onClick = onStop, modifier = Modifier.testTag("tts_stop_button")) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop reading")
                    }
                    IconButton(onClick = onNextSentence, modifier = Modifier.testTag("tts_next_button")) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Next sentence")
                    }
                }
            }
        }
    }

    if (showVoicePicker) {
        ModalBottomSheet(onDismissRequest = { showVoicePicker = false }) {
            VoicePickerContent(
                voices = voiceState.availableVoices,
                selectedVoiceId = voiceState.selectedVoiceId,
                speed = voiceState.speechSpeed,
                onSpeedChange = onSpeedChange,
                onSelectVoice = {
                    onSelectVoice(it)
                    showVoicePicker = false
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SentenceReaderCard(
    sentence: SpeechSentence,
    isActiveSentence: Boolean,
    activeWordId: String?,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isActiveSentence) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isActiveSentence) 3.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (sentence.isHeading) {
                Text(
                    "HEADING",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                sentence.wordSpans.forEach { span ->
                    val wordText = sentence.text.substring(
                        span.startChar.coerceIn(0, sentence.text.length),
                        span.endChar.coerceIn(0, sentence.text.length)
                    )
                    val isWordActive = span.wordId == activeWordId
                    Text(
                        text = wordText,
                        style = if (sentence.isHeading) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isWordActive || sentence.isHeading) FontWeight.Bold else FontWeight.Normal,
                        color = if (isWordActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = if (isWordActive) {
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        } else {
                            Modifier.padding(vertical = 1.dp)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun VoicePickerContent(
    voices: List<VoiceOption>,
    selectedVoiceId: String,
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    onSelectVoice: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Voice & Speech Settings", style = MaterialTheme.typography.titleLarge)
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Speed ${String.format("%.2f", speed)}x", style = MaterialTheme.typography.labelMedium)
            Slider(value = speed, onValueChange = onSpeedChange, valueRange = 0.5f..2.2f, modifier = Modifier.weight(1f))
        }

        Text("Installed Voices (Hindi, English & Other)", style = MaterialTheme.typography.titleSmall)
        if (voices.isEmpty()) {
            Text(
                "No additional TTS voices enumerated yet. System default Hindi/English voice will be used.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn(
                modifier = Modifier.height(260.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(voices) { _, voice ->
                    val selected = voice.id == selectedVoiceId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectVoice(voice.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(voice.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(voice.localeTag, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (selected) {
                                AssistChip(onClick = {}, label = { Text("Active") })
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
