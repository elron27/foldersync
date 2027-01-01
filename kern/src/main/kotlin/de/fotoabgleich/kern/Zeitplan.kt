package de.fotoabgleich.kern

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

sealed interface Zeitplan {
    data object Stuendlich : Zeitplan
    data class Taeglich(val uhrzeit: LocalTime) : Zeitplan

    /** Der letzte Termin, der zu [jetzt] schon erreicht ist. */
    fun letzterTermin(jetzt: Instant, zone: ZoneId): Instant = when (this) {
        Stuendlich -> jetzt.truncatedTo(ChronoUnit.HOURS)
        is Taeglich -> {
            val heute = jetzt.atZone(zone).toLocalDate()
            val t = heute.atTime(uhrzeit).atZone(zone).toInstant()
            if (t <= jetzt) t else heute.minusDays(1).atTime(uhrzeit).atZone(zone).toInstant()
        }
    }
    private fun davor(termin: Instant, zone: ZoneId): Instant = when (this) {
        Stuendlich -> termin.minus(1, ChronoUnit.HOURS)
        is Taeglich -> termin.atZone(zone).toLocalDate().minusDays(1).atTime(uhrzeit).atZone(zone).toInstant()
    }

    /** Ist seit [letzterStart] ein Termin verstrichen? Vor [eingeschaltet] gibt es keine Termine. */
    fun faellig(jetzt: Instant, letzterStart: Instant?, eingeschaltet: Instant, zone: ZoneId): Boolean {
        val termin = letzterTermin(jetzt, zone)
        return termin >= eingeschaltet && (letzterStart == null || letzterStart < termin)
    }

    /** Termine, zu denen bis zum jeweils nächsten Termin kein Abgleich nach Zeitplan begonnen hat. Der laufende Termin zählt noch nicht. */
    fun ausgeblieben(jetzt: Instant, starts: List<Instant>, seit: Instant, zone: ZoneId, hoechstens: Int = 500): List<Instant> {
        val fehlt = ArrayList<Instant>()
        var ende = letzterTermin(jetzt, zone)
        var termin = davor(ende, zone)
        var runden = 0
        while (termin >= seit && runden++ < hoechstens) {
            if (starts.none { it >= termin && it < ende }) fehlt += termin
            ende = termin
            termin = davor(termin, zone)
        }
        return fehlt.asReversed()
    }
}

/** Wann ein Abgleich nach Zeitplan jede Datei auf beiden Seiten prüft. */
object Vollpruefung {
    private const val TAG = 24 * 3_600_000L
    /** Ab hier wird beim Laden vollständig geprüft. */
    const val FAELLIG_NACH_MS = TAG - 3_600_000L
    /** Spätestens dann auch ohne Ladegerät. */
    const val SPAETESTENS_NACH_MS = 3 * TAG

    fun faellig(jetzt: Long, letzte: Long?) = letzte == null || jetzt - letzte >= FAELLIG_NACH_MS
    fun jetztVoll(jetzt: Long, letzte: Long?, laedt: Boolean) = faellig(jetzt, letzte) && (laedt || letzte == null || jetzt - letzte >= SPAETESTENS_NACH_MS)
}

const val WARNUNG_NACH_MS = 7 * 24 * 3_600_000L

/** Warnen, wenn ein Ordnerpaar mit Zeitplan seit 7 Tagen nicht vollständig abgeglichen wurde. */
fun warnungFaellig(jetzt: Long, letzterVollstaendiger: Long?, eingeschaltet: Long) = jetzt - maxOf(letzterVollstaendiger ?: 0, eingeschaltet) >= WARNUNG_NACH_MS

/** Darf ein Abgleich nach Zeitplan in diesem Netz starten? */
data class Netz(val wlan: Boolean, val begrenzt: Boolean, /** null ohne Standortrecht */ val name: String?)
fun netzErlaubt(netz: Netz?, nurWlans: Set<String>): Boolean =
    netz != null && netz.wlan && !netz.begrenzt && (nurWlans.isEmpty() || netz.name in nurWlans)
