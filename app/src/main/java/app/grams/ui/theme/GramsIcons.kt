package app.grams.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Stroke icons in the style of Lucide (24 px grid, 1.75 px stroke, round caps), which is the
 * icon language HeroUI ships with. Built once and cached.
 */
object GramsIcons {

    private fun icon(name: String, stroke: Float = 1.75f, vararg paths: String): ImageVector {
        val builder = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        for (d in paths) {
            builder.addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = stroke,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return builder.build()
    }

    private fun filled(name: String, vararg paths: String): ImageVector {
        val builder = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        for (d in paths) {
            builder.addPath(pathData = PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black))
        }
        return builder.build()
    }

    private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"
    private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"

    val Gallery by lazy {
        icon("gallery", 1.75f, rect(3f, 3f, 18f, 18f, 2.5f), circle(9f, 9f, 2f), "M21 15l-3.09-3.09a2 2 0 0 0-2.82 0L6 21")
    }
    val Sync by lazy {
        icon(
            "sync", 1.75f,
            "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8", "M21 3v5h-5",
            "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16", "M8 16H3v5",
        )
    }
    val Settings by lazy { icon("settings", 1.75f, "M20 7h-9", "M14 17H5", circle(17f, 17f, 3f), circle(7f, 7f, 3f)) }
    val Cloud by lazy { icon("cloud", 1.75f, "M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z") }
    val CloudUpload by lazy {
        icon("cloud-up", 1.75f, "M12 13v8", "M4 14.9A7 7 0 1 1 15.71 8h1.79a4.5 4.5 0 0 1 2.5 8.24", "M8 17l4-4 4 4")
    }
    val CloudDownload by lazy {
        icon("cloud-down", 1.75f, "M12 13v8l-4-4", "M12 21l4-4", "M4.39 15.27A7 7 0 1 1 15.71 8h1.79a4.5 4.5 0 0 1 2.44 8.28")
    }
    val Check by lazy { icon("check", 2.25f, "M20 6L9 17l-5-5") }
    val Close by lazy { icon("close", 1.75f, "M18 6L6 18", "M6 6l12 12") }
    val ChevronRight by lazy { icon("chevron-right", 1.75f, "M9 18l6-6-6-6") }
    val Back by lazy { icon("back", 1.75f, "M12 19l-7-7 7-7", "M19 12H5") }
    val Download by lazy { icon("download", 1.75f, "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "M7 10l5 5 5-5", "M12 15V3") }
    val Upload by lazy { icon("upload", 1.75f, "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "M17 8l-5-5-5 5", "M12 3v12") }
    val Trash by lazy {
        icon(
            "trash", 1.75f,
            "M3 6h18", "M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6", "M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2", "M10 11v6", "M14 11v6",
        )
    }
    val Wifi by lazy {
        icon("wifi", 1.75f, "M12 20h.01", "M2 8.82a15 15 0 0 1 20 0", "M5 12.86a10 10 0 0 1 14 0", "M8.5 16.43a5 5 0 0 1 7 0")
    }
    val Battery by lazy {
        icon("battery", 1.75f, "M15 7h1a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2h-2", "M6 7H4a2 2 0 0 0-2 2v6a2 2 0 0 0 2 2h1", "M11 7l-3 5h4l-3 5", "M22 11v2")
    }
    val Folder by lazy {
        icon("folder", 1.75f, "M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z")
    }
    val Video by lazy {
        icon("video", 1.75f, "M16 13l5.22 3.48a.5.5 0 0 0 .78-.42V7.87a.5.5 0 0 0-.75-.43L16 10.5", rect(2f, 6f, 14f, 12f, 2f))
    }
    val Play by lazy { filled("play", "M7 4.5v15a1 1 0 0 0 1.5.86l12.5-7.5a1 1 0 0 0 0-1.72L8.5 3.64A1 1 0 0 0 7 4.5z") }
    val Pause by lazy { icon("pause", 1.75f, rect(14f, 4f, 4f, 16f, 1f), rect(6f, 4f, 4f, 16f, 1f)) }
    val Zap by lazy {
        icon(
            "zap", 1.75f,
            "M4 14a1 1 0 0 1-.78-1.63l9.9-10.2a.5.5 0 0 1 .86.46l-1.92 6.02A1 1 0 0 0 13 10h7a1 1 0 0 1 .78 1.63l-9.9 10.2a.5.5 0 0 1-.86-.46l1.92-6.02A1 1 0 0 0 11 14z",
        )
    }
    val Bot by lazy {
        icon("bot", 1.75f, "M12 8V4H8", rect(4f, 8f, 16f, 12f, 2f), "M2 14h2", "M20 14h2", "M15 13v2", "M9 13v2")
    }
    val Users by lazy {
        icon(
            "users", 1.75f,
            "M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2", circle(9f, 7f, 4f), "M22 21v-2a4 4 0 0 0-3-3.87", "M16 3.13a4 4 0 0 1 0 7.75",
        )
    }
    val Send by lazy {
        icon(
            "send", 1.75f,
            "M14.54 21.69a.5.5 0 0 0 .94-.02l6.5-19a.5.5 0 0 0-.64-.64l-19 6.5a.5.5 0 0 0-.02.94l7.93 3.18a2 2 0 0 1 1.11 1.11z",
            "M21.85 2.15l-10.94 10.94",
        )
    }
    val Info by lazy { icon("info", 1.75f, circle(12f, 12f, 10f), "M12 16v-4", "M12 8h.01") }
    val Alert by lazy {
        icon("alert", 1.75f, "M21.73 18l-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3", "M12 9v4", "M12 17h.01")
    }
    val Phone by lazy { icon("phone", 1.75f, rect(5f, 2f, 14f, 20f, 2.5f), "M12 18h.01") }
    val Database by lazy {
        icon(
            "database", 1.75f,
            "M3 5a9 3 0 1 0 18 0a9 3 0 1 0-18 0", "M3 5v14a9 3 0 0 0 18 0V5", "M3 12a9 3 0 0 0 18 0",
        )
    }
    val Moon by lazy { icon("moon", 1.75f, "M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z") }
    val Sun by lazy {
        icon(
            "sun", 1.75f,
            circle(12f, 12f, 4f), "M12 2v2", "M12 20v2", "M4.93 4.93l1.41 1.41", "M17.66 17.66l1.41 1.41",
            "M2 12h2", "M20 12h2", "M6.34 17.66l-1.41 1.41", "M19.07 4.93l-1.41 1.41",
        )
    }
    val Grid by lazy {
        icon("grid", 1.75f, rect(3f, 3f, 7f, 7f, 1.5f), rect(14f, 3f, 7f, 7f, 1.5f), rect(14f, 14f, 7f, 7f, 1.5f), rect(3f, 14f, 7f, 7f, 1.5f))
    }
    val Server by lazy {
        icon("server", 1.75f, rect(2f, 2f, 20f, 8f, 2f), rect(2f, 14f, 20f, 8f, 2f), "M6 6h.01", "M6 18h.01")
    }
    val Link by lazy {
        icon(
            "link", 1.75f,
            "M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71",
            "M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71",
        )
    }
    val LogOut by lazy { icon("logout", 1.75f, "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4", "M16 17l5-5-5-5", "M21 12H9") }
    val External by lazy { icon("external", 1.75f, "M15 3h6v6", "M10 14L21 3", "M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6") }
    val Share by lazy { icon("share", 1.75f, "M4 12v8a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8", "M16 6l-4-4-4 4", "M12 2v13") }
    val Copy by lazy { icon("copy", 1.75f, rect(8f, 8f, 14f, 14f, 2f), "M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2") }
    val Key by lazy {
        icon("key", 1.75f, "M15.5 7.5l2.3 2.3a1 1 0 0 0 1.4 0l2.1-2.1a1 1 0 0 0 0-1.4L19 4", "M21 2l-9.6 9.6", circle(7.5f, 15.5f, 5.5f))
    }
    val Activity by lazy {
        icon("activity", 1.75f, "M22 12h-2.48a2 2 0 0 0-1.93 1.46l-2.35 8.36a.25.25 0 0 1-.48 0L9.24 2.18a.25.25 0 0 0-.48 0l-2.35 8.36A2 2 0 0 1 4.49 12H2")
    }
    val Clock by lazy { icon("clock", 1.75f, circle(12f, 12f, 10f), "M12 6v6l4 2") }
    val CheckCircle by lazy { icon("check-circle", 1.75f, circle(12f, 12f, 10f), "M9 12l2 2 4-4") }
    val Circle by lazy { icon("circle", 1.75f, circle(12f, 12f, 10f)) }
    val More by lazy {
        filled("more", circle(12f, 5f, 1.6f), circle(12f, 12f, 1.6f), circle(12f, 19f, 1.6f))
    }
    val Layers by lazy {
        icon(
            "layers", 1.75f,
            "M12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83Z",
            "M22 17.65l-9.17 4.16a2 2 0 0 1-1.66 0L2 17.65", "M22 12.65l-9.17 4.16a2 2 0 0 1-1.66 0L2 12.65",
        )
    }
    val Hash by lazy { icon("hash", 1.75f, "M4 9h16", "M4 15h16", "M10 3L8 21", "M16 3l-2 18") }
    val Bell by lazy {
        icon(
            "bell", 1.75f,
            "M10.27 21a2 2 0 0 0 3.46 0",
            "M3.26 15.33A1 1 0 0 0 4 17h16a1 1 0 0 0 .74-1.67C19.41 13.96 18 12.5 18 8A6 6 0 0 0 6 8c0 4.5-1.41 5.96-2.74 7.33",
        )
    }
    val MapPin by lazy {
        icon("map-pin", 1.75f, "M20 10c0 4.99-5.54 10.19-7.4 11.8a1 1 0 0 1-1.2 0C9.54 20.19 4 14.99 4 10a8 8 0 0 1 16 0", circle(12f, 10f, 3f))
    }
    val Camera by lazy {
        icon("camera", 1.75f, "M14.5 4h-5L7 7H4a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-3l-2.5-3z", circle(12f, 13f, 3f))
    }
    val Shield by lazy {
        icon(
            "shield", 1.75f,
            "M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z",
            "M9 12l2 2 4-4",
        )
    }
    val Refresh by lazy { icon("refresh", 1.75f, "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", "M3 3v5h5") }
    val Plus by lazy { icon("plus", 1.75f, "M5 12h14", "M12 5v14") }
    val Sparkles by lazy {
        icon(
            "sparkles", 1.75f,
            "M9.94 15.5A2 2 0 0 0 8.5 14.06l-6.14-1.58a.5.5 0 0 1 0-.96L8.5 9.94A2 2 0 0 0 9.94 8.5l1.58-6.14a.5.5 0 0 1 .96 0L14.06 8.5A2 2 0 0 0 15.5 9.94l6.14 1.58a.5.5 0 0 1 0 .96L15.5 14.06a2 2 0 0 0-1.44 1.44l-1.58 6.14a.5.5 0 0 1-.96 0z",
            "M20 3v4", "M22 5h-4",
        )
    }
    val Eye by lazy {
        icon("eye", 1.75f, "M2.06 12.35a1 1 0 0 1 0-.7 10.75 10.75 0 0 1 19.88 0 1 1 0 0 1 0 .7 10.75 10.75 0 0 1-19.88 0", circle(12f, 12f, 3f))
    }
    val EyeOff by lazy {
        icon(
            "eye-off", 1.75f,
            "M10.73 5.08A10.74 10.74 0 0 1 21.94 11.65a1 1 0 0 1 0 .7 10.75 10.75 0 0 1-1.44 2.49",
            "M14.08 14.16a3 3 0 0 1-4.24-4.24",
            "M17.48 17.5a10.75 10.75 0 0 1-15.42-5.15 1 1 0 0 1 0-.7 10.75 10.75 0 0 1 4.45-5.14",
            "M2 2l20 20",
        )
    }
}
