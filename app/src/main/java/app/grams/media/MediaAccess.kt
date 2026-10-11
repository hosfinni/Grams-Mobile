package app.grams.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat

/** What the user has allowed Grams to see. */
data class MediaPermissionState(
    val photos: Boolean,
    val videos: Boolean,
    val partial: Boolean,
    val location: Boolean,
    val notifications: Boolean,
) {
    val hasFullAccess: Boolean get() = photos && videos
    val hasAnyAccess: Boolean get() = photos || videos || partial
}

object MediaAccess {

    val mediaPermissions: Array<String>
        get() = buildList {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.READ_MEDIA_VIDEO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            }
        }.toTypedArray()

    fun state(context: Context): MediaPermissionState {
        fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        val partial = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) &&
            !granted(Manifest.permission.READ_MEDIA_IMAGES)
        return MediaPermissionState(
            photos = granted(Manifest.permission.READ_MEDIA_IMAGES),
            videos = granted(Manifest.permission.READ_MEDIA_VIDEO),
            partial = partial,
            location = granted(Manifest.permission.ACCESS_MEDIA_LOCATION),
            notifications = granted(Manifest.permission.POST_NOTIFICATIONS),
        )
    }

    /**
     * The URI to read original bytes from. Without ACCESS_MEDIA_LOCATION Android silently
     * removes GPS tags from the stream, which would make the backup lossy.
     */
    fun originalUri(context: Context, uri: Uri): Uri =
        if (state(context).location) {
            runCatching { MediaStore.setRequireOriginal(uri) }.getOrDefault(uri)
        } else {
            uri
        }
}
