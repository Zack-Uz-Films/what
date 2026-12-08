package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AnalysisSnapshotEntity
import com.example.data.local.MotionScanDatabase
import com.example.data.local.OverlayPreferences
import com.example.data.local.UserPreferencesRepository
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.MotionTrailPoint
import com.example.domain.model.TrackingMode
import com.example.ml.HolisticVisionEngine
import com.google.mediapipe.tasks.vision.core.RunningMode
import kotlinx.coroutines.Dispatchers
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

data class LiveCameraUiState(
    val latestResult: HolisticFrameResult? = null,
    val fps: Int = 0,
    val isFrontCamera: Boolean = true,
    val isInspectorExpanded: Boolean = false,
    val rightWristTrail: List<MotionTrailPoint> = emptyList(),
    val leftWristTrail: List<MotionTrailPoint> = emptyList(),
    val savedToastCounter: Int = 0
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val database = MotionScanDatabase.getInstance(application)
    private val snapshotDao = database.snapshotDao()
    private val prefsRepo = UserPreferencesRepository(application)

    private val imageEngine by lazy {
        HolisticVisionEngine(application.applicationContext, RunningMode.IMAGE)
    }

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

    private val _liveState = MutableStateFlow(LiveCameraUiState())
    val liveState: StateFlow<LiveCameraUiState> = _liveState.asStateFlow()

    private val _photoState = MutableStateFlow<PhotoAnalysisUiState>(PhotoAnalysisUiState.Empty)
    val photoState: StateFlow<PhotoAnalysisUiState> = _photoState.asStateFlow()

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
                rightWristTrail = nextRightTrail
            )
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
        viewModelScope.launch {
            prefsRepo.setTrackingMode(mode)
        }
        _liveState.update {
            it.copy(leftWristTrail = emptyList(), rightWristTrail = emptyList())
        }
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
                val result = imageEngine.analyzeStaticBitmap(bitmap, mode)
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
                val result = imageEngine.analyzeStaticBitmap(current.bitmap, mode)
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

    private fun loadScaledOrientedBitmap(uri: Uri): Bitmap? {
        val resolver = getApplication<Application>().contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val maxDim = 1280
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
        imageEngine.close()
    }
}
