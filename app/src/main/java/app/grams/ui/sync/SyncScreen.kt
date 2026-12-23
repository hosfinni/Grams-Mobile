package app.grams.ui.sync

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.grams.data.db.LogEntity
import app.grams.data.settings.AppSettings
import app.grams.data.settings.Keys
import app.grams.data.settings.ReverseMode
import app.grams.media.MediaAccess
import app.grams.sync.SyncPhase
import app.grams.sync.SyncState
import app.grams.sync.TransferDirection
import app.grams.ui.LocalContainer
import app.grams.ui.common.Format
import app.grams.ui.components.ButtonVariant
import app.grams.ui.components.HeroButton
import app.grams.ui.components.HeroCard
import app.grams.ui.components.HeroProgressBar
import app.grams.ui.components.HeroTabs
import app.grams.ui.components.SectionLabel
import app.grams.ui.components.SettingsGroup
import app.grams.ui.components.SettingsRow
import app.grams.ui.components.StatusChip
import app.grams.ui.components.SwitchRow
import app.grams.ui.components.ValueText
import app.grams.ui.components.heroSurface
import app.grams.ui.gallery.QueueCounts
import app.grams.ui.gallery.syncHeadline
import app.grams.ui.halftone.HalftoneField
import app.grams.ui.halftone.HalftoneOrb
import app.grams.ui.halftone.halftone
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsIcons
import app.grams.ui.theme.GramsShapes

@Composable
fun SyncScreen(settings: AppSettings) {
    val container = LocalContainer.current
    val vm: SyncViewModel = viewModel { SyncViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val logs by vm.logs.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showFolders by remember { mutableStateOf(false) }
    var batteryUnrestricted by remember { mutableStateOf(true) }
    var access by remember { mutableStateOf(MediaAccess.state(context)) }

    LifecycleResumeEffect(Unit) {
        val pm = context.getSystemService(PowerManager::class.java)
        batteryUnrestricted = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        access = MediaAccess.state(context)
        onPauseOrDispose { }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item(key = "header") { SyncHeader(state, queue, settings) }
        item(key = "status") {
            StatusCard(
                state = state,
                queue = queue,
                inCloud = stats.items,
                paused = settings.paused,
                onSyncNow = vm::syncNow,
                onTogglePause = { vm.setPaused(!settings.paused) },
            )
        }
        item(key = "stats") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("In cloud", Format.count(stats.items), Modifier.weight(1f))
                StatTile("Waiting", Format.count(queue.pending + queue.uploading), Modifier.weight(1f))
                StatTile(
                    "Failed",
                    Format.count(queue.failed),
                    Modifier.weight(1f),
                    action = if (queue.failed > 0) "Retry" else null,
                    onClick = if (queue.failed > 0) vm::retryFailed else null,
                )
            }
        }
        if (!access.hasFullAccess && settings.uploadEnabled) {
            item(key = "access") {
                HeroCard(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(GramsIcons.Alert, null, tint = Grams.colors.foreground, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Grams can't see all your photos", style = Grams.type.bodyStrong, color = Grams.colors.foreground)
                            Text(
                                "Allow access to all photos and videos so new shots can be backed up.",
                                style = Grams.type.small,
                                color = Grams.colors.muted,
                            )
                        }
                    }
                }
            }
        }
        item(key = "backup") {
            SettingsGroup(
                "Backup",
                footer = "Photos are sent as files, so Telegram stores the exact original bytes: no compression, EXIF and location kept.",
            ) {
                SwitchRow(
                    "Back up this phone",
                    settings.uploadEnabled,
                    { vm.set(Keys.UPLOAD_ENABLED, it) },
                    subtitle = "Upload new photos and videos to your group",
                    icon = GramsIcons.CloudUpload,
                )
                SwitchRow(
                    "Instant upload",
                    settings.instantUpload,
                    { vm.set(Keys.INSTANT_UPLOAD, it) },
                    subtitle = "Start uploading the second a photo is saved. Keeps a quiet notification.",
                    icon = GramsIcons.Zap,
                    enabled = settings.uploadEnabled,
                )
                SettingsRow(
                    "Folders",
                    subtitle = when {
                        settings.allFolders -> "Every folder on this phone"
                        settings.folders.size == 1 -> settings.folders.first().trimEnd('/')
                        else -> "${settings.folders.size} folders"
                    },
                    icon = GramsIcons.Folder,
                    enabled = settings.uploadEnabled,
                    onClick = {
                        vm.loadFolders()
                        showFolders = true
                    },
                )
                SwitchRow("Photos", settings.includePhotos, { vm.set(Keys.INCLUDE_PHOTOS, it, rescan = true) }, icon = GramsIcons.Camera, enabled = settings.uploadEnabled)
                SwitchRow("Videos", settings.includeVideos, { vm.set(Keys.INCLUDE_VIDEOS, it, rescan = true) }, icon = GramsIcons.Video, enabled = settings.uploadEnabled)
                Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
                    Text("Back up", style = Grams.type.bodyStrong, color = Grams.colors.foreground)
                    Spacer(Modifier.height(10.dp))
                    HeroTabs(
                        options = listOf("Everything", "From now on"),
                        selected = if (settings.uploadSince == 0L) 0 else 1,
                        onSelect = { vm.setBackupSince(everything = it == 0) },
                        modifier = Modifier.fillMaxWidth(),
                        compact = true,
                    )
                    if (settings.uploadSince > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text("Items taken since ${Format.day(settings.uploadSince)}", style = Grams.type.small, color = Grams.colors.muted)
                    }
                }
            }
        }
        item(key = "reverse") {
            SettingsGroup(
                "From the cloud",
                footer = "Originals are saved to Pictures/Grams and verified byte for byte against the upload.",
            ) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Text("Reverse sync", style = Grams.type.bodyStrong, color = Grams.colors.foreground)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when (settings.reverseMode) {
                            ReverseMode.OFF -> "Only this phone's uploads appear in the library."
                            ReverseMode.PREVIEWS -> "See everything in the group as light previews. Download originals when you want them."
                            ReverseMode.ORIGINALS -> "Download every original from the group onto this phone automatically."
                        },
                        style = Grams.type.small,
                        color = Grams.colors.muted,
                        modifier = Modifier.animateContentSize(),
                    )
                    Spacer(Modifier.height(12.dp))
                    HeroTabs(
                        options = listOf("Off", "Previews", "Originals"),
                        selected = settings.reverseMode.ordinal,
                        onSelect = { vm.setReverseMode(ReverseMode.entries[it]) },
                        modifier = Modifier.fillMaxWidth(),
                        icons = listOf(null, GramsIcons.Eye, GramsIcons.Download),
                    )
                }
            }
        }
        item(key = "conditions") {
            SettingsGroup("Conditions") {
                SwitchRow(
                    "Wi-Fi only",
                    settings.wifiOnly,
                    { vm.set(Keys.WIFI_ONLY, it) },
                    subtitle = "Hold all transfers until you're on an unmetered network",
                    icon = GramsIcons.Wifi,
                )
                SwitchRow(
                    "Videos on Wi-Fi only",
                    settings.videosWifiOnly,
                    { vm.set(Keys.VIDEOS_WIFI_ONLY, it) },
                    subtitle = "Photos still go up instantly on mobile data",
                    icon = GramsIcons.Video,
                    enabled = !settings.wifiOnly,
                )
                SwitchRow(
                    "Only while charging",
                    settings.chargingOnly,
                    { vm.set(Keys.CHARGING_ONLY, it) },
                    icon = GramsIcons.Battery,
                )
                SettingsRow(
                    "Battery usage",
                    subtitle = if (batteryUnrestricted) "Unrestricted · background sync is reliable" else "Optimized · Android may delay uploads",
                    icon = GramsIcons.Shield,
                    onClick = {
                        val intent = if (batteryUnrestricted) {
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        } else {
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                        }
                        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    },
                    trailing = { ValueText(if (batteryUnrestricted) "Unrestricted" else "Fix") },
                )
            }
        }
        item(key = "activity") {
            ActivityLog(logs, onClear = vm::clearLog)
        }
    }

    if (showFolders) {
        FolderPicker(
            folders = vm.folders.collectAsStateWithLifecycle().value,
            allFolders = settings.allFolders,
            selected = settings.folders,
            onDismiss = { showFolders = false },
            onSave = { all, chosen ->
                vm.setFolders(all, chosen)
                showFolders = false
            },
        )
    }
}

@Composable
private fun SyncHeader(state: SyncState, queue: QueueCounts, settings: AppSettings) {
    val c = Grams.colors
    val (headline, active) = syncHeadline(state, queue)
    Column(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 18.dp, start = 4.dp, end = 4.dp),
    ) {
        StatusChip(if (settings.paused) "Paused" else if (active) "Live" else "Idle", pulsing = active && !settings.paused)
        Spacer(Modifier.height(18.dp))
        Text("Sync", style = Grams.type.hero, color = c.foreground)
        Spacer(Modifier.height(8.dp))
        Text(
            if (settings.paused) "Paused · nothing will upload or download" else "$headline · last synced ${Format.relative(settings.lastSyncAt)}",
            style = Grams.type.body,
            color = c.muted,
        )
    }
}

@Composable
private fun StatusCard(
    state: SyncState,
    queue: QueueCounts,
    inCloud: Int,
    paused: Boolean,
    onSyncNow: () -> Unit,
    onTogglePause: () -> Unit,
) {
    val c = Grams.colors
    val transfer = state.transfer
    val target = when {
        transfer != null && state.total > 0 -> ((state.done + transfer.fraction) / state.total).coerceIn(0f, 1f)
        transfer != null -> transfer.fraction
        state.previewsTotal > 0 -> state.previewsDone.toFloat() / state.previewsTotal
        else -> {
            val waiting = queue.pending + queue.uploading + queue.failed
            if (inCloud + waiting == 0) 0.06f else inCloud.toFloat() / (inCloud + waiting)
        }
    }
    val progress by animateFloatAsState(target, animationSpec = tween(600), label = "orb")

    Column(
        Modifier
            .fillMaxWidth()
            .heroSurface(GramsShapes.xl)
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                HalftoneOrb(progress = { progress }, modifier = Modifier.size(132.dp), cell = 5.dp, moving = state.running)
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                SectionLabel(
                    when {
                        paused -> "Paused"
                        transfer?.direction == TransferDirection.UP -> "Uploading"
                        transfer?.direction == TransferDirection.DOWN -> "Downloading"
                        state.phase == SyncPhase.PREVIEWS -> "Previews"
                        state.running -> "Working"
                        state.phase == SyncPhase.ERROR -> "Attention"
                        state.phase == SyncPhase.WAITING -> "Waiting"
                        else -> "Status"
                    },
                )
                Spacer(Modifier.height(6.dp))
                Text("${(progress * 100).toInt()}%", style = Grams.type.display, color = c.foreground)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        transfer != null -> "${Format.bytes(transfer.bytesDone)} of ${Format.bytes(transfer.bytesTotal)}"
                        state.previewsTotal > 0 -> "${state.previewsDone} of ${state.previewsTotal} previews"
                        else -> state.message ?: if (queue.pending > 0) {
                            "${Format.plural(queue.pending, "item")} waiting"
                        } else {
                            "Everything is in the cloud"
                        }
                    },
                    style = Grams.type.small,
                    color = c.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        AnimatedVisibility(visible = transfer != null) {
            val t = transfer
            Column(Modifier.padding(top = 18.dp)) {
                if (t != null) {
                    HeroProgressBar(t.fraction)
                    Spacer(Modifier.height(8.dp))
                    Row {
                        Text(
                            "${Format.bytes(t.bytesDone)} of ${Format.bytes(t.bytesTotal)}" + if (t.partCount > 1) " · part ${t.part}/${t.partCount}" else "",
                            style = Grams.type.mono,
                            color = c.muted,
                            modifier = Modifier.weight(1f),
                        )
                        Text(Format.speed(t.bytesPerSecond), style = Grams.type.mono, color = c.muted)
                    }
                }
            }
        }
        if (state.lastError != null && !state.running) {
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(GramsShapes.medium)
                    .background(c.surfaceAlt)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(GramsIcons.Alert, null, tint = c.foreground, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(state.lastError.orEmpty(), style = Grams.type.small, color = c.foreground)
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HeroButton(
                if (state.running) "Syncing…" else "Sync now",
                onSyncNow,
                Modifier.weight(1f),
                icon = GramsIcons.Sync,
                loading = state.running,
            )
            HeroButton(
                if (paused) "Resume" else "Pause",
                onTogglePause,
                Modifier.weight(1f),
                variant = ButtonVariant.Flat,
                icon = if (paused) GramsIcons.Play else GramsIcons.Pause,
            )
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier, action: String? = null, onClick: (() -> Unit)? = null) {
    val c = Grams.colors
    Column(
        modifier
            .heroSurface(GramsShapes.large)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .halftone(c.ink.copy(alpha = 0.18f), HalftoneField.Linear(Offset(1f, 1f), Offset(0.35f, 0.2f)), cell = 4.dp)
            .padding(14.dp),
    ) {
        Text(label.uppercase(), style = Grams.type.label, color = c.muted)
        Spacer(Modifier.height(10.dp))
        Text(value, style = Grams.type.number, color = c.foreground)
        if (action != null) {
            Spacer(Modifier.height(6.dp))
            Text(action, style = Grams.type.smallStrong, color = c.foreground)
        }
    }
}

@Composable
private fun ActivityLog(logs: List<LogEntity>, onClear: () -> Unit) {
    val c = Grams.colors
    Column {
        SectionLabel("Activity", Modifier.padding(start = 6.dp, bottom = 10.dp)) {
            if (logs.isNotEmpty()) {
                Text(
                    "Clear",
                    style = Grams.type.smallStrong,
                    color = c.muted,
                    modifier = Modifier
                        .clip(GramsShapes.small)
                        .clickable(onClick = onClear)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .heroSurface(GramsShapes.xl)
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            if (logs.isEmpty()) {
                Text("Nothing yet. Uploads, downloads and problems show up here.", style = Grams.type.small, color = c.muted, modifier = Modifier.padding(vertical = 10.dp))
            }
            logs.forEach { entry ->
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (entry.level == "INFO") c.faint else c.foreground),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(entry.message, style = if (entry.level == "INFO") Grams.type.small else Grams.type.smallStrong, color = c.foreground)
                        Text(Format.relative(entry.time), style = Grams.type.mono, color = c.muted)
                    }
                }
            }
        }
    }
}
