package app.grams.ui.gallery

import android.app.Activity
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.grams.ui.components.HeroCard
import app.grams.ui.components.HeroSpinner
import app.grams.ui.theme.Grams
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grams.ui.components.HeroDialog
import app.grams.ui.theme.GramsIcons

/** Kept above the viewer and gallery so navigation cannot lose the system deletion result. */
@Composable
fun PhotoDeletionHost(vm: GalleryViewModel) {
    val context = LocalContext.current
    val rows by vm.deletion.collectAsStateWithLifecycle()
    val deleting by vm.deleting.collectAsStateWithLifecycle()
    val request by vm.localDeleteRequest.collectAsStateWithLifecycle()
    val result by vm.deleteResult.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        vm.localDeletionResult(it.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(request) {
        if (request.isEmpty()) return@LaunchedEffect
        try {
            val intent = MediaStore.createDeleteRequest(context.contentResolver, request)
            launcher.launch(IntentSenderRequest.Builder(intent.intentSender).build())
            vm.localRequestLaunched()
        } catch (e: Exception) {
            vm.localRequestLaunched()
            vm.localDeletionFailed(e.message ?: "Please try again")
        }
    }

    if (rows.isNotEmpty() && !deleting) {
        HeroDialog(
            title = "Delete ${if (rows.size == 1) rows.first().name else "${rows.size} items"}?",
            message = "Permanently delete these files from this phone and your Telegram group. " +
                "Android will ask you to confirm phone deletion. Copies saved on other phones stay there. " +
                "If Telegram refuses a cloud deletion, Grams will explain why and keep that cloud entry.",
            confirmText = "Delete",
            icon = GramsIcons.Trash,
            onDismiss = vm::dismissDeletion,
            onConfirm = vm::confirmDeletion,
        )
    }
    if (deleting && result == null) {
        Dialog(onDismissRequest = {}) {
            HeroCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HeroSpinner()
                    Text("Deleting files…", style = Grams.type.title, color = Grams.colors.foreground)
                    Text("Waiting for any current sync and Android confirmation, then removing cloud files.",
                        style = Grams.type.body, color = Grams.colors.muted)
                }
            }
        }
    }
    result?.let {
        HeroDialog(
            title = "Deletion result",
            message = it,
            confirmText = "OK",
            dismissText = "Close",
            icon = GramsIcons.Trash,
            onDismiss = vm::dismissDeleteResult,
            onConfirm = vm::dismissDeleteResult,
        )
    }
}
