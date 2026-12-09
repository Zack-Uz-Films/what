package com.example.ui.screens

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.remote.DefaultTrendCatalog
import com.example.domain.model.ActorReplaceMode
import com.example.domain.model.ArEffectType
import com.example.domain.model.CinemaCameraEffect
import com.example.domain.model.FilmLutFilter
import com.example.domain.model.PresetAvatar
import com.example.domain.model.ReelsTemplate
import com.example.domain.model.SpeedPreset
import com.example.domain.model.VoiceFilterEffect
import com.example.ui.CloudPresetsUiState
import com.example.ui.CloudStudioViewModel
import com.example.ui.MainViewModel
import com.example.ui.TransferJobState
import com.example.ui.components.CloudTrendsAndPresetsSection
import com.example.ui.components.ProUpgradeSheet
import com.example.ui.components.SaveCloudPresetDialog
import com.example.ui.components.VideoTrimmerCard
import com.example.ui.drawableRes
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun VideoTransferScreen(
    viewModel: MainViewModel,
    cloudViewModel: CloudStudioViewModel? = null,
    onSignOut: (() -> Unit)? = null,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.transferState.collectAsStateWithLifecycle()
    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    val trends = if (cloudViewModel != null) {
        cloudViewModel.trendTemplates.collectAsStateWithLifecycle().value
    } else {
        DefaultTrendCatalog.curatedTrends
    }
    val userPresetsState = if (cloudViewModel != null) {
        cloudViewModel.userPresetsState.collectAsStateWithLifecycle().value
    } else {
        CloudPresetsUiState.Loading
    }
    val isSavingPreset = if (cloudViewModel != null) {
        cloudViewModel.isSavingPreset.collectAsStateWithLifecycle().value
    } else false
    var showSavePresetDialog by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.selectTransferTargetPhoto(uri)
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.selectTransferDrivingVideo(uri)
        }
    }

    if (liveState.isProSheetVisible) {
        ProUpgradeSheet(
            isProUnlocked = prefs.isProUnlocked,
            onTogglePro = viewModel::setProUnlocked,
            onDismiss = viewModel::dismissProSheet
        )
    }

    if (showSavePresetDialog && cloudViewModel != null) {
        SaveCloudPresetDialog(
            onDismiss = { showSavePresetDialog = false },
            onConfirmSave = { title ->
                showSavePresetDialog = false
                cloudViewModel.savePreset(
                    title = title,
                    subtitle = "${state.cameraFx.label} • ${state.filmLut.label}",
                    replaceMode = state.replaceMode,
                    cameraFx = state.cameraFx,
                    filmLut = state.filmLut,
                    voiceFx = state.voiceFx,
                    arEffect = state.selectedArEffect,
                    templateMode = state.selectedTemplate,
                    motionBlurTrail = state.motionBlurTrail,
                    export1080p = state.export1080p
                ) { _, message ->
                    onShowMessage(message)
                }
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .windowInsetsPadding(WindowInsets.statusBars),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header + PRO Badge + Sign-Out
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.video_studio_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = stringResource(R.string.video_studio_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = if (prefs.isProUnlocked) AmberGold else SlateElevated,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, AmberGold),
                        modifier = Modifier
                            .testTag("transfer_pro_button")
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable { viewModel.openProSheet() }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WorkspacePremium,
                                contentDescription = "MotionScan PRO",
                                tint = if (prefs.isProUnlocked) ObsidianBg else AmberGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (prefs.isProUnlocked) "PRO" else "MAX",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (prefs.isProUnlocked) ObsidianBg else AmberGold
                            )
                        }
                    }

                    if (onSignOut != null) {
                        Surface(
                            color = SlateElevated,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier
                                .testTag("sign_out_button")
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable { onSignOut() }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Logout,
                                contentDescription = "Hisobdan chiqish",
                                tint = TextSecondary,
                                modifier = Modifier.padding(10.dp).size(18.dp)
                            )
                        }
                    }
                }
            }

            // Two-Step Media Pickers: Target Person Photo + Driving Motion Video
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(
                        1.dp,
                        if (state.targetModel != null) EmeraldMint else SlateBorder
                    ),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pick_transfer_photo_card")
                        .minimumInteractiveComponentSize()
                        .clip(MaterialTheme.shapes.large)
                        .clickable(enabled = state.jobState !is TransferJobState.Rendering) {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PersonAdd,
                                contentDescription = null,
                                tint = if (state.targetModel != null) EmeraldMint else ElectricCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            if (state.isPreparingTarget) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = ElectricCyan
                                )
                            } else if (state.targetModel != null) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = EmeraldMint,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = "1. " + stringResource(R.string.pick_target_person),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = when {
                                state.isPreparingTarget -> "Fonsiz ajratilmoqda..."
                                state.targetModel != null -> {
                                    val bodyTag = if (state.targetModel?.hasFullBody == true) "To'liq tana" else "Portret"
                                    "$bodyTag • ${state.targetLandmarksCount} nuqta"
                                }
                                else -> "Shaxs suratini tanlang"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.targetModel != null) EmeraldMint else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(
                        1.dp,
                        if (state.drivingVideoUri != null) ElectricCyan else SlateBorder
                    ),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pick_transfer_video_card")
                        .minimumInteractiveComponentSize()
                        .clip(MaterialTheme.shapes.large)
                        .clickable(enabled = state.jobState !is TransferJobState.Rendering) {
                            videoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        }
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VideoLibrary,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            if (state.drivingVideoUri != null) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = "2. " + stringResource(R.string.pick_driving_video),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = state.drivingVideoName ?: "Harakat videosini tanlang",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.drivingVideoUri != null) ElectricCyan else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 1-Tap Bundled 3D Trend Avatars
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Tezkor 3D Avatarlar (1 bosishda):",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PresetAvatar.entries.forEach { avatar ->
                        Surface(
                            color = SlateCard,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .testTag("preset_transfer_${avatar.name.lowercase()}")
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable(
                                    enabled = !state.isPreparingTarget && state.jobState !is TransferJobState.Rendering
                                ) {
                                    viewModel.selectPresetTransferPhoto(avatar)
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = avatar.drawableRes()),
                                    contentDescription = avatar.label,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = avatar.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Video Trimmer Card (visible once video selected)
            if (state.drivingVideoUri != null) {
                VideoTrimmerCard(
                    videoDurationMs = state.videoDurationMs,
                    trimStartMs = state.trimStartMs,
                    trimEndMs = state.trimEndMs,
                    onRangeChange = viewModel::setVideoTrimRange
                )
            }

            // Cloud Trend Templates & Synced User Studio Presets
            if (cloudViewModel != null) {
                CloudTrendsAndPresetsSection(
                    trends = trends,
                    userPresetsState = userPresetsState,
                    isSavingPreset = isSavingPreset,
                    onApplyTrend = { trend ->
                        viewModel.applyCloudPreset(trend.toStudioPresetPreview())
                        onShowMessage("Trend qo'llandi: ${trend.title}")
                    },
                    onApplyUserPreset = { preset ->
                        viewModel.applyCloudPreset(preset)
                        onShowMessage("Retsept yuklandi: ${preset.title}")
                    },
                    onDeleteUserPreset = { id ->
                        cloudViewModel.deletePreset(id, onShowMessage)
                    },
                    onOpenSaveDialog = { showSavePresetDialog = true }
                )
            }

            // Reels Templates, AR Effects, Audio & Speed Settings
            Surface(
                color = SlateSurface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, SlateBorder)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Shablon va Tezlik",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SpeedPreset.entries.forEach { preset ->
                                val selected = prefs.speedPreset == preset
                                Surface(
                                    color = if (selected) AmberGold else SlateElevated,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .testTag("transfer_speed_${preset.name.lowercase()}")
                                        .clip(RoundedCornerShape(50))
                                        .clickable { viewModel.setSpeedPreset(preset) }
                                ) {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Reels / TikTok 9:16 Template Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ReelsTemplate.entries.forEach { tpl ->
                            val selected = state.selectedTemplate == tpl
                            Surface(
                                color = if (selected) EmeraldMint else SlateElevated,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (selected) EmeraldMint else SlateBorder),
                                modifier = Modifier
                                    .testTag("transfer_tpl_${tpl.name.lowercase()}")
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { viewModel.setTransferTemplate(tpl) }
                            ) {
                                Text(
                                    text = tpl.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    // Actor Replacement Mode Strip (Auto | Full Person | Head+Face Swap)
                    Text(
                        text = "Almashtirish usuli",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ActorReplaceMode.entries.forEach { rMode ->
                            val selected = state.replaceMode == rMode
                            Surface(
                                color = if (selected) AmberGold else SlateElevated,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (selected) AmberGold else SlateBorder),
                                modifier = Modifier
                                    .testTag("replace_mode_${rMode.name.lowercase()}")
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { viewModel.setTransferReplaceMode(rMode) }
                            ) {
                                Text(
                                    text = rMode.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    // AR Filter Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ArEffectType.entries.forEach { effect ->
                            val selected = state.selectedArEffect == effect
                            Surface(
                                color = if (selected) ElectricCyan else SlateElevated,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (selected) ElectricCyan else SlateBorder),
                                modifier = Modifier
                                    .testTag("transfer_ar_${effect.name.lowercase()}")
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { viewModel.setTransferArEffect(effect) }
                            ) {
                                Text(
                                    text = effect.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    // Cinema Camera FX Strip
                    Text(
                        text = "Kino Kamera FX",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CinemaCameraEffect.entries.forEach { cam ->
                            val selected = state.cameraFx == cam
                            Surface(
                                color = if (selected) ElectricCyan else SlateElevated,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (selected) ElectricCyan else SlateBorder),
                                modifier = Modifier
                                    .testTag("camera_fx_${cam.name.lowercase()}")
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { viewModel.setCinemaCameraEffect(cam) }
                            ) {
                                Text(
                                    text = cam.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    // Film Color LUT Strip
                    Text(
                        text = "Kino Rang (LUT)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilmLutFilter.entries.forEach { lut ->
                            val selected = state.filmLut == lut
                            Surface(
                                color = if (selected) AmberGold else SlateElevated,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (selected) AmberGold else SlateBorder),
                                modifier = Modifier
                                    .testTag("film_lut_${lut.name.lowercase()}")
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { viewModel.setFilmLutFilter(lut) }
                            ) {
                                Text(
                                    text = lut.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    // Voice DSP FX Strip (when audio enabled)
                    if (state.preserveAudio) {
                        Text(
                            text = "Cinema Ovoz FX",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VoiceFilterEffect.entries.forEach { vfx ->
                                val selected = state.voiceFx == vfx
                                Surface(
                                    color = if (selected) EmeraldMint else SlateElevated,
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, if (selected) EmeraldMint else SlateBorder),
                                    modifier = Modifier
                                        .testTag("voice_fx_${vfx.name.lowercase()}")
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(50))
                                        .clickable { viewModel.setVoiceFilterEffect(vfx) }
                                ) {
                                    Text(
                                        text = vfx.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Motion Blur Trail & 720x1280 HD Toggles
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Kino Harakat Izi (Motion Blur)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Switch(
                            checked = state.motionBlurTrail,
                            onCheckedChange = { viewModel.toggleMotionBlurTrail() },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = ElectricCyan),
                            modifier = Modifier.testTag("transfer_blur_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Yuqori aniqlik (720×1280 HD Eksport)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Switch(
                            checked = state.export1080p,
                            onCheckedChange = { viewModel.toggleExport1080p() },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = AmberGold),
                            modifier = Modifier.testTag("transfer_hd_switch")
                        )
                    }

                    // Preserve Video Scene Background Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Videoning asl sahna fonini saqlash",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Switch(
                            checked = state.preserveVideoBackground,
                            onCheckedChange = { viewModel.togglePreserveVideoBackground() },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = ElectricCyan),
                            modifier = Modifier.testTag("transfer_scene_bg_switch")
                        )
                    }

                    // Auto Skin/Lighting Tone Match Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Yorug'lik va rangni videoga moslash",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Switch(
                            checked = state.enableToneMatch,
                            onCheckedChange = { viewModel.toggleTransferToneMatch() },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = AmberGold),
                            modifier = Modifier.testTag("transfer_tonematch_switch")
                        )
                    }

                    // Audio Sync Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = EmeraldMint,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Asl video ovozini qo'shish (Audio)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Switch(
                            checked = state.preserveAudio,
                            onCheckedChange = { viewModel.togglePreserveAudio() },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = EmeraldMint),
                            modifier = Modifier.testTag("transfer_audio_switch")
                        )
                    }

                    if (!state.selectedTemplate.splitDuet && !state.selectedTemplate.beforeAfterWipe) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Asl videoni burchakda ko'rsatish (PiP)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            Switch(
                                checked = state.includePipSource,
                                onCheckedChange = { viewModel.toggleTransferPipSource() },
                                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = ElectricCyan),
                                modifier = Modifier.testTag("transfer_pip_switch")
                            )
                        }
                    }

                    // Watermark indicator
                    Text(
                        text = if (prefs.isProUnlocked) {
                            "PRO rejimi: Suv belgisiz toza eksport faol"
                        } else {
                            "Bepul rejim: 'MotionScan • MAX' suv belgisi bilan (PRO da o'chiriladi)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (prefs.isProUnlocked) EmeraldMint else AmberGold
                    )
                }
            }

            // Preview / Rendering Stage
            val stageAspect = if (state.selectedTemplate.aspect916) 9f / 16f else 3f / 4f
            Surface(
                color = SlateCard,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(stageAspect)
            ) {
                when (val job = state.jobState) {
                    is TransferJobState.Completed -> {
                        LoopingMp4Player(
                            uri = job.exported.uri,
                            hasAudio = job.exported.hasAudio,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    is TransferJobState.Rendering -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            val bmp = job.previewFrame ?: state.targetBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Jonlantirilayotgan kadr",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                ObsidianBg.copy(alpha = 0.35f),
                                                ObsidianBg.copy(alpha = 0.85f)
                                            )
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "${(job.progress * 100).roundToInt()}% • ${job.stageLabel}",
                                    style = MonoTelemetryStyle,
                                    color = ElectricCyan
                                )
                                LinearProgressIndicator(
                                    progress = { job.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50)),
                                    color = ElectricCyan,
                                    trackColor = SlateElevated
                                )
                                OutlinedButton(
                                    onClick = viewModel::cancelVideoMotionTransfer,
                                    modifier = Modifier.testTag("cancel_transfer_button")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Bekor qilish")
                                }
                            }
                        }
                    }

                    is TransferJobState.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = job.message,
                                style = MaterialTheme.typography.bodyLarge,
                                color = CoralAlert,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    TransferJobState.Idle -> {
                        val bmp = state.targetBitmap
                        if (bmp != null) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Tanlangan shaxs rasmi",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    color = ObsidianBg.copy(alpha = 0.8f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = if (state.drivingVideoUri != null) {
                                            "${state.selectedTemplate.label} • Tayyor!"
                                        } else {
                                            "Endi 2-qadamda harakat videosini tanlang"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ElectricCyan,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FaceRetouchingNatural,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(54.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Rasm + Video = Reels 9:16 MP4",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Shaxs rasmini va harakat videosini tanlang — yuz, tana va ovoz bilan tayyor Reels MP4 yaratiladi.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // Primary Action CTA
            val canGenerate = state.targetModel != null &&
                state.drivingVideoUri != null &&
                !state.isPreparingTarget &&
                state.jobState !is TransferJobState.Rendering

            Button(
                onClick = viewModel::startVideoMotionTransfer,
                enabled = canGenerate,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = ObsidianBg
                ),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("start_transfer_button")
                    .semantics(mergeDescendants = true) {}
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.start_motion_transfer),
                    style = MaterialTheme.typography.titleMedium
                )
            }

            val completed = state.jobState as? TransferJobState.Completed
            if (completed != null) {
                Surface(
                    color = SlateElevated,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, EmeraldMint.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column {
                            Text(
                                text = "MP4 Tayyor: ${completed.exported.fileName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = EmeraldMint
                            )
                            val audioTag = if (completed.exported.hasAudio) " • Audio ✓" else " • Video"
                            Text(
                                text = "${completed.exported.frameCount} kadr • ${completed.exported.width}×${completed.exported.height}$audioTag",
                                style = MonoTelemetryStyle,
                                color = TextSecondary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(completed.exported.uri, "video/mp4")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { context.startActivity(viewIntent) }.onFailure {
                                        onShowMessage("Video galereyada Movies/MotionScan jildiga saqlandi")
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("open_exported_mp4_button")
                            ) {
                                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Galereyada ochish")
                            }

                            FilledTonalButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "video/mp4"
                                        putExtra(Intent.EXTRA_STREAM, completed.exported.uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(shareIntent, "MP4 videoni ulashish")
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("share_exported_mp4_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ulashish")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun LoopingMp4Player(
    uri: Uri,
    hasAudio: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    setVideoURI(uri)
                    setOnPreparedListener { mp: MediaPlayer ->
                        mp.isLooping = true
                        start()
                    }
                }
            },
            update = { vv ->
                if (!vv.isPlaying) {
                    vv.setVideoURI(uri)
                    vv.start()
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        Surface(
            color = ObsidianBg.copy(alpha = 0.72f),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MovieCreation,
                    contentDescription = null,
                    tint = EmeraldMint,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (hasAudio) "MP4 + AUDIO" else "MP4 PREVIEW",
                    style = MonoTelemetryStyle,
                    color = EmeraldMint
                )
            }
        }
    }
}
