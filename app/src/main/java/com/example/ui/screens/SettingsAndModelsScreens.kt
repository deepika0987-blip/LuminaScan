package com.example.ui.screens

import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.domain.model.AiProviderConfig
import com.example.domain.model.OcrEngineMode
import com.example.domain.model.OfflineLanguagePack
import com.example.domain.model.ScriptPreference
import com.example.ui.theme.VerifiedGreen

@Composable
fun OfflineModelsScreen(
    packs: List<OfflineLanguagePack>,
    onDownloadPack: (OfflineLanguagePack) -> Unit,
    onRemovePack: (OfflineLanguagePack) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Offline OCR & Voice Models", style = MaterialTheme.typography.headlineMedium)
        Text(
            "English, Hindi & Devanagari ML Kit models are bundled offline. Download extra language packs and system TTS voices below.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        FilledTonalButton(
            onClick = {
                val intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                runCatching { context.startActivity(intent) }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("install_system_tts_button")
        ) {
            Icon(Icons.Default.RecordVoiceOver, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Install / Manage Device Offline TTS Voices (Hindi, English, Regional)")
        }

        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(packs, key = { it.code }) { pack ->
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${pack.displayName} (${pack.nativeName})", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${pack.scriptFamily} • ${pack.sizeMb} MB • TTS: ${if (pack.ttsSupported) "Supported" else "OCR Only"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            when {
                                pack.isBundled -> {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = "Bundled", tint = VerifiedGreen, modifier = Modifier.size(18.dp))
                                        Text("Bundled", style = MaterialTheme.typography.labelMedium, color = VerifiedGreen)
                                    }
                                }
                                pack.isDownloaded -> {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Ready", style = MaterialTheme.typography.labelMedium, color = VerifiedGreen)
                                        IconButton(onClick = { onRemovePack(pack) }) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove pack")
                                        }
                                    }
                                }
                                pack.downloadProgress in 1..99 -> {
                                    Text("${pack.downloadProgress}%", style = MaterialTheme.typography.labelMedium)
                                }
                                else -> {
                                    OutlinedButton(onClick = { onDownloadPack(pack) }, modifier = Modifier.testTag("download_pack_${pack.code}")) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Download")
                                    }
                                }
                            }
                        }
                        if (pack.downloadProgress in 1..99) {
                            LinearProgressIndicator(
                                progress = { pack.downloadProgress / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CloudAiSettingsScreen(
    config: AiProviderConfig,
    onModeChange: (OcrEngineMode) -> Unit,
    onSaveProvider: (String, String, String, String, Boolean, Boolean, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var providerName by remember(config.providerName) { mutableStateOf(config.providerName) }
    var endpointUrl by remember(config.endpointUrl) { mutableStateOf(config.endpointUrl) }
    var apiKey by remember(config.apiKey) { mutableStateOf(config.apiKey) }
    var modelId by remember(config.modelId) { mutableStateOf(config.modelId) }
    var askBeforeUpload by remember(config.askPermissionBeforeUpload) { mutableStateOf(config.askPermissionBeforeUpload) }
    var cloudCompareEnabled by remember(config.cloudComparisonEnabled) { mutableStateOf(config.cloudComparisonEnabled) }
    var preferOnlineVoice by remember(config.preferOnlineVoiceWhenAvailable) { mutableStateOf(config.preferOnlineVoiceWhenAvailable) }
    var savedToast by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("OCR Engine & Cloud AI Settings", style = MaterialTheme.typography.headlineMedium)

        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CloudOff, contentDescription = null)
                Text(
                    "Built-in Gemini/Firebase Cloud API is disabled. LuminaScan runs 100% locally offline by default, with optional user-supplied OpenAI-compatible Vision API configuration below.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Dual OCR Operating Mode", style = MaterialTheme.typography.titleSmall)
                OcrEngineMode.entries.forEach { mode ->
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = config.engineMode == mode,
                            onClick = { onModeChange(mode) }
                        )
                        Column {
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(mode.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Privacy & Voice Fallback", style = MaterialTheme.typography.titleSmall)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ask before uploading to Cloud AI", style = MaterialTheme.typography.bodyMedium)
                        Text("Never silently upload private documents", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = askBeforeUpload, onCheckedChange = { askBeforeUpload = it })
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Prefer Online Natural TTS Voices", style = MaterialTheme.typography.bodyMedium)
                        Text("Auto-switches to offline device voice if disconnected", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = preferOnlineVoice, onCheckedChange = { preferOnlineVoice = it })
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable Custom Cloud AI Provider", style = MaterialTheme.typography.bodyMedium)
                        Text("Optional user-configured Vision endpoint for uncertain crops", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = cloudCompareEnabled, onCheckedChange = { cloudCompareEnabled = it })
                }
            }
        }

        if (cloudCompareEnabled) {
            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Custom AI Provider (Stored Locally Only)", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = providerName,
                        onValueChange = { providerName = it },
                        label = { Text("Provider Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = endpointUrl,
                        onValueChange = { endpointUrl = it },
                        label = { Text("OpenAI-Compatible Chat Completions URL") },
                        placeholder = { Text("https://api.example.com/v1/chat/completions") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = modelId,
                        onValueChange = { modelId = it },
                        label = { Text("Vision Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("Your API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Button(
            onClick = {
                onSaveProvider(
                    providerName,
                    endpointUrl,
                    apiKey,
                    modelId,
                    askBeforeUpload,
                    cloudCompareEnabled,
                    preferOnlineVoice
                )
                savedToast = true
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("save_cloud_settings_button")
        ) {
            Text("Save Settings")
        }

        if (savedToast) {
            Text("Settings saved locally to device preferences.", color = VerifiedGreen, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun LanguageSettingsScreen(
    config: AiProviderConfig,
    onSaveLanguageSettings: (ScriptPreference, Boolean, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedScript by remember(config.scriptPreference) { mutableStateOf(config.scriptPreference) }
    var autoDetect by remember(config.autoDetectLanguage) { mutableStateOf(config.autoDetectLanguage) }
    var ttsLang by remember(config.preferredTtsLanguage) { mutableStateOf(config.preferredTtsLanguage) }
    var saved by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Language & Script Settings", style = MaterialTheme.typography.headlineMedium)

        Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Detect Document Language", style = MaterialTheme.typography.titleSmall)
                        Text("Uses on-device ML Kit Language ID", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = autoDetect, onCheckedChange = { autoDetect = it })
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("OCR Script Recognition", style = MaterialTheme.typography.titleSmall)
                ScriptPreference.entries.forEach { pref ->
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selectedScript == pref, onClick = { selectedScript = pref })
                        Text(pref.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Default Voice Reader Language", style = MaterialTheme.typography.titleSmall)
                listOf(
                    "auto" to "Match Detected Document Language",
                    "en" to "English (US / UK / India)",
                    "hi" to "Hindi (हिन्दी - India)"
                ).forEach { (code, label) ->
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = ttsLang == code, onClick = { ttsLang = code })
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        Button(
            onClick = {
                onSaveLanguageSettings(selectedScript, autoDetect, ttsLang)
                saved = true
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("save_language_settings_button")
        ) {
            Text("Apply Language Settings")
        }

        if (saved) {
            Text("Language preferences updated.", color = VerifiedGreen, style = MaterialTheme.typography.bodySmall)
        }
    }
}
