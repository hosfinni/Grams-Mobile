package app.grams.ui.common

import app.grams.sync.formatBytes
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Format {
    private val number = NumberFormat.getIntegerInstance()

    fun count(n: Int): String = number.format(n)

    fun plural(n: Int, one: String, many: String = one + "s"): String = "${count(n)} ${if (n == 1) one else many}"

    fun duration(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun monthHeader(epochMs: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMs }
        val now = Calendar.getInstance()
        val pattern = if (cal.get(Calendar.YEAR) == now.get(Calendar.YEAR)) "MMMM" else "MMMM yyyy"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(epochMs))
    }

    fun monthKey(epochMs: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMs }
        return cal.get(Calendar.YEAR) * 12 + cal.get(Calendar.MONTH)
    }

    fun dateTime(epochMs: Long): String =
        SimpleDateFormat("EEE, MMM d, yyyy · HH:mm", Locale.getDefault()).format(Date(epochMs))

    fun day(epochMs: Long): String = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(epochMs))

    fun time(epochMs: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs))

    fun relative(epochMs: Long, now: Long = System.currentTimeMillis()): String {
        if (epochMs <= 0) return "never"
        val diff = (now - epochMs).coerceAtLeast(0)
        val minutes = diff / 60_000
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 24 * 60 -> "${minutes / 60} h ago"
            minutes < 7 * 24 * 60 -> "${minutes / (24 * 60)} d ago"
            else -> day(epochMs)
        }
    }

    fun speed(bytesPerSecond: Long): String = "${bytesPerSecond.formatBytes()}/s"

    fun bytes(n: Long): String = n.formatBytes()
}
