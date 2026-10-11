package app.grams

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import app.grams.demo.Demo
import app.grams.ui.LocalContainer
import app.grams.ui.MainShell
import app.grams.ui.common.LocalToast
import app.grams.ui.common.ToastState
import app.grams.ui.setup.SetupFlow
import app.grams.ui.theme.Grams
import app.grams.ui.theme.GramsTheme

class MainActivity : ComponentActivity() {

    companion object {
        /** Opens a specific tab: 0 library, 1 sync, 2 settings. */
        const val EXTRA_TAB = "tab"
        private const val EXTRA_DEMO = "demo"
        private const val EXTRA_THEME = "theme"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as GramsApp).container
        val initialTab = intent.getIntExtra(EXTRA_TAB, 0).coerceIn(0, 2)
        if (Demo.ENABLED && intent.getBooleanExtra(EXTRA_DEMO, false)) {
            container.engine.offline = true
            container.appScope.launch { Demo.seed(container, intent.getStringExtra(EXTRA_THEME)) }
        }

        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val current = settings
            val toast = remember { ToastState() }
            GramsTheme(mode = current?.themeMode ?: app.grams.data.settings.ThemeMode.SYSTEM) {
                val dark = Grams.colors.isDark
                DisposableEffect(dark) {
                    val style = if (dark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose { }
                }
                CompositionLocalProvider(LocalContainer provides container, LocalToast provides toast) {
                    Box(Modifier.fillMaxSize().background(Grams.colors.background)) {
                        when {
                            current == null -> Unit
                            !current.isConfigured -> SetupFlow(current)
                            else -> MainShell(current, initialTab)
                        }
                        app.grams.ui.common.ToastHost(
                            toast,
                            Modifier
                                .align(androidx.compose.ui.Alignment.BottomCenter)
                                .then(app.grams.ui.ToastInsets),
                        )
                    }
                }
            }
        }
    }
}
