package de.fotoabgleich.app

import java.time.Instant
import java.time.LocalDate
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

/** "1,9 von 5,2 GB". Die Einheit steht nur dann zweimal da, wenn sie sich unterscheidet. */
fun geschafft(b: Long, von: Long): String { val (x, y) = menge(b) to menge(von); return (if (x.substringAfter(' ') == y.substringAfter(' ')) x.substringBefore(' ') else x) + " von $y" }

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

private val UHR = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY)
private val TAG = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY)
private val TAG_JAHR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY)
private fun ort(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
fun tag(ms: Long): LocalDate = ort(ms).toLocalDate()
fun uhrzeit(ms: Long): String = UHR.format(ort(ms)) + " Uhr"
/** "heute", "gestern" oder das Datum, mit Jahr nur, wenn es ein anderes ist. */
fun tagText(ms: Long, jetzt: Long): String = when (val t = tag(ms)) {
    tag(jetzt) -> "heute"
    tag(jetzt).minusDays(1) -> "gestern"
    else -> (if (t.year == tag(jetzt).year || tag(jetzt).toEpochDay() - t.toEpochDay() < 90) TAG else TAG_JAHR).format(t)
}
fun gross(s: String) = s.replaceFirstChar { it.uppercase(Locale.GERMANY) }
fun zahl(n: Int): String = "%,d".format(Locale.GERMANY, n)
fun dateien(n: Int): String = if (n == 1) "1 Datei" else "${zahl(n)} Dateien"
/** Eine Schätzung, deshalb nur grob. */
fun restzeit(ms: Long): String {
    val min = (ms + 30_000) / 60_000
    return when {
        ms < 45_000 -> "Noch unter einer Minute."
        min <= 1 -> "Noch etwa eine Minute."
        min < 60 -> "Noch etwa $min Minuten."
        min < 90 -> "Noch etwa eine Stunde."
        else -> "Noch etwa ${(min + 30) / 60} Stunden."
    }
}
