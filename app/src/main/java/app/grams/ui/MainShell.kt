package app.grams.ui

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.grams.AppContainer
import app.grams.data.db.PhotoFolder
import app.grams.data.settings.AppSettings
import app.grams.sync.SyncTrigger
import app.grams.ui.components.pressScale
import app.grams.ui.gallery.GalleryContent
import app.grams.ui.gallery.GalleryFilter
import app.grams.ui.gallery.GalleryScreen
import app.grams.ui.gallery.GalleryViewModel
import app.grams.ui.gallery.PhotoDeletionHost
import app.grams.ui.gallery.ViewerScreen
import app.grams.ui.settings.SettingsScreen
import app.grams.ui.sync.SyncScreen
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsIcons
import app.grams.ui.theme.GramsShapes

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("No container") }

/** Toasts float above the navigation pill. */
val ToastInsets: Modifier = Modifier.navigationBarsPadding().padding(bottom = 96.dp, start = 16.dp, end = 16.dp)

private data class NavItem(val label: String, val icon: ImageVector)

private val NavItems = listOf(
    NavItem("Library", GramsIcons.Gallery),
    NavItem("Sync", GramsIcons.Sync),
    NavItem("Settings", GramsIcons.Settings),
)

@Composable
fun MainShell(settings: AppSettings, initialTab: Int = 0) {
    val container = LocalContainer.current
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    var viewerIndex by remember { mutableStateOf<Int?>(null) }
    var lastViewerIndex by remember { mutableIntStateOf(0) }
    val gallery: GalleryViewModel = viewModel { GalleryViewModel(container) }
    val syncState by container.engine.state.collectAsStateWithLifecycle()

    // An unlock belongs only to this composition. Never save it across recreation.
    var folder by remember { mutableStateOf<PhotoFolder?>(null) }
    fun showFolder(next: PhotoFolder?) {
        viewerIndex = null
        gallery.setFilter(GalleryFilter.ALL)
        gallery.dismissDeletion()
        folder = next
    }
    fun navigate(next: Int) {
        if (next != 0) showFolder(null)
        tab = next
    }
    if (folder?.locked == true) {
        val window = LocalActivity.current?.window
        DisposableEffect(window) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        }
        val opened = folder
        LifecycleStartEffect(opened) {
            onStopOrDispose {
                if (folder == opened) showFolder(null)
            }
        }
    }

    // Coming to the foreground: make sure instant upload is alive and catch up with the cloud.
    LifecycleResumeEffect(Unit) {
        container.scheduler.ensureScheduled(settings)
        container.scheduler.requestSync(SyncTrigger.APP_OPEN)
        onPauseOrDispose { }
    }

    BackHandler(enabled = viewerIndex == null && tab != 0) { tab = 0 }

    // Recreate both the grid and the pager when the scope changes. A Flow collector
    // must never replay the previous folder's last frame after locking.
    key(folder?.id) {
        val content = if (tab == 0) {
            val rows = remember { gallery.content(folder?.id) }
            rows.collectAsStateWithLifecycle(initialValue = GalleryContent()).value
        } else GalleryContent()
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    (fadeIn(tween(220)) + scaleIn(initialScale = 0.985f, animationSpec = tween(220))) togetherWith fadeOut(tween(120))
                },
                label = "tab",
            ) { page ->
                when (page) {
                    0 -> GalleryScreen(
                        gallery,
                        settings,
                        content,
                        folder,
                        onFolder = ::showFolder,
                        onOpen = {
                            lastViewerIndex = it
                            viewerIndex = it
                        },
                        onOpenSync = { navigate(1) },
                    )
                    1 -> SyncScreen(settings)
                    else -> SettingsScreen(settings)
                }
            }

            AnimatedVisibility(
                visible = viewerIndex == null,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                FloatingNav(
                    selected = tab,
                    onSelect = ::navigate,
                    syncing = syncState.running && syncState.transfer != null,
                    modifier = Modifier.navigationBarsPadding().padding(bottom = 14.dp),
                )
            }

            AnimatedVisibility(
                visible = viewerIndex != null,
                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.97f),
            ) {
                ViewerScreen(gallery, content, startIndex = lastViewerIndex, onClose = { viewerIndex = null })
            }
        }
    }
    PhotoDeletionHost(gallery)
}

/** A floating pill navigation bar; the active destination expands into a solid label. */
@Composable
private fun FloatingNav(selected: Int, onSelect: (Int) -> Unit, syncing: Boolean, modifier: Modifier = Modifier) {
    val c = Grams.colors
    Row(
        modifier
            .shadow(24.dp, GramsShapes.pill, ambientColor = c.shadow, spotColor = c.shadow)
            .clip(GramsShapes.pill)
            .background(c.surface)
            .border(1.dp, c.border, GramsShapes.pill)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavItems.forEachIndexed { index, item ->
            val active = index == selected
            val interaction = remember { MutableInteractionSource() }
            Row(
                Modifier
                    .pressScale(interaction, 0.92f)
                    .height(46.dp)
                    .clip(GramsShapes.pill)
                    .background(if (active) c.accent else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(interactionSource = interaction, indication = null) { onSelect(index) }
                    .padding(horizontal = if (active) 18.dp else 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    Icon(item.icon, item.label, tint = if (active) c.onAccent else c.muted, modifier = Modifier.size(21.dp))
                    if (index == 1 && syncing) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (active) c.onAccent else c.foreground),
                        )
                    }
                }
                AnimatedVisibility(visible = active) {
                    Row {
                        Spacer(Modifier.width(8.dp))
                        Text(item.label, style = Grams.type.smallStrong, color = c.onAccent)
                    }
                }
            }
        }
    }
}

