package de.fotoabgleich.kern

import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Zweite Verbindungsart, nur für Tests: ein Ordner auf der eigenen Platte, der sich bei Namen wie SMB verhält. */
class OrdnerZiel(private val wurzel: File) : Ziel {
    /** Findet Namen unabhängig von Groß- und Kleinschreibung. */
    private fun f(pfad: String): File = pfad.split('/').filter { it.isNotEmpty() }.fold(wurzel) { o, teil ->
        File(o, teil).takeIf { it.exists() } ?: o.list()?.firstOrNull { it.equals(teil, ignoreCase = true) }?.let { File(o, it) } ?: File(o, teil)
    }
    override fun liste(stopp: () -> Boolean) = wurzel.walkTopDown().onEnter { it == wurzel || !Namen.nasOrdnerAuslassen(it.name) }
        .filter { it.isFile }.map { Eintrag(it.relativeTo(wurzel).invariantSeparatorsPath, it.length(), it.lastModified()) }.toList()
    override fun eintrag(pfad: String) = f(pfad).takeIf { it.exists() }?.let { Eintrag(pfad, it.length(), it.lastModified()) }
    override fun ordnerDa(pfad: String) = f(pfad).isDirectory
    override fun ordnerAnlegen(pfad: String) { f(pfad).mkdirs(); if (!f(pfad).isDirectory) throw Fehler(Fehlerart.NAME_BELEGT) }
    override fun dateinamen(ordner: String) = f(ordner).listFiles().orEmpty().filter { it.isFile }.map { it.name }
    override fun freierPlatz() = wurzel.usableSpace
    override fun lies(pfad: String, stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit) = f(pfad).inputStream().use { ein ->
        val p = ByteArray(65536)
        while (true) { if (stopp()) throw Abgebrochen(); val n = ein.read(p); if (n < 0) break; nimm(p, n) }
    }
    override fun entferneTeil(name: String) { require(Namen.istTeil(name)); f("${Namen.TEILE}/$name").delete() }
    override fun unterordner(pfad: String) = f(pfad).listFiles().orEmpty().filter { it.isDirectory && !Namen.nasOrdnerAuslassen(it.name) }.map { it.name }.sorted()
    override fun pruefeSchreibrecht() { if (!wurzel.canWrite()) throw Fehler(Fehlerart.KEIN_SCHREIBRECHT) }
    override fun inPapierkorb(datei: Eintrag, ziel: String): Boolean {
        require(Namen.imPapierkorb(ziel))
        val von = f(datei.pfad); val nach = f(ziel)
        if (!von.isFile || von.length() != datei.groesse || !zeitGleich(von.lastModified(), datei.zeit)) return false
        if (nach.exists()) throw Fehler(Fehlerart.NAME_BELEGT)
        run { java.nio.file.Files.move(von.toPath(), nach.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE) }
        return true
    }
    override fun papierkorb() = f(Namen.PAPIERKORB).let { o -> o.walkTopDown().filter { it.isFile }.map { Eintrag("${Namen.PAPIERKORB}/${it.relativeTo(o).invariantSeparatorsPath}", it.length(), it.lastModified()) }.toList() }
    override fun ausPapierkorb(pfad: String, ziel: String) {
        require(Namen.imPapierkorb(pfad))
        val nach = f(ziel)
        if (nach.exists()) throw Fehler(Fehlerart.NAME_BELEGT)
        run { java.nio.file.Files.move(f(pfad).toPath(), nach.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE) }
    }
    override fun entferneAusPapierkorb(pfad: String) { require(Namen.imPapierkorb(pfad)); f(pfad).takeIf { it.isFile }?.delete() }
    override fun entferneLeerenOrdner(pfad: String): Boolean { require(pfad.isNotEmpty()); val o = f(pfad); return !o.exists() || o.isDirectory && o.list()?.isEmpty() == true && o.delete() }
    override val verfahren = "Ordner"
    override fun close() = Unit
    override fun teildatei(name: String, fortsetzen: Boolean, voraus: Int): Teildatei {
        require(Namen.istTeil(name))
        val datei = File(wurzel, "${Namen.TEILE}/$name")
        val r = RandomAccessFile(datei, "rw")
        if (!fortsetzen) r.setLength(0)
        return object : Teildatei {
            private var ort = datei
            private var bestaetigt = 0L
            override val groesse get() = r.length()
            override val block = 65536
            override fun schreibe(position: Long, puffer: ByteArray, laenge: Int, bestaetigt: (Long) -> Unit) { r.seek(position); r.write(puffer, 0, laenge); bestaetigt(position + laenge) }
            override fun warte() = Unit
            override fun lies(stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit) = datei.inputStream().use { ein ->
                val p = ByteArray(65536)
                while (true) { if (stopp()) throw Abgebrochen(); val n = ein.read(p); if (n < 0) break; nimm(p, n) }
            }
            override fun setzeZeit(ms: Long) { ort.setLastModified(ms) }
            override fun stand() = r.length() to ort.lastModified()
            override fun fertig(ziel: String, ersetzen: Boolean) {
                val z = f(ziel)
                if (z.isDirectory || !ersetzen && z.exists()) throw Fehler(Fehlerart.NAME_BELEGT)
                java.nio.file.Files.move(ort.toPath(), z.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                ort = z
            }
            override fun verwirf() { datei.delete() }
            override fun close() = r.close()
        }
    }
}

open class GedaechtnisImSpeicher : Gedaechtnis {
    private val s = ConcurrentHashMap<String, Stand>()
    private val t = ConcurrentHashMap<String, Teilstand>()
    private val e = CopyOnWriteArrayList<Long>()
    override fun staende() = s.values.toList()
    override fun merke(staende: Collection<Stand>) = staende.forEach { s[it.pfad] = it }
    override fun teile() = t.values.toList()
    override fun merkeTeil(teil: Teilstand) { t[teil.pfad] = teil }
    override fun vergissTeil(pfad: String) { t.remove(pfad) }
    override fun ersetzungenSeit(zeit: Long) = e.count { it > zeit }
    override fun merkeErsetzung(zeit: Long) { e += zeit }
    override var freigegebeneErsetzungen = 0
    private val l = CopyOnWriteArrayList<Long>()
    override fun vergiss(pfade: Collection<String>) = pfade.forEach { s.remove(it) }
    override fun loeschungenSeit(zeit: Long) = l.count { it > zeit }
    override fun merkeLoeschung(zeit: Long) { l += zeit }
    override var freigegebeneLoeschungen: Set<String> = emptySet()
    override var loeschenBereit = false
    override var marke: String? = null
    override var nachholen: Set<String> = emptySet()
    fun leere() { s.clear(); t.clear(); e.clear(); l.clear(); freigegebeneLoeschungen = emptySet(); loeschenBereit = false; freigegebeneErsetzungen = 0; marke = null; nachholen = emptySet() }
}

/** Ab hier gibt es den Prozess nicht mehr: Nichts, was der Abgleich danach noch versucht, hat eine Wirkung. */
class Absturz : RuntimeException("Prozess beendet")

/**
 * Stört einen Abgleich an einer bestimmten Stelle. Gezählt wird jeder Zugriff auf Ziel und Gedächtnis.
 * [absturz]: Der Prozess endet dort. Sonst reißt dort die Verbindung ab, neue Verbindungen gelingen.
 */
class Stoerung(private val beiSchritt: Int, private val absturz: Boolean, private val nachher: Boolean = false) {
    val schritte = AtomicInteger()
    val geschrieben = AtomicLong()
    val gelesen = AtomicLong()
    private val tot = AtomicBoolean()
    val ausgeloest get() = schritte.get() >= beiSchritt

    private inner class Leitung { val ab = AtomicBoolean() }
    private fun <T> Leitung.durch(tu: () -> T): T {
        if (tot.get()) throw Absturz()
        if (ab.get()) throw Fehler(Fehlerart.VERBINDUNG_WEG)
        val jetzt = schritte.incrementAndGet() == beiSchritt
        fun stoere(): Nothing { if (absturz) { tot.set(true); throw Absturz() } else { ab.set(true); throw Fehler(Fehlerart.VERBINDUNG_WEG) } }
        if (jetzt && !nachher) stoere()
        // Mit "nachher" wirkt der Zugriff noch, nur die Antwort geht verloren.
        return tu().also { if (jetzt) stoere() }
    }

    private fun Leitung.um(t: Teildatei): Teildatei = object : Teildatei by t {
        override fun schreibe(position: Long, puffer: ByteArray, laenge: Int, bestaetigt: (Long) -> Unit) = durch { t.schreibe(position, puffer, laenge, bestaetigt); geschrieben.addAndGet(laenge.toLong()); Unit }
        override fun warte() = durch { t.warte() }
        override fun lies(stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit) = durch { t.lies(stopp) { b, n -> gelesen.addAndGet(n.toLong()); nimm(b, n) } }
        override fun setzeZeit(ms: Long) = durch { t.setzeZeit(ms) }
        override fun stand() = durch { t.stand() }
        override fun fertig(ziel: String, ersetzen: Boolean) = durch { t.fertig(ziel, ersetzen) }
        override fun verwirf() = durch { t.verwirf() }
    }

    fun um(art: Verbindungsart) = Verbindungsart {
        val l = Leitung()
        val z = l.durch { art.verbinde() }
        object : Ziel by z {
            override fun liste(stopp: () -> Boolean) = l.durch { z.liste(stopp) }
            override fun eintrag(pfad: String) = l.durch { z.eintrag(pfad) }
            override fun ordnerDa(pfad: String) = l.durch { z.ordnerDa(pfad) }
            override fun ordnerAnlegen(pfad: String) = l.durch { z.ordnerAnlegen(pfad) }
            override fun dateinamen(ordner: String) = l.durch { z.dateinamen(ordner) }
            override fun lies(pfad: String, stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit) = l.durch { z.lies(pfad, stopp, nimm) }
            override fun entferneTeil(name: String) = l.durch { z.entferneTeil(name) }
            override fun inPapierkorb(datei: Eintrag, ziel: String) = l.durch { z.inPapierkorb(datei, ziel) }
            override fun papierkorb() = l.durch { z.papierkorb() }
            override fun entferneAusPapierkorb(pfad: String) = l.durch { z.entferneAusPapierkorb(pfad) }
            override fun entferneLeerenOrdner(pfad: String) = l.durch { z.entferneLeerenOrdner(pfad) }
            override fun teildatei(name: String, fortsetzen: Boolean, voraus: Int): Teildatei {
                val t = l.durch { z.teildatei(name, fortsetzen, voraus) }
                return l.um(t)
            }
        }
    }

    /** Das Handy reißt nicht ab, hier gibt es nur das Ende des Prozesses. */
    fun um(a: Handyablage): Handyablage = if (!absturz) a else {
        val l = Leitung()
        object : Handyablage by a {
            override fun ordner(pfad: String) = l.durch { a.ordner(pfad) }
            override fun verschiebe(datei: Eintrag, ziel: String) = l.durch { a.verschiebe(datei, ziel) }
            override fun ordnerAnlegen(pfad: String) = l.durch { a.ordnerAnlegen(pfad) }
            override fun entferneTeil(name: String) = l.durch { a.entferneTeil(name) }
            override fun inPapierkorb(datei: Eintrag, ziel: String) = l.durch { a.inPapierkorb(datei, ziel) }
            override fun entferneLeerenOrdner(pfad: String) = l.durch { a.entferneLeerenOrdner(pfad) }
            override fun teildatei(name: String, fortsetzen: Boolean, voraus: Int) = l.um(l.durch { a.teildatei(name, fortsetzen, voraus) })
        }
    }

    fun um(g: Gedaechtnis): Gedaechtnis = if (!absturz) g else {
        val l = Leitung()
        object : Gedaechtnis by g {
            override fun merke(staende: Collection<Stand>) = l.durch { g.merke(staende) }
            override fun merkeTeil(teil: Teilstand) = l.durch { g.merkeTeil(teil) }
            override fun vergissTeil(pfad: String) = l.durch { g.vergissTeil(pfad) }
            override fun merkeErsetzung(zeit: Long) = l.durch { g.merkeErsetzung(zeit) }
            override fun vergiss(pfade: Collection<String>) = l.durch { g.vergiss(pfade) }
            override fun merkeLoeschung(zeit: Long) = l.durch { g.merkeLoeschung(zeit) }
            override var loeschenBereit: Boolean get() = g.loeschenBereit; set(v) = l.durch { g.loeschenBereit = v }
            override var marke: String? get() = g.marke; set(v) = l.durch { g.marke = v }
            override var nachholen: Set<String> get() = g.nachholen; set(v) = l.durch { g.nachholen = v }
        }
    }
}

/** Mit einem Zähler für Änderungen, wie ihn der Medienspeicher von Android führt. */
class ZaehlendeQuelle(wurzel: File) : OrdnerQuelle(wurzel) {
    override fun marke() = System.currentTimeMillis().toString()
    var geaendert: Set<String>? = emptySet()
    override fun geaendertSeit(marke: String) = geaendert?.let(::Aenderungen)
}
