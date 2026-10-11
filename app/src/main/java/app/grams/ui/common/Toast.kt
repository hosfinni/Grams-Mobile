package app.grams.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsShapes
import kotlinx.coroutines.delay

@Stable
class ToastState {
    data class Message(val text: String, val icon: ImageVector?, val id: Long = System.nanoTime())

    var current by mutableStateOf<Message?>(null)
        private set

    fun show(text: String, icon: ImageVector? = null) {
        current = Message(text, icon)
    }

    fun dismiss() {
        current = null
    }
}

val LocalToast = staticCompositionLocalOf { ToastState() }

/** An inverted pill toast that rises above the navigation bar. */
@Composable
fun ToastHost(state: ToastState, modifier: Modifier = Modifier) {
    val message = state.current
    LaunchedEffect(message?.id) {
        if (message != null) {
            delay(2_800)
            state.dismiss()
        }
    }
    // Keeps the text on screen while the exit animation plays.
    val lastShown = androidx.compose.runtime.remember { arrayOfNulls<ToastState.Message>(1) }
    if (message != null) lastShown[0] = message
    AnimatedVisibility(
        visible = message != null,
        modifier = modifier,
        enter = slideInVertically { it / 2 } + fadeIn() + scaleIn(initialScale = 0.92f),
        exit = slideOutVertically { it / 2 } + fadeOut() + scaleOut(targetScale = 0.96f),
    ) {
        val shown = lastShown[0] ?: return@AnimatedVisibility
        val c = Grams.colors
        Row(
            Modifier
                .widthIn(max = 420.dp)
                .shadow(18.dp, GramsShapes.pill, ambientColor = c.shadow, spotColor = c.shadow)
                .clip(GramsShapes.pill)
                .background(c.accent)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (shown.icon != null) {
                Icon(shown.icon, null, tint = c.onAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(shown.text, style = Grams.type.smallStrong, color = c.onAccent)
        }
    }
}
