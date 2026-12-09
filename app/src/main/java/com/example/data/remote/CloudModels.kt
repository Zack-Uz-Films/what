package com.example.data.remote

import androidx.annotation.Keep
import com.example.domain.model.ActorReplaceMode
import com.example.domain.model.ArEffectType
import com.example.domain.model.CinemaCameraEffect
import com.example.domain.model.FilmLutFilter
import com.example.domain.model.ReelsTemplate
import com.example.domain.model.VoiceFilterEffect
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class StudioPresetDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val replaceMode: String = ActorReplaceMode.AUTO.name,
    val cameraFx: String = CinemaCameraEffect.NONE.name,
    val filmLut: String = FilmLutFilter.NONE.name,
    val voiceFx: String = VoiceFilterEffect.NONE.name,
    val arEffect: String = ArEffectType.NONE.name,
    val templateMode: String = ReelsTemplate.REELS_9_16.name,
    val motionBlurTrail: Boolean = false,
    val export1080p: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun replaceModeEnum(): ActorReplaceMode =
        enumValues<ActorReplaceMode>().firstOrNull { it.name == replaceMode } ?: ActorReplaceMode.AUTO

    fun cameraFxEnum(): CinemaCameraEffect =
        enumValues<CinemaCameraEffect>().firstOrNull { it.name == cameraFx } ?: CinemaCameraEffect.NONE

    fun filmLutEnum(): FilmLutFilter =
        enumValues<FilmLutFilter>().firstOrNull { it.name == filmLut } ?: FilmLutFilter.NONE

    fun voiceFxEnum(): VoiceFilterEffect =
        enumValues<VoiceFilterEffect>().firstOrNull { it.name == voiceFx } ?: VoiceFilterEffect.NONE

    fun arEffectEnum(): ArEffectType =
        enumValues<ArEffectType>().firstOrNull { it.name == arEffect } ?: ArEffectType.NONE

    fun templateEnum(): ReelsTemplate =
        enumValues<ReelsTemplate>().firstOrNull { it.name == templateMode } ?: ReelsTemplate.REELS_9_16
}

@Keep
@IgnoreExtraProperties
data class TrendTemplateDoc(
    @DocumentId val id: String = "",
    val visibility: String = "PUBLIC",
    val title: String = "",
    val badge: String = "",
    val description: String = "",
    val replaceMode: String = ActorReplaceMode.AUTO.name,
    val cameraFx: String = CinemaCameraEffect.NONE.name,
    val filmLut: String = FilmLutFilter.NONE.name,
    val voiceFx: String = VoiceFilterEffect.NONE.name,
    val arEffect: String = ArEffectType.NONE.name,
    val templateMode: String = ReelsTemplate.REELS_9_16.name,
    val motionBlurTrail: Boolean = false,
    val sortOrder: Long = 0L
) {
    fun toStudioPresetPreview(): StudioPresetDoc = StudioPresetDoc(
        id = id,
        title = title,
        subtitle = badge,
        replaceMode = replaceMode,
        cameraFx = cameraFx,
        filmLut = filmLut,
        voiceFx = voiceFx,
        arEffect = arEffect,
        templateMode = templateMode,
        motionBlurTrail = motionBlurTrail,
        export1080p = false
    )
}

object DefaultTrendCatalog {
    val curatedTrends: List<TrendTemplateDoc> = listOf(
        TrendTemplateDoc(
            id = "trend_cyber_cinema",
            visibility = "PUBLIC",
            title = "Kiberpunk Kino",
            badge = "TREND #1",
            description = "Kiberpunk LUT + Handheld + Deep Bass",
            replaceMode = ActorReplaceMode.AUTO.name,
            cameraFx = CinemaCameraEffect.HANDHELD.name,
            filmLut = FilmLutFilter.CYBERPUNK.name,
            voiceFx = VoiceFilterEffect.DEEP_BASS.name,
            arEffect = ArEffectType.LASER_BEAMS.name,
            templateMode = ReelsTemplate.REELS_9_16.name,
            motionBlurTrail = true,
            sortOrder = 1L
        ),
        TrendTemplateDoc(
            id = "trend_crash_trailer",
            visibility = "PUBLIC",
            title = "Crash Treyler",
            badge = "VIRAL",
            description = "Crash Zoom + Teal & Orange + Motion Blur",
            replaceMode = ActorReplaceMode.FULL_PERSON.name,
            cameraFx = CinemaCameraEffect.CRASH_ZOOM.name,
            filmLut = FilmLutFilter.TEAL_ORANGE.name,
            voiceFx = VoiceFilterEffect.ECHO.name,
            arEffect = ArEffectType.NONE.name,
            templateMode = ReelsTemplate.REELS_9_16.name,
            motionBlurTrail = true,
            sortOrder = 2L
        ),
        TrendTemplateDoc(
            id = "trend_before_after",
            visibility = "PUBLIC",
            title = "Before / After",
            badge = "REELS",
            description = "Pardali solishtirish + Retro VHS + Orbit",
            replaceMode = ActorReplaceMode.HEAD_FACE_SWAP.name,
            cameraFx = CinemaCameraEffect.ORBIT_SWAY.name,
            filmLut = FilmLutFilter.RETRO_VHS.name,
            voiceFx = VoiceFilterEffect.NONE.name,
            arEffect = ArEffectType.ANIME_SPARKLE.name,
            templateMode = ReelsTemplate.BEFORE_AFTER_WIPE.name,
            motionBlurTrail = false,
            sortOrder = 3L
        ),
        TrendTemplateDoc(
            id = "trend_noir_droid",
            visibility = "PUBLIC",
            title = "Noir Droid",
            badge = "PRO FX",
            description = "Noir Oq-Qora + Robot ovoz + Toj",
            replaceMode = ActorReplaceMode.HEAD_FACE_SWAP.name,
            cameraFx = CinemaCameraEffect.HANDHELD.name,
            filmLut = FilmLutFilter.NOIR.name,
            voiceFx = VoiceFilterEffect.ROBOT.name,
            arEffect = ArEffectType.NEON_CROWN_WINGS.name,
            templateMode = ReelsTemplate.REELS_9_16.name,
            motionBlurTrail = false,
            sortOrder = 4L
        )
    )
}
