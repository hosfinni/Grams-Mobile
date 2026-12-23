package app.grams.ui.gallery

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grams.data.db.CloudItemEntity
import app.grams.data.db.GalleryRow
import app.grams.data.db.GalleryStatus
import app.grams.media.CloudThumb
import app.grams.media.LocalThumb
import app.grams.sync.TransferDirection
import app.grams.ui.LocalContainer
import app.grams.ui.common.Format
import app.grams.ui.common.LocalToast
import app.grams.ui.components.ButtonVariant
import app.grams.ui.components.HeroButton
import app.grams.ui.components.HeroIconButton
import app.grams.ui.components.HeroProgressBar
import app.grams.ui.components.StatusChip
import app.grams.ui.components.ChipTone
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsIcons
import app.grams.ui.theme.GramsShapes
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.CancellationException
import java.io.File

@Composable
fun ViewerScreen(vm: GalleryViewModel, content: GalleryContent, startIndex: Int, onClose: () -> Unit) {
    val deleting by vm.deleting.collectAsStateWithLifecycle()
    val rows = content.rows
    val toast = LocalToast.current
    val context = LocalContext.current
    var chrome by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf(false) }

    BackHandler {
        if (info) info = false else onClose()
    }

    if (rows.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val pager = rememberPagerState(initialPage = startIndex.coerceIn(0, rows.lastIndex)) { rows.size }
    val selected = rows.getOrNull(pager.currentPage) ?: rows.last()
    var failed by remember { mutableStateOf(emptySet<Pair<String, String?>>()) }
    fun display(row: GalleryRow) =
        if ((row.rowKey to row.localUri) in failed) row.asCloudOnly() else row
    val current = display(selected)
    var zoomed by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            key = { rows.getOrNull(it)?.rowKey ?: it },
            beyondViewportPageCount = 1,
            userScrollEnabled = !zoomed,
        ) { page ->
            val row = rows.getOrNull(page) ?: return@HorizontalPager
            ViewerPage(
                row = display(row),
                onLocalError = {
                    if (row.isInCloud) {
                        failed = failed + (row.rowKey to row.localUri)
                        vm.checkLocalCopy(row)
                    }
                },
                active = page == pager.settledPage && !deleting,
                onTap = { chrome = !chrome },
                onZoomChange = { if (page == pager.currentPage) zoomed = it },
            )
        }

        AnimatedVisibility(
            visible = chrome,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
        ) {
            ViewerTopBar(row = current, onClose = onClose, onInfo = { info = !info })
        }

        AnimatedVisibility(
            visible = chrome,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            ViewerActions(
                row = current,
                onShare = {
                    current.localUri?.let { share(context, Uri.parse(it), current.mime) }
                },
                onOpen = {
                    current.localUri?.let { open(context, Uri.parse(it), current.mime) { toast.show("No app can open this file") } }
                },
                onDownload = {
                    current.cloudId?.let {
                        vm.download(listOf(it))
                        toast.show("Downloading original", GramsIcons.CloudDownload)
                    }
                },
                onRemove = { vm.requestDeletion(listOf(current)) },
            )
        }

        AnimatedVisibility(
            visible = info,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            InfoPanel(vm, current, onClose = { info = false })
        }
    }

}

internal fun GalleryRow.asCloudOnly() = copy(localUri = null, mediaId = null, status = GalleryStatus.CLOUD)

@Composable
private fun ViewerPage(row: GalleryRow, onLocalError: () -> Unit, active: Boolean, onTap: () -> Unit, onZoomChange: (Boolean) -> Unit) {
    val c = Grams.colors
    val container = LocalContainer.current
    val context = LocalContext.current
    var scale by remember(row.rowKey) { mutableFloatStateOf(1f) }
    var offset by remember(row.rowKey) { mutableStateOf(Offset.Zero) }

    val zoomModifier = Modifier
        .fillMaxSize()
        .pointerInput(row.rowKey) {
            detectTapGestures(
                onTap = { onTap() },
                onDoubleTap = { tap ->
                    if (scale > 1f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        scale = 2.5f
                        offset = (Offset(size.width / 2f, size.height / 2f) - tap) * 1.5f
                    }
                    onZoomChange(scale > 1f)
                },
            )
        }
        .pointerInput(row.rowKey) {
            // Pinch to zoom; single-finger drags are left to the pager unless we're zoomed in.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent()
                    val fingers = event.changes.count { it.pressed }
                    if (fingers >= 2 || scale > 1f) {
                        val newScale = (scale * event.calculateZoom()).coerceIn(1f, 6f)
                        scale = newScale
                        offset = if (newScale == 1f) Offset.Zero else offset + event.calculatePan()
                        onZoomChange(newScale > 1f)
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y
        }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val local = row.localUri
        if (local != null && row.mediaId != null) {
            // Grid thumbnail first (already in memory), then the full image on top.
            Box(zoomModifier) {
                AsyncImage(
                    model = LocalThumb(Uri.parse(local), row.mediaId),
                    onError = { if (row.isVideo) onLocalError() },
                    contentDescription = null,
                    imageLoader = container.imageLoader,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                if (!row.isVideo && active) {
                    AsyncImage(
                        model = remember(local) {
                            ImageRequest.Builder(context).data(Uri.parse(local)).size(2880).crossfade(true).build()
                        },
                        onError = { onLocalError() },
                        contentDescription = row.name,
                        imageLoader = container.imageLoader,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            if (row.isVideo) PlayGlyph()
        } else {
            CloudPreview(row, active, zoomModifier)
        }
    }
}

@Composable
private fun PlayGlyph() {
    Box(
        Modifier
            .size(72.dp)
            .clip(GramsShapes.pill)
            .background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(GramsIcons.Play, null, tint = Color.White, modifier = Modifier.size(30.dp))
    }
}

/** Keep the plain thumbnail visible until the verified original has decoded successfully. */
@Composable
private fun CloudPreview(row: GalleryRow, active: Boolean, zoomModifier: Modifier) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val sync by container.engine.state.collectAsStateWithLifecycle()
    val transfer = sync.transfer?.takeIf { it.direction == TransferDirection.DOWN && it.cloudId == row.cloudId }
    var original by remember(row.rowKey) { mutableStateOf<File?>(null) }
    var loaded by remember(row.rowKey) { mutableStateOf(false) }
    var progress by remember(row.rowKey) { mutableFloatStateOf(0f) }
    var error by remember(row.rowKey) { mutableStateOf<String?>(null) }
    var previewFailed by remember(row.rowKey) { mutableStateOf(false) }
    var fallbackFailed by remember(row.rowKey) { mutableStateOf(false) }
    var attempt by remember(row.rowKey) { mutableIntStateOf(0) }

    LaunchedEffect(row.cloudId, active, attempt) {
        if (!active || row.isVideo || container.engine.offline) return@LaunchedEffect
        val id = row.cloudId ?: return@LaunchedEffect
        error = null
        try {
            if (attempt > 0) container.originals.remove(id)
            val item = container.db.cloud().get(id) ?: kotlin.error("This photo is no longer available")
            check(item.deletedAt == null) { "This photo was deleted" }
            val file = container.originals.get(item) { progress = it }
            original = file
            if (item.thumbFileId == null || item.thumbUniqueId == null || previewFailed) {
                container.previews.rememberOriginal(id, file)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Couldn't download the original"
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(zoomModifier, contentAlignment = Alignment.Center) {
            val fileId = row.thumbFileId
            val uniqueId = row.thumbUniqueId
            if (fileId != null && uniqueId != null && !previewFailed) {
                AsyncImage(
                    model = CloudThumb(fileId, uniqueId),
                    contentDescription = row.name,
                    imageLoader = container.imageLoader,
                    contentScale = ContentScale.Fit,
                    onError = { previewFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (!loaded && !fallbackFailed && row.cloudId != null) {
                AsyncImage(
                    model = remember(row.cloudId) { container.previews.fallback(row.cloudId) },
                    contentDescription = row.name,
                    imageLoader = container.imageLoader,
                    contentScale = ContentScale.Fit,
                    onError = { fallbackFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (!loaded) {
                Icon(GramsIcons.Cloud, "Preview unavailable", tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(48.dp))
            }
            original?.let { file ->
                AsyncImage(
                    model = remember(file, attempt) {
                        ImageRequest.Builder(context).data(file).size(2880).crossfade(true).build()
                    },
                    contentDescription = row.name,
                    imageLoader = container.imageLoader,
                    contentScale = ContentScale.Fit,
                    onSuccess = { loaded = true },
                    onError = { error = "Couldn't open this picture. Try downloading it again." },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (active && (!loaded || row.isVideo)) {
            Column(
                Modifier.align(Alignment.BottomCenter)
                    .navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 90.dp)
                    .background(Color.Black.copy(alpha = 0.65f), GramsShapes.medium).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when {
                    error != null -> {
                        Text(error.orEmpty(), style = Grams.type.small, color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        ViewerPill("Retry", GramsIcons.CloudDownload, {
                            original = null
                            loaded = false
                            progress = 0f
                            attempt++
                        }, solid = true)
                    }
                    !row.isVideo -> {
                        Text(
                            if (progress >= 1f) "Opening original…" else "Downloading original · ${(progress * 100).toInt()}%",
                            style = Grams.type.small, color = Color.White,
                        )
                        Spacer(Modifier.height(8.dp))
                        HeroProgressBar(progress, Modifier.fillMaxWidth(), height = 6.dp)
                    }
                    transfer != null -> {
                        Text("Downloading · ${(transfer.fraction * 100).toInt()}%", style = Grams.type.small, color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        HeroProgressBar(transfer.fraction, Modifier.fillMaxWidth(), height = 6.dp)
                    }
                    row.downloadRequested -> StatusChip("Queued for download", tone = ChipTone.Solid)
                    else -> StatusChip("Preview · download to play", tone = ChipTone.Solid)
                }
            }
        }
    }
}

@Composable
private fun ViewerTopBar(row: GalleryRow, onClose: () -> Unit, onInfo: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.35f))
            .statusBarsPadding()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeroIconButton(GramsIcons.Back, "Close", onClose, container = Color.White.copy(alpha = 0.12f), tint = Color.White)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(Format.day(row.takenAt), style = Grams.type.title, color = Color.White, maxLines = 1)
            Text(
                "${Format.time(row.takenAt)} · ${Format.bytes(row.size)}",
                style = Grams.type.mono,
                color = Color.White.copy(alpha = 0.65f),
                maxLines = 1,
            )
        }
        HeroIconButton(GramsIcons.Info, "Details", onInfo, container = Color.White.copy(alpha = 0.12f), tint = Color.White)
    }
}

@Composable
private fun ViewerActions(
    row: GalleryRow,
    onShare: () -> Unit,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(bottom = 18.dp)
            .clip(GramsShapes.pill)
            .background(Color(0xE6141416))
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val dim = Color.White.copy(alpha = 0.1f)
        if (row.isOnDevice) {
            if (row.isVideo) {
                ViewerPill("Play", GramsIcons.Play, onOpen, solid = true)
            } else {
                HeroIconButton(GramsIcons.External, "Open in another app", onOpen, container = dim, tint = Color.White, size = 44.dp)
            }
            HeroIconButton(GramsIcons.Share, "Share", onShare, container = dim, tint = Color.White, size = 44.dp)
        } else if (row.status == GalleryStatus.CLOUD) {
            ViewerPill(
                if (row.downloadRequested) "Queued" else "Download original",
                GramsIcons.CloudDownload,
                onDownload,
                solid = true,
                enabled = !row.downloadRequested,
            )
        }
        HeroIconButton(GramsIcons.Trash, "Delete photo", onRemove, container = dim, tint = Color.White, size = 44.dp)
    }
}

@Composable
private fun ViewerPill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, solid: Boolean, enabled: Boolean = true) {
    Row(
        Modifier
            .height(44.dp)
            .clip(GramsShapes.pill)
            .background(if (solid) Color.White else Color.Transparent)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick)
            .graphicsLayer { alpha = if (enabled) 1f else 0.6f }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.Black, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = Grams.type.smallStrong, color = Color.Black)
    }
}

@Composable
private fun InfoPanel(vm: GalleryViewModel, row: GalleryRow, onClose: () -> Unit) {
    val c = Grams.colors
    val cloud by produceState<CloudItemEntity?>(null, row.cloudId) {
        value = row.cloudId?.let { vm.cloudItem(it) }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(c.surface)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .navigationBarsPadding()
            .padding(PaddingValues(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 26.dp)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Details", style = Grams.type.headline, color = c.foreground, modifier = Modifier.weight(1f))
            HeroIconButton(GramsIcons.Close, "Close details", onClose, variant = ButtonVariant.Flat, size = 36.dp)
        }
        Spacer(Modifier.height(14.dp))
        InfoLine("Name", row.name)
        InfoLine("Taken", Format.dateTime(row.takenAt))
        InfoLine("Size", Format.bytes(row.size))
        if (row.width > 0 && row.height > 0) {
            val mp = row.width.toLong() * row.height / 1_000_000.0
            InfoLine("Resolution", "${row.width} × ${row.height}" + if (mp >= 1) " · %.1f MP".format(mp) else "")
        }
        if (row.isVideo) InfoLine("Duration", Format.duration(row.durationMs))
        InfoLine("Type", row.mime)
        InfoLine(
            "Status",
            when {
                row.cloudId == null -> "On this device · not uploaded yet"
                row.isOnDevice -> "In cloud · original on this device"
                else -> "In cloud · preview only"
            },
        )
        cloud?.let { item ->
            item.device?.let { InfoLine("Uploaded from", it) }
            InfoLine("Uploaded", Format.dateTime(item.addedAt))
            InfoLine("Telegram", if (item.parts.size == 1) "1 message" else "${item.parts.size} parts")
            InfoLine("SHA-256", item.id.take(16) + "…", mono = true)
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String, mono: Boolean = false) {
    val c = Grams.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.Top) {
        Text(label.uppercase(), style = Grams.type.label, color = c.muted, modifier = Modifier.width(118.dp).padding(top = 2.dp))
        Text(
            value,
            style = if (mono) Grams.type.mono else Grams.type.small,
            color = c.foreground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun share(context: android.content.Context, uri: Uri, mime: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun open(context: android.content.Context, uri: Uri, mime: String, onFail: () -> Unit) {
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(view)
    } catch (e: ActivityNotFoundException) {
        onFail()
    }
}

