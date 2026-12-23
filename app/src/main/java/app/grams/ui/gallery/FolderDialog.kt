package app.grams.ui.gallery

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grams.data.db.GalleryRow
import app.grams.data.db.PhotoFolder
import app.grams.ui.common.Format
import app.grams.ui.common.LocalToast
import app.grams.ui.components.ButtonVariant
import app.grams.ui.components.HeroButton
import app.grams.ui.components.HeroCard
import app.grams.ui.components.HeroInput
import app.grams.ui.components.SettingsRow
import app.grams.ui.components.SwitchRow
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

@Composable
internal fun FolderDialog(
    vm: GalleryViewModel,
    current: PhotoFolder?,
    selection: List<GalleryRow>,
    onOpen: (PhotoFolder?) -> Unit,
    onDismiss: () -> Unit,
) {
    val folders by vm.folderList.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val moving = selection.isNotEmpty()
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var locked by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Couldn't complete this action. Please try again."
            } finally {
                busy = false
            }
        }
    }

    fun choose(destination: PhotoFolder?, create: Boolean = false) = perform {
        if (destination?.locked == true) {
            val failure = authenticate(context)
            if (failure != null) {
                error = failure
                return@perform
            }
        }
        val target = if (create && destination != null) {
            vm.createFolder(destination.name, destination.locked) ?: run {
                error = "A folder with this name already exists."
                return@perform
            }
        } else destination
        if (moving) {
            val moved = vm.move(selection, current, target)
            toast.show("Moved ${Format.plural(moved, "item")} to ${target?.name ?: "Library"}", GramsIcons.Folder)
        } else {
            onOpen(target)
        }
        onDismiss()
    }

    Dialog(onDismissRequest = onDismiss) {
        HeroCard(Modifier.fillMaxWidth()) {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    when {
                        creating -> "New folder"
                        moving -> "Move to"
                        else -> "Folders"
                    },
                    style = Grams.type.headline, color = Grams.colors.foreground,
                )
                if (creating) {
                    HeroInput(name, { name = it.take(60) }, "Folder name", placeholder = "Hidden")
                    SwitchRow("Require unlock", locked, { locked = it }, icon = GramsIcons.Key,
                        subtitle = "Use biometrics or your phone’s screen lock.")
                    Text("Photos appear only in this folder in Grams on this phone. Telegram, other devices and gallery apps keep their copies.",
                        style = Grams.type.small, color = Grams.colors.muted)
                } else {
                    Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        if (current != null) {
                            SettingsRow("Library", icon = GramsIcons.Gallery, onClick = { choose(null) })
                        }
                        folders.filter { it.id != current?.id }.forEach { folder ->
                            SettingsRow(folder.name, icon = if (folder.locked) GramsIcons.Key else GramsIcons.Folder,
                                subtitle = if (folder.locked) "Locked" else null,
                                onClick = { choose(folder) })
                        }
                        if (current != null && !moving) {
                            SettingsRow("Delete empty folder", icon = GramsIcons.Trash, onClick = {
                                perform {
                                    if (vm.deleteEmpty(current)) {
                                        onOpen(null)
                                        onDismiss()
                                    } else error = "Move the items out before deleting this folder."
                                }
                            })
                        }
                    }
                    if (!moving) {
                        Text("Long-press photos and tap the folder icon to move them.",
                            style = Grams.type.small, color = Grams.colors.muted)
                    }
                }
                error?.let { Text(it, style = Grams.type.smallStrong, color = Grams.colors.foreground) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeroButton("Cancel", onDismiss, Modifier.weight(1f), variant = ButtonVariant.Flat)
                    HeroButton(
                        if (creating) "Create" else "New folder",
                        {
                            if (creating) choose(PhotoFolder(name = name.trim(), locked = locked), create = true)
                            else creating = true
                        },
                        Modifier.weight(1f), loading = busy, enabled = !creating || name.isNotBlank(),
                    )
                }
            }
        }
    }
}

private const val AUTHENTICATORS =
    BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL

/** Only a successful system callback grants entry. Dismissing the dialog cancels the prompt. */
internal suspend fun authenticate(context: Context, title: String = "Unlock Grams folder"): String? {
    val manager = context.getSystemService(BiometricManager::class.java)
    if (manager?.canAuthenticate(AUTHENTICATORS) != BiometricManager.BIOMETRIC_SUCCESS) {
        return "Set up a secure screen lock in Android settings first."
    }
    return suspendCancellableCoroutine { continuation ->
        val cancel = CancellationSignal()
        continuation.invokeOnCancellation { cancel.cancel() }
        BiometricPrompt.Builder(context)
            .setTitle(title)
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()
            .authenticate(cancel, context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (continuation.isActive) continuation.resume(null)
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (continuation.isActive) continuation.resume(errString.toString())
                }
            })
    }
}
