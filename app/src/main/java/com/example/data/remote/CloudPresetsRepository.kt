package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.domain.model.ActorReplaceMode
import com.example.domain.model.ArEffectType
import com.example.domain.model.CinemaCameraEffect
import com.example.domain.model.FilmLutFilter
import com.example.domain.model.ReelsTemplate
import com.example.domain.model.VoiceFilterEffect
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CloudPresetsRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Bulutli funksiyalar uchun Google bilan kiring.")
    }

    suspend fun syncSignedInUserProfile(displayName: String?, photoUrl: String?): Result<Unit> {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Foydalanuvchi tizimga kirmagan."))
        }
        val docRef = db.collection("users").document(uid)
        val safeName = (displayName?.trim()?.take(60)).orEmpty().ifBlank { "Creator" }
        val safePhoto = photoUrl?.trim()?.takeIf { it.isNotEmpty() && it.length <= 500 }

        return try {
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val createMap = linkedMapOf<String, Any?>(
                    "userId" to uid,
                    "displayName" to safeName,
                    "photoUrl" to safePhoto,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(createMap).await()
            } else {
                val updateMap = linkedMapOf<String, Any?>(
                    "displayName" to safeName,
                    "photoUrl" to safePhoto,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.update(updateMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    fun observeUserPresets(): Flow<List<StudioPresetDoc>> = flow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$uid/studio_presets"
        emitAll(
            db.collection("users")
                .document(uid)
                .collection("studio_presets")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        StudioPresetDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeTrendTemplates(): Flow<List<TrendTemplateDoc>> = flow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            emit(DefaultTrendCatalog.curatedTrends)
            return@flow
        }
        val path = "trend_templates"
        emitAll(
            db.collection("trend_templates")
                .whereEqualTo("visibility", "PUBLIC")
                .snapshots()
                .map { snapshot ->
                    val remote = snapshot.toObjects(
                        TrendTemplateDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.sortOrder }
                    if (remote.isNotEmpty()) remote else DefaultTrendCatalog.curatedTrends
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    emit(DefaultTrendCatalog.curatedTrends)
                }
        )
    }

    suspend fun saveStudioPreset(
        title: String,
        subtitle: String?,
        replaceMode: ActorReplaceMode,
        cameraFx: CinemaCameraEffect,
        filmLut: FilmLutFilter,
        voiceFx: VoiceFilterEffect,
        arEffect: ArEffectType,
        templateMode: ReelsTemplate,
        motionBlurTrail: Boolean,
        export1080p: Boolean
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/studio_presets"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(60)
            require(cleanTitle.length >= 2) { "Retsept nomi kamida 2 ta belgi bo'lishi kerak." }
            val cleanSubtitle = subtitle?.trim()?.take(140)?.takeIf { it.isNotEmpty() }

            val docRef = db.collection("users")
                .document(uid)
                .collection("studio_presets")
                .document()
            docPath = docRef.path

            val payload = linkedMapOf<String, Any?>(
                "userId" to uid,
                "title" to cleanTitle,
                "subtitle" to cleanSubtitle,
                "replaceMode" to replaceMode.name,
                "cameraFx" to cameraFx.name,
                "filmLut" to filmLut.name,
                "voiceFx" to voiceFx.name,
                "arEffect" to arEffect.name,
                "templateMode" to templateMode.name,
                "motionBlurTrail" to motionBlurTrail,
                "export1080p" to export1080p,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteStudioPreset(presetId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/studio_presets/$presetId"
        return try {
            val uid = requireUserId()
            require(presetId.isNotBlank()) { "Preset ID bo'sh bo'lmasligi kerak." }
            val docRef = db.collection("users")
                .document(uid)
                .collection("studio_presets")
                .document(presetId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
