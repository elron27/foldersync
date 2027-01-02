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
 * Ein Abgleich eines Ordnerpaars zwischen Handy und NAS, in der Richtung, die das Ordnerpaar vorgibt. Kennt weder Android noch SMB.
 *
 * Zusagen, an jeder Stelle auch bei einem harten Abbruch:
 * - Unter einem endgültigen Namen liegt nie eine unvollständige Datei.
 * - Keine Datei des Nutzers wird gelöscht. Nur mit [Paar.loeschen] kommt eine Datei, die auf der anderen Seite gelöscht wurde,
 *   in den Papierkorb der App auf ihrer Seite. Endgültig weg ist sie erst nach [PAPIERKORB_TAGE] Tagen. Ersetzt wird nur, was die App selbst abgelegt hat, und die alte Fassung bleibt.
 *   Auf dem Handy umgezogen wird nur, was auf dem NAS mit gleichem Inhalt an einem anderen Platz liegt.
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
    /** Nur für Richtungen, die etwas aufs Handy holen. */
    private val handyablage: Handyablage? = null,
) {
    private val richtung get() = paar.richtung
    private val meldungen = ConcurrentLinkedQueue<Meldung>()
    private val frei = ConcurrentLinkedQueue<Ziel>()
    private val ordnerDa = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val dateien = AtomicInteger()
    private val geholt = AtomicInteger()
    private val bytes = AtomicLong()
    private val uebernommen = AtomicInteger()
    private val geloescht = AtomicInteger()
    private val verschoben = AtomicInteger()
    private val loeschungen = ConcurrentLinkedQueue<Schritt.Loeschen>()
    /** Lag schon von einem früheren Lauf am Ziel und zählt deshalb nicht zur Geschwindigkeit. */
    private val fortgesetzt = AtomicLong()

    /** Was der erste Abgleich tun würde. Verändert nichts. */
    fun vorschau(): Vorschau = mitVerbindungen {
        melde(Fortschritt(Phase.VERBINDEN))
        pruefeVoraussetzungen()
        melde(Fortschritt(Phase.PRUEFEN))
        val (handy, nas) = listeBeide()
        val plan = planer(handy, nas, mitVerschwundenen(handy, gedaechtnis.staende().associateBy { it.pfad })).plane(handy.erlaubt)
        fun zumHandy(s: Schritt) = s is Schritt.Uebertragung && s.zumHandy || s is Schritt.Nachrechnen && (!s.amHandy || !richtung.hoch)
        val (holen, hoch) = plan.schritte.filter { it is Schritt.Uebertragung || it is Schritt.Nachrechnen }.partition(::zumHandy)
        Vorschau(
            uebertragen = hoch.map { it.datei },
            uebernehmen = plan.schritte.filterIsInstance<Schritt.Vergleichen>().map { it.handy.pfad },
            auslassen = plan.schritte.filterIsInstance<Schritt.Auslassen>().map { it.meldung } + handy.fehler,
            gefiltert = handy.gefiltert,
            holen = holen.map { it.datei },
        )
    }

    private fun planer(handy: Handyseite, nas: Map<String, Eintrag>, staende: Map<String, Stand>, loeschen: Boolean = false) =
        Planer(nas, staende, richtung, paar.konfliktregel, if (richtung.runter || loeschen) handy.alle else emptySet(), paar.filter, loeschen, merkeFehlen = !paar.loeschen || handy.fehler.isEmpty())

    /**
     * [vollstaendig] vergleicht jede Datei auf beiden Seiten. Sonst werden nur die Änderungen auf dem Handy geprüft.
     * Was sich auf dem NAS geändert hat, zeigt nur eine Liste des NAS. Kommt etwas aufs Handy, ist der Abgleich deshalb immer vollständig.
     * Dasselbe gilt für Löschungen, denn was fehlt, zeigt nur eine vollständige Liste.
     */
    fun laufe(vollstaendig: Boolean): Bericht {
        val beginn = uhr()
        val start = System.nanoTime()
        var uebertragenAb = 0L
        var voll = vollstaendig
        var geprueft = 0
        var ersetzenOffen = 0
        var loeschenOffen = 0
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
                var staende = gedaechtnis.staende().associateBy { it.pfad }
                val kandidaten = if (voll || richtung.runter || paar.loeschen) null else kandidaten(staende)
                voll = kandidaten == null

                var handy: Handyseite
                val nas: Map<String, Eintrag>
                var loeschen = false
                if (kandidaten == null) {
                    val beide = listeBeide()
                    handy = beide.first; nas = beide.second
                    val vorher = staende
                    // War ein Ordner nicht lesbar, sagt das Fehlen nichts aus, und es wird nichts gelöscht.
                    loeschen = paar.loeschen && gedaechtnis.loeschenBereit && handy.fehler.isEmpty()
                    val ersterStand = paar.loeschen && !loeschen && handy.fehler.isEmpty()
                    staende = if (loeschen && richtung.hoch) vorher else mitVerschwundenen(handy, vorher)
                    if (ersterStand) staende = staende.mapValues { (_, s) -> if (!s.ausstehend && !s.fehltAmNas && Namen.schluessel(s.nasPfad) !in nas) s.copy(fehltAmNas = true) else s }
                    gedaechtnis.merke(staende.values.filter { it !== vorher[it.pfad] })
                    // Erst wenn das dauerhaft ist, gilt ab dem nächsten Lauf jedes weitere Fehlen als Löschung.
                    if (ersterStand) gedaechtnis.loeschenBereit = true
                } else {
                    val e = einzeln(kandidaten, staende)
                    handy = e.first; nas = e.second
                }
                geprueft = handy.erlaubt.size
                meldungen += handy.fehler
                val planer = planer(handy, nas, staende, loeschen)
                val geklaert = klaere(planer, planer.plane(handy.erlaubt))
                // Vor dem Löschen: Was auf dem NAS nur umgezogen ist, gilt nicht als gelöscht.
                val umzug = zieheUm(geklaert, handy, nas)
                handy = umzug.handy
                val (ersetzen, neu) = umzug.uebrig.partition { it.ersetzt }
                raeumeTeileAuf((neu + ersetzen).filter { !it.zumHandy }.map { it.datei })

                uebertragenAb = System.nanoTime()
                val darfErsetzen = pruefeErsetzungen(ersetzen.size, staende.size)
                if (!darfErsetzen) {
                    ersetzenOffen = ersetzen.size
                    ersetzen.forEach { meldungen += Meldung(it.datei.pfad, Meldungsart.UEBERSPRUNGEN, "Wartet auf die Bestätigung, viele Dateien zu ersetzen") }
                }
                uebertrageAlle(if (darfErsetzen) neu + ersetzen else neu)
                // Ganz zuletzt: Ein verschobenes Foto liegt dann schon an seinem neuen Platz.
                if (loeschungen.isNotEmpty()) loeschenOffen = loescheAlle(staende.values.count { !it.handyWeg }, handy, nas)
                // Die Erlaubnis galt für diesen einen Abgleich.
                if (loeschen) gedaechtnis.freigegebeneLoeschungen = emptySet()
                if (voll) raeumePapierkorbAuf()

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
            loeschenOffen > 0 -> Ergebnis.LOESCHEN_OFFEN
            meldungen.any { it.art.offen } -> Ergebnis.UNVOLLSTAENDIG
            else -> Ergebnis.ERFOLGREICH
        }
        return Bericht(
            beginn, voll, ergebnis, dauer, dauer - uebertragen, uebertragen, dateien.get(), bytes.get(), uebernommen.get(), geprueft,
            fehler?.art, fehler?.message ?: ergebnis.text, ersetzenOffen, meldungen.toList(), geholt.get(), geloescht.get(), loeschenOffen, verschoben.get(),
        )
    }

    // ---- Vorbereiten und Auflisten ----

    /** [ausgelassen] sind Dateien des Nutzers, die ein Filter ausschließt oder die noch entstehen. */
    private class Handyseite(val erlaubt: List<Eintrag>, val alle: Set<String>, val gefiltert: Int, val fehler: List<Meldung>, val ausgelassen: List<Eintrag> = emptyList())

    private fun pruefeVoraussetzungen() {
        quelle.hindernis()?.let { throw it }
        if (richtung.runter && handyablage == null) throw Fehler(Fehlerart.HANDY_SCHREIBEN)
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
        // Unterscheiden sich zwei Namen nur in der Schreibweise, zählt die Datei, die schon abgeglichen wurde, und nie eine fremde an ihrer Stelle.
        val bekannt = gedaechtnis.staende().mapTo(HashSet()) { it.nasPfad }
        val nachName = HashMap<String, Eintrag>()
        for (n in nas!!) nachName.compute(Namen.schluessel(n.pfad)) { _, da -> if (da != null && (da.pfad in bekannt || n.pfad !in bekannt)) da else n }
        if (richtung.runter && nachName.size < nas!!.size) nas!!.filter { nachName.getValue(Namen.schluessel(it.pfad)) !== it && paar.filter.erlaubt(it.pfad) && !Namen.nasPfadAuslassen(it.pfad) }.forEach {
            meldungen += Meldung(it.pfad, Meldungsart.UEBERSPRUNGEN, "Auf dem NAS unterscheidet sich der Name einer anderen Datei nur in der Schreibweise. Aufs Handy passt nur eine davon")
        }
        return handyseite(liste) to nachName
    }

    private fun handyseite(liste: Auflistung): Handyseite {
        val eigene = liste.dateien.filter { !Namen.handyPfadAuslassen(it.pfad) }
        val uebrig = eigene.filter { it.pfad !in liste.unfertig }
        val (erlaubt, gefiltert) = uebrig.partition { paar.filter.erlaubt(it.pfad) }
        return Handyseite(erlaubt, liste.dateien.mapTo(HashSet()) { it.pfad }, gefiltert.size, liste.fehler, gefiltert + eigene.filter { it.pfad in liste.unfertig })
    }

    /** Kennzeichnet auf dem Handy gelöschte Dateien. War ein Teil nicht lesbar, sagt das Fehlen nichts aus. */
    private fun mitVerschwundenen(handy: Handyseite, staende: Map<String, Stand>): Map<String, Stand> = if (handy.fehler.isNotEmpty()) staende else
        staende.mapValues { (pfad, s) -> if (!s.handyWeg && s.handyGroesse != Stand.AUSSTEHEND && pfad !in handy.alle) s.copy(handyWeg = true, erneut = false) else s }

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
        // Auf dem Handy wird nichts fortgesetzt: Was hier noch liegt, stammt von einem abgebrochenen Lauf.
        handyablage?.run { dateinamen(Namen.TEILE).filter(Namen::istTeil).forEach(::entferneTeil) }
        mitZiel { z -> z.dateinamen(Namen.TEILE).filter { Namen.istTeil(it) && it !in behalten }.forEach { t ->
            // Hält das NAS nach einem Abriss noch eine Teildatei fest, räumt der nächste Lauf sie weg.
            try { z.entferneTeil(t) } catch (x: Fehler) { if (x.art.laufweit && x.art != Fehlerart.KEIN_SCHREIBRECHT) throw x }
        } }
    }

    // ---- Inhalt entscheiden lassen ----

    /** Löst alle Fälle auf, in denen erst der Inhalt zeigt, was zu tun ist. Übrig bleibt, was übertragen wird. */
    private fun klaere(planer: Planer, plan: Plan): List<Schritt.Uebertragung> {
        val ergebnis = ConcurrentLinkedQueue<Schritt.Uebertragung>()
        val fragen = ArrayList<Schritt>()
        fun nimm(p: Plan, frage: (Schritt) -> Unit) {
            // Erst merken, dann handeln: Nach einem Abbruch müssen die Namen nach einem Konflikt noch bekannt sein.
            gedaechtnis.merke(p.staende)
            if (p.vergessen.isNotEmpty()) gedaechtnis.vergiss(p.vergessen)
            meldungen += p.meldungen
            for (s in p.schritte) when (s) {
                is Schritt.Uebertragung -> ergebnis += s
                is Schritt.Auslassen -> meldungen += s.meldung
                is Schritt.Loeschen -> loeschungen += s
                else -> frage(s)
            }
        }
        nimm(plan) { fragen += it }

        val fertig = AtomicInteger()
        fun klaereEinen(z: Ziel, s: Schritt) {
            when (s) {
                is Schritt.Vergleichen -> when {
                    s.stand == null -> uebernimmWennGleich(z, s.handy, s.nas)
                    else -> uebernimmWennGleich(z, s.handy, s.nas) { nimm(planer.konflikt(s.handy, s.nas, s.stand)) { } }
                }
                is Schritt.Nachrechnen -> {
                    val handyAnders = if (s.amHandy) (pruefsumme(s.handy) ?: return meldungen.plusAssign(geaendertWaehrenddessen(s.handy))) != s.stand.sha else s.handy.groesse != s.stand.handyGroesse
                    val nasAnders = when { s.nas == null -> null; s.amNas -> pruefsumme(z, s.nas.pfad) != s.stand.sha; else -> s.nas.groesse != s.stand.nasGroesse }
                    val stand = s.stand.copy(
                        handyZeit = if (s.amHandy && !handyAnders) s.handy.zeit else s.stand.handyZeit,
                        nasZeit = if (s.amNas && nasAnders == false) s.nas!!.zeit else s.stand.nasZeit,
                    )
                    if (stand != s.stand) gedaechtnis.merke(listOf(stand))
                    nimm(planer.nachrechnen(s, stand, handyAnders, nasAnders)) { klaereEinen(z, it) }
                }
                else -> Unit
            }
        }
        verteile(fragen, takt.verbindungen, { it.datei.pfad }) { z, s ->
            klaereEinen(z, s)
            melde(Fortschritt(Phase.PRUEFEN, fertig.incrementAndGet(), fragen.size, datei = s.datei.pfad))
        }
        return ergebnis.toList()
    }

    private fun uebernimmWennGleich(z: Ziel, h: Eintrag, n: Eintrag, sonst: () -> Unit = { meldungen += Meldung(h.pfad, Meldungsart.BELEGT, nameBelegt(richtung)) }): Boolean {
        val sha = gleicherInhalt(z, h, n.pfad)
        when {
            quelle.eintrag(h.pfad) != h -> meldungen += geaendertWaehrenddessen(h)
            sha == null -> sonst()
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

    // ---- Auf dem NAS verschoben ----

    private class Umzug(val uebrig: List<Schritt.Uebertragung>, val handy: Handyseite)

    /**
     * Fehlt eine bekannte Datei auf dem NAS und liegt derselbe Inhalt dort neu an einem anderen Platz, hat der Nutzer sie verschoben oder umbenannt.
     * Dann zieht sie auf dem Handy mit um, statt noch einmal herunterzukommen. Was sich nicht umziehen lässt, wird ganz normal geholt.
     */
    private fun zieheUm(schritte: List<Schritt.Uebertragung>, handy: Handyseite, nas: Map<String, Eintrag>): Umzug {
        val holen = schritte.filterIsInstance<Schritt.Holen>()
        if (holen.isEmpty()) return Umzug(schritte, handy)
        val staende = gedaechtnis.staende()
        // Leere Dateien haben alle denselben Inhalt, der beweist hier nichts.
        val vermisst = staende.filter { !it.ausstehend && !it.erneut && !it.handyWeg && it.nasGroesse > 0 && it.sha.isNotEmpty() && Namen.schluessel(it.nasPfad) !in nas }
        if (vermisst.isEmpty()) return Umzug(schritte, handy)
        val amHandy = handy.erlaubt.associateBy { it.pfad }
        val frei = vermisst.filter { amHandy[it.pfad]?.groesse == it.handyGroesse }.groupByTo(HashMap()) { it.nasGroesse }
        // Die zweite Fassung nach einem Konflikt hat ihren Platz schon.
        val wartet = staende.filter { it.ausstehend }.mapTo(HashSet()) { it.pfad }
        val fragen = holen.filter { it.nas.groesse in frei && it.pfad !in wartet }
        val ort = handyablage!!
        val umgezogen = ConcurrentHashMap<Schritt, Pair<Stand, Eintrag>>()
        val fertig = AtomicInteger()

        fun eine(z: Ziel, s: Schritt.Holen) {
            val n = s.nas
            val da = frei.getValue(n.groesse)
            if (synchronized(frei) { da.isEmpty() }) return
            val sha = pruefsumme(z, n.pfad)
            // Liegt ein Foto mehrfach vor, zieht am liebsten das mit demselben Namen um.
            val alt = synchronized(frei) { da.filter { it.sha == sha }.let { l -> l.find { ohneOrdner(it.nasPfad) == ohneOrdner(n.pfad) } ?: l.firstOrNull() }?.also { da -= it } } ?: return
            var ok = false
            try {
                val h = amHandy.getValue(alt.pfad)
                if (!zeitGleich(h.zeit, alt.handyZeit) && pruefsumme(h) != sha) return
                // Seit dem Auflisten kann Zeit vergangen sein. Liegt die Datei doch noch am alten Platz, ist die neue nur eine Kopie.
                if (z.eintrag(alt.nasPfad) != null || z.eintrag(n.pfad)?.copy(pfad = n.pfad) != n) return
                haltAn()
                val ordner = ordnerAufHandy.computeIfAbsent(ordnerVon(s.pfad), ort::ordner)
                val ziel = (if (ordner.isEmpty()) "" else "$ordner/") + ohneOrdner(s.pfad)
                if (!ort.verschiebe(h, ziel)) return
                ok = true
                // Erst umziehen, dann merken: Nach einem Abbruch dazwischen findet der nächste Lauf auf beiden Seiten dieselbe Datei am neuen Platz.
                gedaechtnis.merke(listOf(Stand(ziel, h.groesse, h.zeit, n.pfad, n.groesse, n.zeit, sha)))
                gedaechtnis.vergiss(listOf(alt.pfad))
                ort.angekommen(ziel)
                umgezogen[s] = alt to h.copy(pfad = ziel)
                verschoben.incrementAndGet()
                val m = Meldung(ziel, Meldungsart.HANDY_VERSCHOBEN, "Vorher: ${alt.pfad}")
                meldungen += m
                angekommen(m, 0)
            } finally { if (!ok) synchronized(frei) { da += alt } }
        }
        verteile(fragen, takt.verbindungen, { it.pfad }) { z, s ->
            // Gilt der Fehler nur dieser Datei, nennt ihn das Holen gleich danach.
            try { eine(z, s) } catch (x: Fehler) { if (x.art.laufweit && x.art != Fehlerart.KEIN_SCHREIBRECHT) throw x }
            melde(Fortschritt(Phase.PRUEFEN, fertig.incrementAndGet(), fragen.size, datei = s.pfad))
        }
        if (umgezogen.isEmpty()) return Umzug(schritte, handy)

        val alte = umgezogen.values.mapTo(HashSet()) { it.first.pfad }
        loeschungen.removeIf { it.handy != null && it.stand.pfad in alte }
        meldungen.removeIf { it.art == Meldungsart.FEHLT_AM_NAS && it.pfad in alte }
        // Ein Ordner, den es auf dem NAS nicht mehr gibt, bleibt auf dem Handy nicht leer zurück.
        leise { mitZiel { z ->
            for (o in alte.map(::ordnerVon).distinct().sortedByDescending { it.length }) {
                var ordner = o
                while (ordner.isNotEmpty() && !z.ordnerDa(Namen.zielPfad(ordner)) && ort.entferneLeerenOrdner(ordner)) ordner = ordnerVon(ordner)
            }
        } }
        ordnerAufHandy.clear()
        val neue = umgezogen.values.map { it.second }
        return Umzug(schritte.filter { !umgezogen.containsKey(it) }, Handyseite(handy.erlaubt.filter { it.pfad !in alte } + neue, handy.alle - alte + neue.map { it.pfad }, handy.gefiltert, handy.fehler, handy.ausgelassen))
    }
    private fun ohneOrdner(pfad: String) = pfad.substringAfterLast('/')

    // ---- Übertragen ----

    private fun pruefeErsetzungen(anzahl: Int, bestand: Int): Boolean {
        if (anzahl == 0) return true
        if (anzahl <= gedaechtnis.freigegebeneErsetzungen) { ersetzenFreigegeben = true; return true }
        return anzahl + gedaechtnis.ersetzungenSeit(uhr() - TAG_MS) <= ersetzenOhneRueckfrage(bestand)
    }
    private var ersetzenFreigegeben = false

    private fun uebertrageAlle(schritte: List<Schritt.Uebertragung>) {
        val gesamtBytes = schritte.sumOf { it.datei.groesse }
        val fertig = AtomicInteger()
        val unterwegs = AtomicLong()
        class Zaehler(val gesamt: Int, hoch: Int) { val hoch = AtomicInteger(hoch); val runter = AtomicInteger(gesamt - hoch) }
        val jeOrdner = schritte.groupBy { obersterOrdner(it.datei.pfad) }.mapValues { (_, l) -> Zaehler(l.size, l.count { !it.zumHandy }) }
        fun ordner() = jeOrdner.map { (name, n) -> Ordnerstand(name, n.gesamt, n.hoch.get(), n.runter.get()) }
        val ordner = AtomicReference(ordner())
        val tempo = Tempomesser()
        fun stand(h: Eintrag?) {
            val b = unterwegs.get()
            melde(Fortschritt(Phase.UEBERTRAGEN, fertig.get(), schritte.size, b, gesamtBytes, h?.pfad ?: "", h?.groesse ?: 0, tempo.melde(b - fortgesetzt.get()), ordner.get()))
        }
        if (schritte.isNotEmpty()) stand(null)
        val (runter, hoch) = schritte.partition { it.zumHandy }
        if (hoch.isNotEmpty()) mitZiel { it.ordnerAnlegen(Namen.TEILE) }
        fun tu(z: Ziel, s: Schritt.Uebertragung) {
            var davon = 0L
            var ok = false
            val da = try {
                when (s) {
                    is Schritt.Neu -> uebertrage(z, s, s.handy) { davon += it; unterwegs.addAndGet(it); stand(s.datei) }
                    is Schritt.Ersetzen -> uebertrage(z, s, s.handy) { davon += it; unterwegs.addAndGet(it); stand(s.datei) }
                    is Schritt.Holen -> hole(z, s, s.nas, s.pfad) { davon += it; unterwegs.addAndGet(it); stand(s.datei) }
                    is Schritt.HolenErsetzen -> hole(z, s, s.nas, s.handy.pfad) { davon += it; unterwegs.addAndGet(it); stand(s.datei) }
                }.also { ok = true }
            } finally {
                if (!ok) unterwegs.addAndGet(-davon)
            }
            if (da) { fertig.incrementAndGet(); jeOrdner.getValue(obersterOrdner(s.datei.pfad)).run { if (s.zumHandy) this.runter else this.hoch }.decrementAndGet(); ordner.set(ordner()) }
            stand(s.datei)
        }
        fun alle(s: List<Schritt.Uebertragung>) {
            val (gross, klein) = s.partition { it.datei.groesse >= takt.grossAb }
            // Fotos zuerst, Neuestes zuletzt: Eine gerade erst geschriebene Datei hat so Zeit, fertig zu werden.
            verteile(klein.sortedBy { it.datei.zeit }, takt.verbindungen, { it.datei.pfad }, ::tu)
            verteile(gross.sortedBy { it.datei.zeit }, 1, { it.datei.pfad }, ::tu)
        }
        // Erst sichern, dann holen: Ist das Handy voll, liegt dann schon alles Neue auf dem NAS.
        alle(hoch)
        if (runter.isNotEmpty()) { handyablage!!.ordnerAnlegen(Namen.TEILE); alle(runter) }
    }

    // ---- Löschen ----

    /** Verschiebt in den Papierkorb, was auf der anderen Seite gelöscht wurde. Gibt zurück, wie viele Löschungen auf eine Bestätigung warten. */
    private fun loescheAlle(bestand: Int, handy: Handyseite, nas: Map<String, Eintrag>): Int {
        val staende = gedaechtnis.staende()
        val alle = nurGesicherte(ohneVerschobene(loeschungen.distinctBy { s -> if (s.nas != null) "n" + Namen.schluessel(s.nas.pfad) else "h" + s.stand.pfad }, nas, staende), handy, staende)
        // Liegt derselbe Inhalt an anderer Stelle, hat der Nutzer die Datei verschoben. Das ist keine Löschung, vor der er zu schützen wäre.
        val weg = loeschungen.mapTo(HashSet()) { it.stand.pfad }
        val abgeglichen = staende.filter { it.pfad !in weg && !it.handyWeg && !it.fehltAmNas && !it.ausstehend && it.sha.isNotEmpty() }
        val nochAufHandy = abgeglichen.filter { it.pfad in handy.alle }.mapTo(HashSet()) { it.sha }
        val nochAmNas = abgeglichen.filter { Namen.schluessel(it.nasPfad) in nas }.mapTo(HashSet()) { it.sha }
        val (verschoben, echt) = alle.partition { it.stand.sha in if (it.nas != null) nochAufHandy else nochAmNas }
        val freigegeben = echt.isNotEmpty() && gedaechtnis.freigegebeneLoeschungen.let { f -> echt.all { it.stand.pfad in f } }
        // Was nur Beiwerk von Computern ist, macht eine Seite nicht voll.
        val handyLeer = handy.erlaubt.all { Namen.nasPfadAuslassen(it.pfad) }
        val nasLeer = nas.values.all { Namen.nasPfadAuslassen(it.pfad) || !paar.filter.erlaubt(it.pfad) }
        val allesWeg = handyLeer && echt.any { it.nas != null } || nasLeer && echt.any { it.handy != null }
        val darf = echt.isEmpty() || freigegeben || !allesWeg && echt.size + gedaechtnis.loeschungenSeit(uhr() - TAG_MS) <= ersetzenOhneRueckfrage(bestand)
        if (!darf) echt.forEach { meldungen += Meldung(it.stand.pfad, Meldungsart.LOESCHEN_WARTET) }

        // Seit dem Auflisten kann viel Zeit vergangen sein: Fehlt jetzt ein Recht oder der Zielordner, ist das Fehlen einer Datei kein Löschen.
        quelle.hindernis()?.let { throw it }
        mitZiel { pruefeMarker(it, paar.kennung) }
        val leer = Collections.newSetFromMap(ConcurrentHashMap<Pair<Boolean, String>, Boolean>())
        val zaehlen = if (freigegeben) emptySet() else echt.toSet()
        verteile(if (darf) alle else verschoben, takt.verbindungen, { it.stand.pfad }) { z, s ->
            if (loesche(z, s, s in zaehlen)) ordnerVon(s.nas?.pfad ?: s.stand.pfad).let { if (it.isNotEmpty()) leer += (s.nas != null) to it }
        }
        for ((amNas, ordner) in leer.sortedByDescending { it.second.length }) leise { mitZiel { z -> entferneLeere(if (amNas) z else handyablage!!, ordner) } }
        return if (darf) 0 else echt.size
    }

    /**
     * Lässt weg, was auf dem NAS nur verschoben wurde, am neuen Platz aber nicht aufs Handy kam, etwa weil dort eine andere Datei liegt.
     * Es bleibt auf dem Handy, wo es ist, und zieht um, sobald der Platz frei ist.
     */
    private fun ohneVerschobene(alle: List<Schritt.Loeschen>, nas: Map<String, Eintrag>, staende: List<Stand>): List<Schritt.Loeschen> {
        if (alle.none { it.handy != null }) return alle
        // Liegt an einem bekannten Platz etwas anderes als gemerkt, kann auch das die verschobene Datei sein.
        val bekannt = staende.filter { s -> !s.ausstehend && nas[Namen.schluessel(s.nasPfad)]?.let { it.groesse == s.nasGroesse && zeitGleich(it.zeit, s.nasZeit) } == true }.mapTo(HashSet()) { Namen.schluessel(it.nasPfad) }
        val neu = nas.filter { (name, n) -> name !in bekannt && n.groesse > 0 && paar.filter.erlaubt(n.pfad) && !Namen.nasPfadAuslassen(n.pfad) }.values.groupBy { it.groesse }
        val (fragen, sicher) = alle.partition { it.handy != null && it.stand.nasGroesse in neu }
        val geloescht = ConcurrentLinkedQueue<Schritt.Loeschen>()
        val summen = ConcurrentHashMap<String, String>()
        verteile(fragen, takt.verbindungen, { it.stand.pfad }) { z, s ->
            val dort = neu.getValue(s.stand.nasGroesse).find { n -> summen.getOrPut(n.pfad) { pruefsumme(z, n.pfad) } == s.stand.sha }
            if (dort == null) geloescht += s else {
                gedaechtnis.merke(listOf(s.stand.copy(fehltAmNas = true)))
                meldungen += Meldung(s.stand.pfad, Meldungsart.BEHALTEN, "Auf dem NAS liegt das Foto jetzt an einem Platz, an den es auf dem Handy noch nicht umziehen konnte: ${dort.pfad}")
            }
        }
        return sicher + geloescht
    }

    /**
     * Lässt weg, was auf dem Handy noch an einer Stelle liegt, von der es nicht auf das NAS kommt: durch einen Filter, einen belegten Namen
     * oder einen Fehler beim Übertragen. Die Fassung auf dem NAS wäre sonst nach Ablauf der Frist verloren, obwohl es das Foto noch gibt.
     */
    private fun nurGesicherte(alle: List<Schritt.Loeschen>, handy: Handyseite, staende: List<Stand>): List<Schritt.Loeschen> {
        if (alle.none { it.nas != null }) return alle
        val nachPfad = staende.associateBy { it.pfad }
        fun gesichert(h: Eintrag) = nachPfad[h.pfad]?.let { !it.ausstehend && !it.fehltAmNas && it.handyGroesse == h.groesse && zeitGleich(it.handyZeit, h.zeit) } == true
        /** Kommt auch beim nächsten Abgleich nicht auf das NAS. */
        val nie = handy.ausgelassen.mapTo(HashSet()) { it.pfad }.apply { handy.erlaubt.forEach { if (nachPfad[it.pfad]?.fehltAmNas == true) add(it.pfad) } }
        val nachGroesse = (handy.erlaubt + handy.ausgelassen).filter { !gesichert(it) }.groupBy { it.groesse }
        val summen = HashMap<String, String?>()
        return alle.filter { s ->
            if (s.nas == null) return@filter true
            val hier = nachGroesse[s.stand.handyGroesse].orEmpty().filter { h -> summen.getOrPut(h.pfad) { summe(h.pfad) }.let { it == null || it == s.stand.sha } }
            if (hier.isEmpty()) return@filter true
            if (hier.all { it.pfad in nie }) { gedaechtnis.merke(listOf(s.stand.copy(handyWeg = true, erneut = false))); meldungen += Meldung(s.stand.pfad, Meldungsart.BEHALTEN, "Auf dem Handy liegt das Foto jetzt dort, wo es nicht übertragen wird: ${hier.first().pfad}") }
            else meldungen += Meldung(s.stand.pfad, Meldungsart.UEBERSPRUNGEN, "Auf dem Handy liegt das Foto jetzt an anderer Stelle und ist dort noch nicht gesichert: ${hier.first().pfad}")
            false
        }
    }
    /** SHA-256 einer Datei auf dem Handy, null, wenn sie nicht lesbar ist. */
    private fun summe(pfad: String): String? = try {
        val md = sha256(); val b = ByteArray(1 shl 18)
        quelle.oeffne(pfad).use { ein -> while (true) { haltAn(); val n = ein.read(b); if (n < 0) break; md.update(b, 0, n) } }
        md.digest().hex()
    } catch (_: IOException) { null }

    /** Sieht unmittelbar vorher auf beiden Seiten noch einmal nach. Gibt zurück, ob die Datei danach im Papierkorb liegt. */
    private fun loesche(z: Ziel, s: Schritt.Loeschen, zaehlt: Boolean): Boolean {
        val pfad = s.stand.pfad
        val amNas = s.nas != null
        val ort: Schreibort = if (amNas) z else handyablage!!
        val datei = s.nas ?: s.handy!!
        // Inzwischen wieder da: Der nächste Abgleich entscheidet neu.
        if (if (amNas) quelle.eintrag(pfad) != null else z.eintrag(s.stand.nasPfad) != null) return false
        val ziel = "$papierkorb/${datei.pfad}"
        if (amNas) legeOrdnerAn(z, ordnerVon(ziel)) else handyablage!!.ordner(ordnerVon(ziel))
        if (zaehlt) gedaechtnis.merkeLoeschung(uhr())
        // Ging nur die Antwort auf das Verschieben verloren, liegt die Datei schon dort.
        if (!ort.inPapierkorb(datei, ziel) && !(amNas && z.eintrag(ziel) != null)) {
            meldungen += Meldung(pfad, Meldungsart.BEHALTEN, "Die Datei wurde gerade geändert und bleibt deshalb")
            return false
        }
        gedaechtnis.vergiss(loeschungen.filter { it.stand.nasPfad == s.stand.nasPfad }.map { it.stand.pfad })
        geloescht.incrementAndGet()
        meldungen += Meldung(pfad, if (amNas) Meldungsart.NAS_PAPIERKORB else Meldungsart.HANDY_PAPIERKORB)
        return true
    }
    private val papierkorb by lazy { Namen.PAPIERKORB + "/" + stempel() }

    /** Abgelaufenes auf dem NAS endgültig löschen. Ob das gelingt, ändert am Ergebnis des Abgleichs nichts. */
    private fun raeumePapierkorbAuf() = leise { mitZiel { raeumePapierkorb(it, uhr(), stopp) } }

    private fun geaendertWaehrenddessen(h: Eintrag) = Meldung(h.pfad, Meldungsart.UEBERSPRUNGEN, "Die Datei wurde gerade geschrieben oder geändert. Der nächste Abgleich versucht es erneut")

    /** Gibt zurück, ob die Datei danach auf dem NAS liegt. Sonst nennt eine Meldung den Grund. */
    private fun uebertrage(z: Ziel, s: Schritt.Uebertragung, h: Eintrag, fortschritt: (Long) -> Unit): Boolean {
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
                        else -> { meldungen += Meldung(h.pfad, Meldungsart.BELEGT, BEIDE_GEAENDERT_NAS_BLEIBT); if (richtung.runter) gedaechtnis.merke(listOf(s.stand.copy(nasZeit = 0))); gedaechtnis.vergissTeil(h.pfad); return false }
                    }
                    if (!ersetzenFreigegeben) gedaechtnis.merkeErsetzung(uhr())
                    s.nas.pfad.also { teil.fertig(it, true) }
                }
                else -> (s as Schritt.Neu).ziel.also {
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
            if (s is Schritt.Ersetzen && s.konflikt) meldungen += Meldung(h.pfad, Meldungsart.KONFLIKT, "Auf beiden Seiten geändert. Es gilt die Fassung vom Handy, die vom NAS liegt dort im Ordner $fassungen")
            verbuche(h.pfad, if (s is Schritt.Ersetzen) Meldungsart.ERSETZT else Meldungsart.UEBERTRAGEN, h.groesse)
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

    private fun verbuche(pfad: String, art: Meldungsart, groesse: Long) {
        if ((art == Meldungsart.ERSETZT || art == Meldungsart.HANDY_ERSETZT) && ersetzenFreigegeben) synchronized(this) { gedaechtnis.freigegebeneErsetzungen-- }
        val m = Meldung(pfad, art)
        meldungen += m
        dateien.incrementAndGet(); bytes.addAndGet(groesse)
        if (art.zumHandy) geholt.incrementAndGet()
        angekommen(m, groesse)
    }

    /**
     * Holt [n] vom NAS und legt es auf dem Handy unter [pfad] ab. Gibt zurück, ob die Datei danach dort liegt, sonst nennt eine Meldung den Grund.
     * Ein Abbruch lässt höchstens eine Teildatei zurück. Was unter dem endgültigen Namen liegt, ist immer ganz alt oder ganz neu.
     */
    private fun hole(z: Ziel, s: Schritt.Uebertragung, n: Eintrag, pfad: String, fortschritt: (Long) -> Unit): Boolean {
        val ort = handyablage!!
        val alt = s as? Schritt.HolenErsetzen
        fun nichtRuhig(): Boolean { meldungen += Meldung(pfad, Meldungsart.UEBERSPRUNGEN, "Die Datei auf dem NAS wurde gerade geschrieben oder geändert. Der nächste Abgleich versucht es erneut"); return false }
        if (!istRuhig(n) { z.eintrag(n.pfad)?.copy(pfad = n.pfad) }) return nichtRuhig()
        // Beim Ersetzen liegt die bisherige Fassung zusätzlich im Aufbewahrungsordner.
        val noetig = n.groesse + (alt?.handy?.groesse ?: 0) + takt.reserveHandy
        ort.freierPlatz().let { if (it < noetig) throw Fehler(Fehlerart.PLATZ_HANDY, "für ${pfad.substringAfterLast('/')} fehlen ${(noetig - it + 999_999) / 1_000_000} MB") }
        val teil = ort.teildatei(Namen.teilName(pfad), false, 1)
        var fertig = false
        try {
            val md = sha256()
            var position = 0L
            z.lies(n.pfad, stopp) { b, anzahl ->
                md.update(b, 0, anzahl); teil.schreibe(position, b, anzahl) {}; position += anzahl; fortschritt(anzahl.toLong())
            }
            teil.warte()
            val sha = md.digest().hex()
            if (position != n.groesse || z.eintrag(n.pfad)?.copy(pfad = n.pfad) != n) return nichtRuhig()
            if (teil.stand().first != n.groesse || pruefsumme(teil) != sha) throw Fehler(Fehlerart.DATEI, "die Kopie auf dem Handy weicht vom Original ab")
            teil.setzeZeit(n.zeit)
            val (groesse, zeit) = teil.stand()
            val ziel: String
            if (alt != null) {
                if (!bewahreAufHandy(ort, alt)) return false
                if (!ersetzenFreigegeben) gedaechtnis.merkeErsetzung(uhr())
                ziel = pfad
                teil.fertig(ziel, true)
            } else {
                val ordner = ordnerAufHandy.computeIfAbsent(ordnerVon(pfad), ort::ordner)
                ziel = (if (ordner.isEmpty()) "" else "$ordner/") + pfad.substringAfterLast('/')
                teil.fertig(ziel, false)
            }
            fertig = true
            gedaechtnis.merke(listOf(Stand(ziel, groesse, zeit, n.pfad, n.groesse, n.zeit, sha)))
            ort.angekommen(ziel)
            if (alt?.konflikt == true) meldungen += Meldung(ziel, Meldungsart.KONFLIKT, "Auf beiden Seiten geändert. Es gilt die Fassung vom NAS, die vom Handy liegt dort im Ordner $fassungen")
            verbuche(ziel, if (alt != null) Meldungsart.HANDY_ERSETZT else Meldungsart.GEHOLT, n.groesse)
            return true
        } finally {
            if (!fertig) leise { teil.verwirf() }
            leise { teil.close() }
        }
    }
    private val ordnerAufHandy = ConcurrentHashMap<String, String>()

    /** Legt eine geprüfte Kopie der bisherigen Fassung auf dem Handy ab. false, wenn dort inzwischen etwas anderes liegt als erwartet. */
    private fun bewahreAufHandy(ort: Handyablage, s: Schritt.HolenErsetzen): Boolean {
        val h = s.handy
        if (!istRuhig(h)) { meldungen += geaendertWaehrenddessen(h); return false }
        val kopie = ort.teildatei(Namen.teilName(ALT + h.pfad), false, 1)
        var fertig = false
        try {
            val md = sha256()
            var position = 0L
            vomHandy(h.pfad).use { ein ->
                val puffer = ByteArray(kopie.block)
                while (true) { haltAn(); val n = ein.hole(puffer); if (n == 0) break; md.update(puffer, 0, n); kopie.schreibe(position, puffer, n) {}; position += n }
            }
            kopie.warte()
            val sha = md.digest().hex()
            if (!s.konflikt && sha != s.stand.sha) {
                meldungen += Meldung(h.pfad, Meldungsart.BELEGT, "Die Datei wurde auf dem Handy und auf dem NAS geändert. Die Fassung auf dem Handy bleibt")
                // Größe und Zeit haben das nicht gezeigt. Ohne bekannte Zeit rechnet der nächste Abgleich nach und wendet die Regel für Konflikte an.
                gedaechtnis.merke(listOf(s.stand.copy(handyZeit = 0)))
                return false
            }
            if (pruefsumme(kopie) != sha) throw Fehler(Fehlerart.DATEI, "die bisherige Fassung ließ sich auf dem Handy nicht aufbewahren")
            kopie.setzeZeit(h.zeit)
            val ziel = "$fassungen/${h.pfad}"
            ort.ordner(ordnerVon(ziel))
            kopie.fertig(ziel, false)
            fertig = true
            if (quelle.eintrag(h.pfad) != h) { meldungen += geaendertWaehrenddessen(h); return false }
            return true
        } finally {
            if (!fertig) leise { kopie.verwirf() }
            leise { kopie.close() }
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
        val kopie = z.teildatei(Namen.teilName(ALT + s.handy.pfad), false, takt.vorausKlein)
        var fertig = false
        try {
            val md = sha256()
            var position = 0L
            z.lies(s.nas.pfad, stopp) { b, n -> md.update(b, 0, n); kopie.schreibe(position, b, n) {}; position += n }
            kopie.warte()
            val sha = md.digest().hex()
            // Bei einem Konflikt ist hier eine unbekannte Fassung zu erwarten. Aufbewahrt wird sie genauso.
            if (!s.konflikt && sha != s.stand.sha) return sha
            if (pruefsumme(kopie) != sha) throw Fehler(Fehlerart.DATEI, "die bisherige Fassung ließ sich nicht aufbewahren")
            kopie.setzeZeit(s.nas.zeit)
            val ziel = "$fassungen/${s.nas.pfad}"
            legeOrdnerAn(z, ordnerVon(ziel))
            try { kopie.fertig(ziel, false); fertig = true } catch (x: Fehler) {
                // Nach einem Abriss liegt die Fassung schon vom ersten Versuch dieses Laufs dort.
                if (x.art != Fehlerart.NAME_BELEGT || pruefsumme(z, ziel) != sha) throw x
            }
            if (z.eintrag(s.nas.pfad).let { it?.groesse != s.nas.groesse || it.zeit != s.nas.zeit }) return "geändert"
            return s.stand.sha
        } finally {
            if (!fertig) leise { kopie.verwirf() }
            leise { kopie.close() }
        }
    }
    private val fassungen by lazy { Namen.FASSUNGEN + "/" + stempel() }
    private fun stempel() = STEMPEL.format(Instant.ofEpochMilli(uhr()).atZone(ZoneId.systemDefault())) + "_" + "%04x".format(Random.nextInt(0x10000))

    /** Wartet bei einer eben erst geschriebenen Datei ab, ob sie sich noch ändert. */
    private fun istRuhig(h: Eintrag, jetzt: () -> Eintrag? = { quelle.eintrag(h.pfad) }): Boolean {
        while (true) {
            val alter = uhr() - h.zeit
            if (alter !in 0 until takt.ruhezeitMs) break
            haltAn()
            Thread.sleep(minOf(200, takt.ruhezeitMs - alter))
        }
        return jetzt() == h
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
        /** Kein Dateipfad enthält dieses Zeichen. Ein Ordner des Nutzers kann deshalb nie zum selben Namen führen. */
        private const val ALT = "alt\u0000"
        private const val TAG_MS = 24 * 3_600_000L
        private val NEU_VERBINDEN = setOf(Fehlerart.VERBINDUNG_WEG, Fehlerart.NICHT_ERREICHBAR)
        private val STEMPEL = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
        /** So lange bleibt Gelöschtes im Papierkorb. Vom Besitzer am 2.1.2027 so entschieden. */
        const val PAPIERKORB_TAGE = 30
        /** Wann die Datei in den Papierkorb kam. null, wenn die App diesen Ordner nicht angelegt hat. */
        fun geloeschtAm(pfad: String): Long? = pfad.removePrefix("${Namen.PAPIERKORB}/").substringBefore('/').let { name ->
            if (name.length != 24 || name[19] != '_') null else try { java.time.LocalDateTime.parse(name.take(19), STEMPEL).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() } catch (_: java.time.DateTimeException) { null }
        }
        /** Wo die Datei lag, bevor sie in den Papierkorb kam. */
        fun urspruenglich(pfad: String) = pfad.removePrefix("${Namen.PAPIERKORB}/").substringAfter('/')

        /** Löscht endgültig, was seit mehr als [PAPIERKORB_TAGE] Tagen im Papierkorb liegt. Was die App dort nicht abgelegt hat, bleibt. */
        fun raeumePapierkorb(ort: Schreibort, jetzt: Long, stopp: () -> Boolean = { false }) {
            val alt = ort.papierkorb().filter { e -> geloeschtAm(e.pfad)?.let { jetzt - it > PAPIERKORB_TAGE * TAG_MS } == true }
            for (e in alt) { if (stopp()) return; ort.entferneAusPapierkorb(e.pfad) }
            alt.map { ordnerVon(it.pfad) }.distinct().sortedByDescending { it.length }.forEach { entferneLeere(ort, it) }
        }

        /**
         * Legt eine Datei aus dem Papierkorb an ihren alten Platz zurück. Der Abgleich kennt sie nicht mehr und behandelt sie als neue Datei:
         * In beide Richtungen kommt sie deshalb auch auf die andere Seite zurück.
         */
        fun holeZurueck(ort: Schreibort, pfad: String) {
            val alt = urspruenglich(pfad)
            val ordner = ordnerVon(alt)
            val hier = if (ort is Handyablage) ort.ordner(ordner) else ordner.also { if (it.isNotEmpty()) ort.ordnerAnlegen(it) }
            val ziel = (if (hier.isEmpty()) "" else "$hier/") + alt.substringAfterLast('/')
            ort.ausPapierkorb(pfad, ziel)
            if (ort is Handyablage) ort.angekommen(ziel)
            leise { entferneLeere(ort, ordnerVon(pfad)) }
        }

        /** Entfernt [ordner] und die darüber, solange sie leer sind. */
        private fun entferneLeere(ort: Schreibort, ordner: String) {
            var o = ordner
            while (o.isNotEmpty() && o != Namen.PAPIERKORB && ort.entferneLeerenOrdner(o)) o = ordnerVon(o)
        }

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
fun nichtUebertragen(liste: Auflistung, filter: List<Filter>, staende: List<Stand>, richtung: Richtung = Richtung.ZUM_NAS): Int = ordnerstaende(liste, filter, staende, richtung).sumOf { it.offen }

/** Je Ordner der obersten Ebene: wie viele Dateien dazugehören und wie viele davon noch nicht abgeglichen sind. */
fun ordnerstaende(liste: Auflistung, filter: List<Filter>, staende: List<Stand>, richtung: Richtung = Richtung.ZUM_NAS): List<Ordnerstand> {
    val s = staende.associateBy { it.pfad }
    return liste.dateien.filter { it.pfad !in liste.unfertig && !Namen.handyPfadAuslassen(it.pfad) && filter.erlaubt(it.pfad) }.groupBy { obersterOrdner(it.pfad) }.map { (name, d) ->
        // Geht nichts zum NAS, steht auch nichts dafür aus. Ob das NAS Neues hat, weiß das Handy nicht.
        Ordnerstand(name, d.size, if (!richtung.hoch) 0 else d.count { h -> s[h.pfad].let { it == null || it.erneut || it.handyGroesse != h.groesse || !zeitGleich(it.handyZeit, h.zeit) } })
    }
}
