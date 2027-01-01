package de.fotoabgleich.kern

import java.util.Locale

enum class Filterart { ENDUNG, NAMENSTEIL, ORDNER }

/** [ausschliessen] gewinnt immer gegen Einschlussfilter. Groß- und Kleinschreibung zählt nicht. */
data class Filter(val art: Filterart, val wert: String, val ausschliessen: Boolean) {
    private val soll = when (art) {
        Filterart.ENDUNG -> wert.trim().removePrefix("*").removePrefix(".")
        Filterart.NAMENSTEIL -> wert.trim()
        Filterart.ORDNER -> wert.trim().trim('/')
    }.let(Namen::schluessel)

    fun trifft(pfad: String): Boolean {
        val p = Namen.schluessel(pfad)
        val name = p.substringAfterLast('/')
        return soll.isNotEmpty() && when (art) {
            Filterart.ENDUNG -> name.endsWith(".$soll")
            Filterart.NAMENSTEIL -> soll in name
            Filterart.ORDNER -> p.startsWith("$soll/")
        }
    }
}

fun List<Filter>.erlaubt(pfad: String): Boolean {
    if (any { it.ausschliessen && it.trifft(pfad) }) return false
    val ein = filterNot { it.ausschliessen }
    return ein.isEmpty() || ein.any { it.trifft(pfad) }
}
