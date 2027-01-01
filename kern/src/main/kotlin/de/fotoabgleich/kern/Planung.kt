package de.fotoabgleich.kern

import kotlin.math.abs

/** Zeiten gelten bis zu dieser Abweichung als gleich. */
const val ZEITTOLERANZ_MS = 2_000L

internal fun zeitGleich(a: Long, b: Long) = abs(a - b) <= ZEITTOLERANZ_MS

/** Was mit einer Datei geschehen soll. Die Planung selbst liest und schreibt nichts. */
sealed interface Schritt {
    val handy: Eintrag

    /** Hochladen, unter dem Namen liegt am Ziel nichts. */
    data class Neu(override val handy: Eintrag) : Schritt
    /** Die App hat die Fassung am Ziel selbst dort abgelegt, und auf dem Handy ist sie nun anders. */
    data class Ersetzen(override val handy: Eintrag, val nas: Eintrag, val stand: Stand) : Schritt
    /** Gleicher Name und gleiche Größe, aber kein gemeinsamer Stand: Der Inhalt entscheidet. */
    data class Vergleichen(override val handy: Eintrag, val nas: Eintrag) : Schritt
    /** Nur die Zeit auf dem Handy ist anders: Der Inhalt entscheidet. */
    data class Nachrechnen(override val handy: Eintrag, val nas: Eintrag?, val stand: Stand) : Schritt
    data class Auslassen(override val handy: Eintrag, val meldung: Meldung) : Schritt
}

class Plan(
    val schritte: List<Schritt>,
    /** Änderungen am gemerkten Stand, die keine Übertragung brauchen. */
    val staende: List<Stand>,
    val meldungen: List<Meldung>,
    val unveraendert: Int,
)

/**
 * Vergleicht jede Seite nur mit ihrem eigenen letzten Stand. Deshalb ist es gleichgültig, ob die Uhren stimmen.
 * [nas] hat als Schlüssel [Namen.schluessel].
 */
fun plane(handy: List<Eintrag>, nas: Map<String, Eintrag>, staende: Map<String, Stand>): Plan {
    val schritte = ArrayList<Schritt>()
    val neueStaende = ArrayList<Stand>()
    val meldungen = ArrayList<Meldung>()
    val vergeben = HashSet<String>()
    var unveraendert = 0

    // Bekannte Dateien zuerst, damit ein nur in Groß- und Kleinschreibung anderer Neuling ihnen den Namen nicht wegnimmt.
    for (h in handy.sortedBy { if (it.pfad in staende) 0 else 1 }) {
        val s = staende[h.pfad]
        val n = nas[Namen.schluessel(s?.nasPfad ?: Namen.zielPfad(h.pfad))]
        if (!vergeben.add(Namen.schluessel(s?.nasPfad ?: Namen.zielPfad(h.pfad)))) {
            schritte += Schritt.Auslassen(h, belegt(h, "Eine andere Datei vom Handy hat am Ziel denselben Namen"))
            continue
        }
        val handyGleich = s != null && s.handyGroesse == h.groesse && zeitGleich(s.handyZeit, h.zeit)
        when {
            s == null -> schritte += unbekannt(h, n)
            handyGleich -> {
                unveraendert++
                when {
                    n == null && s.erneut -> { unveraendert--; schritte += Schritt.Neu(h) }
                    n == null -> {
                        meldungen += Meldung(h.pfad, Meldungsart.FEHLT_AM_NAS)
                        if (!s.fehltAmNas || s.handyWeg) neueStaende += s.copy(fehltAmNas = true, handyWeg = false)
                    }
                    else -> {
                        if (n.groesse != s.nasGroesse) meldungen += Meldung(h.pfad, Meldungsart.AM_NAS_GEAENDERT, "Die Datei auf dem NAS hat jetzt eine andere Größe")
                        if (s.fehltAmNas || s.erneut || s.handyWeg) neueStaende += s.copy(fehltAmNas = false, erneut = false, handyWeg = false)
                    }
                }
            }
            s.handyGroesse == h.groesse -> schritte += Schritt.Nachrechnen(h, n, s)
            else -> schritte += geaendert(h, n, s)
        }
    }
    return Plan(schritte, neueStaende, meldungen, unveraendert)
}

private fun unbekannt(h: Eintrag, n: Eintrag?) = when {
    n == null -> Schritt.Neu(h)
    n.groesse == h.groesse -> Schritt.Vergleichen(h, n)
    else -> Schritt.Auslassen(h, belegt(h))
}

/** Der Inhalt auf dem Handy ist sicher ein anderer als beim letzten Abgleich. */
internal fun geaendert(h: Eintrag, n: Eintrag?, s: Stand): Schritt = when {
    n == null -> Schritt.Neu(h)
    // Auf dem Handy gelöscht und unter gleichem Namen neu entstanden: eine andere Datei, das alte Foto am Ziel bleibt.
    s.handyWeg -> unbekannt(h, n)
    h.groesse == 0L && n.groesse > 0 -> Schritt.Auslassen(h, Meldung(h.pfad, Meldungsart.UEBERSPRUNGEN, "Die Datei auf dem Handy ist jetzt leer. Die Fassung auf dem NAS bleibt"))
    // Ob sich der Inhalt am Ziel trotz gleicher Größe geändert hat, zeigt die Prüfsumme beim Aufbewahren.
    n.groesse == s.nasGroesse -> Schritt.Ersetzen(h, n, s)
    n.groesse == h.groesse -> Schritt.Vergleichen(h, n)
    else -> Schritt.Auslassen(h, belegt(h, "Die Datei wurde auf dem Handy und auf dem NAS geändert. Die Fassung auf dem NAS bleibt"))
}

internal fun belegt(h: Eintrag, grund: String = "Auf dem NAS liegt unter diesem Namen eine andere Datei. Sie wurde nicht überschrieben") =
    Meldung(h.pfad, Meldungsart.BELEGT, grund)

/** Wie viele Dateien innerhalb von 24 Stunden ohne Rückfrage ersetzt werden dürfen: höchstens 25 und höchstens 10 %, aber immer 4. */
fun ersetzenOhneRueckfrage(bestand: Int) = minOf(25, maxOf(4, bestand / 10))
