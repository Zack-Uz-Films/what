package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.remote.CloudPresetsRepository
import com.example.data.remote.DefaultTrendCatalog
import com.example.data.remote.StudioPresetDoc
import com.example.data.remote.TrendTemplateDoc
import com.example.domain.model.ActorReplaceMode
import com.example.domain.model.ArEffectType
import com.example.domain.model.CinemaCameraEffect
import com.example.domain.model.FilmLutFilter
import com.example.domain.model.ReelsTemplate
import com.example.domain.model.VoiceFilterEffect
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CloudPresetsUiState {
    data object Loading : CloudPresetsUiState
    data class Success(val presets: List<StudioPresetDoc>) : CloudPresetsUiState
    data class Error(val message: String) : CloudPresetsUiState
}

class CloudStudioViewModel(
    private val repository: CloudPresetsRepository,
    val currentUserId: String
) : ViewModel() {

    val userPresetsState: StateFlow<CloudPresetsUiState> = repository.observeUserPresets()
        .map<List<StudioPresetDoc>, CloudPresetsUiState> { CloudPresetsUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            emit(CloudPresetsUiState.Error(root.message ?: "Bulutli retseptlarni yuklashda xatolik."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = CloudPresetsUiState.Loading
        )

    val trendTemplates: StateFlow<List<TrendTemplateDoc>> = repository.observeTrendTemplates()
        .catch { error ->
            if (error is CancellationException && error.cause == null) throw error
            emit(DefaultTrendCatalog.curatedTrends)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = DefaultTrendCatalog.curatedTrends
        )

    private val _isSavingPreset = MutableStateFlow(false)
    val isSavingPreset: StateFlow<Boolean> = _isSavingPreset.asStateFlow()

    fun syncProfile(displayName: String?, photoUrl: String?) {
        viewModelScope.launch {
            repository.syncSignedInUserProfile(displayName, photoUrl)
        }
    }

    fun savePreset(
        title: String,
        subtitle: String?,
        replaceMode: ActorReplaceMode,
        cameraFx: CinemaCameraEffect,
        filmLut: FilmLutFilter,
        voiceFx: VoiceFilterEffect,
        arEffect: ArEffectType,
        templateMode: ReelsTemplate,
        motionBlurTrail: Boolean,
        export1080p: Boolean,
        onResult: (Boolean, String) -> Unit
    ) {
        if (_isSavingPreset.value) return
        _isSavingPreset.value = true
        viewModelScope.launch {
            val res = repository.saveStudioPreset(
                title = title,
                subtitle = subtitle,
                replaceMode = replaceMode,
                cameraFx = cameraFx,
                filmLut = filmLut,
                voiceFx = voiceFx,
                arEffect = arEffect,
                templateMode = templateMode,
                motionBlurTrail = motionBlurTrail,
                export1080p = export1080p
            )
            _isSavingPreset.value = false
            res.fold(
                onSuccess = { onResult(true, "Bulutli retsept saqlandi!") },
                onFailure = { err -> onResult(false, err.localizedMessage ?: "Saqlashda xatolik.") }
            )
        }
    }

    fun deletePreset(presetId: String, onError: (String) -> Unit) {
        viewModelScope.launch {
            repository.deleteStudioPreset(presetId).onFailure { err ->
                onError(err.localizedMessage ?: "O'chirishda xatolik.")
            }
        }
    }
}
