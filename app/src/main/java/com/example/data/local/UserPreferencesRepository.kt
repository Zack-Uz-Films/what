package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ArEffectType
import com.example.domain.model.SpeedPreset
import com.example.domain.model.TrackingMode
import com.example.domain.model.VirtualBackgroundType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "motionscan_prefs")

data class OverlayPreferences(
    val trackingMode: TrackingMode = TrackingMode.HOLISTIC,
    val speedPreset: SpeedPreset = SpeedPreset.FAST,
    val arEffect: ArEffectType = ArEffectType.NONE,
    val virtualBackground: VirtualBackgroundType = VirtualBackgroundType.NONE,
    val gestureControlEnabled: Boolean = false,
    val isProUnlocked: Boolean = false,
    val showAngleLabels: Boolean = true,
    val showMotionTrail: Boolean = true,
    val showFaceMesh: Boolean = true
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val TRACKING_MODE = stringPreferencesKey("tracking_mode")
        val SPEED_PRESET = stringPreferencesKey("speed_preset")
        val AR_EFFECT = stringPreferencesKey("ar_effect")
        val VIRTUAL_BG = stringPreferencesKey("virtual_bg")
        val GESTURE_CONTROL = booleanPreferencesKey("gesture_control")
        val IS_PRO = booleanPreferencesKey("is_pro_unlocked")
        val SHOW_ANGLES = booleanPreferencesKey("show_angles")
        val SHOW_TRAIL = booleanPreferencesKey("show_trail")
        val SHOW_FACE_MESH = booleanPreferencesKey("show_face_mesh")
    }

    val preferencesFlow: Flow<OverlayPreferences> = context.dataStore.data.map { prefs ->
        val mode = runCatching {
            TrackingMode.valueOf(prefs[Keys.TRACKING_MODE] ?: TrackingMode.HOLISTIC.name)
        }.getOrDefault(TrackingMode.HOLISTIC)

        val speed = runCatching {
            SpeedPreset.valueOf(prefs[Keys.SPEED_PRESET] ?: SpeedPreset.FAST.name)
        }.getOrDefault(SpeedPreset.FAST)

        val effect = runCatching {
            ArEffectType.valueOf(prefs[Keys.AR_EFFECT] ?: ArEffectType.NONE.name)
        }.getOrDefault(ArEffectType.NONE)

        val vbg = runCatching {
            VirtualBackgroundType.valueOf(prefs[Keys.VIRTUAL_BG] ?: VirtualBackgroundType.NONE.name)
        }.getOrDefault(VirtualBackgroundType.NONE)

        OverlayPreferences(
            trackingMode = mode,
            speedPreset = speed,
            arEffect = effect,
            virtualBackground = vbg,
            gestureControlEnabled = prefs[Keys.GESTURE_CONTROL] ?: false,
            isProUnlocked = prefs[Keys.IS_PRO] ?: false,
            showAngleLabels = prefs[Keys.SHOW_ANGLES] ?: true,
            showMotionTrail = prefs[Keys.SHOW_TRAIL] ?: true,
            showFaceMesh = prefs[Keys.SHOW_FACE_MESH] ?: true
        )
    }

    suspend fun setTrackingMode(mode: TrackingMode) {
        context.dataStore.edit { it[Keys.TRACKING_MODE] = mode.name }
    }

    suspend fun setSpeedPreset(preset: SpeedPreset) {
        context.dataStore.edit { it[Keys.SPEED_PRESET] = preset.name }
    }

    suspend fun setArEffect(effect: ArEffectType) {
        context.dataStore.edit { it[Keys.AR_EFFECT] = effect.name }
    }

    suspend fun setVirtualBackground(bg: VirtualBackgroundType) {
        context.dataStore.edit { it[Keys.VIRTUAL_BG] = bg.name }
    }

    suspend fun setGestureControlEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.GESTURE_CONTROL] = enabled }
    }

    suspend fun setProUnlocked(unlocked: Boolean) {
        context.dataStore.edit { it[Keys.IS_PRO] = unlocked }
    }

    suspend fun setShowAngles(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_ANGLES] = enabled }
    }

    suspend fun setShowTrail(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_TRAIL] = enabled }
    }

    suspend fun setShowFaceMesh(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_FACE_MESH] = enabled }
    }
}
