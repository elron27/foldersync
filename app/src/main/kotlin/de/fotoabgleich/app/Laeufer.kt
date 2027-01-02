package de.fotoabgleich.app

import android.database.sqlite.SQLiteException
import android.net.Network
import de.fotoabgleich.kern.Abgebrochen
import de.fotoabgleich.kern.Abgleich
import de.fotoabgleich.kern.Bericht
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fehler
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.Fortschritt
import de.fotoabgleich.kern.Handyablage
import de.fotoabgleich.kern.Meldung
import de.fotoabgleich.kern.Namen
import de.fotoabgleich.kern.Ordnerstand
import de.fotoabgleich.kern.Phase
import de.fotoabgleich.kern.Quelle
import de.fotoabgleich.kern.Schreibort
import de.fotoabgleich.kern.Verbindungsart
import de.fotoabgleich.kern.Vollpruefung
import de.fotoabgleich.kern.Vorschau
import de.fotoabgleich.kern.Takt
import de.fotoabgleich.kern.Zeitplan
import de.fotoabgleich.kern.netzErlaubt
import de.fotoabgleich.kern.ordnerstaende
import de.fotoabgleich.smb.SmbArt
import de.fotoabgleich.smb.Zugang
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** Eine Datei im Papierkorb. [pfad] ist ihr Ort dort, [name] ihr früherer Pfad im Ordnerpaar. */
data class Geloeschtes(val amHandy: Boolean, val pfad: String, val am: Long) { val name get() = Abgleich.urspruenglich(pfad) }

/** Führt Abgleiche aus, egal ob von Hand oder nach Zeitplan. Es läuft immer nur einer, weitere warten. */
class Laeufer(private val app: FotoApp) {
    /** Je Ordnerpaar der Fortschritt. null bedeutet: wartet auf einen anderen Abgleich. */
    private val _aktiv = MutableStateFlow<Map<Long, Fortschritt?>>(emptyMap())
    val aktiv: StateFlow<Map<Long, Fortschritt?>> = _aktiv

    /**
     * Die Sperre je Ordnerpaar lebt nur im Arbeitsspeicher. Stirbt der Prozess, ist sie weg und hindert niemanden.
     * Der Wert sagt, ob der Nutzer abgebrochen hat.
     */
    private val belegt = HashMap<Long, Boolean>()
    private val strang = Semaphore(1, true)
    @Volatile private var alleAbbrechen = 0

    internal var quelleFuer: (File) -> Quelle = { HandyQuelle(app, it) }
    internal var ablageFuer: (File) -> Handyablage = { HandyAblage(app, it) }
    /** Nur wer etwas vom NAS holt, darf auf dem Handy schreiben. */
    private fun Ordnerpaar.handyablage() = if (richtung.runter) ablageFuer(File(handyOrdner)) else null
    internal var netz = Netzwerk(app)
    internal var verbindung: (Zugang, String, Network) -> Verbindungsart = { z, ordner, n -> SmbArt(z, ordner, netz.oeffne(n)) }
    internal var takt = Takt()
    internal var uhr: () -> Long = System::currentTimeMillis
    internal var zone: () -> ZoneId = ZoneId::systemDefault

    fun brichAb(paarId: Long) = synchronized(belegt) { if (paarId in belegt) belegt[paarId] = true }
    /** Beendet auch die Ordnerpaare, die in derselben Runde noch nicht an der Reihe waren. */
    fun brichAlleAb() = synchronized(belegt) { alleAbbrechen++; belegt.keys.toList().forEach { belegt[it] = true } }

    /** Gleicht [paare] nacheinander ab. */
    fun laufeAlle(paare: List<Long>, anlass: Anlass, n: Network?, laedt: Boolean = false, stopp: () -> Boolean) {
        val runde = alleAbbrechen
        // Alle vormerken, damit sie in der Oberfläche als wartend erscheinen und einzeln abbrechbar sind.
        val meine = synchronized(belegt) { paare.distinct().filter { it !in belegt }.onEach { belegt[it] = false } }.toMutableList()
        _aktiv.update { it + meine.associateWith { null } }
        try {
            while (meine.isNotEmpty() && !stopp() && alleAbbrechen == runde) {
                laufe(meine.first(), anlass, n, laedt, stopp)
                // Sofort und genau einmal: Danach kann schon der nächste Start dasselbe Ordnerpaar belegen.
                gibFrei(meine.removeAt(0))
            }
        } finally { meine.forEach(::gibFrei) }
    }
    /** Auch wenn das Ordnerpaar inzwischen nichts mehr aufs Handy holt, läuft die Frist für das ab, was dort schon im Papierkorb liegt. */
    private fun raeumeHandyPapierkorb(p: Ordnerpaar) { try { Abgleich.raeumePapierkorb(ablageFuer(File(p.handyOrdner)), uhr()) } catch (_: Exception) { /* Der nächste Abgleich versucht es wieder. */ } }
    private fun gibFrei(id: Long) { synchronized(belegt) { belegt.remove(id) }; _aktiv.update { it - id } }

    private fun laufe(id: Long, anlass: Anlass, n: Network?, laedt: Boolean, systemStopp: () -> Boolean) {
        fun vomNutzer() = synchronized(belegt) { belegt[id] == true }
        val stopp = { systemStopp() || vomNutzer() }
        while (!strang.tryAcquire(200, TimeUnit.MILLISECONDS)) if (stopp()) return
        try {
            if (stopp()) return
            val paar = app.ablage.paar(id) ?: return
            val beginn = uhr()
            val voll = anlass == Anlass.HAND || Vollpruefung.jetztVoll(beginn, paar.zuletztGeprueft, laedt || paar.zeitplan == Zeitplan.BeimLaden)
            val lauf = app.ablage.beginneLauf(paar, anlass, voll, beginn)
            _aktiv.update { it + (id to Fortschritt(Phase.VERBINDEN)) }
            val mitschrift = Mitschrift(lauf)
            val b = try {
                val art = artFuer(paar.kontoId, paar.nasOrdner, n)
                Abgleich(paar.fuerKern(), quelleFuer(File(paar.handyOrdner)), art, app.ablage.gedaechtnis(id), takt, uhr, stopp, { f -> _aktiv.update { it + (id to f) }; mitschrift.schreibe() }, mitschrift::merke, paar.handyablage()).laufe(voll)
            } catch (x: Fehler) { Bericht(beginn, false, Ergebnis.FEHLGESCHLAGEN, fehlerart = x.art, text = x.message!!) }
            val unterbrochen = b.ergebnis == Ergebnis.ABGEBROCHEN && !vomNutzer()
            val bericht = if (b.ergebnis != Ergebnis.ABGEBROCHEN) b else b.copy(text = if (unterbrochen) Ablage.TEXT_UNTERBROCHEN else "Vom Nutzer abgebrochen")
            app.ablage.beendeLauf(lauf, id, bericht, unterbrochen)
            if (b.vollstaendigGeprueft) raeumeHandyPapierkorb(paar)
            app.meldungen.nachLauf(paar, lauf, bericht)
        } finally { strang.release() }
    }

    /** Wird von der Zeitsteuerung regelmäßig gerufen und gleicht ab, was gerade an der Reihe ist. */
    fun laufeFaellige(n: Network?, laedt: Boolean, stopp: () -> Boolean) = laufeAlle(faellige(n, laedt), Anlass.ZEITPLAN, n, laedt, stopp)

    internal fun faellige(n: Network?, laedt: Boolean): List<Long> {
        val hier = netz.beschreibe(n)
        val jetzt = uhr()
        return app.ablage.paare().filter { p ->
            val plan = p.zeitplan
            plan != null && p.bestaetigt && (laedt || !p.nurBeimLaden || plan == Zeitplan.BeimLaden) && netzErlaubt(hier, p.wlans) && anDerReihe(p, plan, jetzt, laedt)
        }.map { it.id }
    }

    private fun anDerReihe(p: Ordnerpaar, plan: Zeitplan, jetzt: Long, laedt: Boolean): Boolean {
        val letzter = app.ablage.letzterLauf(p.id, Anlass.ZEITPLAN)
        val start = letzter?.takeIf { l ->
            !l.unterbrochen && !(l.bericht.fehlerart in NAS_WEG && jetzt - l.bericht.beginn >= NEUER_VERSUCH_MS)
        }
        if (plan == Zeitplan.BeimLaden) {
            val seit = app.strom.seit() ?: return false
            // Bleibt das Handy tagelang am Strom, zählt jeder Tag wie ein neues Anstecken.
            return start == null || start.bericht.beginn < seit || jetzt - start.bericht.beginn >= Vollpruefung.FAELLIG_NACH_MS
        }
        // Die seltene Prüfung aller Dateien wartet nicht auf den nächsten Termin, sobald das Handy lädt.
        if (letzter != null && laedt && Vollpruefung.faellig(jetzt, p.zuletztGeprueft) && jetzt - letzter.bericht.beginn >= NEUER_VERSUCH_MS) return true
        return (plan as Zeitplan.MitTermin).faellig(Instant.ofEpochMilli(jetzt), start?.let { Instant.ofEpochMilli(it.bericht.beginn) }, Instant.ofEpochMilli(p.zeitplanSeit), zone())
    }

    /** Termine ohne Abgleich in den letzten 30 Tagen. Der Abgleich beim Laden hat keine Termine. Bei stündlichem Zeitplan zählen nur ganze Tage ohne Abgleich. */
    fun ausgeblieben(p: Ordnerpaar): List<Instant> {
        val plan = when (val z = p.zeitplan ?: return emptyList()) { Zeitplan.BeimLaden -> return emptyList(); Zeitplan.Stuendlich -> Zeitplan.Taeglich(LocalTime.MIDNIGHT); is Zeitplan.Taeglich -> z }
        val seit = maxOf(p.zeitplanSeit, uhr() - 30 * 24 * 3_600_000L)
        return plan.ausgeblieben(Instant.ofEpochMilli(uhr()), app.ablage.startsNachZeitplan(p.id, seit).map(Instant::ofEpochMilli), Instant.ofEpochMilli(seit), zone())
    }

    // ---- Für die Oberfläche, jeweils im Hintergrund zu rufen ----

    private fun artFuer(kontoId: Long, ordner: String, n: Network?): Verbindungsart {
        val k = app.ablage.konto(kontoId) ?: throw Fehler(Fehlerart.INTERN, "Das Konto fehlt")
        val passwort = app.ablage.passwort(kontoId)?.let(app.tresor::entschluessele) ?: throw Fehler(Fehlerart.PASSWORT_FEHLT)
        return artFuer(k, passwort, ordner, n)
    }
    private fun artFuer(k: Konto, passwort: String, ordner: String, n: Network?): Verbindungsart {
        // Ohne dieses Recht antwortet das NAS scheinbar einfach nicht. Die wahre Ursache muss vorher auffallen.
        if (!app.darfLokalesNetz()) throw Fehler(Fehlerart.BERECHTIGUNG_NETZ)
        return verbindung(Zugang(k.adresse, k.port, k.freigabe, k.benutzer, passwort), ordner, n ?: throw Fehler(Fehlerart.NICHT_ERREICHBAR, "kein WLAN"))
    }

    /** Gibt das Verfahren zurück oder wirft den Grund. Ohne [passwort] gilt das gespeicherte. */
    fun teste(k: Konto, passwort: String?): String {
        val art = if (passwort != null) artFuer(k, passwort, "", netz.wlan()) else artFuer(k, app.ablage.passwort(k.id)?.let(app.tresor::entschluessele) ?: throw Fehler(Fehlerart.PASSWORT_FEHLT), "", netz.wlan())
        return art.verbinde().use { z -> z.pruefeSchreibrecht(); z.verfahren }
    }
    fun nasOrdner(kontoId: Long, pfad: String): List<String> = artFuer(kontoId, "", netz.wlan()).verbinde().use { it.unterordner(pfad) }
    fun neuerNasOrdner(kontoId: Long, pfad: String) = artFuer(kontoId, "", netz.wlan()).verbinde().use { it.ordnerAnlegen(pfad) }

    /** Legt die Markerdatei an und speichert erst danach. */
    fun legeAn(p: Ordnerpaar, uebernehmen: Boolean): Long {
        pruefeUeberschneidung(p)
        artFuer(p.kontoId, p.nasOrdner, netz.wlan()).verbinde().use { Abgleich.richteEin(it, p.kennung, uebernehmen) }
        return app.ablage.speichere(p, uhr())
    }

    /** Speichert Änderungen an einem vorhandenen Ordnerpaar. */
    fun aendere(p: Ordnerpaar): Long {
        pruefeUeberschneidung(p)
        val alt = app.ablage.paar(p.id)
        val id = app.ablage.speichere(p, uhr())
        // Ein Abgleich, der inzwischen begonnen hat, arbeitet noch nach den alten Regeln.
        if (alt != null && (alt.richtung != p.richtung || alt.konfliktregel != p.konfliktregel || alt.loeschen != p.loeschen || p.loeschen && alt.filter != p.filter)) brichAb(id)
        // Holt das Ordnerpaar nichts mehr, räumt auch kein Abgleich mehr Reste eines Abbruchs weg.
        // Ein laufender Abgleich eines anderen Ordnerpaars könnte im selben Ordner arbeiten, dann bleiben sie liegen.
        if (alt != null && alt.richtung.runter && !p.richtung.runter && strang.tryAcquire()) try {
            ablageFuer(File(p.handyOrdner)).run { dateinamen(Namen.TEILE).filter(Namen::istTeil).forEach(::entferneTeil) }
        } finally { strang.release() }
        return id
    }

    /**
     * Teilen sich zwei Ordnerpaare einen Ordner und übertragen beide Löschungen, hielte das eine für gelöscht, was das andere gerade in den
     * Papierkorb verschoben hat, und gäbe es an einen Ort weiter, an dem der Nutzer nichts gelöscht hat.
     */
    private fun pruefeUeberschneidung(p: Ordnerpaar) {
        fun ineinander(a: String, b: String) = Namen.schluessel(a).trim('/').let { x -> Namen.schluessel(b).trim('/').let { y -> x == y || x.isEmpty() || y.isEmpty() || x.startsWith("$y/") || y.startsWith("$x/") } }
        if (p.loeschen) app.ablage.paare().find { it.id != p.id && it.loeschen && (ineinander(it.handyOrdner, p.handyOrdner) || it.kontoId == p.kontoId && ineinander(it.nasOrdner, p.nasOrdner)) }
            ?.let { error("Das Ordnerpaar ${it.name} benutzt einen dieser Ordner auch und überträgt schon Löschungen. Das geht nur bei einem von beiden") }
    }

    /** Der Papierkorb einer Seite, das zuletzt Gelöschte zuerst. Für das Handy ist kein NAS nötig. */
    fun papierkorb(p: Ordnerpaar, amHandy: Boolean): List<Geloeschtes> = mitOrt(p, amHandy) { it.papierkorb() }.mapNotNull { e -> Abgleich.geloeschtAm(e.pfad)?.let { Geloeschtes(amHandy, e.pfad, it) } }.sortedWith(compareByDescending<Geloeschtes> { it.am }.thenBy { it.name })
    /** Holt zurück, was geht. Scheitert etwas, nennt der Fehler danach die erste Datei. */
    fun holeZurueck(p: Ordnerpaar, was: List<Geloeschtes>) {
        check(strang.tryAcquire()) { "Gerade läuft ein Abgleich. Bitte danach noch einmal versuchen" }
        try { holeAlle(p, was) } finally { strang.release() }
    }
    private fun holeAlle(p: Ordnerpaar, was: List<Geloeschtes>) {
        var erster: Fehler? = null
        for ((amHandy, teil) in was.groupBy { it.amHandy }) mitOrt(p, amHandy) { ort ->
            for (g in teil) try { Abgleich.holeZurueck(ort, g.pfad) } catch (x: Fehler) { if (x.art.laufweit) throw x; if (erster == null) erster = Fehler(x.art, g.name, x) }
        }
        erster?.let { throw it }
    }
    private fun <T> mitOrt(p: Ordnerpaar, amHandy: Boolean, tu: (Schreibort) -> T): T = if (amHandy) tu(ablageFuer(File(p.handyOrdner))) else artFuer(p.kontoId, p.nasOrdner, netz.wlan()).verbinde().use { tu(it) }

    /** Was nach dem Holen auf dem Handy noch frei wäre, ohne die Reserve. Negativ heißt: Es passt nicht alles. */
    fun platzNach(p: Ordnerpaar, bytes: Long): Long = ablageFuer(File(p.handyOrdner)).freierPlatz() - takt.reserveHandy - bytes

    fun vorschau(p: Ordnerpaar, stopp: () -> Boolean): Vorschau = try {
        Abgleich(p.fuerKern(), quelleFuer(File(p.handyOrdner)), artFuer(p.kontoId, p.nasOrdner, netz.wlan()), app.ablage.gedaechtnis(p.id), takt, uhr, stopp, handyablage = p.handyablage()).vorschau()
    } catch (_: Abgebrochen) { Vorschau(emptyList(), emptyList(), emptyList(), 0) }

    /**
     * Hält jede Sekunde fest, was angekommen ist. Beendet Android die App mitten im Lauf, nennt das Protokoll so trotzdem die Dateien.
     */
    private inner class Mitschrift(private val lauf: Long) {
        private val neu = ArrayList<Meldung>()
        private var bytes = 0L
        private var zuletzt = System.nanoTime()
        @Synchronized fun merke(m: Meldung, groesse: Long) { neu += m; bytes += groesse }
        @Synchronized fun schreibe() {
            if (neu.isEmpty() || System.nanoTime() - zuletzt < 1_000_000_000) return
            zuletzt = System.nanoTime()
            // Ein Fehler beim Notieren darf keine Übertragung abbrechen. Am Ende schreibt der Läufer ohnehin den ganzen Bericht.
            try { app.ablage.merkeAngekommen(lauf, neu, bytes) } catch (_: SQLiteException) { return }
            neu.clear(); bytes = 0
        }
    }

    /** Wie viele Dateien auf dem Handy noch nicht auf dem NAS sind. null, wenn das Handy den Ordner nicht hergibt. */
    fun offen(p: Ordnerpaar): Int? = ordner(p)?.sumOf { it.offen }
    /** Der Stand je Ordner der obersten Ebene, nur aus dem, was das Handy weiß. null, wenn das Handy den Ordner nicht hergibt. */
    fun ordner(p: Ordnerpaar): List<Ordnerstand>? {
        val q = quelleFuer(File(p.handyOrdner))
        if (q.hindernis() != null) return null
        // Der Ordner kann auch erst beim Auflisten verschwinden.
        val liste = try { q.liste { false } } catch (_: Fehler) { return null }
        return ordnerstaende(liste, p.filter, app.ablage.gedaechtnis(p.id).staende(), p.richtung)
    }

    companion object {
        const val NEUER_VERSUCH_MS = 3 * 3_600_000L
        private val NAS_WEG = setOf(Fehlerart.NICHT_ERREICHBAR, Fehlerart.VERBINDUNG_WEG)
    }
}
