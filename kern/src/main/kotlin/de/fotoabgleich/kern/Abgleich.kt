package de.fotoabgleich.kern

import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Ein Abgleich eines Ordnerpaars vom Handy zum Ziel. Kennt weder Android noch SMB.
 *
 * Zusagen, an jeder Stelle auch bei einem harten Abbruch:
 * - Unter einem endgültigen Namen liegt nie eine unvollständige Datei.
 * - Keine Datei des Nutzers wird gelöscht. Ersetzt wird nur, was die App selbst abgelegt hat, und die alte Fassung bleibt.
 * - Der gemerkte Stand sagt nie "abgeglichen", bevor die Datei geprüft an ihrem Platz liegt.
 */
class Abgleich(
    private val paar: Paar,
    private val quelle: Quelle,
    private val verbindungsart: Verbindungsart,
    private val gedaechtnis: Gedaechtnis,
    private val takt: Takt = Takt(),
    private val uhr: () -> Long = System::currentTimeMillis,
    private val stopp: () -> Boolean = { false },
    private val melde: (Fortschritt) -> Unit = {},
    /** Wird für jede angekommene Datei sofort gerufen, auch aus mehreren Threads. */
    private val angekommen: (Meldung, Long) -> Unit = { _, _ -> },
) {
    private val meldungen = ConcurrentLinkedQueue<Meldung>()
    private val frei = ConcurrentLinkedQueue<Ziel>()
    private val ordnerDa = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val dateien = AtomicInteger()
    private val bytes = AtomicLong()
    private val uebernommen = AtomicInteger()
    /** Lag schon von einem früheren Lauf am Ziel und zählt deshalb nicht zur Geschwindigkeit. */
    private val fortgesetzt = AtomicLong()

    /** Was der erste Abgleich tun würde. Verändert nichts. */
    fun vorschau(): Vorschau = mitVerbindungen {
        melde(Fortschritt(Phase.VERBINDEN))
        pruefeVoraussetzungen()
        melde(Fortschritt(Phase.PRUEFEN))
        val (handy, nas) = listeBeide()
        val plan = plane(handy.erlaubt, nas, gedaechtnis.staende().associateBy { it.pfad })
        Vorschau(
            uebertragen = plan.schritte.filter { it is Schritt.Neu || it is Schritt.Ersetzen || it is Schritt.Nachrechnen }.map { it.handy },
            uebernehmen = plan.schritte.filterIsInstance<Schritt.Vergleichen>().map { it.handy.pfad },
            auslassen = plan.schritte.filterIsInstance<Schritt.Auslassen>().map { it.meldung } + handy.fehler,
            gefiltert = handy.gefiltert,
        )
    }

    /** [vollstaendig] vergleicht jede Datei auf beiden Seiten. Sonst werden nur die Änderungen auf dem Handy geprüft. */
    fun laufe(vollstaendig: Boolean): Bericht {
        val beginn = uhr()
        val start = System.nanoTime()
        var uebertragenAb = 0L
        var voll = vollstaendig
        var geprueft = 0
        var ersetzenOffen = 0
        var fehler: Fehler? = null
        var abgebrochen = false
        fun seit(nano: Long) = (System.nanoTime() - nano) / 1_000_000

        if (!paar.bestaetigt) return Bericht(beginn, false, Ergebnis.VORSCHAU_OFFEN, text = Ergebnis.VORSCHAU_OFFEN.text)
        try {
            mitVerbindungen {
                melde(Fortschritt(Phase.VERBINDEN))
                pruefeVoraussetzungen()
                melde(Fortschritt(Phase.PRUEFEN))
                // Vor dem Auflisten, damit nichts zwischen Liste und Marke verloren geht.
                val neueMarke = quelle.marke()
                val staende = gedaechtnis.staende().associateBy { it.pfad }
                val kandidaten = if (voll) null else kandidaten(staende)
                voll = kandidaten == null

                val handy: Handyseite
                val nas: Map<String, Eintrag>
                if (kandidaten == null) {
                    val beide = listeBeide()
                    handy = beide.first; nas = beide.second
                    merkeVerschwundene(handy, staende)
                } else {
                    val e = einzeln(kandidaten, staende)
                    handy = e.first; nas = e.second
                }
                geprueft = handy.erlaubt.size
                meldungen += handy.fehler
                val plan = plane(handy.erlaubt, nas, staende)
                gedaechtnis.merke(plan.staende)
                meldungen += plan.meldungen
                val (neu, ersetzen) = klaere(plan, nas)
                raeumeTeileAuf(neu.map { it.handy } + ersetzen.map { it.handy })

                uebertragenAb = System.nanoTime()
                val darfErsetzen = pruefeErsetzungen(ersetzen.size, staende.size)
                if (!darfErsetzen) {
                    ersetzenOffen = ersetzen.size
                    ersetzen.forEach { meldungen += Meldung(it.handy.pfad, Meldungsart.UEBERSPRUNGEN, "Wartet auf die Bestätigung, viele Dateien zu ersetzen") }
                }
                uebertrageAlle(if (darfErsetzen) neu + ersetzen else neu)

                // War ein Ordner nicht lesbar, ist sein Inhalt unbekannt. Dann prüft auch der nächste Lauf alles.
                gedaechtnis.marke = if (handy.fehler.isEmpty()) neueMarke else null
                // Alles Offene kommt wieder dran, sonst hielte ein Lauf ohne vollständige Prüfung es für erledigt.
                gedaechtnis.nachholen = meldungen.filter { it.art.offen }.map { it.pfad }.toSet()
                if (darfErsetzen) gedaechtnis.freigegebeneErsetzungen = 0
            }
        } catch (_: Abgebrochen) {
            abgebrochen = true
        } catch (x: Fehler) {
            fehler = x
        } catch (x: Exception) {
            fehler = Fehler(Fehlerart.INTERN, x.javaClass.simpleName + (x.message?.let { ": $it" } ?: ""), x)
        }
        val dauer = seit(start)
        val uebertragen = if (uebertragenAb == 0L) 0 else seit(uebertragenAb)
        val ergebnis = when {
            fehler != null -> Ergebnis.FEHLGESCHLAGEN
            abgebrochen -> Ergebnis.ABGEBROCHEN
            ersetzenOffen > 0 -> Ergebnis.ERSETZEN_OFFEN
            meldungen.any { it.art.offen } -> Ergebnis.UNVOLLSTAENDIG
            else -> Ergebnis.ERFOLGREICH
        }
        return Bericht(
            beginn, voll, ergebnis, dauer, dauer - uebertragen, uebertragen, dateien.get(), bytes.get(), uebernommen.get(), geprueft,
            fehler?.art, fehler?.message ?: ergebnis.text, ersetzenOffen, meldungen.toList(),
        )
    }

    // ---- Vorbereiten und Auflisten ----

    private class Handyseite(val erlaubt: List<Eintrag>, val alle: Set<String>, val gefiltert: Int, val fehler: List<Meldung>)

    private fun pruefeVoraussetzungen() {
        quelle.hindernis()?.let { throw it }
        mitZiel { pruefeMarker(it, paar.kennung) }
    }

    private fun listeBeide(): Pair<Handyseite, Map<String, Eintrag>> {
        var nas: List<Eintrag>? = null
        var nasFehler: Throwable? = null
        val ende = java.util.concurrent.atomic.AtomicBoolean()
        val faden = thread(name = "nas-liste") {
            try { nas = mitZiel { z -> z.liste { ende.get() || stopp() } } } catch (x: Throwable) { nasFehler = x }
        }
        val liste = try { quelle.liste(stopp) } catch (x: Throwable) { ende.set(true); throw x } finally { faden.join() }
        nasFehler?.let { throw it }
        return handyseite(liste) to nas!!.associateBy { Namen.schluessel(it.pfad) }
    }

    private fun handyseite(liste: Auflistung): Handyseite {
        val uebrig = liste.dateien.filter { it.pfad !in liste.unfertig && !Namen.handyPfadAuslassen(it.pfad) }
        val erlaubt = uebrig.filter { paar.filter.erlaubt(it.pfad) }
        return Handyseite(erlaubt, liste.dateien.mapTo(HashSet()) { it.pfad }, uebrig.size - erlaubt.size, liste.fehler)
    }

    /** Merkt sich auf dem Handy gelöschte Dateien. War ein Teil nicht lesbar, sagt das Fehlen nichts aus. */
    private fun merkeVerschwundene(handy: Handyseite, staende: Map<String, Stand>) {
        if (handy.fehler.isNotEmpty()) return
        gedaechtnis.merke(staende.values.filter { !it.handyWeg && it.pfad !in handy.alle }.map { it.copy(handyWeg = true, erneut = false) })
    }

    private fun kandidaten(staende: Map<String, Stand>): Set<String>? {
        val marke = gedaechtnis.marke ?: return null
        val pfade = (quelle.geaendertSeit(marke) ?: return null).pfade + gedaechtnis.nachholen + staende.values.filter { it.erneut }.map { it.pfad }
        return pfade.takeIf { it.size <= takt.hoechstensEinzeln }
    }

    private fun einzeln(pfade: Set<String>, staende: Map<String, Stand>): Pair<Handyseite, Map<String, Eintrag>> {
        val handy = handyseite(Auflistung(pfade.mapNotNull(quelle::eintrag)))
        // Nur was auf dem Handy wirklich anders ist, braucht einen Blick aufs NAS.
        val offen = handy.erlaubt.filter { h -> staende[h.pfad].let { it == null || it.erneut || it.handyGroesse != h.groesse || !zeitGleich(it.handyZeit, h.zeit) } }
        val nas = ConcurrentHashMap<String, Eintrag>()
        verteile(offen, takt.verbindungen, { it.pfad }) { z, h ->
            val ziel = staende[h.pfad]?.nasPfad ?: Namen.zielPfad(h.pfad)
            z.eintrag(ziel)?.let { nas[Namen.schluessel(ziel)] = it.copy(pfad = ziel) }
        }
        return Handyseite(offen, handy.alle, handy.gefiltert, emptyList()) to nas
    }

    private fun raeumeTeileAuf(gebraucht: List<Eintrag>) {
        val nachPfad = gebraucht.associateBy { it.pfad }
        // Was gleich neu geschrieben wird, nicht erst löschen: Hält eine tote Verbindung die Datei noch offen, wäre ihr Name danach gesperrt.
        val behalten = gebraucht.mapTo(HashSet()) { Namen.teilName(it.pfad) }
        for (t in gedaechtnis.teile()) {
            val h = nachPfad[t.pfad]
            if (h == null || h.groesse != t.groesse || h.zeit != t.zeit) gedaechtnis.vergissTeil(t.pfad)
        }
        mitZiel { z -> z.dateinamen(Namen.TEILE).filter { Namen.istTeil(it) && it !in behalten }.forEach { t ->
            // Hält das NAS nach einem Abriss noch eine Teildatei fest, räumt der nächste Lauf sie weg.
            try { z.entferneTeil(t) } catch (x: Fehler) { if (x.art.laufweit && x.art != Fehlerart.KEIN_SCHREIBRECHT) throw x }
        } }
    }

    // ---- Inhalt entscheiden lassen ----

    /** Löst alle Fälle auf, in denen erst der Inhalt zeigt, was zu tun ist. */
    private fun klaere(plan: Plan, nas: Map<String, Eintrag>): Pair<List<Schritt.Neu>, List<Schritt.Ersetzen>> {
        val neu = ConcurrentLinkedQueue<Schritt.Neu>()
        val ersetzen = ConcurrentLinkedQueue<Schritt.Ersetzen>()
        val fragen = ArrayList<Schritt>()
        fun ordneEin(s: Schritt, frage: (Schritt) -> Unit) = when (s) {
            is Schritt.Neu -> neu.add(s)
            is Schritt.Ersetzen -> ersetzen.add(s)
            is Schritt.Auslassen -> meldungen.add(s.meldung)
            else -> { frage(s); true }
        }
        plan.schritte.forEach { s -> ordneEin(s) { fragen += it } }

        val fertig = AtomicInteger()
        fun klaereEinen(z: Ziel, s: Schritt) {
            when (s) {
                is Schritt.Vergleichen -> uebernimmWennGleich(z, s.handy, s.nas)
                is Schritt.Nachrechnen -> {
                    val sha = pruefsumme(s.handy)
                    if (sha == null) meldungen += geaendertWaehrenddessen(s.handy)
                    else if (sha != s.stand.sha) ordneEin(geaendert(s.handy, s.nas, s.stand)) { klaereEinen(z, it) }
                    else {
                        val stand = s.stand.copy(handyZeit = s.handy.zeit)
                        gedaechtnis.merke(listOf(stand))
                        val nachher = plane(listOf(s.handy), nas, mapOf(stand.pfad to stand))
                        gedaechtnis.merke(nachher.staende); meldungen += nachher.meldungen
                        nachher.schritte.forEach { ordneEin(it) { } }
                    }
                }
                else -> Unit
            }
        }
        verteile(fragen, takt.verbindungen, { it.handy.pfad }) { z, s ->
            klaereEinen(z, s)
            melde(Fortschritt(Phase.PRUEFEN, fertig.incrementAndGet(), fragen.size, datei = s.handy.pfad))
        }
        return neu.toList() to ersetzen.toList()
    }

    private fun uebernimmWennGleich(z: Ziel, h: Eintrag, n: Eintrag): Boolean {
        val sha = gleicherInhalt(z, h, n.pfad)
        when {
            quelle.eintrag(h.pfad) != h -> meldungen += geaendertWaehrenddessen(h)
            sha == null -> meldungen += belegt(h)
            else -> {
                gedaechtnis.merke(listOf(Stand(h.pfad, h.groesse, h.zeit, n.pfad, n.groesse, n.zeit, sha)))
                uebernommen.incrementAndGet()
                return true
            }
        }
        return false
    }

    /** Liest beide Seiten nebeneinander und hört beim ersten Unterschied auf. Ergebnis ist die Prüfsumme oder null. */
    private fun gleicherInhalt(z: Ziel, h: Eintrag, nasPfad: String): String? {
        class Anders : RuntimeException(null, null, false, false)
        val md = sha256()
        return vomHandy(h.pfad).use { ein ->
            try {
                z.lies(nasPfad, stopp) { b, n ->
                    val vergleich = ein.holeGenau(n)
                    if (vergleich.size != n || (0 until n).any { vergleich[it] != b[it] }) throw Anders()
                    md.update(b, 0, n)
                }
                if (ein.holeGenau(1).isNotEmpty()) null else md.digest().hex()
            } catch (_: Anders) { null }
        }
    }

    /** null, wenn sich die Datei dabei geändert hat. */
    private fun pruefsumme(h: Eintrag): String? {
        val md = sha256()
        vomHandy(h.pfad).use { ein ->
            val puffer = ByteArray(1 shl 20)
            while (true) { haltAn(); val n = ein.hole(puffer); if (n == 0) break; md.update(puffer, 0, n) }
        }
        return if (quelle.eintrag(h.pfad) == h) md.digest().hex() else null
    }

    // ---- Übertragen ----

    private fun pruefeErsetzungen(anzahl: Int, bestand: Int): Boolean {
        if (anzahl == 0) return true
        if (anzahl <= gedaechtnis.freigegebeneErsetzungen) { ersetzenFreigegeben = true; return true }
        return anzahl + gedaechtnis.ersetzungenSeit(uhr() - TAG_MS) <= ersetzenOhneRueckfrage(bestand)
    }
    private var ersetzenFreigegeben = false

    private fun uebertrageAlle(schritte: List<Schritt>) {
        val gesamtBytes = schritte.sumOf { it.handy.groesse }
        val fertig = AtomicInteger()
        val unterwegs = AtomicLong()
        val jeOrdner = schritte.groupingBy { obersterOrdner(it.handy.pfad) }.eachCount()
        val fertigJe = jeOrdner.mapValues { AtomicInteger() }
        fun ordner() = jeOrdner.map { (name, n) -> Ordnerstand(name, n, n - fertigJe.getValue(name).get()) }
        val ordner = AtomicReference(ordner())
        val tempo = Tempomesser()
        fun stand(h: Eintrag?) {
            val b = unterwegs.get()
            melde(Fortschritt(Phase.UEBERTRAGEN, fertig.get(), schritte.size, b, gesamtBytes, h?.pfad ?: "", h?.groesse ?: 0, tempo.melde(b - fortgesetzt.get()), ordner.get()))
        }
        if (schritte.isNotEmpty()) stand(null)
        if (schritte.isNotEmpty()) mitZiel { it.ordnerAnlegen(Namen.TEILE) }
        fun tu(z: Ziel, s: Schritt) {
            var davon = 0L
            var ok = false
            val da = try {
                uebertrage(z, s) { davon += it; unterwegs.addAndGet(it); stand(s.handy) }.also { ok = true }
            } finally {
                if (!ok) unterwegs.addAndGet(-davon)
            }
            if (da) { fertig.incrementAndGet(); fertigJe.getValue(obersterOrdner(s.handy.pfad)).incrementAndGet(); ordner.set(ordner()) }
            stand(s.handy)
        }
        val (gross, klein) = schritte.partition { it.handy.groesse >= takt.grossAb }
        // Fotos zuerst, Neuestes zuletzt: Eine gerade erst geschriebene Datei hat so Zeit, fertig zu werden.
        verteile(klein.sortedBy { it.handy.zeit }, takt.verbindungen, { it.handy.pfad }, ::tu)
        verteile(gross.sortedBy { it.handy.zeit }, 1, { it.handy.pfad }, ::tu)
    }

    private fun geaendertWaehrenddessen(h: Eintrag) = Meldung(h.pfad, Meldungsart.UEBERSPRUNGEN, "Die Datei wurde gerade geschrieben oder geändert. Der nächste Abgleich versucht es erneut")

    /** Gibt zurück, ob die Datei danach auf dem NAS liegt. Sonst nennt eine Meldung den Grund. */
    private fun uebertrage(z: Ziel, s: Schritt, fortschritt: (Long) -> Unit): Boolean {
        val h = s.handy
        if (!istRuhig(h)) { meldungen += geaendertWaehrenddessen(h); return false }
        val gross = h.groesse >= takt.grossAb
        val angefangen = if (gross) gedaechtnis.teile().find { it.pfad == h.pfad && it.groesse == h.groesse && it.zeit == h.zeit } else null
        val name = Namen.teilName(h.pfad)
        // Bei kleinen Dateien meldet sich das NAS beim Schreiben, die Frage vorab würde jedes Foto aufhalten.
        if (gross && z.freierPlatz() < h.groesse - (angefangen?.bestaetigt ?: 0)) throw Fehler(Fehlerart.PLATZ)
        val teil = z.teildatei(name, angefangen != null, if (gross) takt.vorausGross else takt.vorausKlein)
        var behalten = false
        try {
            val sha = schreibe(teil, h, angefangen, gross, fortschritt)
            if (sha == null) { meldungen += geaendertWaehrenddessen(h); return false }
            val (am, _) = teil.stand()
            if (am != h.groesse) throw Fehler(Fehlerart.DATEI, "am NAS kamen $am von ${h.groesse} Byte an")
            val pruefen = !gross || !Namen.istVideo(h.pfad) || paar.grosseVideosPruefen
            if (pruefen && pruefsumme(teil) != sha) throw Fehler(Fehlerart.DATEI, "die Kopie auf dem NAS weicht vom Original ab")
            teil.setzeZeit(h.zeit)
            val (groesse, zeit) = teil.stand()
            val ziel = when (s) {
                is Schritt.Ersetzen -> {
                    when (val alt = bewahreAuf(z, s)) {
                        s.stand.sha -> Unit
                        // Ein früherer Lauf kam bis zum Umbenennen, aber nicht mehr bis zum Merken.
                        sha -> {
                            gedaechtnis.merke(listOf(Stand(h.pfad, h.groesse, h.zeit, s.nas.pfad, s.nas.groesse, s.nas.zeit, alt)))
                            uebernommen.incrementAndGet(); gedaechtnis.vergissTeil(h.pfad); return true
                        }
                        else -> { meldungen += belegt(h, "Die Datei wurde auf dem Handy und auf dem NAS geändert. Die Fassung auf dem NAS bleibt"); gedaechtnis.vergissTeil(h.pfad); return false }
                    }
                    if (!ersetzenFreigegeben) gedaechtnis.merkeErsetzung(uhr())
                    s.nas.pfad.also { teil.fertig(it, true) }
                }
                else -> Namen.zielPfad(h.pfad).also {
                    legeOrdnerAn(z, ordnerVon(it))
                    try { teil.fertig(it, false) } catch (x: Fehler) {
                        // Ging nur die Antwort auf das Umbenennen verloren, liegt die Datei schon richtig da.
                        val da = if (x.art == Fehlerart.NAME_BELEGT) z.eintrag(it) else null
                        if (da?.groesse != h.groesse) throw x
                        val gleich = uebernimmWennGleich(z, h, da.copy(pfad = it))
                        if (gross) gedaechtnis.vergissTeil(h.pfad)
                        return gleich
                    }
                }
            }
            behalten = true
            gedaechtnis.merke(listOf(Stand(h.pfad, h.groesse, h.zeit, ziel, groesse, zeit, sha)))
            if (gross) gedaechtnis.vergissTeil(h.pfad)
            if (s is Schritt.Ersetzen && ersetzenFreigegeben) synchronized(this) { gedaechtnis.freigegebeneErsetzungen-- }
            val m = Meldung(h.pfad, if (s is Schritt.Ersetzen) Meldungsart.ERSETZT else Meldungsart.UEBERTRAGEN)
            meldungen += m
            dateien.incrementAndGet(); bytes.addAndGet(h.groesse)
            angekommen(m, h.groesse)
            return true
        } catch (x: Throwable) {
            // Nur ein Abriss oder Abbruch lässt eine große Teildatei liegen, damit es dort weitergeht.
            val fortsetzbar = gross && (x is Abgebrochen || x is Fehler && x.art in NEU_VERBINDEN)
            if (fortsetzbar) behalten = true else if (gross) gedaechtnis.vergissTeil(h.pfad)
            throw x
        } finally {
            if (!behalten) leise { teil.verwirf() }
            leise { teil.close() }
        }
    }

    /** Überträgt den Inhalt und gibt seine Prüfsumme zurück, oder null, wenn sich die Quelle dabei geändert hat. */
    private fun schreibe(teil: Teildatei, h: Eintrag, angefangen: Teilstand?, gross: Boolean, fortschritt: (Long) -> Unit): String? {
        val md = sha256()
        val ab = if (angefangen == null) 0L else minOf(angefangen.bestaetigt, teil.groesse, h.groesse)
        var position = 0L
        vomHandy(h.pfad).use { ein ->
            val puffer = ByteArray(teil.block)
            while (position < ab) {
                haltAn()
                val n = ein.hole(puffer, minOf(puffer.size.toLong(), ab - position).toInt())
                if (n == 0) return null
                md.update(puffer, 0, n); position += n
            }
            if (ab > 0) { fortgesetzt.addAndGet(ab); fortschritt(ab) }
            var gemerkt = ab
            var gemeldet = ab
            while (true) {
                haltAn()
                val n = ein.hole(puffer)
                if (n == 0) break
                if (position + n > h.groesse) return null
                md.update(puffer, 0, n)
                teil.schreibe(position, puffer, n) { bis ->
                    fortschritt(bis - gemeldet); gemeldet = bis
                    if (gross && bis - gemerkt >= takt.fortsetzBlock) { gedaechtnis.merkeTeil(Teilstand(h.pfad, h.groesse, h.zeit, bis)); gemerkt = bis }
                }
                position += n
            }
            teil.warte()
        }
        return if (position == h.groesse && quelle.eintrag(h.pfad) == h) md.digest().hex() else null
    }

    private fun pruefsumme(z: Ziel, pfad: String): String {
        val md = sha256()
        z.lies(pfad, stopp) { b, n -> md.update(b, 0, n) }
        return md.digest().hex()
    }

    private fun pruefsumme(teil: Teildatei): String {
        val md = sha256()
        teil.lies(stopp) { b, n -> md.update(b, 0, n) }
        return md.digest().hex()
    }

    /**
     * Legt eine geprüfte Kopie der bisherigen Fassung ab und gibt die Prüfsumme dessen zurück, was auf dem NAS liegt.
     * Ist es nicht die Fassung, die die App dort abgelegt hat, entsteht keine Kopie.
     */
    private fun bewahreAuf(z: Ziel, s: Schritt.Ersetzen): String {
        val kopie = z.teildatei(Namen.teilName("alt/" + s.handy.pfad), false, takt.vorausKlein)
        var fertig = false
        try {
            val md = sha256()
            var position = 0L
            z.lies(s.nas.pfad, stopp) { b, n -> md.update(b, 0, n); kopie.schreibe(position, b, n) {}; position += n }
            kopie.warte()
            val sha = md.digest().hex()
            if (sha != s.stand.sha) return sha
            if (pruefsumme(kopie) != sha) throw Fehler(Fehlerart.DATEI, "die bisherige Fassung ließ sich nicht aufbewahren")
            kopie.setzeZeit(s.nas.zeit)
            val ziel = "$fassungen/${s.nas.pfad}"
            legeOrdnerAn(z, ordnerVon(ziel))
            try { kopie.fertig(ziel, false); fertig = true } catch (x: Fehler) {
                // Nach einem Abriss liegt die Fassung schon vom ersten Versuch dieses Laufs dort.
                if (x.art != Fehlerart.NAME_BELEGT || pruefsumme(z, ziel) != sha) throw x
            }
            if (z.eintrag(s.nas.pfad).let { it?.groesse != s.nas.groesse || it.zeit != s.nas.zeit }) return "geändert"
            return sha
        } finally {
            if (!fertig) leise { kopie.verwirf() }
            leise { kopie.close() }
        }
    }
    private val fassungen by lazy { Namen.FASSUNGEN + "/" + STEMPEL.format(Instant.ofEpochMilli(uhr()).atZone(ZoneId.systemDefault())) + "_" + "%04x".format(Random.nextInt(0x10000)) }

    /** Wartet bei einer eben erst geschriebenen Datei ab, ob sie sich noch ändert. */
    private fun istRuhig(h: Eintrag): Boolean {
        while (true) {
            val alter = uhr() - h.zeit
            if (alter !in 0 until takt.ruhezeitMs) break
            haltAn()
            Thread.sleep(minOf(200, takt.ruhezeitMs - alter))
        }
        return quelle.eintrag(h.pfad) == h
    }

    // ---- Werkzeug ----

    private fun legeOrdnerAn(z: Ziel, ordner: String) {
        if (ordner.isNotEmpty() && ordner !in ordnerDa) { z.ordnerAnlegen(ordner); ordnerDa += ordner }
    }

    private fun haltAn() { if (stopp()) throw Abgebrochen() }

    /** Trennt "auf dem Handy nicht lesbar" von Fehlern des Ziels. */
    private fun vomHandy(pfad: String): InputStream = object : InputStream() {
        private val ein = try { quelle.oeffne(pfad) } catch (x: IOException) { throw unlesbar(x) }
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, ab: Int, n: Int): Int = try { ein.read(b, ab, n) } catch (x: IOException) { throw unlesbar(x) }
        override fun close() = ein.close()
        private fun unlesbar(x: IOException) = Fehler(Fehlerart.DATEI, "auf dem Handy nicht lesbar", x)
    }

    private fun InputStream.hole(puffer: ByteArray, laenge: Int = puffer.size): Int {
        var da = 0
        while (da < laenge) { val n = read(puffer, da, laenge - da); if (n < 0) break; da += n }
        return da
    }
    private fun InputStream.holeGenau(laenge: Int): ByteArray = ByteArray(laenge).let { it.copyOf(hole(it)) }

    private fun <T> mitVerbindungen(tu: () -> T): T = try { tu() } finally { schliesseFreie() }
    private fun schliesseFreie() = generateSequence { frei.poll() }.forEach { leise { it.close() } }

    /** Nach einem Fehler wird die Verbindung nicht wiederverwendet. */
    private fun <T> mitZiel(tu: (Ziel) -> T): T {
        haltAn()
        val z = frei.poll() ?: verbindungsart.verbinde()
        val ergebnis = try { tu(z) } catch (x: Throwable) { leise { z.close() }; throw x }
        frei += z
        return ergebnis
    }

    /**
     * Verteilt die Arbeit auf mehrere Verbindungen. Fehler einer Datei landen in den Meldungen, der Rest läuft weiter.
     * Reißt die Verbindung ab, wird sie neu aufgebaut und dieselbe Datei noch einmal versucht.
     */
    private fun <T> verteile(arbeit: List<T>, verbindungen: Int, pfad: (T) -> String, tu: (Ziel, T) -> Unit) {
        val offen = ConcurrentLinkedQueue(arbeit)
        val ende = AtomicReference<Throwable>()
        /** Trennt eine einzelne gesperrte Datei vom fehlenden Recht für den ganzen Zielordner. */
        fun darfSonstSchreiben() = try { mitZiel { it.pruefeSchreibrecht() }; true } catch (x: Fehler) { if (x.art == Fehlerart.KEIN_SCHREIBRECHT) false else throw x }
        fun eine(a: T) {
            var versuch = 0
            while (true) {
                try {
                    return mitZiel { z -> tu(z, a) }
                } catch (x: Fehler) {
                    if (x.art == Fehlerart.NAME_BELEGT) { meldungen += Meldung(pfad(a), Meldungsart.BELEGT, x.message!!); return }
                    if (!x.art.laufweit || x.art == Fehlerart.KEIN_SCHREIBRECHT && darfSonstSchreiben()) { meldungen += Meldung(pfad(a), Meldungsart.FEHLER, x.message!!); return }
                    if (x.art !in NEU_VERBINDEN || versuch >= takt.wiederverbinden.size) throw x
                    // Bei einem Abriss sind meist auch die gerade unbenutzten Verbindungen tot.
                    schliesseFreie()
                    var rest = takt.wiederverbinden[versuch++]
                    while (rest > 0 && ende.get() == null) { haltAn(); Thread.sleep(minOf(rest, 100)); rest -= 100 }
                }
            }
        }
        List(minOf(verbindungen, arbeit.size)) {
            thread(name = "abgleich-$it") {
                try {
                    while (ende.get() == null) { haltAn(); eine(offen.poll() ?: break) }
                } catch (x: Throwable) { ende.compareAndSet(null, x) }
            }
        }.forEach { it.join() }
        ende.get()?.let { throw it }
    }

    companion object {
        private const val TAG_MS = 24 * 3_600_000L
        private val NEU_VERBINDEN = setOf(Fehlerart.VERBINDUNG_WEG, Fehlerart.NICHT_ERREICHBAR)
        private val STEMPEL = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
        private fun sha256() = MessageDigest.getInstance("SHA-256")

        private fun markerLesen(z: Ziel): String? {
            if (z.eintrag(Namen.MARKER) == null) return null
            val b = java.io.ByteArrayOutputStream()
            z.lies(Namen.MARKER, { false }) { p, n -> if (b.size() < 4096) b.write(p, 0, n) }
            return b.toString("UTF-8").lineSequence().firstOrNull { it.startsWith("Kennung: ") }?.removePrefix("Kennung: ")?.trim() ?: ""
        }

        private fun pruefeMarker(z: Ziel, kennung: String) {
            if (!z.ordnerDa("")) throw Fehler(Fehlerart.ZIELORDNER)
            val da = markerLesen(z) ?: throw Fehler(Fehlerart.MARKER_FEHLT)
            if (da != kennung) throw Fehler(Fehlerart.MARKER_FREMD)
        }

        /**
         * Legt die Markerdatei an, nur beim Einrichten eines Ordnerpaars. Gehört der Ordner schon zu einem anderen Ordnerpaar,
         * etwa nach einer Neuinstallation, scheitert das, solange der Nutzer die Übernahme nicht mit [uebernehmen] bestätigt.
         */
        fun richteEin(z: Ziel, kennung: String, uebernehmen: Boolean = false) {
            if (!z.ordnerDa("")) throw Fehler(Fehlerart.ZIELORDNER)
            val da = markerLesen(z)
            if (da == kennung) return
            if (da != null && !uebernehmen) throw Fehler(Fehlerart.MARKER_FREMD)
            z.ordnerAnlegen(Namen.TEILE)
            val inhalt = "Dieser Ordner gehört zur App Fotoabgleich. Bitte nicht löschen.\nKennung: $kennung\n".toByteArray()
            z.teildatei(Namen.teilName("marker"), false, 1).use { t ->
                t.schreibe(0, inhalt, inhalt.size) {}
                t.warte()
                t.fertig(Namen.MARKER, da != null)
            }
        }
    }
}

/** Aufräumen darf den eigentlichen Fehler nicht verdecken. */
private inline fun leise(tu: () -> Unit) { try { tu() } catch (_: Exception) { } }

/** Dateien auf dem Handy, die noch nicht abgeglichen sind. Fragt das NAS nicht. */
fun nichtUebertragen(liste: Auflistung, filter: List<Filter>, staende: List<Stand>): Int = ordnerstaende(liste, filter, staende).sumOf { it.offen }

/** Je Ordner der obersten Ebene: wie viele Dateien dazugehören und wie viele davon noch nicht abgeglichen sind. */
fun ordnerstaende(liste: Auflistung, filter: List<Filter>, staende: List<Stand>): List<Ordnerstand> {
    val s = staende.associateBy { it.pfad }
    return liste.dateien.filter { it.pfad !in liste.unfertig && !Namen.handyPfadAuslassen(it.pfad) && filter.erlaubt(it.pfad) }.groupBy { obersterOrdner(it.pfad) }.map { (name, d) ->
        Ordnerstand(name, d.size, d.count { h -> s[h.pfad].let { it == null || it.erneut || it.handyGroesse != h.groesse || !zeitGleich(it.handyZeit, h.zeit) } })
    }
}
