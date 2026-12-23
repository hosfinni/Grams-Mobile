package app.grams.ui.gallery

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grams.data.db.PhotoFolder
import app.grams.data.db.GalleryRow
import app.grams.data.db.GalleryStatus
import app.grams.data.db.LocalState
import app.grams.data.settings.AppSettings
import app.grams.data.settings.ReverseMode
import app.grams.media.CloudThumb
import app.grams.media.LocalThumb
import app.grams.sync.SyncPhase
import app.grams.sync.SyncState
import app.grams.sync.TransferDirection
import app.grams.ui.LocalContainer
import app.grams.ui.common.Format
import app.grams.ui.common.LocalToast
import app.grams.ui.components.ButtonSize
import app.grams.ui.components.ButtonVariant
import app.grams.ui.components.HeroButton
import app.grams.ui.components.HeroIconButton
import app.grams.ui.components.HeroTabs
import app.grams.ui.components.StatusChip
import app.grams.ui.components.heroSurface
import app.grams.ui.halftone.HalftoneField
import app.grams.ui.halftone.HalftoneSphere
import app.grams.ui.halftone.halftone
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsIcons
import app.grams.ui.theme.GramsShapes
import coil3.compose.AsyncImage

@Composable
fun GalleryScreen(
    vm: GalleryViewModel,
    settings: AppSettings,
    content: GalleryContent,
    folder: PhotoFolder?,
    onFolder: (PhotoFolder?) -> Unit,
    onOpen: (Int) -> Unit,
    onOpenSync: () -> Unit,
) {
    var showFolders by remember { mutableStateOf(false) }
    val filter by vm.filter.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val toast = LocalToast.current
    val c = Grams.colors

    val gridState = rememberLazyGridState()
    val collapsed by remember { derivedStateOf { gridState.firstVisibleItemIndex > 0 } }
    val selecting = selection.isNotEmpty()
    val selectedRows = remember(content.rows, selection) {
        if (selection.isEmpty()) emptyList() else content.rows.filter { it.rowKey in selection }
    }

    BackHandler(enabled = !selecting && folder != null) { onFolder(null) }
    if (showFolders) {
        FolderDialog(vm, folder, selectedRows, onFolder) { showFolders = false }
    }
    BackHandler(enabled = selecting) { vm.clearSelection() }

    val pullState = rememberPullToRefreshState()
    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { vm.refresh { toast.show(it, GramsIcons.Alert) } },
            state = pullState,
            modifier = Modifier.fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = refreshing,
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
                    containerColor = c.surface,
                    color = c.foreground,
                )
            },
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(settings.gridColumns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 140.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                item(key = "hero", span = { GridItemSpan(maxLineSpan) }, contentType = "hero") {
                    GalleryHero(
                        folder = folder,
                        content = content,
                        onFolders = { if (folder == null) showFolders = true else onFolder(null) },
                        onManage = { showFolders = true },
                        queue = queue,
                        sync = sync,
                        filter = filter,
                        onFilter = vm::setFilter,
                    )
                }
                if (content.loaded && content.rows.isEmpty()) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                        EmptyLibrary(
                            filtered = content.totalUnfiltered > 0,
                            inFolder = folder != null,
                            settings = settings,
                            onOpenSync = onOpenSync,
                        )
                    }
                }
                items(
                    items = content.entries,
                    key = { it.key },
                    span = { if (it is GalleryEntry.Header) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                    contentType = { if (it is GalleryEntry.Header) "header" else "tile" },
                ) { entry ->
                    when (entry) {
                        is GalleryEntry.Header -> MonthHeader(entry)
                        is GalleryEntry.Tile -> GalleryTile(
                            row = entry.row,
                            selected = entry.row.rowKey in selection,
                            selecting = selecting,
                            progress = sync.transfer
                                ?.takeIf { it.mediaId != null && it.mediaId == entry.row.mediaId && entry.row.cloudId == null }
                                ?.fraction,
                            onClick = {
                                if (selecting) vm.toggleSelection(entry.row.rowKey) else onOpen(entry.index)
                            },
                            onLocalError = { vm.checkLocalCopy(entry.row) },
                            onLongClick = { vm.toggleSelection(entry.row.rowKey) },
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = collapsed && !selecting,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            CompactBar(title = folder?.name ?: "Library", count = content.rows.size, sync = sync, queue = queue)
        }

        AnimatedVisibility(
            visible = selecting,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            SelectionBar(
                count = selection.size,
                canDownload = selectedRows.any { it.status == GalleryStatus.CLOUD },
                canRemove = selectedRows.isNotEmpty(),
                onClose = vm::clearSelection,
                onSelectAll = { vm.selectAll(content.rows) },
                onMove = { showFolders = true },
                onDownload = {
                    val n = vm.downloadSelected(content.rows)
                    toast.show("Downloading ${Format.plural(n, "original")}", GramsIcons.CloudDownload)
                },
                onRemove = { vm.requestDeletion(selectedRows) },
            )
        }
    }

}

internal fun syncHeadline(sync: SyncState, queue: QueueCounts): Pair<String, Boolean> {
    val t = sync.transfer
    return when {
        t != null && t.direction == TransferDirection.UP ->
            (if (sync.total > 1) "Uploading ${(sync.done + 1).coerceAtMost(sync.total)} of ${sync.total}" else "Uploading") to true
        t != null -> "Downloading" to true
        sync.running && sync.phase == SyncPhase.PREVIEWS -> "Fetching previews" to true
        sync.running -> "Syncing" to true
        sync.phase == SyncPhase.ERROR -> "Needs attention" to false
        sync.phase == SyncPhase.WAITING && (queue.pending > 0) -> (sync.message ?: "Waiting") to false
        queue.failed > 0 -> "${queue.failed} failed" to false
        queue.pending > 0 -> "${queue.pending} waiting" to false
        else -> "Up to date" to false
    }
}

@Composable
private fun GalleryHero(
    folder: PhotoFolder?,
    content: GalleryContent,
    onFolders: () -> Unit,
    onManage: () -> Unit,
    queue: QueueCounts,
    sync: SyncState,
    filter: GalleryFilter,
    onFilter: (GalleryFilter) -> Unit,
) {
    val c = Grams.colors
    val (status, active) = syncHeadline(sync, queue)
    Box(Modifier.fillMaxWidth()) {
        // A screen of dots bleeding in from the top-right corner.
        Box(
            Modifier
                .matchParentSize()
                .halftone(c.ink, HalftoneField.Radial(Offset(1.08f, -0.08f), 0.82f), cell = 7.dp),
        )
        // The sphere sits on a paper-coloured disc so the two dot screens never overlap (no moiré).
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .offset(x = 46.dp, y = (-8).dp)
                .size(212.dp)
                .clip(CircleShape)
                .background(c.background),
            contentAlignment = Alignment.Center,
        ) {
            HalftoneSphere(Modifier.size(188.dp), cell = 5.dp, animated = active)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 18.dp),
        ) {
            StatusChip(status, pulsing = active, modifier = Modifier.background(c.background, GramsShapes.pill))
            Spacer(Modifier.height(64.dp))
            Text(folder?.name ?: "Library", style = if (folder == null) Grams.type.hero else Grams.type.headline,
                color = c.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroButton(
                    if (folder == null) "Folders" else "Library", onFolders,
                    variant = ButtonVariant.Flat, size = ButtonSize.Sm,
                    icon = if (folder == null) GramsIcons.Folder else GramsIcons.Back,
                )
                Text(
                    buildString {
                        append(Format.plural(content.totalUnfiltered - content.videos, "photo"))
                        append(" · ")
                        append(Format.plural(content.videos, "video"))
                        if (content.bytes > 0) append(" · ${Format.bytes(content.bytes)}")
                    },
                    modifier = Modifier.weight(1f).background(c.background.copy(alpha = 0.7f), GramsShapes.small),
                    style = Grams.type.small, color = c.muted,
                )
                if (folder != null) HeroIconButton(GramsIcons.More, "Manage folders", onManage)
            }
            Spacer(Modifier.height(22.dp))
            HeroTabs(
                options = GalleryFilter.entries.map { it.label },
                selected = filter.ordinal,
                onSelect = { onFilter(GalleryFilter.entries[it]) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun MonthHeader(header: GalleryEntry.Header) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(header.title, style = Grams.type.headline, color = Grams.colors.foreground, modifier = Modifier.weight(1f))
        Text(Format.count(header.count), style = Grams.type.label, color = Grams.colors.muted)
    }
}

@Composable
private fun GalleryTile(
    row: GalleryRow,
    selected: Boolean,
    selecting: Boolean,
    progress: Float?,
    onClick: () -> Unit,
    onLocalError: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = Grams.colors
    val container = LocalContainer.current
    val loader = container.imageLoader
    val scale by animateFloatAsState(if (selected) 0.84f else 1f, label = "selectScale")
    var localFailed by remember(row.rowKey, row.localUri) { mutableStateOf(false) }
    var cloudFailed by remember(row.thumbFileId, row.thumbUniqueId) { mutableStateOf(false) }
    var fallbackFailed by remember(row.rowKey, row.localUri) { mutableStateOf(false) }
    if (fallbackFailed) {
        LaunchedEffect(row.cloudId) {
            container.previews.newPreviews.collect { if (it == row.cloudId) fallbackFailed = false }
        }
    }
    val model: Any? = remember(row, localFailed, cloudFailed, fallbackFailed) {
        thumbnailModel(row, localFailed)?.takeUnless { cloudFailed && it is CloudThumb }
            ?: row.cloudId?.takeUnless { fallbackFailed }?.let { container.previews.fallback(it) }
    }

    Box(
        Modifier
            .aspectRatio(1f)
            .background(if (selected) c.surfaceAlt else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(RoundedCornerShape(if (selected) 14.dp else 2.dp))
                .background(c.surfaceAlt),
        ) {
            if (model != null) {
                AsyncImage(
                    model = model,
                    contentDescription = row.name,
                    imageLoader = loader,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onError = {
                        if (model is LocalThumb && row.isInCloud) {
                            localFailed = true
                            onLocalError()
                        } else if (model is CloudThumb) {
                            cloudFailed = true
                        } else if (model is java.io.File) {
                            fallbackFailed = true
                        }
                    },
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .halftone(c.ink.copy(alpha = 0.35f), HalftoneField.Linear(Offset(0f, 1f), Offset(1f, 0f)), cell = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (row.isVideo) GramsIcons.Video else GramsIcons.Gallery, null, tint = c.faint, modifier = Modifier.size(22.dp))
                }
            }

            if (row.isVideo) {
                Row(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(GramsShapes.pill)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(GramsIcons.Play, null, tint = Color.White, modifier = Modifier.size(9.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(Format.duration(row.durationMs), style = Grams.type.mono.copy(fontSize = Grams.type.label.fontSize), color = Color.White)
                }
            }

            StatusBadge(row, progress, Modifier.align(Alignment.TopEnd).padding(5.dp))
        }

        if (selecting) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (selected) c.accent else Color.Black.copy(alpha = 0.25f))
                    .border(1.5.dp, if (selected) c.background else Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Icon(GramsIcons.Check, null, tint = c.onAccent, modifier = Modifier.size(13.dp))
            }
        }
    }
}

private fun thumbnailModel(row: GalleryRow, localFailed: Boolean): Any? {
    val local = row.localUri
    val mediaId = row.mediaId
    if (local != null && mediaId != null && !localFailed) return LocalThumb(Uri.parse(local), mediaId)
    val fileId = row.thumbFileId
    val uniqueId = row.thumbUniqueId
    if (fileId != null && uniqueId != null) return CloudThumb(fileId, uniqueId)
    return null
}

@Composable
private fun StatusBadge(row: GalleryRow, progress: Float?, modifier: Modifier) {
    val icon = when {
        progress != null || row.status == LocalState.UPLOADING -> null
        row.status == GalleryStatus.CLOUD -> GramsIcons.Cloud
        row.status == LocalState.PENDING -> GramsIcons.Clock
        row.status == LocalState.FAILED -> GramsIcons.Alert
        else -> return
    }
    Box(
        modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(13.dp))
        } else {
            val p = progress
            Canvas(Modifier.size(14.dp)) {
                val stroke = 2.dp.toPx()
                drawArc(Color.White.copy(alpha = 0.3f), 0f, 360f, false, style = Stroke(stroke))
                if (p != null) {
                    drawArc(Color.White, -90f, 360f * p, false, style = Stroke(stroke, cap = StrokeCap.Round))
                } else {
                    drawArc(Color.White, -90f, 90f, false, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
        }
    }
}

@Composable
private fun CompactBar(title: String, count: Int, sync: SyncState, queue: QueueCounts) {
    val c = Grams.colors
    val (status, active) = syncHeadline(sync, queue)
    Row(
        Modifier
            .statusBarsPadding()
            .padding(top = 8.dp)
            .heroSurface(GramsShapes.pill)
            .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = Grams.type.title, color = c.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(8.dp))
        Text(Format.count(count), style = Grams.type.mono, color = c.muted)
        Spacer(Modifier.width(12.dp))
        StatusChip(status, pulsing = active)
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    canDownload: Boolean,
    canRemove: Boolean,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onMove: () -> Unit,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
) {
    val c = Grams.colors
    Row(
        Modifier
            .statusBarsPadding()
            .padding(top = 8.dp, start = 12.dp, end = 12.dp)
            .fillMaxWidth()
            .heroSurface(GramsShapes.pill)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeroIconButton(GramsIcons.Close, "Clear selection", onClose, variant = ButtonVariant.Light)
        Spacer(Modifier.width(4.dp))
        Text(
            "$count selected",
            style = Grams.type.title,
            color = c.foreground,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        HeroIconButton(GramsIcons.Grid, "Select all", onSelectAll, variant = ButtonVariant.Light)
        if (canRemove) HeroIconButton(GramsIcons.Folder, "Move to folder", onMove, variant = ButtonVariant.Light)
        if (canRemove) HeroIconButton(GramsIcons.Trash, "Delete selected photos", onRemove, variant = ButtonVariant.Light)
        if (canDownload) {
            Spacer(Modifier.width(4.dp))
            HeroIconButton(GramsIcons.Download, "Download", onDownload)
        }
    }
}

@Composable
private fun EmptyLibrary(filtered: Boolean, inFolder: Boolean, settings: AppSettings, onOpenSync: () -> Unit) {
    val c = Grams.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 36.dp)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (filtered) {
            Icon(GramsIcons.Layers, null, tint = c.faint, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(12.dp))
            Text("Nothing in this view", style = Grams.type.title, color = c.foreground)
            Spacer(Modifier.height(6.dp))
            Text("Try another filter.", style = Grams.type.body, color = c.muted)
            return@Column
        }
        if (inFolder) {
            Text("This folder is empty", style = Grams.type.title, color = c.foreground)
            Text("Long-press a photo in Library and tap the folder icon to move it here.",
                style = Grams.type.body, color = c.muted)
            return@Column
        }
        Text("Your library is empty", style = Grams.type.headline, color = c.foreground)
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                settings.uploadEnabled -> "Photos from the folders you back up appear here as they reach Telegram. New shots upload the moment you take them."
                settings.reverseMode != ReverseMode.OFF -> "Photos uploaded from your other devices will show up here as previews."
                else -> "Turn on backup or reverse sync to start filling your library."
            },
            style = Grams.type.body,
            color = c.muted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        HeroButton("Open sync", onOpenSync, variant = ButtonVariant.Bordered, icon = GramsIcons.Sync)
    }
}

