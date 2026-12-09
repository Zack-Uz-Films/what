package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FrontHand
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.AnalysisSnapshotEntity
import com.example.data.local.ExportedClipEntity
import com.example.ui.MainViewModel
import com.example.ui.components.TelemetryBadge
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TelemetryHistoryScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val snapshots by viewModel.savedSnapshots.collectAsStateWithLifecycle()
    val clips by viewModel.exportedClips.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = MP4 Clips, 1 = Telemetry Snapshots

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
                .widthIn(max = 640.dp)
        ) {
            // Segmented Tab Strip: Exported MP4 Videos | Saved Snapshots
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = if (selectedTab == 0) ElectricCyan else SlateCard,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, if (selectedTab == 0) ElectricCyan else SlateBorder),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("history_tab_videos")
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable { selectedTab = 0 }
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                        Text(
                            text = "MP4 Videolar (${clips.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selectedTab == 0) ObsidianBg else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Surface(
                    color = if (selectedTab == 1) EmeraldMint else SlateCard,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, if (selectedTab == 1) EmeraldMint else SlateBorder),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("history_tab_snapshots")
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable { selectedTab = 1 }
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                        Text(
                            text = "Tahlillar (${snapshots.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selectedTab == 1) ObsidianBg else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (selectedTab == 0) {
                if (clips.isEmpty()) {
                    EmptySectionState(
                        icon = Icons.Rounded.MovieCreation,
                        title = "Hali MP4 videolar yo'q",
                        description = "Kamera bo'limida 'REC 9:16' ni bosing yoki Video+Rasm studiyasida harakat videosi yarating — barcha eksportlar shu yerda saqlanadi."
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Mening MP4 Videolarim",
                                    style = MaterialTheme.typography.headlineSmall
                                )
                                TextButton(
                                    onClick = viewModel::clearAllExportedClips,
                                    modifier = Modifier
                                        .testTag("clear_clips_button")
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteSweep,
                                        contentDescription = null,
                                        tint = CoralAlert,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Tozalash", color = CoralAlert)
                                }
                            }
                        }

                        items(clips, key = { it.id }) { clip ->
                            ExportedClipCard(
                                clip = clip,
                                onOpen = {
                                    val uri = Uri.parse(clip.uriString)
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, "video/mp4")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { context.startActivity(intent) }
                                },
                                onShare = {
                                    val uri = Uri.parse(clip.uriString)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "video/mp4"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "MP4 ulashish"))
                                },
                                onDelete = { viewModel.deleteExportedClip(clip.id) }
                            )
                        }
                    }
                }
            } else {
                if (snapshots.isEmpty()) {
                    EmptySectionState(
                        icon = Icons.Rounded.Analytics,
                        title = stringResource(R.string.empty_history_title),
                        description = stringResource(R.string.empty_history_desc)
                    )
                } else {
                    val avgSymmetry = remember(snapshots) {
                        val withBody = snapshots.filter { it.symmetryScore > 0 }
                        if (withBody.isEmpty()) 0 else withBody.map { it.symmetryScore }.average().roundToInt()
                    }
                    val maxLandmarks = remember(snapshots) {
                        snapshots.maxOfOrNull { it.totalLandmarks } ?: 0
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Saqlangan tahlillar",
                                        style = MaterialTheme.typography.headlineSmall
                                    )
                                    Text(
                                        text = "${snapshots.size} ta biometrik qayd",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                }
                                TextButton(
                                    onClick = viewModel::clearAllSnapshots,
                                    modifier = Modifier
                                        .testTag("clear_history_button")
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteSweep,
                                        contentDescription = null,
                                        tint = CoralAlert,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.clear_history),
                                        color = CoralAlert
                                    )
                                }
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SummaryStatCard(
                                    label = "O'rtacha simmetriya",
                                    value = "$avgSymmetry%",
                                    accent = EmeraldMint,
                                    modifier = Modifier.weight(1f)
                                )
                                SummaryStatCard(
                                    label = "Maks. nuqtalar",
                                    value = "$maxLandmarks pt",
                                    accent = ElectricCyan,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        items(snapshots, key = { it.id }) { snapshot ->
                            SnapshotItemCard(
                                snapshot = snapshot,
                                onDelete = { viewModel.deleteSnapshot(snapshot.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySectionState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            color = SlateCard,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, SlateBorder),
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportedClipCard(
    clip: ExportedClipEntity,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val formattedDate = remember(clip.timestampMs) {
        SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(clip.timestampMs))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("clip_card_${clip.id}"),
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, SlateBorder),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TelemetryBadge(clip.sourceType, ElectricCyan)
                    Text(
                        text = formattedDate,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .testTag("delete_clip_${clip.id}")
                        .minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Videoni o'chirish",
                        tint = TextSecondary
                    )
                }
            }

            Text(
                text = clip.fileName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmallAnglePill("${clip.width}×${clip.height}")
                SmallAnglePill("${clip.frameCount} kadr")
                if (clip.hasAudio) TelemetryBadge("Audio ✓", EmeraldMint)
                if (clip.isWatermarkFree) TelemetryBadge("PRO Toza", AmberGold)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpen,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ko'rish")
                }
                FilledTonalButton(
                    onClick = onShare,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ulashish")
                }
            }
        }
    }
}

@Composable
private fun SummaryStatCard(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = SlateCard,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MonoTelemetryStyle.copy(
                    fontSize = MaterialTheme.typography.titleLarge.fontSize,
                    fontWeight = FontWeight.Bold
                ),
                color = accent
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SnapshotItemCard(
    snapshot: AnalysisSnapshotEntity,
    onDelete: () -> Unit
) {
    val formattedDate = remember(snapshot.timestampMs) {
        SimpleDateFormat("dd MMM, HH:mm:ss", Locale.getDefault()).format(Date(snapshot.timestampMs))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("snapshot_card_${snapshot.id}"),
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, SlateBorder),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TelemetryBadge(snapshot.source, ElectricCyan)
                    TelemetryBadge("${snapshot.totalLandmarks} nuqta", EmeraldMint)
                    Text(
                        text = formattedDate,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .testTag("delete_snapshot_${snapshot.id}")
                        .minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Qaydni o'chirish",
                        tint = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = snapshot.bodyPosture,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "${snapshot.motionState} • Simmetriya: ${snapshot.symmetryScore}% • Og'ish: ${snapshot.spineTiltDeg.roundToInt()}°",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (snapshot.leftHandShape != "Aniqlanmadi") {
                    TelemetryBadge("Chap: ${snapshot.leftHandShape}", EmeraldMint, icon = Icons.Rounded.FrontHand)
                }
                if (snapshot.rightHandShape != "Aniqlanmadi") {
                    TelemetryBadge("O'ng: ${snapshot.rightHandShape}", ElectricCyan, icon = Icons.Rounded.FrontHand)
                }
                snapshot.leftElbowDeg?.let {
                    SmallAnglePill("Ch. tirsak ${it.roundToInt()}°")
                }
                snapshot.rightElbowDeg?.let {
                    SmallAnglePill("O'. tirsak ${it.roundToInt()}°")
                }
                snapshot.leftKneeDeg?.let {
                    SmallAnglePill("Ch. tizza ${it.roundToInt()}°")
                }
                snapshot.rightKneeDeg?.let {
                    SmallAnglePill("O'. tizza ${it.roundToInt()}°")
                }
                snapshot.faceExpression?.let {
                    TelemetryBadge("Yuz: $it", AmberGold)
                }
            }
        }
    }
}

@Composable
private fun SmallAnglePill(text: String) {
    Surface(
        color = SlateElevated,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = text,
            style = MonoTelemetryStyle,
            color = TextSecondary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
