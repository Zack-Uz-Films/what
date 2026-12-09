package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FrontHand
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.ArEffectType
import com.example.domain.model.PresetAvatar
import com.example.domain.model.SpeedPreset
import com.example.domain.model.TrackingMode
import com.example.domain.model.VirtualBackgroundType
import com.example.domain.puppet.MotionPuppetWarper
import com.example.media.LiveRecordingHandle
import com.example.ml.HolisticVisionEngine
import com.example.ui.MainViewModel
import com.example.ui.drawableRes
import com.example.ui.components.ArEffectsOverlay
import com.example.ui.components.ArEffectsRenderer
import com.example.ui.components.BodyPostureDetailCard
import com.example.ui.components.FaceAnalysisCard
import com.example.ui.components.HandDetailCard
import com.example.ui.components.OverlayScaleMode
import com.example.ui.components.ProUpgradeSheet
import com.example.ui.components.SkeletonOverlayCanvas
import com.example.ui.components.TelemetryBadge
import com.example.ui.components.VirtualBackgroundCanvas
import com.example.ui.components.VirtualBackgroundRenderer
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextSecondary
import com.google.mediapipe.tasks.vision.core.RunningMode
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

@Composable
fun LiveCameraScreen(
    viewModel: MainViewModel,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequestedOnce = true
    }

    val puppetPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.loadLivePuppetPhoto(uri)
        }
    }

    val customBgPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.loadCustomBackgroundPhoto(uri)
        }
    }

    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    LaunchedEffect(liveState.savedToastCounter) {
        if (liveState.savedToastCounter > 0) {
            onShowMessage(context.getString(R.string.snapshot_saved))
        }
    }

    LaunchedEffect(liveState.recordedVideoToastCounter) {
        val exported = liveState.lastRecordedVideo
        if (liveState.recordedVideoToastCounter > 0 && exported != null) {
            onShowMessage("MP4 saqlandi: ${exported.fileName}")
        }
    }

    if (liveState.isProSheetVisible) {
        ProUpgradeSheet(
            isProUnlocked = prefs.isProUnlocked,
            onTogglePro = viewModel::setProUnlocked,
            onDismiss = viewModel::dismissProSheet
        )
    }

    if (!hasCameraPermission) {
        CameraPermissionGate(
            showSettingsHint = permissionRequestedOnce,
            onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onOpenSettings = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
                context.startActivity(intent)
            },
            modifier = modifier
        )
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val currentMode by rememberUpdatedState(prefs.trackingMode)
    val currentSpeedPreset by rememberUpdatedState(prefs.speedPreset)
    val currentIsFront by rememberUpdatedState(liveState.isFrontCamera)
    val currentUseSegmentation by rememberUpdatedState(prefs.virtualBackground != VirtualBackgroundType.NONE)

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val recordingExecutor = remember { Executors.newSingleThreadExecutor() }
    val visionEngine = remember {
        HolisticVisionEngine(context.applicationContext, RunningMode.VIDEO)
    }
    val puppetWarper = remember { MotionPuppetWarper() }
    var activeRecording by remember { mutableStateOf<LiveRecordingHandle?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            activeRecording?.stopAndPublish()
            activeRecording = null
            recordingExecutor.shutdownNow()
            analysisExecutor.shutdownNow()
            visionEngine.close()
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(liveState.isFrontCamera, prefs.trackingMode, prefs.speedPreset) {
        visionEngine.resetMotion()
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            previewView.post {
                val cameraProvider = cameraProviderFuture.get()
                val previewResolution = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .build()
                val preview = Preview.Builder()
                    .setResolutionSelector(previewResolution)
                    .build()
                    .apply {
                        surfaceProvider = previewView.surfaceProvider
                    }

                val resolutionSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(prefs.speedPreset.analysisWidth, prefs.speedPreset.analysisHeight),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(resolutionSelector)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()

                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    try {
                        val result = visionEngine.analyzeCameraFrame(
                            imageProxy = imageProxy,
                            mode = currentMode,
                            isFrontCamera = currentIsFront,
                            preset = currentSpeedPreset,
                            enableSegmentation = currentUseSegmentation
                        )
                        viewModel.onLiveFrameAnalyzed(result)
                    } finally {
                        imageProxy.close()
                    }
                }

                val selector = if (liveState.isFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }

                runCatching {
                    cameraProvider.unbindAll()
                    val viewPort = previewView.viewPort
                        ?: ViewPort.Builder(android.util.Rational(9, 16), previewView.display?.rotation ?: android.view.Surface.ROTATION_0)
                            .build()
                    val useCaseGroup = UseCaseGroup.Builder()
                        .setViewPort(viewPort)
                        .addUseCase(preview)
                        .addUseCase(imageAnalysis)
                        .build()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        useCaseGroup
                    )
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // Live 20 FPS MP4 recording loop capturing 9:16 Reels clip (Virtual BG + Person + AR + Puppet + Watermark)
    LaunchedEffect(liveState.isRecordingMp4) {
        if (liveState.isRecordingMp4) {
            val handle = runCatching {
                viewModel.mp4Exporter.startLiveRecording(
                    width = 544,
                    height = 960,
                    fps = 20,
                    includeWatermark = !prefs.isProUnlocked
                )
            }.getOrNull()
            if (handle == null) {
                viewModel.setRecordingMp4(false)
                onShowMessage("Video yozishni boshlab bo'lmadi.")
                return@LaunchedEffect
            }
            activeRecording = handle
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                color = AndroidColor.parseColor("#00E5FF")
            }
            val bgPaint = Paint().apply { color = AndroidColor.parseColor("#090D16") }

            while (liveState.isRecordingMp4 && activeRecording === handle) {
                val snapshotResult = liveState.latestResult
                val snapshotVbg = prefs.virtualBackground
                val snapshotCustomBg = liveState.customBackgroundBitmap
                val snapshotEffect = prefs.arEffect
                val snapshotPuppet = liveState.puppetTarget
                val snapshotSignal = liveState.livePuppetSignal
                val fullPuppet = liveState.isPuppetFullScreen

                val frameBmp = if (snapshotVbg == VirtualBackgroundType.NONE && !(fullPuppet && snapshotPuppet != null)) {
                    previewView.bitmap
                } else null

                recordingExecutor.execute {
                    runCatching {
                        handle.writeFrame { canvas ->
                            val cw = handle.width.toFloat()
                            val ch = handle.height.toFloat()
                            canvas.drawRect(0f, 0f, cw, ch, bgPaint)

                            if (fullPuppet && snapshotPuppet != null) {
                                puppetWarper.renderWarpedPuppet(
                                    canvas = canvas,
                                    canvasWidth = cw,
                                    canvasHeight = ch,
                                    target = snapshotPuppet,
                                    signal = snapshotSignal,
                                    cropToFill = true
                                )
                            } else {
                                if (snapshotVbg != VirtualBackgroundType.NONE) {
                                    VirtualBackgroundRenderer.drawBackgroundAndPerson(
                                        canvas = canvas,
                                        canvasWidth = cw,
                                        canvasHeight = ch,
                                        backgroundType = snapshotVbg,
                                        customBackgroundBitmap = snapshotCustomBg,
                                        foregroundCutout = snapshotResult?.foregroundCutout,
                                        timeSec = ((snapshotResult?.timestampMs ?: System.currentTimeMillis()) % 100_000L) / 1000f
                                    )
                                } else if (frameBmp != null && !frameBmp.isRecycled) {
                                    canvas.drawBitmap(frameBmp, null, RectF(0f, 0f, cw, ch), null)
                                    frameBmp.recycle()
                                }
                                if (snapshotResult != null && snapshotEffect != ArEffectType.NONE) {
                                    ArEffectsRenderer.drawEffect(
                                        canvas = canvas,
                                        canvasWidth = cw,
                                        canvasHeight = ch,
                                        result = snapshotResult,
                                        effect = snapshotEffect,
                                        fillCenter = true
                                    )
                                }
                                if (snapshotPuppet != null) {
                                    val pipW = cw * 0.24f
                                    val pipH = ch * 0.19f
                                    val pipLeft = cw - pipW - 18f
                                    val pipTop = 28f
                                    canvas.save()
                                    canvas.translate(pipLeft, pipTop)
                                    canvas.clipRect(0f, 0f, pipW, pipH)
                                    puppetWarper.renderWarpedPuppet(
                                        canvas = canvas,
                                        canvasWidth = pipW,
                                        canvasHeight = pipH,
                                        target = snapshotPuppet,
                                        signal = snapshotSignal,
                                        cropToFill = true
                                    )
                                    canvas.restore()
                                    canvas.drawRoundRect(
                                        pipLeft,
                                        pipTop,
                                        pipLeft + pipW,
                                        pipTop + pipH,
                                        14f,
                                        14f,
                                        borderPaint
                                    )
                                }
                            }
                        }
                    }.onFailure {
                        frameBmp?.recycle()
                    }
                }
                delay(50L)
            }
        } else {
            val handle = activeRecording
            if (handle != null) {
                activeRecording = null
                recordingExecutor.execute {
                    val exported = handle.stopAndPublish()
                    ContextCompat.getMainExecutor(context).execute {
                        viewModel.onLiveRecordingCompleted(exported)
                    }
                }
            }
        }
    }

    val puppetTarget = liveState.puppetTarget
    val fullPuppetActive = puppetTarget != null && liveState.isPuppetFullScreen

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // 1. Primary Viewport: Camera Feed (or Virtual Background Cutout) or Full-Screen Warped Photo Puppet
        if (puppetTarget != null && liveState.isPuppetFullScreen) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                puppetWarper.renderWarpedPuppet(
                    canvas = drawContext.canvas.nativeCanvas,
                    canvasWidth = size.width,
                    canvasHeight = size.height,
                    target = puppetTarget,
                    signal = liveState.livePuppetSignal,
                    cropToFill = true
                )
            }
        } else {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )
            if (prefs.virtualBackground != VirtualBackgroundType.NONE) {
                VirtualBackgroundCanvas(
                    result = liveState.latestResult,
                    backgroundType = prefs.virtualBackground,
                    customBackgroundBitmap = liveState.customBackgroundBitmap,
                    modifier = Modifier.fillMaxSize()
                )
            }
            SkeletonOverlayCanvas(
                result = liveState.latestResult,
                scaleMode = OverlayScaleMode.FILL_CENTER,
                showAngles = prefs.showAngleLabels,
                showTrail = prefs.showMotionTrail,
                showFaceMesh = prefs.showFaceMesh && prefs.trackingMode.enableFace,
                leftWristTrail = liveState.leftWristTrail,
                rightWristTrail = liveState.rightWristTrail,
                modifier = Modifier.fillMaxSize()
            )
            ArEffectsOverlay(
                result = liveState.latestResult,
                effect = prefs.arEffect,
                scaleMode = OverlayScaleMode.FILL_CENTER,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. Compact Floating Corner Puppet PiP OR Camera PiP
        if (puppetTarget != null) {
            val cardModifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 104.dp, end = 12.dp)
                .size(width = 118.dp, height = 156.dp)

            if (!fullPuppetActive) {
                Surface(
                    color = SlateSurface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.5.dp, ElectricCyan),
                    tonalElevation = 8.dp,
                    modifier = cardModifier.testTag("live_puppet_split_card")
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            puppetWarper.renderWarpedPuppet(
                                canvas = drawContext.canvas.nativeCanvas,
                                canvasWidth = size.width,
                                canvasHeight = size.height,
                                target = puppetTarget,
                                signal = liveState.livePuppetSignal,
                                cropToFill = true
                            )
                        }
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            MiniOverlayIconButton(
                                icon = Icons.Rounded.Fullscreen,
                                contentDescription = "To'liq ekran qo'g'irchoq",
                                onClick = viewModel::togglePuppetFullScreen,
                                testTag = "puppet_fullscreen_button"
                            )
                            MiniOverlayIconButton(
                                icon = Icons.Rounded.Close,
                                contentDescription = "Qo'g'irchoqni yopish",
                                onClick = viewModel::clearLivePuppet,
                                testTag = "puppet_close_button"
                            )
                        }
                        Surface(
                            color = ObsidianBg.copy(alpha = 0.80f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 6.dp, bottom = 6.dp)
                        ) {
                            Text(
                                text = "LIVE",
                                style = MonoTelemetryStyle,
                                color = EmeraldMint,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            } else {
                Surface(
                    color = SlateSurface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.5.dp, EmeraldMint),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(top = 104.dp, end = 12.dp)
                        .size(width = 100.dp, height = 136.dp)
                        .testTag("puppet_camera_pip")
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxSize()
                        )
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            MiniOverlayIconButton(
                                icon = Icons.Rounded.FullscreenExit,
                                contentDescription = "Kichraytirish",
                                onClick = viewModel::togglePuppetFullScreen,
                                testTag = "puppet_exit_fullscreen_button"
                            )
                            MiniOverlayIconButton(
                                icon = Icons.Rounded.Close,
                                contentDescription = "Qo'g'irchoqni yopish",
                                onClick = viewModel::clearLivePuppet,
                                testTag = "puppet_close_button"
                            )
                        }
                    }
                }
            }
        }

        // 3. Top Gradient Scrim & Tactical HUD Controls
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ObsidianBg.copy(alpha = 0.88f),
                            ObsidianBg.copy(alpha = 0.35f),
                            Color.Transparent
                        )
                    )
                )
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .align(Alignment.TopCenter)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Live Telemetry Pill + PRO button
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val activePts = liveState.latestResult?.totalLandmarksCount ?: 0
                        val latency = liveState.latestResult?.inferenceTimeMs ?: 0L
                        val delegateLabel = liveState.latestResult?.activeDelegateLabel ?: "CPU"
                        Surface(
                            color = SlateSurface.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (activePts > 0) EmeraldMint else AmberGold)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "$activePts • ${liveState.fps}FPS • ${latency}ms • $delegateLabel",
                                    style = MonoTelemetryStyle,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Surface(
                            color = if (prefs.isProUnlocked) AmberGold else SlateSurface.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, AmberGold),
                            modifier = Modifier
                                .testTag("live_pro_button")
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable { viewModel.openProSheet() }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WorkspacePremium,
                                    contentDescription = "MotionScan PRO",
                                    tint = if (prefs.isProUnlocked) ObsidianBg else AmberGold,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "PRO",
                                    style = MonoTelemetryStyle,
                                    color = if (prefs.isProUnlocked) ObsidianBg else AmberGold
                                )
                            }
                        }
                    }

                    // Overlay & Camera Controls
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        HudToggleIconButton(
                            icon = Icons.Rounded.Straighten,
                            contentDescription = "Burchaklarni ko'rsatish",
                            active = prefs.showAngleLabels,
                            onClick = viewModel::toggleShowAngles,
                            testTag = "toggle_angles_button"
                        )
                        HudToggleIconButton(
                            icon = Icons.Rounded.Gesture,
                            contentDescription = "Harakat izini ko'rsatish",
                            active = prefs.showMotionTrail,
                            onClick = viewModel::toggleShowTrail,
                            testTag = "toggle_trail_button"
                        )
                        HudToggleIconButton(
                            icon = Icons.Rounded.Cameraswitch,
                            contentDescription = "Kamerani almashtirish",
                            active = false,
                            onClick = viewModel::toggleCameraLens,
                            testTag = "switch_camera_button"
                        )
                    }
                }

                // Speed Preset + Gesture Control + Tracking Mode Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isFast = prefs.speedPreset == SpeedPreset.FAST
                    Surface(
                        color = if (isFast) AmberGold else SlateElevated.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (isFast) AmberGold else ElectricCyan),
                        modifier = Modifier
                            .testTag("speed_preset_toggle")
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                viewModel.setSpeedPreset(if (isFast) SpeedPreset.ACCURATE else SpeedPreset.FAST)
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = if (isFast) ObsidianBg else ElectricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = prefs.speedPreset.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isFast) ObsidianBg else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Hands-Free Gesture AR Control Toggle
                    Surface(
                        color = if (prefs.gestureControlEnabled) EmeraldMint else SlateSurface.copy(alpha = 0.86f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (prefs.gestureControlEnabled) EmeraldMint else SlateBorder),
                        modifier = Modifier
                            .testTag("gesture_control_toggle")
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable { viewModel.toggleGestureControl() }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PanTool,
                                contentDescription = null,
                                tint = if (prefs.gestureControlEnabled) ObsidianBg else EmeraldMint,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Ishora AR",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (prefs.gestureControlEnabled) ObsidianBg else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    TrackingMode.entries.forEach { mode ->
                        val selected = prefs.trackingMode == mode
                        Surface(
                            color = if (selected) ElectricCyan else SlateSurface.copy(alpha = 0.84f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, if (selected) ElectricCyan else SlateBorder),
                            modifier = Modifier
                                .testTag("mode_chip_${mode.name.lowercase()}")
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable { viewModel.setTrackingMode(mode) }
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                // Gesture Trigger Feedback Banner
                AnimatedVisibility(
                    visible = liveState.gestureTriggerBanner != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        color = EmeraldMint.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(
                            text = liveState.gestureTriggerBanner.orEmpty(),
                            style = MaterialTheme.typography.labelLarge,
                            color = ObsidianBg,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // 4. Bottom Virtual BG + AR + Puppet Studio Strip + Telemetry Dock
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Virtual Backgrounds Strip (Green Screen Segmentation)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VirtualBackgroundType.entries.forEach { bgType ->
                    val selected = prefs.virtualBackground == bgType
                    Surface(
                        color = if (selected) EmeraldMint else SlateSurface.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (selected) EmeraldMint else SlateBorder),
                        modifier = Modifier
                            .testTag("virtual_bg_${bgType.name.lowercase()}")
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                if (bgType == VirtualBackgroundType.CUSTOM_PHOTO) {
                                    customBgPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                } else {
                                    viewModel.setVirtualBackground(bgType)
                                }
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Wallpaper,
                                contentDescription = null,
                                tint = if (selected) ObsidianBg else EmeraldMint,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = bgType.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // AR Filters + Live Photo Puppet + MP4 REC Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (liveState.isRecordingMp4) CoralAlert else SlateSurface.copy(alpha = 0.90f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, if (liveState.isRecordingMp4) CoralAlert else SlateBorder),
                    modifier = Modifier
                        .testTag("live_record_mp4_button")
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            viewModel.setRecordingMp4(!liveState.isRecordingMp4)
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (liveState.isRecordingMp4) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                            contentDescription = "MP4 yozish",
                            tint = if (liveState.isRecordingMp4) ObsidianBg else CoralAlert,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (liveState.isRecordingMp4) "TO'XTATISH" else "REC 9:16",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (liveState.isRecordingMp4) ObsidianBg else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Surface(
                    color = if (puppetTarget != null) EmeraldMint else SlateSurface.copy(alpha = 0.90f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, if (puppetTarget != null) EmeraldMint else ElectricCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .testTag("pick_live_puppet_button")
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable(enabled = !liveState.isPreparingPuppet) {
                            puppetPhotoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        if (liveState.isPreparingPuppet) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = ElectricCyan
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.FaceRetouchingNatural,
                                contentDescription = null,
                                tint = if (puppetTarget != null) ObsidianBg else ElectricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = stringResource(R.string.live_puppet_pick),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (puppetTarget != null) ObsidianBg else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // 1-Tap Bundled 3D Trend Avatars
                PresetAvatar.entries.forEach { avatar ->
                    Surface(
                        color = SlateSurface.copy(alpha = 0.88f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .testTag("preset_live_${avatar.name.lowercase()}")
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = !liveState.isPreparingPuppet) {
                                viewModel.loadPresetLivePuppet(avatar)
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 5.dp, end = 10.dp, top = 5.dp, bottom = 5.dp)
                        ) {
                            Image(
                                painter = painterResource(id = avatar.drawableRes()),
                                contentDescription = avatar.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = avatar.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                ArEffectType.entries.forEach { effect ->
                    val selected = prefs.arEffect == effect
                    Surface(
                        color = if (selected) ElectricCyan else SlateSurface.copy(alpha = 0.86f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (selected) ElectricCyan else SlateBorder),
                        modifier = Modifier
                            .testTag("ar_effect_${effect.name.lowercase()}")
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable { viewModel.setArEffect(effect) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            if (effect != ArEffectType.NONE) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = if (selected) ObsidianBg else AmberGold,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Text(
                                text = effect.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            LiveTelemetryDock(
                viewModel = viewModel,
                onShareRecordedVideo = { uri ->
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "video/mp4"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "MP4 videoni ulashish"))
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun MiniOverlayIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .testTag(testTag)
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Surface(
            color = ObsidianBg.copy(alpha = 0.78f),
            shape = CircleShape,
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun LiveTelemetryDock(
    viewModel: MainViewModel,
    onShareRecordedVideo: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val result = liveState.latestResult
    val posture = result?.bodyPosture
    val hands = result?.hands.orEmpty()

    Surface(
        modifier = modifier,
        color = SlateSurface.copy(alpha = 0.92f),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, SlateBorder),
        tonalElevation = 6.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = posture?.postureName ?: if (hands.isNotEmpty()) "Kaftlar aniqlandi" else "Kadrga turing...",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    val subline = when {
                        posture != null -> "${posture.motionState} • Simmetriya ${posture.symmetryScore}%"
                        hands.isNotEmpty() -> "${hands.size} ta kaft • ${hands.sumOf { it.landmarks.size }} nuqta"
                        else -> "Butun tana va kaftlar kutilmoqda"
                    }
                    Text(
                        text = subline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val lastClip = liveState.lastRecordedVideo
                    if (lastClip != null) {
                        FilledTonalButton(
                            onClick = { onShareRecordedVideo(lastClip.uri) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .testTag("share_last_live_mp4_button")
                                .minimumInteractiveComponentSize()
                        ) {
                            Text("MP4", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    FilledTonalButton(
                        onClick = viewModel::saveLiveSnapshot,
                        enabled = result != null && result.totalLandmarksCount > 0,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .testTag("save_live_snapshot_button")
                            .minimumInteractiveComponentSize()
                            .semantics(mergeDescendants = true) {}
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Saqlash", style = MaterialTheme.typography.labelLarge)
                    }

                    IconButton(
                        onClick = viewModel::toggleInspectorExpanded,
                        modifier = Modifier
                            .testTag("expand_telemetry_button")
                            .minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = if (liveState.isInspectorExpanded) {
                                Icons.Rounded.ExpandLess
                            } else {
                                Icons.Rounded.ExpandMore
                            },
                            contentDescription = "Batafsil biomexanika",
                            tint = ElectricCyan
                        )
                    }
                }
            }

            if (hands.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    hands.forEach { hand ->
                        val accent = if (hand.handedness == "Left") EmeraldMint else ElectricCyan
                        Surface(
                            modifier = Modifier.weight(1f),
                            color = SlateElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = hand.handednessLabelUz,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = accent
                                    )
                                    Text(
                                        text = "${hand.shape.extendedCount}/5",
                                        style = MonoTelemetryStyle,
                                        color = accent
                                    )
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = hand.shape.gestureName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    hand.shape.fingers.forEach { f ->
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(4.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (f.isExtended) accent else SlateBorder
                                                )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (posture != null) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { posture.motionIntensity.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = AmberGold,
                    trackColor = SlateElevated
                )
            }

            AnimatedVisibility(
                visible = liveState.isInspectorExpanded && result != null,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                if (result != null) {
                    Column(
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .height(260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        result.bodyPosture?.let { BodyPostureDetailCard(it) }
                        result.hands.forEach { HandDetailCard(it) }
                        result.face?.let { FaceAnalysisCard(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudToggleIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        color = if (active) ElectricCyan.copy(alpha = 0.2f) else SlateSurface.copy(alpha = 0.84f),
        shape = CircleShape,
        border = BorderStroke(1.dp, if (active) ElectricCyan else SlateBorder),
        modifier = Modifier
            .testTag(testTag)
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) ElectricCyan else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

@Composable
private fun CameraPermissionGate(
    showSettingsHint: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_holistic_hero_1796444033557),
                contentDescription = "Butun tana va kaft nuqtalari sxemasi",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(MaterialTheme.shapes.large)
            )
            Spacer(modifier = Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TelemetryBadge("33 Tana nuqtasi", ElectricCyan)
                TelemetryBadge("21×2 Kaft nuqtasi", EmeraldMint, icon = Icons.Rounded.FrontHand)
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.permission_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.permission_description),
                style = MaterialTheme.typography.bodyLarge,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onRequestPermission,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = ObsidianBg
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("grant_camera_permission_button")
                    .semantics(mergeDescendants = true) {}
            ) {
                Icon(Icons.Rounded.Videocam, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.permission_grant),
                    style = MaterialTheme.typography.labelLarge
                )
            }
            if (showSettingsHint) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_settings_button")
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.permission_open_settings))
                }
            }
        }
    }
}
