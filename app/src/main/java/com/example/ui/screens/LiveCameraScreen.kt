package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FrontHand
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.TrackingMode
import com.example.ml.HolisticVisionEngine
import com.example.ui.MainViewModel
import com.example.ui.components.BodyPostureDetailCard
import com.example.ui.components.FaceAnalysisCard
import com.example.ui.components.HandDetailCard
import com.example.ui.components.OverlayScaleMode
import com.example.ui.components.SkeletonOverlayCanvas
import com.example.ui.components.TelemetryBadge
import com.example.ui.theme.AmberGold
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextSecondary
import com.google.mediapipe.tasks.vision.core.RunningMode
import java.util.concurrent.Executors
import kotlin.math.roundToInt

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

    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    LaunchedEffect(liveState.savedToastCounter) {
        if (liveState.savedToastCounter > 0) {
            onShowMessage(context.getString(R.string.snapshot_saved))
        }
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
    val currentIsFront by rememberUpdatedState(liveState.isFrontCamera)

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val visionEngine = remember {
        HolisticVisionEngine(context.applicationContext, RunningMode.VIDEO)
    }

    DisposableEffect(Unit) {
        onDispose {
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

    LaunchedEffect(liveState.isFrontCamera, prefs.trackingMode) {
        visionEngine.resetMotion()
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().apply {
                surfaceProvider = previewView.surfaceProvider
            }

            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(640, 480),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setResolutionSelector(resolutionSelector)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .build()

            imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                try {
                    val result = visionEngine.analyzeCameraFrame(
                        imageProxy = imageProxy,
                        mode = currentMode,
                        isFrontCamera = currentIsFront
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
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    imageAnalysis
                )
            }
        }, ContextCompat.getMainExecutor(context))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // 1. Live Camera Feed
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Real-time Holistic Skeleton + 21-pt Palm + 478-pt Face Overlay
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

        // 3. Top Gradient Scrim & Tactical HUD Controls
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ObsidianBg.copy(alpha = 0.85f),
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
                    // Live Telemetry Pill: Active Landmarks + FPS + Latency
                    val activePts = liveState.latestResult?.totalLandmarksCount ?: 0
                    val latency = liveState.latestResult?.inferenceTimeMs ?: 0L
                    Surface(
                        color = SlateSurface.copy(alpha = 0.86f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (activePts > 0) EmeraldMint else AmberGold)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "$activePts nuqta • ${liveState.fps} FPS • ${latency}ms",
                                style = MonoTelemetryStyle,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Overlay & Camera Controls
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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

                // Mode Selector Strip (To'liq 553 / Tana+Kaft 75 / Kaft 42 / Tana 33)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TrackingMode.entries.forEach { mode ->
                        val selected = prefs.trackingMode == mode
                        Surface(
                            color = if (selected) ElectricCyan else SlateSurface.copy(alpha = 0.84f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(
                                1.dp,
                                if (selected) ElectricCyan else SlateBorder
                            ),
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
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }
        }

        // 4. Bottom Telemetry Dock
        LiveTelemetryDock(
            viewModel = viewModel,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun LiveTelemetryDock(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val result = liveState.latestResult
    val posture = result?.bodyPosture
    val hands = result?.hands.orEmpty()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 620.dp),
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

            // Live Palm Shape Pills (always visible when hands detected!)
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
                                // 5-finger visual mini indicator bar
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

            // Expandable Full Biomechanical Breakdown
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
