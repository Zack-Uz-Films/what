package com.example.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.TrackingMode
import com.example.ui.MainViewModel
import com.example.ui.PhotoAnalysisUiState
import com.example.ui.components.BodyPostureDetailCard
import com.example.ui.components.FaceAnalysisCard
import com.example.ui.components.HandDetailCard
import com.example.ui.components.OverlayScaleMode
import com.example.ui.components.SkeletonOverlayCanvas
import com.example.ui.components.TelemetryBadge
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.IrisMesh
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextSecondary

@Composable
fun PhotoAnalyzerScreen(
    viewModel: MainViewModel,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val photoState by viewModel.photoState.collectAsStateWithLifecycle()
    var selectedMode by remember { mutableStateOf(TrackingMode.HOLISTIC) }
    var showAngles by remember { mutableStateOf(true) }
    var showFaceMesh by remember { mutableStateOf(true) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.analyzePhotoUri(uri, selectedMode)
        }
    }

    fun launchPicker() {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Rasm bo'yicha aniq tahlil",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Tana (33) + Kaftlar (21×2) + Yuz (478) nuqtalari",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
                FilledTonalButton(
                    onClick = ::launchPicker,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .testTag("pick_photo_header_button")
                        .minimumInteractiveComponentSize()
                        .semantics(mergeDescendants = true) {}
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Rasm", style = MaterialTheme.typography.labelLarge)
                }
            }

            // Mode selector strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TrackingMode.entries.forEach { mode ->
                    val selected = selectedMode == mode
                    Surface(
                        color = if (selected) ElectricCyan else SlateCard,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (selected) ElectricCyan else SlateBorder),
                        modifier = Modifier
                            .testTag("photo_mode_${mode.name.lowercase()}")
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                selectedMode = mode
                                if (photoState is PhotoAnalysisUiState.Success) {
                                    viewModel.reanalyzeCurrentPhoto(mode)
                                }
                            }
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

            when (val state = photoState) {
                PhotoAnalysisUiState.Empty -> {
                    Surface(
                        color = SlateCard,
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_holistic_hero_1796444033557),
                                contentDescription = "Biometrik tahlil namunasi",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(210.dp)
                                    .clip(MaterialTheme.shapes.medium)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Inson rasmini tanlang",
                                style = MaterialTheme.typography.titleLarge,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Galereyadan istalgan rasmni yuklang. Tizim barcha tana bo'g'imlari, 21 nuqtali kaft shakllari va burchaklarni avtomatik aniqlaydi.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            Button(
                                onClick = ::launchPicker,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricCyan,
                                    contentColor = ObsidianBg
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("pick_photo_empty_button")
                                    .semantics(mergeDescendants = true) {}
                            ) {
                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.pick_photo))
                            }
                        }
                    }
                }

                PhotoAnalysisUiState.Loading -> {
                    Surface(
                        color = SlateCard,
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = ElectricCyan)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "553 tagacha biometrik nuqtalar aniqlanmoqda...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }

                is PhotoAnalysisUiState.Error -> {
                    Surface(
                        color = SlateCard,
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, CoralAlert.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyLarge,
                                color = CoralAlert,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(onClick = ::launchPicker) {
                                Text("Boshqa rasm tanlash")
                            }
                        }
                    }
                }

                is PhotoAnalysisUiState.Success -> {
                    val imgAspect = (state.bitmap.width.toFloat() / state.bitmap.height.toFloat())
                        .coerceIn(0.6f, 1.8f)

                    // Annotated Photo Viewport
                    Surface(
                        color = SlateSurface,
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(imgAspect)
                                .clip(MaterialTheme.shapes.large)
                        ) {
                            Image(
                                bitmap = state.bitmap.asImageBitmap(),
                                contentDescription = "Tahlil qilingan rasm",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                            SkeletonOverlayCanvas(
                                result = state.result,
                                scaleMode = OverlayScaleMode.FIT_CENTER,
                                showAngles = showAngles,
                                showTrail = false,
                                showFaceMesh = showFaceMesh && state.mode.enableFace,
                                modifier = Modifier.fillMaxSize()
                            )

                            // Top-left active landmark badge
                            Surface(
                                color = ObsidianBg.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = "${state.result.totalLandmarksCount} nuqta • ${state.result.inferenceTimeMs}ms",
                                    style = MonoTelemetryStyle,
                                    color = ElectricCyan,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    // Layer toggles + Save button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = if (showAngles) ElectricCyan.copy(alpha = 0.16f) else SlateElevated,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (showAngles) ElectricCyan else SlateBorder),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { showAngles = !showAngles }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Straighten,
                                        contentDescription = null,
                                        tint = if (showAngles) ElectricCyan else TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        "Burchak",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (showAngles) ElectricCyan else TextSecondary
                                    )
                                }
                            }

                            if (state.mode.enableFace) {
                                Surface(
                                    color = if (showFaceMesh) IrisMesh.copy(alpha = 0.16f) else SlateElevated,
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, if (showFaceMesh) IrisMesh else SlateBorder),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(50))
                                        .clickable { showFaceMesh = !showFaceMesh }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Face,
                                            contentDescription = null,
                                            tint = if (showFaceMesh) IrisMesh else TextSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            "Yuz to'ri",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (showFaceMesh) IrisMesh else TextSecondary
                                        )
                                    }
                                }
                            }
                        }

                        FilledTonalButton(
                            onClick = {
                                viewModel.savePhotoSnapshot()
                                onShowMessage(context.getString(R.string.snapshot_saved))
                            },
                            enabled = state.result.totalLandmarksCount > 0,
                            modifier = Modifier
                                .testTag("save_photo_snapshot_button")
                                .minimumInteractiveComponentSize()
                                .semantics(mergeDescendants = true) {}
                        ) {
                            Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Saqlash")
                        }
                    }

                    // Summary Badges
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TelemetryBadge("Tana: ${state.result.poseLandmarks.size} pt", ElectricCyan)
                        TelemetryBadge("Kaftlar: ${state.result.hands.sumOf { it.landmarks.size }} pt", EmeraldMint)
                        TelemetryBadge("Yuz: ${state.result.face?.landmarks?.size ?: 0} pt", IrisMesh)
                    }

                    if (state.result.totalLandmarksCount == 0) {
                        Surface(
                            color = SlateCard,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Ushbu rasmda inson tanasi yoki kafti aniqlanmadi. Boshqa aniqroq rasm tanlab ko'ring.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    } else {
                        state.result.bodyPosture?.let { BodyPostureDetailCard(it) }
                        state.result.hands.forEach { HandDetailCard(it) }
                        state.result.face?.let { FaceAnalysisCard(it) }
                    }
                }
            }
        }
    }
}
