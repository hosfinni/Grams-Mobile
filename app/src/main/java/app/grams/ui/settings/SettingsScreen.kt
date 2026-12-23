package app.grams.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.grams.BuildConfig
import app.grams.data.settings.AppSettings
import app.grams.data.settings.Keys
import app.grams.data.settings.ThemeMode
import app.grams.media.MediaAccess
import app.grams.sync.SyncEngine
import app.grams.telegram.TelegramEndpoint
import app.grams.ui.LocalContainer
import app.grams.ui.common.Format
import app.grams.ui.common.LocalToast
import app.grams.ui.components.ButtonSize
import app.grams.ui.components.ButtonVariant
import app.grams.ui.components.HalftoneAvatar
import app.grams.ui.components.HeroButton
import app.grams.ui.components.HeroCard
import app.grams.ui.components.HeroDialog
import app.grams.ui.components.HeroDivider
import app.grams.ui.components.HeroInput
import app.grams.ui.components.HeroSpinner
import app.grams.ui.components.HeroTabs
import app.grams.ui.components.SettingsGroup
import app.grams.ui.components.SettingsRow
import app.grams.ui.components.StatusChip
import app.grams.ui.components.SwitchRow
import app.grams.ui.components.ValueText
import app.grams.ui.components.heroSurface
import app.grams.ui.gallery.authenticate
import app.grams.ui.halftone.HalftoneField
import app.grams.ui.halftone.halftone
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsIcons
import app.grams.ui.theme.GramsShapes
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(settings: AppSettings) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val vm: SettingsViewModel = viewModel { SettingsViewModel(container) }
    val stats by vm.stats.collectAsStateWithLifecycle()
    val cache by vm.cache.collectAsStateWithLifecycle()
    val check by vm.check.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val toast = LocalToast.current
    val context = LocalContext.current

    var access by remember { mutableStateOf(MediaAccess.state(context)) }
    var editServer by remember { mutableStateOf(false) }
    var editDevice by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var howItWorks by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = MediaAccess.state(context)
    }
    LifecycleResumeEffect(Unit) {
        access = MediaAccess.state(context)
        vm.refreshCache()
        onPauseOrDispose { }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item(key = "header") {
            Column(Modifier.statusBarsPadding().padding(top = 18.dp, start = 4.dp, end = 4.dp)) {
                StatusChip("Grams ${BuildConfig.VERSION_NAME}", tone = app.grams.ui.components.ChipTone.Outline)
                Spacer(Modifier.height(18.dp))
                Text("Settings", style = Grams.type.hero, color = Grams.colors.foreground)
            }
        }

        item(key = "identity") {
            IdentityCard(settings, stats.items, check, onCheck = vm::checkConnection)
        }

        item(key = "telegram") {
            SettingsGroup("Telegram", footer = "Every device must use the same bot: Telegram file ids only work for the bot that uploaded them.") {
                SettingsRow(
                    "Library index",
                    subtitle = "Revision ${settings.manifestRev} · pinned in the group",
                    icon = GramsIcons.Database,
                    onClick = {
                        vm.republishIndex { ok -> toast.show(if (ok) "Library index republished" else "Couldn't republish the index", GramsIcons.Database) }
                    },
                    trailing = { if (busy) HeroSpinner(size = 18.dp) else ValueText("Republish") },
                )
                SwitchRow(
                    "Silent uploads",
                    settings.silentUploads,
                    { vm.set(Keys.SILENT_UPLOADS, it) },
                    subtitle = "Don't notify group members for every photo",
                    icon = GramsIcons.Bell,
                )
                SettingsRow(
                    "Device name",
                    subtitle = "Shown on uploads from this phone",
                    icon = GramsIcons.Phone,
                    onClick = { editDevice = true },
                    trailing = { ValueText(settings.deviceName) },
                )
            }
        }

        item(key = "appearance") {
            SettingsGroup("Appearance") {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Text("Theme", style = Grams.type.bodyStrong, color = Grams.colors.foreground)
                    Spacer(Modifier.height(10.dp))
                    HeroTabs(
                        options = listOf("System", "Light", "Dark"),
                        selected = settings.themeMode.ordinal,
                        onSelect = { vm.set(Keys.THEME_MODE, ThemeMode.entries[it].name) },
                        icons = listOf(GramsIcons.Phone, GramsIcons.Sun, GramsIcons.Moon),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(18.dp))
                    Text("Grid density", style = Grams.type.bodyStrong, color = Grams.colors.foreground)
                    Spacer(Modifier.height(10.dp))
                    val densities = listOf(3, 4, 5)
                    HeroTabs(
                        options = listOf("Roomy", "Balanced", "Dense"),
                        selected = densities.indexOf(settings.gridColumns).coerceAtLeast(0),
                        onSelect = { vm.set(Keys.GRID_COLUMNS, densities[it]) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

            }
        }

        item(key = "permissions") {
            SettingsGroup("Permissions") {
                PermissionRow(
                    "Photos and videos",
                    when {
                        access.hasFullAccess -> "Full access"
                        access.partial -> "Limited · new photos may be missed"
                        else -> "Not allowed"
                    },
                    access.hasFullAccess,
                    GramsIcons.Gallery,
                ) {
                    if (access.partial || access.hasAnyAccess) openAppSettings(context) else permissionLauncher.launch(MediaAccess.mediaPermissions)
                }
                PermissionRow(
                    "Photo locations",
                    if (access.location) "GPS tags are preserved" else "Android strips GPS from uploads",
                    access.location,
                    GramsIcons.MapPin,
                ) { permissionLauncher.launch(arrayOf(android.Manifest.permission.ACCESS_MEDIA_LOCATION)) }
                PermissionRow(
                    "Notifications",
                    if (access.notifications) "Progress and instant upload status" else "Off",
                    access.notifications,
                    GramsIcons.Bell,
                ) { permissionLauncher.launch(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS)) }
            }
        }

        item(key = "storage") {
            SettingsGroup("Storage", footer = "Originals pulled from the cloud are saved to Pictures/Grams and show up in Google Photos.") {
                SettingsRow(
                    "Preview cache",
                    subtitle = "${Format.bytes(cache.bytes)} · ${Format.plural(cache.count, "preview")}",
                    icon = GramsIcons.Layers,
                    onClick = { vm.clearPreviews { toast.show("Previews cleared", GramsIcons.Check) } },
                    trailing = { ValueText("Clear") },
                )
            }
        }

        item(key = "advanced") {
            SettingsGroup("Advanced") {
                SettingsRow(
                    "Bot API server",
                    subtitle = if (settings.endpointIsOfficial) "api.telegram.org" else settings.apiBaseUrl,
                    icon = GramsIcons.Server,
                    onClick = { editServer = true },
                )
                SettingsRow(
                    "Large files",
                    subtitle = if (settings.endpointIsOfficial) {
                        "Split into ${SyncEngine.OFFICIAL_PART_BYTES / (1024 * 1024)} MB parts so bots can download them again"
                    } else {
                        "Sent whole, up to 2 GB (self-hosted server)"
                    },
                    icon = GramsIcons.Video,
                )
            }
        }

        item(key = "about") {
            SettingsGroup("About") {
                SettingsRow(
                    "How Grams works",
                    subtitle = "Where your photos live and how devices find them",
                    icon = GramsIcons.Info,
                    onClick = { howItWorks = !howItWorks },
                    trailing = {
                        Icon(
                            GramsIcons.ChevronRight,
                            null,
                            tint = Grams.colors.faint,
                            modifier = Modifier.size(18.dp).then(Modifier.clip(CircleShape)),
                        )
                    },
                )
                AnimatedVisibility(howItWorks) {
                    Text(
                        "Each photo is uploaded to your group as a file, so Telegram keeps the original bytes. " +
                            "A small JPEG preview travels with it. Grams keeps a library index (a compressed list of every item, " +
                            "its checksum and its Telegram file ids) pinned in the group. Every device reads that index to " +
                            "show the full library, downloads previews to browse, and fetches originals on demand. " +
                            "Files larger than 19 MB are split into parts because bots can only download 20 MB per file.",
                        style = Grams.type.small,
                        color = Grams.colors.muted,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp).animateContentSize(),
                    )
                }
                HeroDivider(inset = 18.dp)
                SettingsRow("Fonts", subtitle = "Archivo, Geist and Geist Mono · SIL Open Font License", icon = GramsIcons.Sparkles)
                SettingsRow("Version", subtitle = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", icon = GramsIcons.Phone)
            }
        }

        item(key = "danger") {
            HeroButton(
                "Disconnect this phone",
                { confirmDisconnect = true },
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Bordered,
                icon = GramsIcons.LogOut,
                size = ButtonSize.Lg,
            )
        }
    }

    if (editServer) {
        TextInputDialog(
            title = "Bot API server",
            label = "Server URL",
            initial = settings.apiBaseUrl,
            description = "Self-hosting telegram-bot-api lifts the bot limits to 2 GB per file. Must be reachable from this phone.",
            onDismiss = { editServer = false },
            resetText = "Use official",
            onReset = {
                vm.setApiBaseUrl(TelegramEndpoint.OFFICIAL_BASE_URL)
                editServer = false
            },
            onSave = {
                vm.setApiBaseUrl(it.ifBlank { TelegramEndpoint.OFFICIAL_BASE_URL })
                editServer = false
            },
        )
    }
    if (editDevice) {
        TextInputDialog(
            title = "Device name",
            label = "Name",
            initial = settings.deviceName,
            onDismiss = { editDevice = false },
            onSave = {
                if (it.isNotBlank()) vm.set(Keys.DEVICE_NAME, it.trim())
                editDevice = false
            },
        )
    }
    if (confirmDisconnect) {
        HeroDialog(
            title = "Disconnect this phone?",
            message = "Grams forgets the bot token, folders and folder locks on this phone. Photos remain in Telegram and your phone gallery. If you reconnect, they will appear in Library.",
            confirmText = "Disconnect",
            icon = GramsIcons.LogOut,
            onDismiss = { confirmDisconnect = false },
            onConfirm = {
                confirmDisconnect = false
                scope.launch {
                    if (container.db.folders().hasLockedFolders()) {
                        authenticate(context, "Disconnect and forget folder locks")?.let {
                            toast.show(it, GramsIcons.Alert)
                            return@launch
                        }
                    }
                    vm.disconnect { toast.show("Disconnected", GramsIcons.LogOut) }
                }
            },
        )
    }
}

@Composable
private fun IdentityCard(settings: AppSettings, items: Int, check: ConnectionCheck, onCheck: () -> Unit) {
    val c = Grams.colors
    Column(
        Modifier
            .fillMaxWidth()
            .heroSurface(GramsShapes.xl),
    ) {
        Box(Modifier.fillMaxWidth().height(88.dp)) {
            Box(
                Modifier
                    .matchParentSize()
                    .halftone(c.ink, HalftoneField.Linear(Offset(1f, 0f), Offset(0.1f, 1.1f)), cell = 6.dp),
            )
            // The avatar straddles the banner edge, like a profile card.
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = 16.dp, y = 34.dp)
                    .clip(CircleShape)
                    .background(c.surface)
                    .padding(5.dp),
            ) {
                HalftoneAvatar(settings.botName ?: "G", size = 64.dp)
            }
        }
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                HeroButton(
                    "Check",
                    onCheck,
                    variant = ButtonVariant.Flat,
                    size = ButtonSize.Sm,
                    icon = GramsIcons.Activity,
                    loading = check == ConnectionCheck.Running,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(settings.botName ?: "Bot", style = Grams.type.headline, color = c.foreground)
            Text("@${settings.botUsername.orEmpty()}", style = Grams.type.mono, color = c.muted)
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(GramsShapes.large)
                    .background(c.surfaceAlt)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(GramsIcons.Users, null, tint = c.foreground, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(settings.chatTitle ?: "Group", style = Grams.type.bodyStrong, color = c.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${settings.chatId ?: ""} · ${Format.plural(items, "item")}", style = Grams.type.mono, color = c.muted)
                }
            }
            if (check is ConnectionCheck.Done) {
                Spacer(Modifier.height(14.dp))
                check.lines.forEach { (text, ok) ->
                    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (ok) GramsIcons.CheckCircle else GramsIcons.Alert, null, tint = if (ok) c.foreground else c.foreground, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(text, style = if (ok) Grams.type.small else Grams.type.smallStrong, color = if (ok) c.muted else c.foreground)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(title: String, subtitle: String, granted: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, onFix: () -> Unit) {
    SettingsRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        onClick = if (granted) null else onFix,
        trailing = {
            if (granted) {
                Icon(GramsIcons.CheckCircle, null, tint = Grams.colors.foreground, modifier = Modifier.size(22.dp))
            } else {
                ValueText("Allow")
            }
        },
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    description: String? = null,
    resetText: String? = null,
    onReset: (() -> Unit)? = null,
) {
    var value by remember { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss) {
        HeroCard(Modifier.fillMaxWidth(), padding = PaddingValues(24.dp)) {
            Text(title, style = Grams.type.headline, color = Grams.colors.foreground)
            Spacer(Modifier.height(16.dp))
            HeroInput(value = value, onValueChange = { value = it }, label = label, description = description, mono = true)
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (resetText != null && onReset != null) {
                    HeroButton(resetText, onReset, Modifier.weight(1f), variant = ButtonVariant.Flat)
                } else {
                    HeroButton("Cancel", onDismiss, Modifier.weight(1f), variant = ButtonVariant.Flat)
                }
                HeroButton("Save", { onSave(value) }, Modifier.weight(1f))
            }
        }
    }
}

private fun openAppSettings(context: android.content.Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

