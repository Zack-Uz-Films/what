package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.local.AnalysisSnapshotEntity
import com.example.data.local.ExportedClipEntity
import com.example.data.local.MotionScanDatabase
import com.example.data.local.OverlayPreferences
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.StudioPresetDoc
import com.example.domain.analyzer.GestureArController
import com.example.domain.model.ActorReplaceMode
import com.example.domain.model.ArEffectType
import com.example.domain.model.CinemaCameraEffect
import com.example.domain.model.FilmLutFilter
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.MotionTrailPoint
import com.example.domain.model.PresetAvatar
import com.example.domain.model.ReelsTemplate
import com.example.domain.model.SpeedPreset
import com.example.domain.model.TrackingMode
import com.example.domain.model.VirtualBackgroundType
import com.example.domain.model.VoiceFilterEffect
import com.example.domain.puppet.MotionDriveSignal
import com.example.domain.puppet.MotionPuppetWarper
import com.example.domain.puppet.PuppetTargetModel
import com.example.media.ExportedVideoResult
import com.example.media.Mp4VideoExporter
import com.example.ml.HolisticVisionEngine
import com.google.mediapipe.tasks.vision.core.RunningMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

fun PresetAvatar.drawableRes(): Int = when (this) {
    PresetAvatar.CYBER_HERO -> R.drawable.img_avatar_cyber_hero_1796754804345
    PresetAvatar.ANIME_PILOT -> R.drawable.img_avatar_anime_pilot_1796754804082
    PresetAvatar.GOLDEN_KNIGHT -> R.drawable.img_avatar_golden_knight_1796754805408
}

sealed interface PhotoAnalysisUiState {
    data object Empty : PhotoAnalysisUiState
    data object Loading : PhotoAnalysisUiState
    data class Success(
        val bitmap: Bitmap,
        val result: HolisticFrameResult,
        val mode: TrackingMode
    ) : PhotoAnalysisUiState
    data class Error(val message: String) : PhotoAnalysisUiState
}

sealed interface TransferJobState {
    data object Idle : TransferJobState
    data class Rendering(
        val progress: Float,
        val stageLabel: String,
        val previewFrame: Bitmap?
    ) : TransferJobState
    data class Completed(val exported: ExportedVideoResult) : TransferJobState
    data class Error(val message: String) : TransferJobState
}

data class VideoTransferUiState(
    val targetBitmap: Bitmap? = null,
    val targetModel: PuppetTargetModel? = null,
    val targetLandmarksCount: Int = 0,
    val isPreparingTarget: Boolean = false,
    val drivingVideoUri: Uri? = null,
    val drivingVideoName: String? = null,
    val videoDurationMs: Long = 6_000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 6_000L,
    val selectedArEffect: ArEffectType = ArEffectType.NONE,
    val selectedTemplate: ReelsTemplate = ReelsTemplate.REELS_9_16,
    val replaceMode: ActorReplaceMode = ActorReplaceMode.AUTO,
    val cameraFx: CinemaCameraEffect = CinemaCameraEffect.NONE,
    val filmLut: FilmLutFilter = FilmLutFilter.NONE,
    val voiceFx: VoiceFilterEffect = VoiceFilterEffect.NONE,
    val motionBlurTrail: Boolean = false,
    val export1080p: Boolean = false,
    val preserveVideoBackground: Boolean = true,
    val enableToneMatch: Boolean = true,
    val includePipSource: Boolean = true,
    val preserveAudio: Boolean = true,
    val jobState: TransferJobState = TransferJobState.Idle
)

data class LiveCameraUiState(
    val latestResult: HolisticFrameResult? = null,
    val fps: Int = 0,
    val isFrontCamera: Boolean = true,
    val isInspectorExpanded: Boolean = false,
    val rightWristTrail: List<MotionTrailPoint> = emptyList(),
    val leftWristTrail: List<MotionTrailPoint> = emptyList(),
    val savedToastCounter: Int = 0,
    val puppetTarget: PuppetTargetModel? = null,
    val livePuppetSignal: MotionDriveSignal = MotionDriveSignal(),
    val isPuppetFullScreen: Boolean = false,
    val isPreparingPuppet: Boolean = false,
    val customBackgroundBitmap: Bitmap? = null,
    val gestureTriggerBanner: String? = null,
    val isProSheetVisible: Boolean = false,
    val isRecordingMp4: Boolean = false,
    val recordedVideoToastCounter: Int = 0,
    val lastRecordedVideo: ExportedVideoResult? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val database = MotionScanDatabase.getInstance(application)
    private val snapshotDao = database.snapshotDao()
    private val exportedClipDao = database.exportedClipDao()
    private val prefsRepo = UserPreferencesRepository(application)

    private val imageEngine by lazy {
        HolisticVisionEngine(application.applicationContext, RunningMode.IMAGE)
    }
    private val liveWarper = MotionPuppetWarper()
    private val gestureArController = GestureArController()
    val mp4Exporter by lazy { Mp4VideoExporter(application.applicationContext) }

    val preferences: StateFlow<OverlayPreferences> = prefsRepo.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = OverlayPreferences()
        )

    val savedSnapshots: StateFlow<List<AnalysisSnapshotEntity>> = snapshotDao.observeAll()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val exportedClips: StateFlow<List<ExportedClipEntity>> = exportedClipDao.observeAll()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val _liveState = MutableStateFlow(LiveCameraUiState())
    val liveState: StateFlow<LiveCameraUiState> = _liveState.asStateFlow()

    private val _photoState = MutableStateFlow<PhotoAnalysisUiState>(PhotoAnalysisUiState.Empty)
    val photoState: StateFlow<PhotoAnalysisUiState> = _photoState.asStateFlow()

    private val _transferState = MutableStateFlow(VideoTransferUiState())
    val transferState: StateFlow<VideoTransferUiState> = _transferState.asStateFlow()

    private var transferJob: Job? = null
    private var bannerClearJob: Job? = null

    private var frameCounter = 0
    private var lastFpsWindowMs = SystemClock.elapsedRealtime()
    private var currentFps = 0

    fun onLiveFrameAnalyzed(result: HolisticFrameResult) {
        val now = SystemClock.elapsedRealtime()
        frameCounter++
        val elapsed = now - lastFpsWindowMs
        if (elapsed >= 700L) {
            currentFps = ((frameCounter * 1000f) / elapsed).roundToInt()
            frameCounter = 0
            lastFpsWindowMs = now
        }

        val currentPrefs = preferences.value
        if (currentPrefs.gestureControlEnabled && result.hands.isNotEmpty()) {
            val triggered = gestureArController.evaluate(
                hands = result.hands,
                currentEffect = currentPrefs.arEffect,
                nowMs = now
            )
            if (triggered != null) {
                setArEffect(triggered.newEffect)
                showGestureBanner(triggered.bannerLabel)
            }
        }

        val currentPuppet = _liveState.value.puppetTarget
        val nextSignal = if (currentPuppet != null) {
            liveWarper.extractDriveSignal(
                drivingFrame = result,
                target = currentPuppet,
                smoothingAlpha = 0.50f
            )
        } else {
            _liveState.value.livePuppetSignal
        }

        _liveState.update { state ->
            val maxTrail = 18
            val nextLeftTrail = if (result.poseLandmarks.size > 15 && result.poseLandmarks[15].visibility > 0.45f) {
                val p = result.poseLandmarks[15]
                val x = if (result.isMirrored) 1f - p.x else p.x
                (state.leftWristTrail + MotionTrailPoint(x, p.y, now)).takeLast(maxTrail)
            } else {
                state.leftWristTrail
            }
            val nextRightTrail = if (result.poseLandmarks.size > 16 && result.poseLandmarks[16].visibility > 0.45f) {
                val p = result.poseLandmarks[16]
                val x = if (result.isMirrored) 1f - p.x else p.x
                (state.rightWristTrail + MotionTrailPoint(x, p.y, now)).takeLast(maxTrail)
            } else {
                state.rightWristTrail
            }

            state.copy(
                latestResult = result,
                fps = if (currentFps > 0) currentFps else state.fps,
                leftWristTrail = nextLeftTrail,
                rightWristTrail = nextRightTrail,
                livePuppetSignal = nextSignal
            )
        }
    }

    private fun showGestureBanner(label: String) {
        _liveState.update { it.copy(gestureTriggerBanner = label) }
        bannerClearJob?.cancel()
        bannerClearJob = viewModelScope.launch {
            delay(2_200L)
            _liveState.update { it.copy(gestureTriggerBanner = null) }
        }
    }

    fun toggleCameraLens() {
        _liveState.update {
            it.copy(
                isFrontCamera = !it.isFrontCamera,
                leftWristTrail = emptyList(),
                rightWristTrail = emptyList()
            )
        }
    }

    fun toggleInspectorExpanded() {
        _liveState.update { it.copy(isInspectorExpanded = !it.isInspectorExpanded) }
    }

    fun setTrackingMode(mode: TrackingMode) {
        viewModelScope.launch { prefsRepo.setTrackingMode(mode) }
        _liveState.update {
            it.copy(leftWristTrail = emptyList(), rightWristTrail = emptyList())
        }
    }

    fun setSpeedPreset(preset: SpeedPreset) {
        viewModelScope.launch { prefsRepo.setSpeedPreset(preset) }
    }

    fun setArEffect(effect: ArEffectType) {
        viewModelScope.launch { prefsRepo.setArEffect(effect) }
    }

    fun setVirtualBackground(bg: VirtualBackgroundType) {
        viewModelScope.launch { prefsRepo.setVirtualBackground(bg) }
    }

    fun loadCustomBackgroundPhoto(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val bmp = loadScaledOrientedBitmap(uri, maxDim = 1080) ?: return@launch
            withContext(Dispatchers.Main) {
                _liveState.update { it.copy(customBackgroundBitmap = bmp) }
                setVirtualBackground(VirtualBackgroundType.CUSTOM_PHOTO)
            }
        }
    }

    fun toggleGestureControl() {
        val next = !preferences.value.gestureControlEnabled
        gestureArController.reset()
        viewModelScope.launch { prefsRepo.setGestureControlEnabled(next) }
        if (next) {
            showGestureBanner("Ishora boshqaruvi yoqildi (V / 5 / 1 / Musht)")
        }
    }

    fun setProUnlocked(unlocked: Boolean) {
        viewModelScope.launch { prefsRepo.setProUnlocked(unlocked) }
    }

    fun openProSheet() {
        _liveState.update { it.copy(isProSheetVisible = true) }
    }

    fun dismissProSheet() {
        _liveState.update { it.copy(isProSheetVisible = false) }
    }

    fun toggleShowAngles() {
        val next = !preferences.value.showAngleLabels
        viewModelScope.launch { prefsRepo.setShowAngles(next) }
    }

    fun toggleShowTrail() {
        val next = !preferences.value.showMotionTrail
        viewModelScope.launch { prefsRepo.setShowTrail(next) }
    }

    fun toggleShowFaceMesh() {
        val next = !preferences.value.showFaceMesh
        viewModelScope.launch { prefsRepo.setShowFaceMesh(next) }
    }

    // --- Live Photo Puppet Controls ---
    fun loadLivePuppetPhoto(uri: Uri) {
        _liveState.update { it.copy(isPreparingPuppet = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bitmap = loadScaledOrientedBitmap(uri, maxDim = 960)
                    ?: throw IllegalStateException("Rasmni o'qib bo'lmadi.")
                val res = imageEngine.analyzeStaticBitmap(
                    bitmap = bitmap,
                    mode = TrackingMode.HOLISTIC,
                    preset = SpeedPreset.ACCURATE
                )
                liveWarper.resetSmoothing()
                val model = liveWarper.buildTargetModel(bitmap, res)
                withContext(Dispatchers.Main) {
                    _liveState.update {
                        it.copy(
                            puppetTarget = model,
                            livePuppetSignal = MotionDriveSignal(),
                            isPreparingPuppet = false
                        )
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _liveState.update { it.copy(isPreparingPuppet = false) }
                }
            }
        }
    }

    fun loadPresetLivePuppet(preset: PresetAvatar) {
        _liveState.update { it.copy(isPreparingPuppet = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bitmap = decodePresetAvatarBitmap(preset)
                    ?: throw IllegalStateException("Avatar rasmini ochib bo'lmadi.")
                val res = imageEngine.analyzeStaticBitmap(
                    bitmap = bitmap,
                    mode = TrackingMode.HOLISTIC,
                    preset = SpeedPreset.ACCURATE
                )
                liveWarper.resetSmoothing()
                val model = liveWarper.buildTargetModel(bitmap, res)
                withContext(Dispatchers.Main) {
                    _liveState.update {
                        it.copy(
                            puppetTarget = model,
                            livePuppetSignal = MotionDriveSignal(),
                            isPreparingPuppet = false
                        )
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    _liveState.update { it.copy(isPreparingPuppet = false) }
                }
            }
        }
    }

    fun clearLivePuppet() {
        liveWarper.resetSmoothing()
        _liveState.update {
            it.copy(
                puppetTarget = null,
                isPuppetFullScreen = false,
                livePuppetSignal = MotionDriveSignal()
            )
        }
    }

    fun togglePuppetFullScreen() {
        _liveState.update { it.copy(isPuppetFullScreen = !it.isPuppetFullScreen) }
    }

    fun setRecordingMp4(recording: Boolean) {
        _liveState.update { it.copy(isRecordingMp4 = recording) }
    }

    fun onLiveRecordingCompleted(result: ExportedVideoResult?) {
        if (result != null) {
            recordExportedClip(
                exported = result,
                sourceType = "Kamera REC",
                isWatermarkFree = preferences.value.isProUnlocked
            )
        }
        _liveState.update {
            if (result != null) {
                it.copy(
                    isRecordingMp4 = false,
                    lastRecordedVideo = result,
                    recordedVideoToastCounter = it.recordedVideoToastCounter + 1
                )
            } else {
                it.copy(isRecordingMp4 = false)
            }
        }
    }

    // --- Video + Photo Studio Controls ---
    fun selectTransferTargetPhoto(uri: Uri) {
        _transferState.update {
            it.copy(isPreparingTarget = true, jobState = TransferJobState.Idle)
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bitmap = loadScaledOrientedBitmap(uri, maxDim = 960)
                    ?: throw IllegalStateException("Rasmni ochib bo'lmadi.")
                val result = imageEngine.analyzeStaticBitmap(
                    bitmap = bitmap,
                    mode = TrackingMode.HOLISTIC,
                    preset = SpeedPreset.ACCURATE,
                    enableSegmentation = true,
                    erodeForegroundEdges = true
                )
                val warper = MotionPuppetWarper()
                val model = warper.buildTargetModel(bitmap, result)
                withContext(Dispatchers.Main) {
                    _transferState.update {
                        it.copy(
                            targetBitmap = bitmap,
                            targetModel = model,
                            targetLandmarksCount = result.totalLandmarksCount,
                            isPreparingTarget = false
                        )
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _transferState.update {
                        it.copy(
                            isPreparingTarget = false,
                            jobState = TransferJobState.Error(
                                e.localizedMessage ?: "Rasm tahlilida xatolik."
                            )
                        )
                    }
                }
            }
        }
    }

    fun selectPresetTransferPhoto(preset: PresetAvatar) {
        _transferState.update {
            it.copy(isPreparingTarget = true, jobState = TransferJobState.Idle)
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bitmap = decodePresetAvatarBitmap(preset)
                    ?: throw IllegalStateException("Avatar rasmini ochib bo'lmadi.")
                val result = imageEngine.analyzeStaticBitmap(
                    bitmap = bitmap,
                    mode = TrackingMode.HOLISTIC,
                    preset = SpeedPreset.ACCURATE,
                    enableSegmentation = true,
                    erodeForegroundEdges = true
                )
                val warper = MotionPuppetWarper()
                val model = warper.buildTargetModel(bitmap, result)
                withContext(Dispatchers.Main) {
                    _transferState.update {
                        it.copy(
                            targetBitmap = bitmap,
                            targetModel = model,
                            targetLandmarksCount = result.totalLandmarksCount,
                            isPreparingTarget = false
                        )
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _transferState.update {
                        it.copy(
                            isPreparingTarget = false,
                            jobState = TransferJobState.Error(
                                e.localizedMessage ?: "Avatar tahlilida xatolik."
                            )
                        )
                    }
                }
            }
        }
    }

    fun selectTransferDrivingVideo(uri: Uri) {
        val displayName = resolveDisplayName(uri) ?: "Tanlangan video"
        _transferState.update {
            it.copy(
                drivingVideoUri = uri,
                drivingVideoName = displayName,
                jobState = TransferJobState.Idle
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val dur = mp4Exporter.readVideoDurationMs(uri)
            withContext(Dispatchers.Main) {
                _transferState.update { cur ->
                    if (cur.drivingVideoUri == uri) {
                        cur.copy(
                            videoDurationMs = dur,
                            trimStartMs = 0L,
                            trimEndMs = dur.coerceAtMost(15_000L)
                        )
                    } else cur
                }
            }
        }
    }

    fun setVideoTrimRange(startMs: Long, endMs: Long) {
        val dur = _transferState.value.videoDurationMs.coerceAtLeast(1_000L)
        val clampedStart = startMs.coerceIn(0L, (dur - 500L).coerceAtLeast(0L))
        val clampedEnd = endMs.coerceIn(clampedStart + 500L, minOf(dur, clampedStart + 15_000L))
        _transferState.update {
            it.copy(trimStartMs = clampedStart, trimEndMs = clampedEnd)
        }
    }

    fun setTransferArEffect(effect: ArEffectType) {
        _transferState.update { it.copy(selectedArEffect = effect) }
    }

    fun setTransferTemplate(template: ReelsTemplate) {
        _transferState.update { it.copy(selectedTemplate = template) }
    }

    fun toggleTransferPipSource() {
        _transferState.update { it.copy(includePipSource = !it.includePipSource) }
    }

    fun togglePreserveAudio() {
        _transferState.update { it.copy(preserveAudio = !it.preserveAudio) }
    }

    fun setTransferReplaceMode(mode: ActorReplaceMode) {
        _transferState.update { it.copy(replaceMode = mode) }
    }

    fun setCinemaCameraEffect(fx: CinemaCameraEffect) {
        _transferState.update { it.copy(cameraFx = fx) }
    }

    fun setFilmLutFilter(lut: FilmLutFilter) {
        _transferState.update { it.copy(filmLut = lut) }
    }

    fun setVoiceFilterEffect(voice: VoiceFilterEffect) {
        _transferState.update { it.copy(voiceFx = voice) }
    }

    fun toggleMotionBlurTrail() {
        _transferState.update { it.copy(motionBlurTrail = !it.motionBlurTrail) }
    }

    fun toggleExport1080p() {
        _transferState.update { it.copy(export1080p = !it.export1080p) }
    }

    fun applyCloudPreset(preset: StudioPresetDoc) {
        _transferState.update {
            it.copy(
                replaceMode = preset.replaceModeEnum(),
                cameraFx = preset.cameraFxEnum(),
                filmLut = preset.filmLutEnum(),
                voiceFx = preset.voiceFxEnum(),
                selectedArEffect = preset.arEffectEnum(),
                selectedTemplate = preset.templateEnum(),
                motionBlurTrail = preset.motionBlurTrail,
                export1080p = preset.export1080p
            )
        }
    }

    fun togglePreserveVideoBackground() {
        _transferState.update { it.copy(preserveVideoBackground = !it.preserveVideoBackground) }
    }

    fun toggleTransferToneMatch() {
        _transferState.update { it.copy(enableToneMatch = !it.enableToneMatch) }
    }

    fun startVideoMotionTransfer() {
        val state = _transferState.value
        val targetBitmap = state.targetBitmap ?: return
        val targetModel = state.targetModel ?: return
        val videoUri = state.drivingVideoUri ?: return
        val curPrefs = preferences.value

        transferJob?.cancel()
        _transferState.update {
            it.copy(
                jobState = TransferJobState.Rendering(
                    progress = 0.01f,
                    stageLabel = "Tayyorlanmoqda...",
                    previewFrame = null
                )
            )
        }

        transferJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val exported = mp4Exporter.exportVideoMotionTransfer(
                    targetBitmap = targetBitmap,
                    targetModel = targetModel,
                    drivingVideoUri = videoUri,
                    trackingMode = TrackingMode.HOLISTIC,
                    speedPreset = curPrefs.speedPreset,
                    arEffect = state.selectedArEffect,
                    template = state.selectedTemplate,
                    replaceMode = state.replaceMode,
                    cameraFx = state.cameraFx,
                    filmLut = state.filmLut,
                    voiceFx = state.voiceFx,
                    motionBlurTrail = state.motionBlurTrail,
                    export1080p = state.export1080p,
                    trimStartMs = state.trimStartMs,
                    trimEndMs = state.trimEndMs,
                    preserveVideoBackground = state.preserveVideoBackground,
                    enableToneMatch = state.enableToneMatch,
                    includePipSource = state.includePipSource,
                    preserveAudio = state.preserveAudio,
                    includeWatermark = !curPrefs.isProUnlocked,
                    onProgress = { progress, stageLabel, previewBmp ->
                        _transferState.update { cur ->
                            cur.copy(
                                jobState = TransferJobState.Rendering(
                                    progress = progress,
                                    stageLabel = stageLabel,
                                    previewFrame = previewBmp ?: (cur.jobState as? TransferJobState.Rendering)?.previewFrame
                                )
                            )
                        }
                    }
                )
                recordExportedClip(
                    exported = exported,
                    sourceType = "Video+Rasm",
                    isWatermarkFree = curPrefs.isProUnlocked
                )
                withContext(Dispatchers.Main) {
                    _transferState.update {
                        it.copy(jobState = TransferJobState.Completed(exported))
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    withContext(Dispatchers.Main) {
                        _transferState.update { it.copy(jobState = TransferJobState.Idle) }
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        _transferState.update {
                            it.copy(
                                jobState = TransferJobState.Error(
                                    e.localizedMessage ?: "MP4 yaratishda xatolik yuz berdi."
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    fun cancelVideoMotionTransfer() {
        transferJob?.cancel()
        transferJob = null
        _transferState.update { it.copy(jobState = TransferJobState.Idle) }
    }

    // --- Snapshots & Static Photo Inspector ---
    fun saveLiveSnapshot() {
        val res = _liveState.value.latestResult ?: return
        val mode = preferences.value.trackingMode
        saveResultSnapshot(res, source = "Kamera", modeLabel = mode.label)
        _liveState.update { it.copy(savedToastCounter = it.savedToastCounter + 1) }
    }

    fun savePhotoSnapshot() {
        val current = _photoState.value as? PhotoAnalysisUiState.Success ?: return
        saveResultSnapshot(current.result, source = "Rasm", modeLabel = current.mode.label)
        _liveState.update { it.copy(savedToastCounter = it.savedToastCounter + 1) }
    }

    private fun saveResultSnapshot(
        result: HolisticFrameResult,
        source: String,
        modeLabel: String
    ) {
        val leftHand = result.hands.firstOrNull { it.handedness == "Left" }
        val rightHand = result.hands.firstOrNull { it.handedness == "Right" }
        val posture = result.bodyPosture

        val entity = AnalysisSnapshotEntity(
            timestampMs = System.currentTimeMillis(),
            source = source,
            trackingModeLabel = modeLabel,
            totalLandmarks = result.totalLandmarksCount,
            bodyPosture = posture?.postureName ?: "Tana aniqlanmadi",
            symmetryScore = posture?.symmetryScore ?: 0,
            spineTiltDeg = posture?.spineTiltDegrees ?: 0f,
            motionState = posture?.motionState ?: if (source == "Rasm") "Statik rasm" else "Aniqlanmadi",
            motionIntensity = posture?.motionIntensity ?: 0f,
            leftHandShape = leftHand?.shape?.gestureName ?: "Aniqlanmadi",
            rightHandShape = rightHand?.shape?.gestureName ?: "Aniqlanmadi",
            leftElbowDeg = posture?.leftElbowAngle,
            rightElbowDeg = posture?.rightElbowAngle,
            leftKneeDeg = posture?.leftKneeAngle,
            rightKneeDeg = posture?.rightKneeAngle,
            faceExpression = result.face?.expressionLabel
        )
        viewModelScope.launch(Dispatchers.IO) {
            snapshotDao.insert(entity)
        }
    }

    fun analyzePhotoUri(uri: Uri, mode: TrackingMode = TrackingMode.HOLISTIC) {
        _photoState.value = PhotoAnalysisUiState.Loading
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bitmap = loadScaledOrientedBitmap(uri)
                    ?: throw IllegalStateException("Rasmni o'qib bo'lmadi.")
                val result = imageEngine.analyzeStaticBitmap(bitmap, mode, SpeedPreset.ACCURATE)
                withContext(Dispatchers.Main) {
                    _photoState.value = PhotoAnalysisUiState.Success(
                        bitmap = bitmap,
                        result = result,
                        mode = mode
                    )
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _photoState.value = PhotoAnalysisUiState.Error(
                        e.localizedMessage ?: "Rasm tahlilida xatolik yuz berdi."
                    )
                }
            }
        }
    }

    fun reanalyzeCurrentPhoto(mode: TrackingMode) {
        val current = _photoState.value as? PhotoAnalysisUiState.Success ?: return
        _photoState.value = PhotoAnalysisUiState.Loading
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = imageEngine.analyzeStaticBitmap(current.bitmap, mode, SpeedPreset.ACCURATE)
                withContext(Dispatchers.Main) {
                    _photoState.value = PhotoAnalysisUiState.Success(
                        bitmap = current.bitmap,
                        result = result,
                        mode = mode
                    )
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _photoState.value = PhotoAnalysisUiState.Error(
                        e.localizedMessage ?: "Qayta tahlilda xatolik yuz berdi."
                    )
                }
            }
        }
    }

    fun deleteSnapshot(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            snapshotDao.deleteById(id)
        }
    }

    fun clearAllSnapshots() {
        viewModelScope.launch(Dispatchers.IO) {
            snapshotDao.deleteAll()
        }
    }

    private fun recordExportedClip(
        exported: ExportedVideoResult,
        sourceType: String,
        isWatermarkFree: Boolean
    ) {
        val clip = ExportedClipEntity(
            timestampMs = System.currentTimeMillis(),
            fileName = exported.fileName,
            uriString = exported.uri.toString(),
            sourceType = sourceType,
            width = exported.width,
            height = exported.height,
            frameCount = exported.frameCount,
            hasAudio = exported.hasAudio,
            isWatermarkFree = isWatermarkFree
        )
        viewModelScope.launch(Dispatchers.IO) {
            exportedClipDao.insert(clip)
        }
    }

    fun deleteExportedClip(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            exportedClipDao.deleteById(id)
        }
    }

    fun clearAllExportedClips() {
        viewModelScope.launch(Dispatchers.IO) {
            exportedClipDao.deleteAll()
        }
    }

    private fun decodePresetAvatarBitmap(preset: PresetAvatar, maxDim: Int = 960): Bitmap? {
        val res = getApplication<Application>().resources
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeResource(res, preset.drawableRes(), opts) ?: return null
        val largest = max(raw.width, raw.height)
        if (largest <= maxDim) return raw
        val scale = maxDim.toFloat() / largest.toFloat()
        val dstW = (raw.width * scale).roundToInt().coerceAtLeast(1)
        val dstH = (raw.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(raw, dstW, dstH, true).also {
            if (it !== raw) raw.recycle()
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        val resolver = getApplication<Application>().contentResolver
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun loadScaledOrientedBitmap(uri: Uri, maxDim: Int = 1280): Bitmap? {
        val resolver = getApplication<Application>().contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        var sampleSize = 1
        val largest = max(boundsOpts.outWidth, boundsOpts.outHeight)
        while (largest / sampleSize > maxDim) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val orientation = resolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        }
        return if (!matrix.isIdentity) {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
    }

    override fun onCleared() {
        super.onCleared()
        transferJob?.cancel()
        bannerClearJob?.cancel()
        imageEngine.close()
    }
}
