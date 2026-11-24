package app.grams.ui.setup

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.grams.data.settings.AppSettings
import app.grams.data.settings.ReverseMode
import app.grams.media.MediaAccess
import app.grams.telegram.TgChat
import app.grams.ui.LocalContainer
import app.grams.ui.common.Format
import app.grams.ui.components.ButtonSize
import app.grams.ui.components.ButtonVariant
import app.grams.ui.components.HalftoneAvatar
import app.grams.ui.components.HeroButton
import app.grams.ui.components.HeroCard
import app.grams.ui.components.HeroInput
import app.grams.ui.components.HeroSpinner
import app.grams.ui.components.HeroTabs
import app.grams.ui.components.IconTile
import app.grams.ui.components.SectionLabel
import app.grams.ui.components.SettingsGroup
import app.grams.ui.components.SettingsRow
import app.grams.ui.components.StatusChip
import app.grams.ui.components.SwitchRow
import app.grams.ui.components.heroSurface
import app.grams.ui.halftone.HalftoneField
import app.grams.ui.halftone.HalftoneSphere
import app.grams.ui.halftone.halftone
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsIcons
import app.grams.ui.theme.GramsShapes

@Composable
fun SetupFlow(initial: AppSettings) {
    val container = LocalContainer.current
    val vm: SetupViewModel = viewModel { SetupViewModel(container, initial) }
    val state by vm.state.collectAsStateWithLifecycle()

    BackHandler(enabled = state.step != SetupStep.WELCOME) { vm.back() }

    AnimatedContent(
        targetState = state.step,
        transitionSpec = {
            val forward = targetState.ordinal > initialState.ordinal
            (slideInHorizontally { if (forward) it / 4 else -it / 4 } + fadeIn()) togetherWith
                (slideOutHorizontally { if (forward) -it / 4 else it / 4 } + fadeOut())
        },
        label = "setup",
    ) { step ->
        when (step) {
            SetupStep.WELCOME -> WelcomeStep(onStart = { vm.go(SetupStep.BOT) })
            SetupStep.BOT -> BotStep(state, vm)
            SetupStep.GROUP -> GroupStep(state, vm)
            SetupStep.ACCESS -> AccessStep(vm)
            SetupStep.PREFERENCES -> PreferencesStep(state, vm)
        }
    }
}

@Composable
private fun WelcomeStep(onStart: () -> Unit) {
    val c = Grams.colors
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.62f)
                .halftone(c.ink, HalftoneField.Linear(Offset(0.5f, 0f), Offset(0.5f, 1f)), cell = 8.dp, amount = { 0.9f }),
        )
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 70.dp)
                .size(300.dp)
                .clip(CircleShape)
                .background(c.background),
            contentAlignment = Alignment.Center,
        ) {
            HalftoneSphere(Modifier.size(268.dp), cell = 6.dp)
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
        ) {
            Text("Grams", style = Grams.type.hero.copy(fontSize = Grams.type.hero.fontSize * 1.45f, lineHeight = Grams.type.hero.lineHeight * 1.45f), color = c.foreground)
            Spacer(Modifier.height(10.dp))
            Text(
                "Your gallery, backed up to a private Telegram group and synced to every phone you own.",
                style = Grams.type.body,
                color = c.muted,
            )
            Spacer(Modifier.height(22.dp))
            Feature(GramsIcons.Sparkles, "Original quality", "Sent as files. Never recompressed.")
            Feature(GramsIcons.Zap, "Instant", "Uploads start the moment you take a shot.")
            Feature(GramsIcons.Users, "Yours", "A bot and a group you own. No new account.")
            Spacer(Modifier.height(24.dp))
            HeroButton("Get started", onStart, Modifier.fillMaxWidth(), size = ButtonSize.Lg, trailingIcon = GramsIcons.ChevronRight)
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, text: String) {
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, size = 34.dp)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = Grams.type.bodyStrong, color = Grams.colors.foreground)
            Text(text, style = Grams.type.small, color = Grams.colors.muted)
        }
    }
}

/** Shared frame for the numbered steps: progress, title, scrollable body, sticky actions. */
@Composable
private fun StepFrame(
    index: Int,
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    actions: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Grams.colors
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            app.grams.ui.components.HeroIconButton(GramsIcons.Back, "Back", onBack, variant = ButtonVariant.Light)
            Spacer(Modifier.width(12.dp))
            StepDots(index = index, total = 4, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(52.dp))
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            SectionLabel("Step ${index + 1} of 4")
            Spacer(Modifier.height(10.dp))
            Text(title, style = Grams.type.display, color = c.foreground)
            Spacer(Modifier.height(10.dp))
            Text(subtitle, style = Grams.type.body, color = c.muted)
            Spacer(Modifier.height(26.dp))
            content()
            Spacer(Modifier.height(24.dp))
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), content = actions)
    }
}

@Composable
private fun StepDots(index: Int, total: Int, modifier: Modifier = Modifier) {
    val c = Grams.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { i ->
            val fill by animateFloatAsState(if (i <= index) 1f else 0f, label = "dot")
            Box(
                Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(GramsShapes.pill)
                    .background(c.surfaceHigh),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fill)
                        .clip(GramsShapes.pill)
                        .background(c.accent),
                )
            }
        }
    }
}

@Composable
private fun BotStep(state: SetupState, vm: SetupViewModel) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var advanced by remember { mutableStateOf(!state.baseUrl.trimEnd('/').equals(app.grams.telegram.TelegramEndpoint.OFFICIAL_BASE_URL, true)) }
    StepFrame(
        index = 0,
        title = "Connect a bot",
        subtitle = "Grams talks to Telegram through a bot you create. It takes a minute and is free.",
        onBack = vm::back,
        actions = {
            if (state.bot == null) {
                HeroButton(
                    "Verify token",
                    vm::verifyToken,
                    Modifier.fillMaxWidth(),
                    size = ButtonSize.Lg,
                    loading = state.verifying,
                    enabled = state.token.isNotBlank(),
                )
            } else {
                HeroButton("Continue", { vm.go(SetupStep.GROUP) }, Modifier.fillMaxWidth(), size = ButtonSize.Lg, trailingIcon = GramsIcons.ChevronRight)
            }
        },
    ) {
        Instructions(
            listOf(
                "Open @BotFather in Telegram and send /newbot." to
                    "Tap Open @BotFather below. Telegram opens a chat with its official bot maker. Tap Start if you see it. Type /newbot into the message box and send it. BotFather will ask what you want to call your bot.",
                "Pick a name and a username ending in “bot”." to
                    "First send a friendly name, such as My Photo Box. Next send a unique username, such as MyPhotoBox123_bot. If BotFather says that name is taken, add different numbers and try again.",
                "Copy the token BotFather replies with and paste it below." to
                    "BotFather sends a long code containing a colon, like 123456789:ABC…. This is your bot token, not its username. Copy the whole code. Return to Grams, tap Paste, then Verify token. When your bot appears with Verified, tap Continue. Keep this code private: anyone with it can access your photos. For another phone, use this same token.",
            ),
        )
        Spacer(Modifier.height(14.dp))
        HeroButton(
            "Open @BotFather",
            { openLink(context, "https://t.me/BotFather") },
            variant = ButtonVariant.Bordered,
            icon = GramsIcons.Send,
            size = ButtonSize.Sm,
        )
        Spacer(Modifier.height(22.dp))
        HeroInput(
            value = state.token,
            onValueChange = vm::setToken,
            label = "Bot token",
            placeholder = "123456789:AAH…",
            leadingIcon = GramsIcons.Key,
            mono = true,
            error = state.tokenError,
            description = "Stored encrypted on this phone. Use the same bot on every device.",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.verifyToken() }),
            trailing = {
                if (state.token.isEmpty()) {
                    HeroButton(
                        "Paste",
                        { clipboard.getText()?.text?.let(vm::setToken) },
                        variant = ButtonVariant.Light,
                        size = ButtonSize.Sm,
                    )
                }
            },
        )
        AnimatedVisibility(visible = state.bot != null) {
            val bot = state.bot
            if (bot != null) {
                HeroCard(Modifier.padding(top = 18.dp).fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HalftoneAvatar(bot.firstName, size = 52.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(bot.firstName, style = Grams.type.title, color = Grams.colors.foreground)
                            Text("@${bot.username.orEmpty()}", style = Grams.type.mono, color = Grams.colors.muted)
                        }
                        StatusChip("Verified")
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        SettingsRow(
            "Custom Bot API server",
            subtitle = if (advanced) "For files over 20 MB without splitting" else "Optional, for self-hosted servers",
            icon = GramsIcons.Server,
            onClick = { advanced = !advanced },
            trailing = { app.grams.ui.components.HeroSwitch(advanced, null) },
        )
        AnimatedVisibility(visible = advanced) {
            HeroInput(
                value = state.baseUrl,
                onValueChange = vm::setBaseUrl,
                label = "Server URL",
                placeholder = "https://api.telegram.org",
                mono = true,
                modifier = Modifier.padding(top = 8.dp),
                description = "Leave as api.telegram.org unless you run telegram-bot-api yourself.",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
        }
    }
}

@Composable
private fun GroupStep(state: SetupState, vm: SetupViewModel) {
    val context = LocalContext.current
    val c = Grams.colors
    val username = state.bot?.username.orEmpty()
    StepFrame(
        index = 1,
        title = "Pick your cloud",
        subtitle = "Your photos live in a Telegram group. Use a new, private group just for Grams.",
        onBack = vm::back,
        actions = {
            val check = state.check
            HeroButton(
                "Use this group",
                { vm.go(SetupStep.ACCESS) },
                Modifier.fillMaxWidth(),
                size = ButtonSize.Lg,
                enabled = check?.ready == true,
                trailingIcon = GramsIcons.ChevronRight,
            )
        },
    ) {
        Instructions(
            listOf(
                "Tap below and choose a group (or create one) for @$username." to
                    "Tap Add @$username to a group. In Telegram, choose a private group used only for your photos. If you need a new group, create one in Telegram first, then return and tap this button again. Do not use a public group or invite people who should not see your photos.",
                "Keep the admin rights Telegram suggests: pin and delete messages." to
                    "Accept the suggested administrator permissions. If the bot is already a member, open the group name, tap the edit pencil, then Administrators, and add your bot. Turn on Pin messages and Delete messages, then save. Pinning helps your other phones find the library; deleting lets Grams remove recent file messages.",
                "Come back here; the group appears automatically." to
                    "Return to Grams and tap your group under Groups found. Wait for the checks, then tap Use this group. If nothing appears, send /start in that Telegram group and return to Grams. On a second phone, use the same bot and group. The group id field is an optional fallback, not a phone number or group name.",
            ),
        )
        Spacer(Modifier.height(14.dp))
        HeroButton(
            "Add @$username to a group",
            { openLink(context, "https://t.me/$username?startgroup=grams&admin=pin_messages+delete_messages") },
            icon = GramsIcons.Users,
            variant = ButtonVariant.Bordered,
        )
        Spacer(Modifier.height(24.dp))

        SectionLabel("Groups found") {
            if (state.listening) {
                HeroSpinner(size = 14.dp, stroke = 1.5.dp)
                Spacer(Modifier.width(8.dp))
                Text("Listening", style = Grams.type.label, color = c.muted)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (state.detected.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .clip(GramsShapes.xl)
                    .background(c.surfaceAlt)
                    .halftone(c.ink.copy(alpha = 0.22f), HalftoneField.Radial(Offset(0.5f, 0.5f), 0.7f), cell = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Waiting for @$username to join a group…",
                    style = Grams.type.small,
                    color = c.foreground,
                    modifier = Modifier.clip(GramsShapes.pill).background(c.surfaceAlt).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        } else {
            Column(Modifier.fillMaxWidth().heroSurface(GramsShapes.xl).padding(vertical = 6.dp)) {
                state.detected.forEach { chat ->
                    DetectedGroup(chat, selected = state.check?.chat?.id == chat.id, checking = state.checking) { vm.checkGroup(chat.id) }
                }
            }
        }

        if (state.detected.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Setting up another phone? The bot is already in your group: just send any message there and it will show up here.",
                style = Grams.type.small,
                color = c.muted,
            )
        }

        AnimatedVisibility(visible = state.check != null) {
            state.check?.let { GroupChecklist(it) }
        }

        state.groupError?.let {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(GramsIcons.Alert, null, tint = c.foreground, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(it, style = Grams.type.small, color = c.foreground)
            }
        }

        Spacer(Modifier.height(22.dp))
        HeroInput(
            value = state.manualChatId,
            onValueChange = vm::setManualChatId,
            label = "Or enter a group id",
            placeholder = "-1001234567890",
            leadingIcon = GramsIcons.Hash,
            mono = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { vm.checkManual() }),
            trailing = {
                if (state.manualChatId.isNotBlank()) {
                    HeroButton("Check", vm::checkManual, variant = ButtonVariant.Solid, size = ButtonSize.Sm, loading = state.checking)
                }
            },
        )
    }
}

@Composable
private fun DetectedGroup(chat: TgChat, selected: Boolean, checking: Boolean, onClick: () -> Unit) {
    SettingsRow(
        title = chat.displayTitle,
        subtitle = chat.id.toString(),
        icon = GramsIcons.Users,
        onClick = onClick,
        trailing = {
            when {
                selected && checking -> HeroSpinner(size = 18.dp)
                selected -> Icon(GramsIcons.CheckCircle, null, tint = Grams.colors.foreground, modifier = Modifier.size(22.dp))
                else -> Icon(GramsIcons.Circle, null, tint = Grams.colors.faint, modifier = Modifier.size(22.dp))
            }
        },
    )
}

@Composable
private fun GroupChecklist(check: GroupCheck) {
    val c = Grams.colors
    HeroCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HalftoneAvatar(check.chat.displayTitle, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(check.chat.displayTitle, style = Grams.type.title, color = c.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (check.chat.type == "supergroup") "Supergroup" else "Group", style = Grams.type.small, color = c.muted)
            }
        }
        Spacer(Modifier.height(14.dp))
        CheckLine("Bot is a member", check.botIsMember, required = true)
        CheckLine("Can pin the library index", check.canPin, hint = "Needed so your other devices can find your photos")
        CheckLine("Can delete messages", check.canDelete, hint = "Lets you remove photos from the cloud")
        check.existingItems?.let { n ->
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(GramsShapes.medium).background(c.surfaceAlt).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(GramsIcons.Database, null, tint = c.foreground, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text("Existing library found: ${Format.plural(n, "item")}. This phone will join it.", style = Grams.type.small, color = c.foreground)
            }
        }
    }
}

@Composable
private fun CheckLine(text: String, ok: Boolean, required: Boolean = false, hint: String? = null) {
    val c = Grams.colors
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .padding(top = 1.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(if (ok) c.accent else c.surfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (ok) GramsIcons.Check else GramsIcons.Close, null, tint = if (ok) c.onAccent else c.muted, modifier = Modifier.size(12.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(text + if (!ok && required) " (required)" else "", style = Grams.type.bodyStrong, color = c.foreground)
            if (!ok && hint != null) Text(hint, style = Grams.type.small, color = c.muted)
        }
    }
}

@Composable
private fun AccessStep(vm: SetupViewModel) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(MediaAccess.state(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = MediaAccess.state(context)
    }
    LifecycleResumeEffect(Unit) {
        access = MediaAccess.state(context)
        onPauseOrDispose { }
    }
    StepFrame(
        index = 2,
        title = "Allow access",
        subtitle = "Grams needs to see your photos to back them up. Nothing leaves your phone except to your own group.",
        onBack = vm::back,
        actions = {
            if (!access.hasFullAccess || !access.location || !access.notifications) {
                HeroButton(
                    "Allow access",
                    {
                        launcher.launch(
                            MediaAccess.mediaPermissions + arrayOf(
                                android.Manifest.permission.ACCESS_MEDIA_LOCATION,
                                android.Manifest.permission.POST_NOTIFICATIONS,
                            ),
                        )
                    },
                    Modifier.fillMaxWidth(),
                    size = ButtonSize.Lg,
                )
                Spacer(Modifier.height(8.dp))
            }
            HeroButton(
                "Continue",
                { vm.go(SetupStep.PREFERENCES) },
                Modifier.fillMaxWidth(),
                size = ButtonSize.Lg,
                variant = if (access.hasFullAccess) ButtonVariant.Solid else ButtonVariant.Flat,
                trailingIcon = GramsIcons.ChevronRight,
            )
        },
    ) {
        SetupHelp("What should I tap in Android's permission boxes?",
            "Tap Allow access below. Allow photos and videos so Grams can read your camera roll. On Android 13, tap Allow; on newer versions, choose Allow all when offered. Selected photos only will miss future pictures. Photo locations keeps existing GPS tags in backups; it does not track you. Notifications lets Grams show upload progress. You can skip optional permissions and change them later in Settings.")
        SetupHelp("What if I pressed Don't allow?",
            "Tap Allow access again. If Android no longer asks, open your phone's Settings, then Apps, Grams, Permissions. Allow Photos and videos, then return here. Without photo access, this phone cannot back up its camera roll, but it can still view cloud photos.")
        Spacer(Modifier.height(14.dp))
        SettingsGroup(null) {
            PermissionLine(
                GramsIcons.Gallery,
                "Photos and videos",
                when {
                    access.hasFullAccess -> "Full access"
                    access.partial -> "Limited · choose “Allow all” to back up new photos"
                    else -> "Required for backup"
                },
                access.hasFullAccess,
            )
            PermissionLine(GramsIcons.MapPin, "Photo locations", if (access.location) "Location tags are kept in backups" else "Without it Android strips GPS from photos", access.location)
            PermissionLine(GramsIcons.Bell, "Notifications", if (access.notifications) "Upload progress and instant upload" else "Optional, shows upload progress", access.notifications)
        }
        if (access.partial) {
            Spacer(Modifier.height(14.dp))
            HeroButton(
                "Open app settings",
                {
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                variant = ButtonVariant.Bordered,
                size = ButtonSize.Sm,
                icon = GramsIcons.External,
            )
        }
    }
}

@Composable
private fun PermissionLine(icon: ImageVector, title: String, subtitle: String, granted: Boolean) {
    SettingsRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        trailing = {
            if (granted) {
                Icon(GramsIcons.CheckCircle, null, tint = Grams.colors.foreground, modifier = Modifier.size(22.dp))
            } else {
                Icon(GramsIcons.Circle, null, tint = Grams.colors.faint, modifier = Modifier.size(22.dp))
            }
        },
    )
}

@Composable
private fun PreferencesStep(state: SetupState, vm: SetupViewModel) {
    StepFrame(
        index = 3,
        title = "How should this phone sync?",
        subtitle = "You can change any of this later on the Sync page.",
        onBack = vm::back,
        actions = {
            state.finishError?.let {
                Text(it, style = Grams.type.small, color = Grams.colors.foreground)
                Spacer(Modifier.height(8.dp))
            }
            HeroButton("Start syncing", vm::finish, Modifier.fillMaxWidth(), size = ButtonSize.Lg, loading = state.finishing, icon = GramsIcons.Sync)
        },
    ) {
        SetupHelp("Help me choose backup settings",
            "Leave Back up this phone on to send camera photos to your private group. All camera photos includes photos already on this phone. New photos only starts with photos taken from now on. Instant upload watches for new photos while Grams is in the background. For a simple first setup, choose All camera photos and leave Instant upload on. Use Wi-Fi for a large first backup.")
        SetupHelp("What do Off, Previews and Originals mean?",
            "Off hides photos that are only in the cloud. Previews shows small pictures and saves phone space; opening a photo downloads its full version for viewing, with a progress bar. Download original saves a permanent phone copy. Originals saves every cloud photo and video to Pictures/Grams, which can use lots of storage. Choose Previews if you are unsure.")
        SetupHelp("What happens after Start syncing?",
            "Tap Start syncing once and wait for your Library to open. The Sync page shows uploads, downloads and any problems. Keep an internet connection while the first backup runs. If nothing uploads, check photo permission, the Camera folder selection and your Wi-Fi or charging rules on the Sync page. You can change your choices later.")
        Spacer(Modifier.height(14.dp))
        SettingsGroup("Backup") {
            SwitchRow("Back up this phone", state.uploadEnabled, vm::setUploadEnabled, subtitle = "Camera photos and videos", icon = GramsIcons.CloudUpload)
            SwitchRow(
                "Instant upload",
                state.instantUpload,
                vm::setInstant,
                subtitle = "Upload the second a photo is saved",
                icon = GramsIcons.Zap,
                enabled = state.uploadEnabled,
            )
            Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
                Text("Start with", style = Grams.type.bodyStrong, color = Grams.colors.foreground)
                Spacer(Modifier.height(10.dp))
                HeroTabs(
                    options = listOf("All camera photos", "New photos only"),
                    selected = if (state.backupEverything) 0 else 1,
                    onSelect = { vm.setBackupEverything(it == 0) },
                    modifier = Modifier.fillMaxWidth(),
                    compact = true,
                )
            }
        }
        Spacer(Modifier.height(22.dp))
        SettingsGroup("From the cloud") {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Text("Photos from your other devices", style = Grams.type.bodyStrong, color = Grams.colors.foreground)
                Spacer(Modifier.height(4.dp))
                Text(
                    when (state.reverseMode) {
                        ReverseMode.OFF -> "Don't show them on this phone."
                        ReverseMode.PREVIEWS -> "Show light previews; download originals on demand."
                        ReverseMode.ORIGINALS -> "Download every original to this phone."
                    },
                    style = Grams.type.small,
                    color = Grams.colors.muted,
                )
                Spacer(Modifier.height(12.dp))
                HeroTabs(
                    options = listOf("Off", "Previews", "Originals"),
                    selected = state.reverseMode.ordinal,
                    onSelect = { vm.setReverseMode(ReverseMode.entries[it]) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun Instructions(steps: List<Pair<String, String>>) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { i, (title, detail) ->
            SetupHelp("${i + 1}. $title", detail)
        }
    }
}

@Composable
private fun SetupHelp(title: String, detail: String) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    val c = Grams.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).heroSurface(GramsShapes.xl)) {
        Row(
            Modifier.fillMaxWidth()
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide help" else "Show help") { expanded = !expanded }
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = Grams.type.bodyStrong, color = c.foreground, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Icon(GramsIcons.ChevronRight, null, tint = c.muted, modifier = Modifier.size(20.dp).rotate(if (expanded) 90f else 0f))
        }
        AnimatedVisibility(expanded) {
            Text(detail, style = Grams.type.body, color = c.muted, modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp))
        }
    }
}

private fun openLink(context: android.content.Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

