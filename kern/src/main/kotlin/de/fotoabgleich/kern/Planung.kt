package de.fotoabgleich.kern

import kotlin.math.abs

/** Zeiten gelten bis zu dieser Abweichung als gleich. */
const val ZEITTOLERANZ_MS = 2_000L

fun zeitGleich(a: Long, b: Long) = abs(a - b) <= ZEITTOLERANZ_MS

/** Was mit einer Datei geschehen soll. Die Planung selbst liest und schreibt nichts. */
sealed interface Schritt {
    /** Die Datei, um die es geht, mit ihrem Pfad auf dem Handy. */
    val datei: Eintrag

    /** Braucht eine Übertragung. */
    sealed interface Uebertragung : Schritt {
        val zumHandy: Boolean
        /** Ersetzt eine vorhandene Datei. Davon sind ohne Rückfrage nur wenige am Tag erlaubt. */
        val ersetzt: Boolean
    }

    /** Hochladen, unter dem Namen [ziel] liegt auf dem NAS nichts. */
    data class Neu(val handy: Eintrag, val ziel: String = Namen.zielPfad(handy.pfad)) : Uebertragung {
        override val datei get() = handy
        override val zumHandy get() = false
        override val ersetzt get() = false
    }
    /**
     * Die App hat die Fassung am Ziel selbst dort abgelegt, und auf dem Handy ist sie nun anders.
     * Bei einem [konflikt] ist auch die Fassung am Ziel anders, und der Nutzer hat bestimmt, dass die vom Handy gilt.
     */
    data class Ersetzen(val handy: Eintrag, val nas: Eintrag, val stand: Stand, val konflikt: Boolean = false) : Uebertragung {
        override val datei get() = handy
        override val zumHandy get() = false
        override val ersetzt get() = true
    }
    /** Vom NAS holen, auf dem Handy liegt unter [pfad] nichts. */
    data class Holen(val nas: Eintrag, val pfad: String) : Uebertragung {
        override val datei get() = nas.copy(pfad = pfad)
        override val zumHandy get() = true
        override val ersetzt get() = false
    }
    /** Auf dem NAS geändert. Bei einem [konflikt] auch auf dem Handy, und der Nutzer hat bestimmt, dass die vom NAS gilt. */
    data class HolenErsetzen(val nas: Eintrag, val handy: Eintrag, val stand: Stand, val konflikt: Boolean = false) : Uebertragung {
        override val datei get() = nas.copy(pfad = handy.pfad)
        override val zumHandy get() = true
        override val ersetzt get() = true
    }

    /**
     * Gleicher Name und gleiche Größe, aber kein gemeinsamer Stand: Der Inhalt entscheidet.
     * Mit [stand] sind beide Seiten geändert, und ein anderer Inhalt ist ein Konflikt.
     */
    data class Vergleichen(val handy: Eintrag, val nas: Eintrag, val stand: Stand? = null) : Schritt {
        override val datei get() = handy
    }
    /** Nur die Zeit ist anders, auf dem Handy, auf dem NAS oder auf beiden: Der Inhalt entscheidet. */
    data class Nachrechnen(val handy: Eintrag, val nas: Eintrag?, val stand: Stand, val amHandy: Boolean, val amNas: Boolean) : Schritt {
        override val datei get() = handy
    }
    /**
     * Auf einer Seite gelöscht, auf der anderen seit dem letzten Abgleich unverändert. Genau eine der beiden Angaben ist da:
     * [nas], wenn die Datei auf dem NAS in den Papierkorb soll, sonst [handy].
     */
    data class Loeschen(val stand: Stand, val nas: Eintrag? = null, val handy: Eintrag? = null) : Schritt {
        override val datei get() = (handy ?: nas!!).copy(pfad = stand.pfad)
    }
    data class Auslassen(override val datei: Eintrag, val meldung: Meldung) : Schritt
}

class Plan(
    val schritte: List<Schritt>,
    /** Änderungen am gemerkten Stand. Sie müssen dauerhaft sein, bevor ein Schritt beginnt. */
    val staende: List<Stand>,
    val meldungen: List<Meldung>,
    val unveraendert: Int,
    /** Auf beiden Seiten gelöscht, es gibt nichts mehr zu merken. */
    val vergessen: List<String> = emptyList(),
)

/**
 * Vergleicht jede Seite nur mit ihrem eigenen letzten Stand. Deshalb ist es gleichgültig, ob die Uhren stimmen.
 *
 * [nas] hat als Schlüssel [Namen.schluessel]. [handyPfade] sind alle Dateien auf dem Handy, auch die ausgelassenen:
 * Ihr Name ist vergeben, und was dazu auf dem NAS liegt, wird nicht geholt.
 */
class Planer(
    private val nas: Map<String, Eintrag>,
    private val staende: Map<String, Stand>,
    private val richtung: Richtung = Richtung.ZUM_NAS,
    private val regel: Konfliktregel = Konfliktregel.BEIDE_BEHALTEN,
    private val handyPfade: Set<String> = emptySet(),
    private val filter: List<Filter> = emptyList(),
    /** Löschungen übertragen. Dann müssen [handyPfade] vollständig sein. */
    private val loeschen: Boolean = false,
    /** Ob sich das Fehlen auf dem NAS dauerhaft merken lässt. Sonst entscheidet erst ein späterer Lauf, ob es eine Löschung ist. */
    private val merkeFehlen: Boolean = true,
) {
    private inner class Sammlung {
        val schritte = ArrayList<Schritt>()
        val staende = ArrayList<Stand>()
        val meldungen = ArrayList<Meldung>()
        val vergessen = ArrayList<String>()
        var unveraendert = 0
        fun plan() = Plan(schritte, staende, meldungen, unveraendert, vergessen)
    }

    private val standNachName by lazy { staende.values.associateBy { Namen.schluessel(it.pfad) } }
    private val handyNamen by lazy { handyPfade.mapTo(HashSet(), Namen::schluessel) }
    /** Namen, die eine zweite Fassung nach einem Konflikt nicht bekommen darf. */
    private val belegteNamen by lazy {
        HashSet(nas.keys).apply { addAll(handyNamen); handyPfade.mapTo(this) { Namen.schluessel(Namen.zielPfad(it)) }; staende.values.forEach { add(Namen.schluessel(it.pfad)); add(Namen.schluessel(it.nasPfad)) } }
    }

    fun plane(handy: List<Eintrag>): Plan = Sammlung().apply {
        val vergeben = HashSet<String>()
        // Bekannte Dateien zuerst, damit ein nur in Groß- und Kleinschreibung anderer Neuling ihnen den Namen nicht wegnimmt.
        for (h in handy.sortedBy { if (it.pfad in this@Planer.staende) 0 else 1 }) {
            val s = this@Planer.staende[h.pfad]
            val ziel = Namen.schluessel(s?.nasPfad ?: Namen.zielPfad(h.pfad))
            if (!vergeben.add(ziel)) {
                if (richtung.hoch) schritte += Schritt.Auslassen(h, belegt(h, "Eine andere Datei vom Handy hat am Ziel denselben Namen"))
                continue
            }
            entscheide(h, nas[ziel], s, handyAnders = anders(h, s?.handyGroesse, s?.handyZeit), nasAnders = nas[ziel]?.let { anders(it, s?.nasGroesse, s?.nasZeit) })
        }
        if (richtung.runter) nurAmNas(vergeben)
        if (loeschen && richtung.hoch) aufDemHandyGeloescht()
    }.plan()

    /** Wie [plane] für eine Datei, von der inzwischen feststeht, auf welcher Seite der Inhalt anders ist. */
    fun nachrechnen(s: Schritt.Nachrechnen, stand: Stand, handyAnders: Boolean, nasAnders: Boolean?): Plan = Sammlung().apply { entscheide(s.handy, s.nas, stand, handyAnders, nasAnders) }.plan()

    /** Beide Seiten sind geändert, und der Inhalt ist sicher verschieden. */
    fun konflikt(h: Eintrag, n: Eintrag, s: Stand): Plan = Sammlung().apply { konflikt(h, n, s) }.plan()

    /** null heißt: Nur der Inhalt kann es zeigen. */
    private fun anders(e: Eintrag, groesse: Long?, zeit: Long?): Boolean? = when {
        groesse == null || zeit == null || e.groesse != groesse -> true
        zeitGleich(e.zeit, zeit) -> false
        else -> null
    }

    private fun Sammlung.entscheide(h: Eintrag, n: Eintrag?, s: Stand?, handyAnders: Boolean?, nasAnders: Boolean?) {
        // Nach einem Abbruch mitten in einem Konflikt: Entweder ist die zweite Fassung schon da, oder sie fehlt noch.
        if (s == null || s.ausstehend) { unbekannt(h, n, s?.nasPfad); return }
        if (n == null) {
            val geloescht = loeschen && richtung.runter && !s.fehltAmNas && !s.erneut && !s.handyWeg
            if (!richtung.hoch && !geloescht) return
            when {
                handyAnders == null -> schritte += Schritt.Nachrechnen(h, null, s, amHandy = true, amNas = false)
                handyAnders && !richtung.hoch -> behalte(s.copy(fehltAmNas = true), "Auf dem NAS gelöscht. Auf dem Handy wurde die Datei geändert und bleibt deshalb")
                handyAnders || s.erneut -> schritte += Schritt.Neu(h, s.nasPfad)
                geloescht -> schritte += Schritt.Loeschen(s, handy = h)
                else -> {
                    unveraendert++
                    meldungen += Meldung(h.pfad, Meldungsart.FEHLT_AM_NAS)
                    if (merkeFehlen && (!s.fehltAmNas || s.handyWeg)) staende += s.copy(fehltAmNas = true, handyWeg = false)
                }
            }
            return
        }
        // Ohne den Weg zum Handy zählt nur, was auf dem Handy geschah. Ohne den Weg zum NAS zählt das erst, wenn auch das NAS etwas Neues hat.
        val nasNeu = if (richtung.runter) nasAnders else false
        val handyNeu = if (richtung.hoch || nasNeu != false) handyAnders else false
        when {
            handyNeu == null || nasNeu == null -> schritte += Schritt.Nachrechnen(h, n, s, amHandy = handyNeu == null, amNas = nasNeu == null)
            // Auf dem Handy gelöscht und unter gleichem Namen neu entstanden: eine andere Datei, das alte Foto am Ziel bleibt.
            handyNeu && s.handyWeg -> unbekannt(h, n)
            handyNeu && nasNeu -> if (n.groesse == h.groesse) schritte += Schritt.Vergleichen(h, n, s) else konflikt(h, n, s)
            handyNeu -> schritte += geaendertAufDemHandy(h, n, s)
            nasNeu -> schritte += if (n.groesse == 0L && h.groesse > 0) leer(h, "auf dem NAS", "auf dem Handy") else Schritt.HolenErsetzen(n, h, s)
            else -> {
                unveraendert++
                if (!richtung.runter && n.groesse != s.nasGroesse) meldungen += Meldung(h.pfad, Meldungsart.AM_NAS_GEAENDERT, "Die Datei auf dem NAS hat jetzt eine andere Größe")
                if (s.fehltAmNas || s.erneut || s.handyWeg) staende += s.copy(fehltAmNas = false, erneut = false, handyWeg = false)
            }
        }
    }

    private fun Sammlung.unbekannt(h: Eintrag, n: Eintrag?, ziel: String? = null) {
        when {
            n == null -> if (richtung.hoch) schritte += Schritt.Neu(h, ziel ?: Namen.zielPfad(h.pfad))
            n.groesse == h.groesse -> schritte += Schritt.Vergleichen(h, n)
            else -> schritte += Schritt.Auslassen(h, belegt(h))
        }
    }

    private fun geaendertAufDemHandy(h: Eintrag, n: Eintrag, s: Stand): Schritt = when {
        h.groesse == 0L && n.groesse > 0 -> leer(h, "auf dem Handy", "auf dem NAS")
        // Ob sich der Inhalt am Ziel trotz gleicher Größe geändert hat, zeigt die Prüfsumme beim Aufbewahren.
        n.groesse == s.nasGroesse -> Schritt.Ersetzen(h, n, s)
        n.groesse == h.groesse -> Schritt.Vergleichen(h, n)
        else -> Schritt.Auslassen(h, belegt(h, BEIDE_GEAENDERT_NAS_BLEIBT))
    }

    private fun leer(h: Eintrag, hier: String, dort: String) =
        Schritt.Auslassen(h, Meldung(h.pfad, Meldungsart.UEBERSPRUNGEN, "Die Datei $hier ist jetzt leer. Die Fassung $dort bleibt"))

    private fun Sammlung.konflikt(h: Eintrag, n: Eintrag, s: Stand) {
        when {
            !richtung.runter -> schritte += Schritt.Auslassen(h, belegt(h, BEIDE_GEAENDERT_NAS_BLEIBT))
            !richtung.hoch -> schritte += Schritt.Auslassen(h, belegt(h, "Die Datei wurde auf dem Handy und auf dem NAS geändert. Die Fassung auf dem Handy bleibt"))
            h.groesse == 0L -> schritte += leer(h, "auf dem Handy", "auf dem NAS")
            n.groesse == 0L -> schritte += leer(h, "auf dem NAS", "auf dem Handy")
            regel == Konfliktregel.NAS_GEWINNT -> schritte += Schritt.HolenErsetzen(n, h, s, konflikt = true)
            regel == Konfliktregel.HANDY_GEWINNT -> schritte += Schritt.Ersetzen(h, n, s, konflikt = true)
            else -> {
                // Keine der beiden Dateien wird angefasst. Jede Seite bekommt die Fassung der anderen unter einem freien Namen dazu.
                val aufNas = freierName(s.nasPfad, "Handy"); val aufHandy = freierName(h.pfad, "NAS")
                staende += s.copy(nasPfad = aufNas, nasGroesse = Stand.AUSSTEHEND, nasZeit = 0, fehltAmNas = false, erneut = false, handyWeg = false)
                staende += Stand(aufHandy, Stand.AUSSTEHEND, 0, n.pfad, n.groesse, n.zeit, "")
                schritte += Schritt.Neu(h, aufNas)
                schritte += Schritt.Holen(n, aufHandy)
                meldungen += Meldung(h.pfad, Meldungsart.KONFLIKT, "Auf beiden Seiten geändert, beide Fassungen bleiben. Die vom Handy heißt auf dem NAS „${aufNas.substringAfterLast('/')}“, die vom NAS heißt auf dem Handy „${aufHandy.substringAfterLast('/')}“")
            }
        }
    }

    /** Inhalte werden nebeneinander verglichen, deshalb können zwei Konflikte gleichzeitig nach einem Namen fragen. */
    private fun freierName(pfad: String, seite: String): String = synchronized(this) {
        generateSequence(1) { it + 1 }.map { Namen.mitZusatz(pfad, if (it == 1) seite else "$seite $it") }.first { belegteNamen.add(Namen.schluessel(it)) }
    }

    /** Dateien, zu denen es auf dem Handy gerade keine gibt. */
    private fun Sammlung.nurAmNas(vergeben: Set<String>) {
        val nachNas = this@Planer.staende.values.groupBy { Namen.schluessel(it.nasPfad) }
        for ((name, n) in nas) {
            if (name in vergeben || !filter.erlaubt(n.pfad) || Namen.nasPfadAuslassen(n.pfad)) continue
            val bekannt = nachNas[name].orEmpty()
            val wartet = bekannt.find { it.handyGroesse == Stand.AUSSTEHEND }
            if (wartet != null) { if (Namen.schluessel(wartet.pfad) !in handyNamen) schritte += Schritt.Holen(n, wartet.pfad); continue }
            // Ein auf dem Handy gelöschtes Foto kommt nicht zurück. Nur wenn es auch auf dem NAS schon einmal weg war, ist das hier ein anderes.
            if (bekannt.any { !(it.handyWeg && it.fehltAmNas && anders(n, it.nasGroesse, it.nasZeit) != false) }) continue
            val hier = Namen.schluessel(n.pfad)
            val andere = standNachName[hier]?.takeIf { Namen.schluessel(it.nasPfad) != name }
            when {
                // Unter diesem Namen führt das Handy schon eine Datei, die auf dem NAS anders heißt.
                andere != null -> freierName(listOf(ordnerVon(andere.pfad), n.pfad.substringAfterLast('/')).filter { it.isNotEmpty() }.joinToString("/"), "NAS").let { staende += Stand(it, Stand.AUSSTEHEND, 0, n.pfad, n.groesse, n.zeit, ""); schritte += Schritt.Holen(n, it) }
                hier !in handyNamen -> schritte += Schritt.Holen(n, n.pfad)
            }
        }
        for (s in this@Planer.staende.values) if (s.handyWeg && !s.fehltAmNas && Namen.schluessel(s.nasPfad) !in nas) staende += s.copy(fehltAmNas = true)
    }

    private fun Sammlung.behalte(s: Stand, grund: String) { staende += s; meldungen += Meldung(s.pfad, Meldungsart.BEHALTEN, grund) }

    /** Dateien, die es beim letzten Abgleich auf dem Handy noch gab. */
    private fun Sammlung.aufDemHandyGeloescht() {
        // Eine Datei auf dem NAS, die zu irgendeiner Datei auf dem Handy gehört, bleibt: etwa wenn "A.jpg" jetzt "a.jpg" heißt.
        val gebraucht by lazy { handyPfade.mapTo(HashSet()) { Namen.schluessel(this@Planer.staende[it]?.nasPfad ?: Namen.zielPfad(it)) } }
        for (s in this@Planer.staende.values) {
            if (s.ausstehend || s.handyWeg || s.pfad in handyPfade || !filter.erlaubt(s.pfad)) continue
            val n = nas[Namen.schluessel(s.nasPfad)]
            when {
                n == null -> vergessen += s.pfad
                Namen.schluessel(s.nasPfad) in gebraucht -> staende += s.copy(handyWeg = true, erneut = false)
                // Fehlte sie auf dem NAS schon einmal, liegt dort inzwischen ein anderes Foto. Das kommt aufs Handy wie jedes neue.
                s.fehltAmNas && richtung.runter && Namen.schluessel(s.pfad) !in handyNamen && anders(n, s.nasGroesse, s.nasZeit) != false -> schritte += Schritt.Holen(n, s.pfad)
                // Hat sich nur die Zeit geändert, hat jemand die Datei angefasst. Im Zweifel bleibt sie.
                anders(n, s.nasGroesse, s.nasZeit) != false -> behalte(s.copy(handyWeg = true, erneut = false), "Auf dem Handy gelöscht. Auf dem NAS wurde die Datei geändert und bleibt deshalb")
                else -> schritte += Schritt.Loeschen(s, nas = n)
            }
        }
    }

    private fun belegt(h: Eintrag, grund: String? = null) = Meldung(h.pfad, Meldungsart.BELEGT, grund ?: nameBelegt(richtung))
}

internal const val BEIDE_GEAENDERT_NAS_BLEIBT = "Die Datei wurde auf dem Handy und auf dem NAS geändert. Die Fassung auf dem NAS bleibt"
internal fun nameBelegt(richtung: Richtung) = when (richtung) {
    Richtung.ZUM_NAS -> "Auf dem NAS liegt unter diesem Namen eine andere Datei. Sie wurde nicht überschrieben"
    Richtung.ZUM_HANDY -> "Auf dem Handy liegt unter diesem Namen eine andere Datei. Sie wurde nicht überschrieben"
    Richtung.BEIDE -> "Auf dem Handy und auf dem NAS liegen unter diesem Namen verschiedene Dateien. Keine wurde überschrieben"
}

/** Wie viele Dateien innerhalb von 24 Stunden ohne Rückfrage ersetzt werden dürfen, und ebenso viele gelöscht: höchstens 25 und höchstens 10 %, aber immer 4. */
fun ersetzenOhneRueckfrage(bestand: Int) = minOf(25, maxOf(4, bestand / 10))
