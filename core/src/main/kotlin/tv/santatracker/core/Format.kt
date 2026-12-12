package tv.santatracker.core

import java.text.NumberFormat
import java.util.Locale

/** "3 days 04:05:06" or "04:05:06". */
fun formatCountdown(millis: Long): String {
    val total = (millis.coerceAtLeast(0) + 999) / 1000
    val days = total / 86400
    val h = (total % 86400) / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    val clock = "%02d:%02d:%02d".format(h, m, s)
    return when (days) {
        0L -> clock
        1L -> "1 day  $clock"
        else -> "$days days  $clock"
    }
}

/** "12 min", "1 h 05 min", "40 s". */
fun formatShortDuration(millis: Long): String {
    val total = (millis.coerceAtLeast(0) + 999) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    return when {
        h > 0 -> "%d h %02d min".format(h, m)
        m > 0 -> "$m min"
        else -> "$total s"
    }
}

fun formatCount(n: Long, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getIntegerInstance(locale).format(n)
