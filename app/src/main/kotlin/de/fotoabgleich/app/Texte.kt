package de.fotoabgleich.app

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DATUM = DateTimeFormatter.ofPattern("d.M.yyyy, HH:mm", Locale.GERMANY)
fun datum(ms: Long): String = DATUM.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

fun menge(b: Long): String = when {
    b >= 1_000_000_000 -> "%.1f GB".format(Locale.GERMANY, b / 1e9)
    b >= 1_000_000 -> "%.0f MB".format(Locale.GERMANY, b / 1e6)
    b >= 1_000 -> "%.0f kB".format(Locale.GERMANY, b / 1e3)
    else -> "$b Byte"
}

fun dauer(ms: Long): String {
    val s = ms / 1000
    return when {
        s < 1 -> "unter 1 s"
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min ${s % 60} s"
        else -> "${s / 3600} h ${s / 60 % 60} min"
    }
}
fun tempo(mb: Double): String = "%.1f MB/s".format(Locale.GERMANY, mb)
