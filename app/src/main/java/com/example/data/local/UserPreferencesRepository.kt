package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.TrackingMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "motionscan_prefs")

data class OverlayPreferences(
    val trackingMode: TrackingMode = TrackingMode.HOLISTIC,
    val showAngleLabels: Boolean = true,
    val showMotionTrail: Boolean = true,
    val showFaceMesh: Boolean = true
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val TRACKING_MODE = stringPreferencesKey("tracking_mode")
        val SHOW_ANGLES = booleanPreferencesKey("show_angles")
        val SHOW_TRAIL = booleanPreferencesKey("show_trail")
        val SHOW_FACE_MESH = booleanPreferencesKey("show_face_mesh")
    }

    val preferencesFlow: Flow<OverlayPreferences> = context.dataStore.data.map { prefs ->
        val modeName = prefs[Keys.TRACKING_MODE] ?: TrackingMode.HOLISTIC.name
        val mode = runCatching { TrackingMode.valueOf(modeName) }.getOrDefault(TrackingMode.HOLISTIC)
        OverlayPreferences(
            trackingMode = mode,
            showAngleLabels = prefs[Keys.SHOW_ANGLES] ?: true,
            showMotionTrail = prefs[Keys.SHOW_TRAIL] ?: true,
            showFaceMesh = prefs[Keys.SHOW_FACE_MESH] ?: true
        )
    }

    suspend fun setTrackingMode(mode: TrackingMode) {
        context.dataStore.edit { it[Keys.TRACKING_MODE] = mode.name }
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
