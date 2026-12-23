package com.example.search.audio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.search.data.FileDownloader
import com.example.search.data.SavedDownloadInfo
import com.example.search.data.WavAudioCombiner
import com.example.search.util.AppErrorHandler
import com.example.search.util.NetworkStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class TtsSourceType(val badge: String) {
    PDF("PDF"),
    HTML("HTML"),
    TEXT("DOC"),
    BRIEF("BRIEF")
}

enum class TtsExportFormat(val code: String, val ext: String, val mime: String, val label: String) {
    M4A("M4A", "m4a", "audio/mp4", "M4A"),
    WAV("WAV", "wav", "audio/wav", "WAV");

    companion object {
        fun fromCode(code: String?): TtsExportFormat =
            if (code.equals("WAV", ignoreCase = true)) WAV else M4A
    }
}

data class TtsVoiceOption(
    val id: String,
    val displayName: String,
    val localeTag: String,
    val isAustralian: Boolean,
    val isNetwork: Boolean,
    val quality: Int
)

data class TtsUiState(
    val isInitialized: Boolean = false,
    val initFailed: Boolean = false,
    val isPreparingText: Boolean = false,
    val title: String = "",
    val sourceUrl: String = "",
    val sourceType: TtsSourceType = TtsSourceType.HTML,
    val chunks: List<String> = emptyList(),
    val currentChunkIndex: Int = 0,
    val spokenRangeStart: Int = -1,
    val spokenRangeEnd: Int = -1,
    val resumedFromChunk: Int? = null,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val exportFormat: TtsExportFormat = TtsExportFormat.M4A,
    val sleepTimerMinutes: Int = 0,
    val sleepRemainingSeconds: Int = 0,
    val voices: List<TtsVoiceOption> = emptyList(),
    val selectedVoiceId: String? = null,
    val hasAustralianVoice: Boolean = false,
    val showAllEnglishVoices: Boolean = false,
    val isExportingAudio: Boolean = false,
    val exportCompleted: Int = 0,
    val exportTotal: Int = 0,
    val lastSavedAudioPath: String? = null,
    val errorMessage: String? = null
) {
    val hasDocument: Boolean get() = chunks.isNotEmpty()
    val selectedVoice: TtsVoiceOption? get() = voices.firstOrNull { it.id == selectedVoiceId }
    val australianVoices: List<TtsVoiceOption> get() = voices.filter { it.isAustralian }
    val progressFraction: Float
        get() = if (chunks.isEmpty()) 0f else (currentChunkIndex + 1).toFloat() / chunks.size.toFloat()
}

/**
 * On-device Android Text-to-Speech engine tuned for reading PDFs, HTML web pages, and documents
 * aloud with Australian English (en-AU) voice prioritization, background MediaSession playback,
 * real-time word highlighting, sleep timer, auto-resume, and M4A/WAV audio export.
 */
class TtsReaderEngine(private val appContext: Context) : TtsSessionBridge.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(TtsUiState())
    val state: StateFlow<TtsUiState> = _state.asStateFlow()

    @Volatile
    private var tts: TextToSpeech? = null
    private val voiceMap = ConcurrentHashMap<String, Voice>()
    private val synthesisWaiters = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private var playbackGeneration = 0
    private var pendingAutoPlay = false
    private var sleepTimerJob: Job? = null

    private var preferredVoiceId: String = ""
    private var resumePositions: MutableMap<String, Int> = LinkedHashMap()

    // Persistence hooks wired by ViewModel to SettingsDataStore
    var onPreferencesChanged: ((voiceId: String?, rate: Float?, pitch: Float?, exportFormat: String?, sleepTimerMinutes: Int?) -> Unit)? = null
    var onResumePositionChanged: ((sourceKey: String, chunkIndex: Int) -> Unit)? = null

    init {
        TtsSessionBridge.listener = this
    }

    fun applySavedSettings(
        voiceId: String,
        rate: Float,
        pitch: Float,
        exportFormat: String,
        sleepTimerMinutes: Int,
        savedResumePositions: Map<String, Int>
    ) {
        preferredVoiceId = voiceId
        resumePositions = LinkedHashMap(savedResumePositions)
        val format = TtsExportFormat.fromCode(exportFormat)
        val clampedRate = rate.coerceIn(0.5f, 2.0f)
        val clampedPitch = pitch.coerceIn(0.75f, 1.5f)
        val clampedTimer = sleepTimerMinutes.coerceIn(0, 120)

        _state.update { cur ->
            val resolvedVoice = if (cur.isInitialized && voiceId.isNotBlank() && voiceMap.containsKey(voiceId)) {
                voiceMap[voiceId]?.let { v -> runCatching { tts?.voice = v } }
                voiceId
            } else {
                cur.selectedVoiceId
            }
            cur.copy(
                selectedVoiceId = resolvedVoice,
                speechRate = if (cur.isPlaying) cur.speechRate else clampedRate,
                pitch = if (cur.isPlaying) cur.pitch else clampedPitch,
                exportFormat = format,
                sleepTimerMinutes = if (cur.sleepRemainingSeconds > 0) cur.sleepTimerMinutes else clampedTimer
            )
        }
    }

    fun initialize() {
        if (tts != null) return
        try {
            tts = TextToSpeech(appContext) { status ->
                scope.launch {
                    if (status == TextToSpeech.SUCCESS) {
                        configureInitializedEngine()
                    } else {
                        _state.update {
                            it.copy(
                                isInitialized = false,
                                initFailed = true,
                                errorMessage = "Text-to-Speech engine could not start on this device."
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    initFailed = true,
                    errorMessage = "TTS unavailable: ${e.message ?: "unknown error"}"
                )
            }
        }
    }

    private fun configureInitializedEngine() {
        val engine = tts ?: return
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val id = utteranceId ?: return
                if (id.startsWith("play_")) {
                    val parts = id.split('_')
                    val gen = parts.getOrNull(1)?.toIntOrNull() ?: return
                    val idx = parts.getOrNull(2)?.toIntOrNull() ?: return
                    scope.launch {
                        if (gen == playbackGeneration) {
                            _state.update {
                                it.copy(
                                    currentChunkIndex = idx.coerceIn(0, (it.chunks.size - 1).coerceAtLeast(0)),
                                    spokenRangeStart = -1,
                                    spokenRangeEnd = -1,
                                    isPlaying = true,
                                    isPaused = false
                                )
                            }
                            persistResumePosition(idx)
                            syncMediaNotification()
                        }
                    }
                }
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                val id = utteranceId ?: return
                if (!id.startsWith("play_")) return
                val parts = id.split('_')
                val gen = parts.getOrNull(1)?.toIntOrNull() ?: return
                if (gen != playbackGeneration) return
                scope.launch {
                    if (gen == playbackGeneration && start >= 0 && end > start) {
                        _state.update { it.copy(spokenRangeStart = start, spokenRangeEnd = end) }
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                val id = utteranceId ?: return
                if (id.startsWith("exp_")) {
                    synthesisWaiters.remove(id)?.complete(true)
                    return
                }
                if (id.startsWith("play_")) {
                    val parts = id.split('_')
                    val gen = parts.getOrNull(1)?.toIntOrNull() ?: return
                    val idx = parts.getOrNull(2)?.toIntOrNull() ?: return
                    scope.launch {
                        if (gen != playbackGeneration) return@launch
                        val cur = _state.value
                        if (idx + 1 < cur.chunks.size) {
                            speakChunkInternal(idx + 1, gen)
                        } else {
                            cancelSleepTimer()
                            persistResumePosition(0)
                            _state.update {
                                it.copy(
                                    isPlaying = false,
                                    isPaused = false,
                                    currentChunkIndex = 0,
                                    spokenRangeStart = -1,
                                    spokenRangeEnd = -1,
                                    resumedFromChunk = null
                                )
                            }
                            syncMediaNotification()
                        }
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handleUtteranceError(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                handleUtteranceError(utteranceId)
            }

            private fun handleUtteranceError(utteranceId: String?) {
                val id = utteranceId ?: return
                if (id.startsWith("exp_")) {
                    synthesisWaiters.remove(id)?.complete(false)
                    return
                }
                if (id.startsWith("play_")) {
                    val gen = id.split('_').getOrNull(1)?.toIntOrNull() ?: return
                    scope.launch {
                        if (gen == playbackGeneration) {
                            cancelSleepTimer()
                            _state.update {
                                it.copy(
                                    isPlaying = false,
                                    isPaused = false,
                                    spokenRangeStart = -1,
                                    spokenRangeEnd = -1,
                                    errorMessage = "Speech playback encountered an error."
                                )
                            }
                            syncMediaNotification()
                        }
                    }
                }
            }
        })

        // Refresh installed voices, prioritizing en-AU
        val allVoices = runCatching { engine.voices.orEmpty() }.getOrDefault(emptySet())
        val englishVoices = allVoices.filter {
            val lang = it.locale?.language.orEmpty()
            lang.equals("en", ignoreCase = true)
        }
        val sortedVoices = englishVoices.sortedWith(
            compareByDescending<Voice> { isAuLocale(it.locale) }
                .thenBy { it.isNetworkConnectionRequired }
                .thenByDescending { it.quality }
                .thenBy { it.name }
        )

        voiceMap.clear()
        var auCounter = 0
        val options = sortedVoices.map { voice ->
            voiceMap[voice.name] = voice
            val isAu = isAuLocale(voice.locale)
            val localeTag = voice.locale?.toLanguageTag() ?: "en"
            val label = buildFriendlyVoiceLabel(voice, isAu, if (isAu) ++auCounter else 0)
            TtsVoiceOption(
                id = voice.name,
                displayName = label,
                localeTag = localeTag,
                isAustralian = isAu,
                isNetwork = voice.isNetworkConnectionRequired,
                quality = voice.quality
            )
        }

        val hasAu = options.any { it.isAustralian }
        val savedPreferred = if (preferredVoiceId.isNotBlank()) {
            options.firstOrNull { it.id == preferredVoiceId }
        } else null
        val preferred = savedPreferred
            ?: options.firstOrNull { it.isAustralian && !it.isNetwork }
            ?: options.firstOrNull { it.isAustralian }
            ?: options.firstOrNull { !it.isNetwork }
            ?: options.firstOrNull()

        if (preferred != null) {
            runCatching { voiceMap[preferred.id]?.let { engine.voice = it } }
        } else {
            runCatching {
                val auLocale = Locale.forLanguageTag("en-AU")
                val res = engine.setLanguage(auLocale)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(Locale.ENGLISH)
                }
            }
        }

        engine.setSpeechRate(_state.value.speechRate)
        engine.setPitch(_state.value.pitch)

        _state.update {
            it.copy(
                isInitialized = true,
                initFailed = false,
                voices = options,
                selectedVoiceId = preferred?.id,
                hasAustralianVoice = hasAu,
                showAllEnglishVoices = !hasAu || (preferred != null && !preferred.isAustralian)
            )
        }

        if (pendingAutoPlay && _state.value.hasDocument) {
            pendingAutoPlay = false
            play()
        }
    }

    fun setPreparing(title: String, sourceUrl: String, sourceType: TtsSourceType) {
        initialize()
        stopInternal()
        _state.update {
            it.copy(
                isPreparingText = true,
                title = title.ifBlank { "Document" },
                sourceUrl = sourceUrl,
                sourceType = sourceType,
                chunks = emptyList(),
                currentChunkIndex = 0,
                spokenRangeStart = -1,
                spokenRangeEnd = -1,
                resumedFromChunk = null,
                errorMessage = null,
                lastSavedAudioPath = null
            )
        }
    }

    fun setLoadError(message: String) {
        _state.update {
            it.copy(isPreparingText = false, isPlaying = false, isPaused = false, errorMessage = message)
        }
        syncMediaNotification()
    }

    fun loadDocument(
        title: String,
        sourceUrl: String,
        sourceType: TtsSourceType,
        rawText: String,
        autoPlay: Boolean = false
    ) {
        initialize()
        stopInternal()
        val chunks = WavAudioCombiner.splitForTts(rawText, maxChunkChars = 1400)
        if (chunks.isEmpty()) {
            _state.update {
                it.copy(
                    isPreparingText = false,
                    title = title,
                    sourceUrl = sourceUrl,
                    sourceType = sourceType,
                    chunks = emptyList(),
                    errorMessage = "No readable text found to speak."
                )
            }
            return
        }

        val key = resumeKeyFor(sourceUrl, title)
        val savedIdx = resumePositions[key]?.coerceIn(0, chunks.lastIndex) ?: 0
        val resumed = if (savedIdx > 0 && savedIdx < chunks.size) savedIdx else null

        _state.update {
            it.copy(
                isPreparingText = false,
                title = title.ifBlank { "Untitled Document" },
                sourceUrl = sourceUrl,
                sourceType = sourceType,
                chunks = chunks,
                currentChunkIndex = savedIdx,
                spokenRangeStart = -1,
                spokenRangeEnd = -1,
                resumedFromChunk = resumed,
                isPlaying = false,
                isPaused = false,
                errorMessage = null,
                lastSavedAudioPath = null
            )
        }

        if (autoPlay) {
            if (_state.value.isInitialized) {
                play()
            } else {
                pendingAutoPlay = true
            }
        }
    }

    fun play() {
        initialize()
        val cur = _state.value
        if (!cur.hasDocument) return
        if (!cur.isInitialized) {
            pendingAutoPlay = true
            return
        }
        val engine = tts ?: return
        applyEngineParams(engine, cur)
        playbackGeneration++
        val startIdx = cur.currentChunkIndex.coerceIn(0, cur.chunks.lastIndex)
        _state.update {
            it.copy(
                isPlaying = true,
                isPaused = false,
                errorMessage = null,
                currentChunkIndex = startIdx,
                spokenRangeStart = -1,
                spokenRangeEnd = -1
            )
        }
        if (cur.sleepTimerMinutes > 0 && cur.sleepRemainingSeconds <= 0) {
            startSleepTimer(cur.sleepTimerMinutes)
        }
        speakChunkInternal(startIdx, playbackGeneration)
        syncMediaNotification()
    }

    fun pause() {
        if (!_state.value.isPlaying) return
        playbackGeneration++
        pendingAutoPlay = false
        tts?.stop()
        cancelSleepTimer()
        _state.update { it.copy(isPlaying = false, isPaused = true) }
        persistResumePosition(_state.value.currentChunkIndex)
        syncMediaNotification()
    }

    fun stop() {
        stopInternal()
        cancelSleepTimer()
        persistResumePosition(0)
        _state.update {
            it.copy(
                currentChunkIndex = 0,
                spokenRangeStart = -1,
                spokenRangeEnd = -1,
                resumedFromChunk = null,
                isPlaying = false,
                isPaused = false
            )
        }
        syncMediaNotification()
    }

    fun clearSession() {
        stopInternal()
        cancelSleepTimer()
        _state.update {
            it.copy(
                title = "",
                sourceUrl = "",
                chunks = emptyList(),
                currentChunkIndex = 0,
                spokenRangeStart = -1,
                spokenRangeEnd = -1,
                resumedFromChunk = null,
                isPlaying = false,
                isPaused = false,
                isPreparingText = false,
                errorMessage = null,
                lastSavedAudioPath = null
            )
        }
        TtsSessionBridge.stopService(appContext)
    }

    fun stepChunk(delta: Int) {
        val cur = _state.value
        if (!cur.hasDocument) return
        val next = (cur.currentChunkIndex + delta).coerceIn(0, cur.chunks.lastIndex)
        jumpToChunk(next)
    }

    fun jumpToChunk(index: Int) {
        val cur = _state.value
        if (!cur.hasDocument) return
        val target = index.coerceIn(0, cur.chunks.lastIndex)
        val shouldContinuePlaying = cur.isPlaying
        playbackGeneration++
        tts?.stop()
        _state.update {
            it.copy(
                currentChunkIndex = target,
                spokenRangeStart = -1,
                spokenRangeEnd = -1,
                resumedFromChunk = null
            )
        }
        persistResumePosition(target)
        if (shouldContinuePlaying && cur.isInitialized) {
            speakChunkInternal(target, playbackGeneration)
        }
        syncMediaNotification()
    }

    fun selectVoice(voiceId: String) {
        val engine = tts
        val voice = voiceMap[voiceId]
        val applied = if (engine != null && voice != null) {
            runCatching { engine.voice = voice }.isSuccess
        } else {
            true
        }
        if (!applied) {
            _state.update { it.copy(errorMessage = "Device speech engine could not switch to that voice.") }
            return
        }
        preferredVoiceId = voiceId
        onPreferencesChanged?.invoke(voiceId, null, null, null, null)
        val wasPlaying = _state.value.isPlaying
        val needsNet = voice?.isNetworkConnectionRequired == true && !NetworkStatus.isOnline(appContext)
        _state.update {
            it.copy(
                selectedVoiceId = voiceId,
                errorMessage = if (needsNet) "This voice requires an internet connection. Pick an Offline voice instead." else null
            )
        }
        if (wasPlaying && !needsNet) {
            play()
        }
    }

    fun setShowAllEnglishVoices(showAll: Boolean) {
        _state.update { it.copy(showAllEnglishVoices = showAll) }
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 2.0f)
        tts?.setSpeechRate(clamped)
        onPreferencesChanged?.invoke(null, clamped, null, null, null)
        val wasPlaying = _state.value.isPlaying
        _state.update { it.copy(speechRate = clamped) }
        if (wasPlaying) play()
    }

    fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.75f, 1.5f)
        tts?.setPitch(clamped)
        onPreferencesChanged?.invoke(null, null, clamped, null, null)
        val wasPlaying = _state.value.isPlaying
        _state.update { it.copy(pitch = clamped) }
        if (wasPlaying) play()
    }

    fun setExportFormat(format: TtsExportFormat) {
        onPreferencesChanged?.invoke(null, null, null, format.code, null)
        _state.update { it.copy(exportFormat = format) }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(0, 120)
        onPreferencesChanged?.invoke(null, null, null, null, clamped)
        _state.update { it.copy(sleepTimerMinutes = clamped) }
        if (clamped == 0) {
            cancelSleepTimer()
        } else if (_state.value.isPlaying) {
            startSleepTimer(clamped)
        } else {
            _state.update { it.copy(sleepRemainingSeconds = 0) }
        }
    }

    private fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        val totalSeconds = minutes * 60
        _state.update { it.copy(sleepRemainingSeconds = totalSeconds) }
        sleepTimerJob = scope.launch {
            var remaining = totalSeconds
            while (remaining > 0) {
                delay(1000L)
                remaining--
                _state.update { it.copy(sleepRemainingSeconds = remaining) }
            }
            if (_state.value.isPlaying) {
                pause()
            }
        }
    }

    private fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _state.update { it.copy(sleepRemainingSeconds = 0) }
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }

    // TtsSessionBridge.Listener callbacks from notification / lock-screen controls
    override fun onMediaPlay() {
        scope.launch { play() }
    }

    override fun onMediaPause() {
        scope.launch { pause() }
    }

    override fun onMediaPrev() {
        scope.launch { stepChunk(-1) }
    }

    override fun onMediaNext() {
        scope.launch { stepChunk(1) }
    }

    override fun onMediaStop() {
        scope.launch { stop() }
    }

    /**
     * Synthesizes the entire loaded document chunk-by-chunk into a compact .m4a (AAC-LC) or
     * lossless .wav file and exports it to Downloads/CleanSearch with zero storage permissions.
     */
    suspend fun exportAudioToDownloads(
        fileDownloader: FileDownloader,
        formatOverride: TtsExportFormat? = null
    ): Result<SavedDownloadInfo> {
        val cur = _state.value
        val engine = tts
        val requestedFormat = formatOverride ?: cur.exportFormat
        if (!cur.isInitialized || engine == null) {
            return Result.failure(IllegalStateException("TTS engine is still initializing."))
        }
        if (cur.chunks.isEmpty()) {
            return Result.failure(IllegalStateException("Load a document before downloading audio."))
        }
        if (cur.isExportingAudio) {
            return Result.failure(IllegalStateException("An audio export is already in progress."))
        }

        pause()
        applyEngineParams(engine, cur)

        val exportChunks = cur.chunks.take(60)
        _state.update {
            it.copy(
                isExportingAudio = true,
                exportCompleted = 0,
                exportTotal = exportChunks.size,
                errorMessage = null,
                lastSavedAudioPath = null
            )
        }

        val tempFiles = ArrayList<File>()
        return try {
            val wavSegments = withContext(Dispatchers.IO) {
                val collected = ArrayList<ByteArray>()
                val exportDir = File(appContext.cacheDir, "tts_export_${UUID.randomUUID()}")
                exportDir.mkdirs()

                try {
                    for ((index, chunkText) in exportChunks.withIndex()) {
                        val uttId = "exp_${index}_${System.nanoTime()}"
                        val file = File(exportDir, "part_$index.wav")
                        tempFiles.add(file)

                        val waiter = CompletableDeferred<Boolean>()
                        synthesisWaiters[uttId] = waiter

                        val params = Bundle().apply {
                            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, uttId)
                        }
                        val status = engine.synthesizeToFile(chunkText, params, file, uttId)
                        if (status != TextToSpeech.SUCCESS) {
                            synthesisWaiters.remove(uttId)
                            throw IllegalStateException("TTS synthesis failed on section ${index + 1}.")
                        }

                        val ok = withTimeoutOrNull(45_000L) { waiter.await() } ?: false
                        synthesisWaiters.remove(uttId)
                        if (!ok || !file.exists() || file.length() < 44L) {
                            throw IllegalStateException("Audio file generation failed on section ${index + 1}.")
                        }

                        collected.add(file.readBytes())
                        _state.update { it.copy(exportCompleted = index + 1) }
                    }
                    collected
                } finally {
                    exportDir.deleteRecursively()
                }
            }

            val combinedWav = withContext(Dispatchers.Default) {
                WavAudioCombiner.concatenateWavFiles(wavSegments, pauseMsBetweenChunks = 220)
            } ?: return Result.failure(IllegalStateException("Unable to merge synthesized audio segments."))

            var finalFormat = requestedFormat
            val finalBytes: ByteArray = if (requestedFormat == TtsExportFormat.M4A) {
                val encoded = withContext(Dispatchers.Default) {
                    val parsed = WavAudioCombiner.parseWaveData(combinedWav)
                    if (parsed != null) M4aAudioEncoder.encodePcmToM4a(appContext, parsed) else null
                }
                if (encoded != null && encoded.isNotEmpty()) {
                    encoded
                } else {
                    // Graceful automatic fallback to lossless WAV if AAC encoder is unavailable
                    finalFormat = TtsExportFormat.WAV
                    combinedWav
                }
            } else {
                combinedWav
            }

            val slug = cur.title.lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(40)
                .ifBlank { "document" }
            val voiceSuffix = if (cur.selectedVoice?.isAustralian == true) "en_AU" else "tts"
            val fileName = "cleansearch_${slug}_${voiceSuffix}.${finalFormat.ext}"

            val savedResult = fileDownloader.saveBytesToDownloads(
                context = appContext,
                fileName = fileName,
                mimeType = finalFormat.mime,
                bytes = finalBytes
            )

            savedResult.onSuccess { info ->
                _state.update { it.copy(lastSavedAudioPath = "${info.displayLocation} (${finalFormat.label})") }
            }.onFailure { err ->
                _state.update { it.copy(errorMessage = err.message ?: "Failed to save audio file.") }
            }
            savedResult
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            val msg = "Audio recording exceeded available memory. Try a shorter document."
            _state.update { it.copy(errorMessage = msg) }
            Result.failure(IllegalStateException(msg, oom))
        } catch (e: Exception) {
            val msg = AppErrorHandler.classifyThrowable(e, "Audio export").formatCompact()
            _state.update { it.copy(errorMessage = msg) }
            Result.failure(e)
        } finally {
            tempFiles.forEach { runCatching { it.delete() } }
            synthesisWaiters.values.forEach { it.cancel() }
            synthesisWaiters.clear()
            _state.update { it.copy(isExportingAudio = false) }
        }
    }

    fun openInstallVoiceData(context: Context): Boolean {
        return try {
            val intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            try {
                val fallback = Intent("com.android.settings.TTS_SETTINGS").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun speakChunkInternal(index: Int, gen: Int) {
        val engine = tts ?: return
        val cur = _state.value
        val chunk = cur.chunks.getOrNull(index) ?: return
        val uttId = "play_${gen}_${index}"
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, uttId)
        }
        val status = runCatching {
            engine.speak(chunk, TextToSpeech.QUEUE_FLUSH, params, uttId)
        }.getOrDefault(TextToSpeech.ERROR)
        if (status == TextToSpeech.ERROR) {
            cancelSleepTimer()
            _state.update {
                it.copy(
                    isPlaying = false,
                    isPaused = false,
                    errorMessage = "Speech engine rejected playback. Try another voice or restart playback."
                )
            }
            syncMediaNotification()
        }
    }

    private fun applyEngineParams(engine: TextToSpeech, cur: TtsUiState) {
        cur.selectedVoiceId?.let { id ->
            voiceMap[id]?.let { runCatching { engine.voice = it } }
        }
        runCatching { engine.setSpeechRate(cur.speechRate) }
        runCatching { engine.setPitch(cur.pitch) }
    }

    private fun persistResumePosition(chunkIndex: Int) {
        val cur = _state.value
        if (!cur.hasDocument) return
        val key = resumeKeyFor(cur.sourceUrl, cur.title)
        if (chunkIndex <= 0) {
            resumePositions.remove(key)
        } else {
            resumePositions[key] = chunkIndex
        }
        onResumePositionChanged?.invoke(key, chunkIndex)
    }

    private fun resumeKeyFor(sourceUrl: String, title: String): String {
        val raw = sourceUrl.ifBlank { "doc:$title" }.trim()
        return raw.take(200)
    }

    private fun syncMediaNotification() {
        val cur = _state.value
        val voiceTag = if (cur.selectedVoice?.isAustralian == true) "en-AU" else (cur.selectedVoice?.localeTag ?: "TTS")
        val subtitle = "${cur.sourceType.badge} · $voiceTag · Section ${cur.currentChunkIndex + 1}/${cur.chunks.size.coerceAtLeast(1)}"
        TtsSessionBridge.syncState(
            context = appContext,
            title = cur.title,
            subtitle = subtitle,
            playing = cur.isPlaying,
            active = cur.hasDocument && (cur.isPlaying || cur.isPaused)
        )
    }

    private fun stopInternal() {
        playbackGeneration++
        pendingAutoPlay = false
        tts?.stop()
    }

    private fun isAuLocale(locale: Locale?): Boolean {
        if (locale == null) return false
        return locale.language.equals("en", ignoreCase = true) &&
            locale.country.equals("AU", ignoreCase = true)
    }

    private fun buildFriendlyVoiceLabel(voice: Voice, isAu: Boolean, auIndex: Int): String {
        val mode = if (voice.isNetworkConnectionRequired) "Online" else "Offline"
        val cleanName = voice.name
            .substringAfter("en-au-x-", missingDelimiterValue = "")
            .substringBefore("-local")
            .substringBefore("-network")
            .uppercase(Locale.ROOT)
        return when {
            isAu && cleanName.isNotBlank() -> "AU $auIndex ($cleanName) · $mode"
            isAu -> "AU Voice $auIndex · $mode"
            else -> {
                val tag = voice.locale?.toLanguageTag().orEmpty().ifBlank { "en" }
                val shortId = voice.name.substringAfterLast('-').take(6)
                "$tag ($shortId) · $mode"
            }
        }
    }

    fun release() {
        stopInternal()
        cancelSleepTimer()
        if (TtsSessionBridge.listener === this) {
            TtsSessionBridge.listener = null
        }
        TtsSessionBridge.stopService(appContext)
        synthesisWaiters.values.forEach { it.cancel() }
        synthesisWaiters.clear()
        runCatching { tts?.shutdown() }
        tts = null
        scope.cancel()
    }
}
