package app.grams.ui.sync

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.grams.media.LocalThumb
import app.grams.media.MediaFolder
import app.grams.ui.LocalContainer
import app.grams.ui.common.Format
import app.grams.ui.components.ButtonVariant
import app.grams.ui.components.HeroButton
import app.grams.ui.components.HeroSpinner
import app.grams.ui.components.SwitchRow
import app.grams.ui.components.heroSurface
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsIcons
import app.grams.ui.theme.GramsShapes
import coil3.compose.AsyncImage

@Composable
fun FolderPicker(
    folders: List<MediaFolder>?,
    allFolders: Boolean,
    selected: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Boolean, Set<String>) -> Unit,
) {
    val c = Grams.colors
    var all by remember { mutableStateOf(allFolders) }
    var chosen by remember { mutableStateOf(selected) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(16.dp)
                .fillMaxWidth()
                .heroSurface(GramsShapes.xl)
                .padding(vertical = 18.dp),
        ) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text("Folders to back up", style = Grams.type.headline, color = c.foreground)
                Spacer(Modifier.height(6.dp))
                Text("New photos in these folders upload automatically.", style = Grams.type.small, color = c.muted)
            }
            Spacer(Modifier.height(10.dp))
            SwitchRow("All folders", all, { all = it }, subtitle = "Screenshots, downloads, messaging apps…", icon = GramsIcons.Layers)
            Spacer(Modifier.height(4.dp))
            if (folders == null) {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { HeroSpinner() }
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp).fillMaxWidth()) {
                    items(folders, key = { it.relativePath }) { folder ->
                        FolderRow(
                            folder = folder,
                            checked = all || folder.relativePath in chosen,
                            enabled = !all,
                            onToggle = {
                                chosen = if (folder.relativePath in chosen) chosen - folder.relativePath else chosen + folder.relativePath
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroButton("Cancel", onDismiss, Modifier.weight(1f), variant = ButtonVariant.Flat)
                HeroButton("Save", { onSave(all, chosen) }, Modifier.weight(1f), enabled = all || chosen.isNotEmpty())
            }
        }
    }
}

@Composable
private fun FolderRow(folder: MediaFolder, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val c = Grams.colors
    val loader = LocalContainer.current.imageLoader
    val box by animateColorAsState(if (checked) c.accent else c.surface, label = "check")
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onToggle)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = LocalThumb(folder.coverUri, folder.coverId, 160),
            contentDescription = null,
            imageLoader = loader,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(c.surfaceAlt),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(folder.name, style = Grams.type.bodyStrong, color = c.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${folder.relativePath.trimEnd('/')} · ${Format.count(folder.count)}",
                style = Grams.type.mono,
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(box)
                .border(1.5.dp, if (checked) c.accent else c.border, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(GramsIcons.Check, null, tint = c.onAccent, modifier = Modifier.size(14.dp))
        }
    }
}
