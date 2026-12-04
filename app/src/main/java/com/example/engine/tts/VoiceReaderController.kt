package com.example.engine.tts

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.domain.model.DocumentPageData
import com.example.domain.model.NormalizedRect
import com.example.domain.model.OcrLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

data class VoiceOption(
    val id: String,
    val displayName: String,
    val localeTag: String,
    val languageCode: String,
    val isNetworkVoice: Boolean,
    val quality: Int
)

data class WordSpan(
    val wordId: String,
    val lineId: String,
    val startChar: Int,
    val endChar: Int,
    val boundingBox: NormalizedRect
)

data class SpeechSentence(
    val sentenceIndex: Int,
    val pageIndex: Int,
    val lineIds: List<String>,
    val text: String,
    val wordSpans: List<WordSpan>,
    val isHeading: Boolean
)

data class VoiceReaderState(
    val isReady: Boolean = false,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val currentPageIndex: Int = 0,
    val totalPages: Int = 0,
    val currentSentenceIndex: Int = 0,
    val totalSentencesOnPage: Int = 0,
    val activeWordId: String? = null,
    val activeLineIds: Set<String> = emptySet(),
    val activeBoundingBox: NormalizedRect? = null,
    val speechSpeed: Float = 1.0f,
    val speechPitch: Float = 1.0f,
    val speechVolume: Float = 1.0f,
    val availableVoices: List<VoiceOption> = emptyList(),
    val selectedVoiceId: String = "",
    val activeVoiceStatus: String = "Device Offline Voice",
    val offlineFallbackBanner: String? = null
)

class VoiceReaderController(private val context: Context) {

    private val _state = MutableStateFlow(VoiceReaderState())
    val state: StateFlow<VoiceReaderState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var pages: List<DocumentPageData> = emptyList()
    private var currentSentences: List<SpeechSentence> = emptyList()
    private var onPositionChanged: ((pageIndex: Int, sentenceIndex: Int) -> Unit)? = null
    private var preferOnlineVoice: Boolean = true
    private var preferredLangCode: String = "auto"

    fun initialize() {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                refreshAvailableVoices()
                configureListener()
                _state.update { it.copy(isReady = true) }
            }
        }
    }

    fun refreshAvailableVoices() {
        val engine = tts ?: return
        val voices = runCatching {
            engine.voices.orEmpty()
                .filter { v -> v.locale.language in setOf("en", "hi", "mr", "ne", "es", "fr", "de", "pt", "it", "bn", "ta", "te", "gu", "pa", "ar", "ja", "zh") }
                .sortedWith(compareBy({ it.locale.language != "hi" && it.locale.language != "en" }, { it.isNetworkConnectionRequired }, { it.locale.displayName }))
                .map { v ->
                    VoiceOption(
                        id = v.name,
                        displayName = "${v.locale.displayLanguage} (${v.locale.country.ifEmpty { v.locale.language }})${if (v.isNetworkConnectionRequired) " • Cloud" else " • Offline"}",
                        localeTag = v.locale.toLanguageTag(),
                        languageCode = v.locale.language,
                        isNetworkVoice = v.isNetworkConnectionRequired,
                        quality = v.quality
                    )
                }
        }.getOrDefault(emptyList())

        _state.update { current ->
            val chosen = current.selectedVoiceId.ifBlank {
                voices.firstOrNull { !it.isNetworkVoice && it.languageCode == "en" }?.id
                    ?: voices.firstOrNull()?.id.orEmpty()
            }
            current.copy(availableVoices = voices, selectedVoiceId = chosen)
        }
    }

    fun loadDocument(
        docPages: List<DocumentPageData>,
        startPageIndex: Int,
        startSentenceIndex: Int,
        speed: Float,
        pitch: Float,
        volume: Float,
        preferOnline: Boolean,
        preferredLanguage: String,
        preferredVoiceId: String,
        onPositionSave: (Int, Int) -> Unit
    ) {
        initialize()
        pages = docPages
        preferOnlineVoice = preferOnline
        preferredLangCode = preferredLanguage
        onPositionChanged = onPositionSave

        val safePage = startPageIndex.coerceIn(0, (docPages.size - 1).coerceAtLeast(0))
        currentSentences = if (docPages.isNotEmpty()) buildSentences(docPages[safePage]) else emptyList()
        val safeSentence = startSentenceIndex.coerceIn(0, (currentSentences.size - 1).coerceAtLeast(0))

        _state.update {
            it.copy(
                totalPages = docPages.size,
                currentPageIndex = safePage,
                currentSentenceIndex = safeSentence,
                totalSentencesOnPage = currentSentences.size,
                speechSpeed = speed,
                speechPitch = pitch,
                speechVolume = volume,
                selectedVoiceId = preferredVoiceId.ifBlank { it.selectedVoiceId },
                isPlaying = false,
                isPaused = false,
                activeWordId = null,
                activeLineIds = emptySet(),
                activeBoundingBox = null
            )
        }
        applyBestVoiceForPage(docPages.getOrNull(safePage)?.detectedLanguage ?: "en")
    }

    fun getCurrentPageSentences(): List<SpeechSentence> = currentSentences

    fun playOrResume() {
        if (pages.isEmpty()) return
        if (currentSentences.isEmpty()) {
            loadPage(_state.value.currentPageIndex, autoPlay = true)
            return
        }
        speakSentence(_state.value.currentSentenceIndex)
    }

    fun pause() {
        tts?.stop()
        _state.update { it.copy(isPlaying = false, isPaused = true) }
    }

    fun stop() {
        tts?.stop()
        _state.update {
            it.copy(
                isPlaying = false,
                isPaused = false,
                currentSentenceIndex = 0,
                activeWordId = null,
                activeLineIds = emptySet(),
                activeBoundingBox = null
            )
        }
    }

    fun nextSentence() {
        val next = _state.value.currentSentenceIndex + 1
        if (next < currentSentences.size) {
            speakSentence(next)
        } else {
            nextPage(autoPlay = true)
        }
    }

    fun previousSentence() {
        val prev = _state.value.currentSentenceIndex - 1
        if (prev >= 0) {
            speakSentence(prev)
        } else {
            val prevPage = _state.value.currentPageIndex - 1
            if (prevPage >= 0) {
                loadPage(prevPage, autoPlay = true, startAtEnd = true)
            }
        }
    }

    fun nextPage(autoPlay: Boolean = _state.value.isPlaying) {
        val next = _state.value.currentPageIndex + 1
        if (next < pages.size) {
            loadPage(next, autoPlay = autoPlay)
        } else {
            stop()
        }
    }

    fun previousPage(autoPlay: Boolean = _state.value.isPlaying) {
        val prev = _state.value.currentPageIndex - 1
        if (prev >= 0) {
            loadPage(prev, autoPlay = autoPlay)
        }
    }

    fun jumpToPage(pageIndex: Int, autoPlay: Boolean = false) {
        if (pageIndex in pages.indices) {
            loadPage(pageIndex, autoPlay = autoPlay)
        }
    }

    fun speakSpecificSentence(sentenceIndex: Int) {
        if (sentenceIndex in currentSentences.indices) {
            speakSentence(sentenceIndex)
        }
    }

    fun updateSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        tts?.setSpeechRate(clamped)
        _state.update { it.copy(speechSpeed = clamped) }
        if (_state.value.isPlaying) {
            speakSentence(_state.value.currentSentenceIndex)
        }
    }

    fun updateVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _state.update { it.copy(speechVolume = clamped) }
    }

    fun selectVoice(voiceId: String) {
        val engine = tts ?: return
        val target = engine.voices?.firstOrNull { it.name == voiceId } ?: return
        val online = isInternetAvailable()
        if (target.isNetworkConnectionRequired && !online) {
            val offlineAlt = findBestOfflineVoice(target.locale.language)
            if (offlineAlt != null) {
                engine.voice = offlineAlt
                _state.update {
                    it.copy(
                        selectedVoiceId = offlineAlt.name,
                        activeVoiceStatus = "Offline Voice (${offlineAlt.locale.displayLanguage})",
                        offlineFallbackBanner = "No internet: switched from cloud voice to offline ${offlineAlt.locale.displayLanguage} voice."
                    )
                }
            }
            return
        }
        engine.voice = target
        _state.update {
            it.copy(
                selectedVoiceId = target.name,
                activeVoiceStatus = if (target.isNetworkConnectionRequired) "Cloud Natural Voice (${target.locale.displayLanguage})" else "Offline Voice (${target.locale.displayLanguage})",
                offlineFallbackBanner = null
            )
        }
        if (_state.value.isPlaying) {
            speakSentence(_state.value.currentSentenceIndex)
        }
    }

    private fun loadPage(pageIndex: Int, autoPlay: Boolean, startAtEnd: Boolean = false) {
        tts?.stop()
        val page = pages.getOrNull(pageIndex) ?: return
        currentSentences = buildSentences(page)
        val startSent = if (startAtEnd && currentSentences.isNotEmpty()) currentSentences.lastIndex else 0
        _state.update {
            it.copy(
                currentPageIndex = pageIndex,
                currentSentenceIndex = startSent,
                totalSentencesOnPage = currentSentences.size,
                activeWordId = null,
                activeLineIds = emptySet(),
                activeBoundingBox = null,
                isPlaying = false,
                isPaused = false
            )
        }
        applyBestVoiceForPage(page.detectedLanguage)
        onPositionChanged?.invoke(pageIndex, startSent)
        if (autoPlay && currentSentences.isNotEmpty()) {
            speakSentence(startSent)
        } else if (autoPlay && pageIndex + 1 < pages.size) {
            loadPage(pageIndex + 1, autoPlay = true)
        }
    }

    private fun speakSentence(index: Int) {
        val engine = tts ?: return
        val sentence = currentSentences.getOrNull(index) ?: return
        engine.setSpeechRate(_state.value.speechSpeed)
        engine.setPitch(_state.value.speechPitch)

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, _state.value.speechVolume)
        }
        val utteranceId = "utt_p${sentence.pageIndex}_s${sentence.sentenceIndex}"
        _state.update {
            it.copy(
                isPlaying = true,
                isPaused = false,
                currentSentenceIndex = index,
                activeLineIds = sentence.lineIds.toSet(),
                activeWordId = sentence.wordSpans.firstOrNull()?.wordId,
                activeBoundingBox = sentence.wordSpans.firstOrNull()?.boundingBox
            )
        }
        onPositionChanged?.invoke(sentence.pageIndex, index)
        engine.speak(sentence.text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }

    private fun configureListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                val sentence = currentSentences.getOrNull(_state.value.currentSentenceIndex) ?: return
                val span = sentence.wordSpans.firstOrNull { start in it.startChar until it.endChar || it.startChar in start until end }
                if (span != null) {
                    _state.update {
                        it.copy(
                            activeWordId = span.wordId,
                            activeLineIds = setOf(span.lineId),
                            activeBoundingBox = span.boundingBox
                        )
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                val expected = "utt_p${_state.value.currentPageIndex}_s${_state.value.currentSentenceIndex}"
                if (utteranceId == expected && _state.value.isPlaying) {
                    val nextSent = _state.value.currentSentenceIndex + 1
                    if (nextSent < currentSentences.size) {
                        speakSentence(nextSent)
                    } else {
                        val nextPageIdx = _state.value.currentPageIndex + 1
                        if (nextPageIdx < pages.size) {
                            loadPage(nextPageIdx, autoPlay = true)
                        } else {
                            _state.update {
                                it.copy(
                                    isPlaying = false,
                                    isPaused = false,
                                    activeWordId = null,
                                    activeLineIds = emptySet(),
                                    activeBoundingBox = null
                                )
                            }
                        }
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _state.update { it.copy(isPlaying = false) }
            }
        })
    }

    private fun applyBestVoiceForPage(detectedLang: String) {
        val engine = tts ?: return
        val targetLang = when {
            preferredLangCode != "auto" -> preferredLangCode
            detectedLang.startsWith("hi") -> "hi"
            else -> "en"
        }
        val online = isInternetAvailable()
        val voices = engine.voices.orEmpty()
        val matching = voices.filter { it.locale.language == targetLang }
        val chosen: Voice? = if (preferOnlineVoice && online) {
            matching.maxByOrNull { (if (it.isNetworkConnectionRequired) 100 else 0) + it.quality }
        } else {
            matching.filter { !it.isNetworkConnectionRequired }.maxByOrNull { it.quality }
        } ?: findBestOfflineVoice(targetLang)

        if (chosen != null) {
            engine.voice = chosen
            val fallbackMsg = if (preferOnlineVoice && !online && matching.any { it.isNetworkConnectionRequired }) {
                "Offline mode: switched to installed ${chosen.locale.displayLanguage} voice."
            } else null
            _state.update {
                it.copy(
                    selectedVoiceId = chosen.name,
                    activeVoiceStatus = if (chosen.isNetworkConnectionRequired) "Cloud Voice (${chosen.locale.displayLanguage})" else "Offline Voice (${chosen.locale.displayLanguage})",
                    offlineFallbackBanner = fallbackMsg
                )
            }
        } else {
            val locale = if (targetLang == "hi") Locale("hi", "IN") else Locale.US
            engine.language = locale
            _state.update {
                it.copy(
                    activeVoiceStatus = "System Default (${locale.displayLanguage})",
                    offlineFallbackBanner = if (!online) "Using offline system TTS fallback." else null
                )
            }
        }
    }

    private fun findBestOfflineVoice(langCode: String): Voice? {
        val voices = tts?.voices.orEmpty()
        return voices.firstOrNull { !it.isNetworkConnectionRequired && it.locale.language == langCode }
            ?: voices.firstOrNull { !it.isNetworkConnectionRequired && it.locale.language == "en" }
    }

    private fun isInternetAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    companion object {
        fun buildSentences(page: DocumentPageData): List<SpeechSentence> {
            val sentences = mutableListOf<SpeechSentence>()
            val buffer = StringBuilder()
            val spans = mutableListOf<WordSpan>()
            val lineIds = linkedSetOf<String>()
            var currentIsHeading = false

            fun flush() {
                val text = buffer.toString().trim()
                if (text.isNotEmpty() && spans.isNotEmpty()) {
                    sentences.add(
                        SpeechSentence(
                            sentenceIndex = sentences.size,
                            pageIndex = page.pageIndex,
                            lineIds = lineIds.toList(),
                            text = text,
                            wordSpans = spans.toList(),
                            isHeading = currentIsHeading
                        )
                    )
                }
                buffer.clear()
                spans.clear()
                lineIds.clear()
                currentIsHeading = false
            }

            for (line in page.lines) {
                if (line.isDuplicateSuspected) continue
                if (line.blockType == com.example.domain.model.BlockType.HEADING && buffer.isNotEmpty()) {
                    flush()
                }
                if (line.blockType == com.example.domain.model.BlockType.HEADING) {
                    currentIsHeading = true
                }
                lineIds.add(line.id)
                for (word in line.words) {
                    val spoken = if (word.isUnclear) "unclear text" else word.text
                    if (buffer.isNotEmpty()) buffer.append(' ')
                    val start = buffer.length
                    buffer.append(spoken)
                    val end = buffer.length
                    spans.add(
                        WordSpan(
                            wordId = word.id,
                            lineId = line.id,
                            startChar = start,
                            endChar = end,
                            boundingBox = word.boundingBox
                        )
                    )
                    if (word.text.endsWith(".") || word.text.endsWith("!") || word.text.endsWith("?") || word.text.endsWith("।")) {
                        flush()
                    }
                }
                if (line.blockType == com.example.domain.model.BlockType.HEADING) {
                    flush()
                }
            }
            flush()
            return sentences
        }
    }
}
