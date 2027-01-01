package de.fotoabgleich.mess

import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.Random
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Läuft gegen echte Samba-Server aus testserver/start.sh.
 * SMB_PORT: Signatur freiwillig, SMB_PORT_SIGNIERT: Signatur Pflicht, SMB_DATEN: Datenordner des ersten Servers.
 */
class SambaTest {
    private val port = System.getenv("SMB_PORT")?.toInt() ?: error("SMB_PORT fehlt, siehe messapp/README.md")
    private val portSigniert = System.getenv("SMB_PORT_SIGNIERT")!!.toInt()
    private val daten = File(System.getenv("SMB_DATEN")!!)
    private val ordner = "t" + System.nanoTime()
    private val tmp = Files.createTempDirectory("mess").toFile()
    private fun zugang(p: Int = port, passwort: String = "nur-fuer-tests", freigabe: String = "test") = Zugang("127.0.0.1", p, freigabe, "messtest", passwort)
    private val nie = { false }

    @BeforeTest fun anlegen() = SmbVerbindung(zugang(), Einstellung("x")).use { it.ordnerAnlegen(ordner) }
    @AfterTest fun aufraeumen() { tmp.deleteRecursively(); File(daten, ordner).deleteRecursively() }

    private fun datei(name: String, groesse: Int) = File(tmp, name).apply {
        writeBytes(ByteArray(groesse).also { Random(groesse.toLong()).nextBytes(it) }); setLastModified(1_650_000_000_000)
    }

    @Test fun `hin und zurueck bleibt alles byteidentisch, mit jeder Einstellung`() {
        val dateien = listOf(0, 1, 65_535, MB - 1, MB, MB + 1, 9 * MB + 7).map { datei("d$it ä.jpg", it) }
        var nr = 0
        for (p in listOf(port, portSigniert)) for (smb3 in listOf(false, true)) for (s in Signierung.entries) for (par in listOf(1, 8)) {
            if (s == Signierung.AUS && (p == portSigniert || smb3)) continue // smbj lässt SMB 3 nur signiert zu
            val e = Einstellung("t", parallel = par, signierung = s, smb3 = smb3, pruefen = par == 8, block = if (par == 8) 2 * MB else MB)
            SmbVerbindung(zugang(p), e).use { v ->
                assertEquals(if (smb3) "SMB_3_1_1" else "SMB_2_1", v.dialekt)
                val ziel = "$ordner/${nr++}"
                v.ordnerAnlegen(ziel)
                for (d in dateien) {
                    v.hochladen(d, "$ziel/${d.name}", nie) {}
                    val zurueck = File(tmp, "zurueck")
                    val amNas = v.liste(ziel).single { it.pfad == d.name }
                    assertEquals(d.lastModified(), amNas.zeit)
                    v.herunterladen("$ziel/${d.name}", amNas.zeit, zurueck, nie) {}
                    assertEquals(sha256(d), sha256(zurueck), "$e ${d.name}")
                    assertEquals(d.lastModified(), zurueck.lastModified())
                    zurueck.delete()
                }
                assertEquals(dateien.size, v.liste(ziel).size, "keine Reste")
            }
        }
    }

    @Test fun `vorhandene Datei wird nie ueberschrieben`() = SmbVerbindung(zugang(), Einstellung("x")).use { v ->
        File(daten, "$ordner/a.jpg").writeText("alt")
        assertFails { v.hochladen(datei("a.jpg", 5000), "$ordner/a.jpg", nie) {} }
        assertEquals("alt", File(daten, "$ordner/a.jpg").readText())
        assertEquals(listOf("a.jpg"), File(daten, ordner).list()!!.toList())
        val lokal = File(tmp, "da.jpg").apply { writeText("alt") }
        assertFails { v.herunterladen("$ordner/a.jpg", 0, lokal, nie) {} }
        assertEquals("alt", lokal.readText())
    }

    @Test fun `Abbruch hinterlaesst keine Reste`() = SmbVerbindung(zugang(), Einstellung("x", parallel = 4)).use { v ->
        var n = 0
        assertFailsWith<Abgebrochen> { v.hochladen(datei("gross.mp4", 20 * MB), "$ordner/gross.mp4", { ++n > 8 }) {} }
        assertEquals(0, File(daten, ordner).list()!!.size)
    }

    @Test fun `Verbindungsabriss wird gemeldet und hinterlaesst keine fertige Datei`() {
        val server = ServerSocket(0)
        val offen = java.util.concurrent.CopyOnWriteArrayList<Socket>()
        thread(isDaemon = true) {
            while (true) {
                val a = runCatching { server.accept() }.getOrNull() ?: break
                val b = Socket("127.0.0.1", port); offen += a; offen += b
                thread(isDaemon = true) { runCatching { a.getInputStream().copyTo(b.getOutputStream()) } }
                thread(isDaemon = true) { runCatching { b.getInputStream().copyTo(a.getOutputStream()) } }
            }
        }
        val d = datei("gross.mp4", 60 * MB)
        var bytes = 0
        val r = messe(zugang(server.localPort), Einstellung("x", parallel = 4), listOf(d), 60, nie) { v, f, s, z ->
            v.hochladen(f, "$ordner/gross.mp4", s) { z(it); bytes += it; if (bytes > 10 * MB) offen.forEach(Socket::close) }
        }
        server.close()
        assertEquals(1, r.fehler.size); assertEquals(0, r.dateien)
        assertFalse(File(daten, "$ordner/gross.mp4").exists())
    }

    @Test fun `falsches Passwort, falsche Freigabe und verweigerte Signatur scheitern`() {
        assertFails { SmbVerbindung(zugang(passwort = "falsch"), Einstellung("x")) }
        assertFails { SmbVerbindung(zugang(freigabe = "gibtsnicht"), Einstellung("x")) }
        assertFails { SmbVerbindung(zugang(portSigniert), Einstellung("x", signierung = Signierung.AUS)).use { it.liste("") } }
    }

    @Test fun `Zeitlimit verwirft Offenes und zaehlt nur Angekommenes`() {
        val d = (1..3).map { datei("v$it.mp4", 80 * MB + it) }
        val r = messe(zugang(), Einstellung("x"), d, 0, nie) { v, f, s, z -> v.hochladen(f, "$ordner/${f.name}", s, z) }
        assertTrue(r.zeitlimit); assertEquals(0, r.dateien); assertEquals(0, File(daten, ordner).list()!!.size)
    }

    @Test fun `ganzer Messlauf ohne Fehler, fremde Dateien bleiben unberuehrt`() {
        File(daten, "$ordner/fremd.txt").writeText("fremd")
        val kamera = File(tmp, "kamera").apply { mkdirs() }
        repeat(3) { datei("kamera/IMG_$it.jpg", 300_000 + it) }
        val vorher = listeHandy(kamera).associate { it.pfad to (sha256(File(kamera, it.pfad)) to it.zeit) }
        val meldungen = ArrayList<String>()
        val handy = File(tmp, "handy")
        val lauf = Messlauf(Umgebung(zugang(), ordner, handy) { synchronized(meldungen) { meldungen += it } }, Umfang(platzhalter = 1500, fotosMaxMb = 4, videosMaxMb = 8, runden = 2))
        lauf.verbindungTesten()
        lauf.vorbereiten(kamera)
        lauf.vorbereiten(kamera) // zweites Mal darf nichts verdoppeln
        val csv = lauf.messen()
        lauf.aufnahmeortTesten(kamera) { true }
        val zeilen = csv.readLines().drop(1).map { it.split(';') }
        assertEquals(1 + 2 * 4 + 2 * 2 * 8 + 2 * 2 * 2 + 2 * 2, zeilen.size)
        zeilen.forEach { assertEquals("0", it[9], it.toString()) }
        zeilen.filter { "→" in it[1] }.forEach { assertTrue(it[4].toInt() > 0, it.toString()) }
        assertEquals(listOf("4", "4"), zeilen.filter { "Ganzer Lauf" in it[1] }.map { it[4] }) // 3 Kamerafotos und 1 ergänztes
        assertTrue(meldungen.any { "Aufnahmeort lesbar" in it })
        assertFalse(meldungen.any { "nur-fuer-tests" in it })
        lauf.allesAufraeumen()
        assertEquals(vorher, listeHandy(kamera).associate { it.pfad to (sha256(File(kamera, it.pfad)) to it.zeit) })
        assertEquals("fremd", File(daten, "$ordner/fremd.txt").readText())
        assertEquals(listOf(".messapp-testordner"), File(daten, "$ordner/messapp-test").list()!!.toList())
        assertTrue(csv.exists())
    }

    @Test fun `nach Abbruch beim Vorbereiten sind die Testdaten trotzdem vollstaendig`() {
        val kamera = File(tmp, "kamera").apply { mkdirs() }
        repeat(5) { datei("kamera/IMG_$it.jpg", 900_000 + it) }
        val handy = File(tmp, "handy")
        var kopien = 0
        val klein = Umfang(platzhalter = 100, fotosMaxMb = 6, videosMaxMb = 6, runden = 1)
        assertFailsWith<Abgebrochen> { Messlauf(Umgebung(zugang(), ordner, handy, abbruch = { ++kopien > 3 }) {}, klein).vorbereiten(kamera) }
        val lauf = Messlauf(Umgebung(zugang(), ordner, handy) {}, klein)
        lauf.vorbereiten(kamera)
        assertEquals(5, File(handy, "fotos").list()!!.count { "IMG_" in it })
        assertEquals(0, vergleiche(listeHandy(File(handy, "fotos")), listeHandy(File(daten, "$ordner/messapp-test/vorrat/fotos"))).neu.size)
    }

    @Test fun `vom Nutzer abgebrochene Messung liefert kein Ergebnis, geprueft zaehlt nur Fertiges`() {
        val d = listOf(datei("klein.mp4", 3 * MB), datei("gross.mp4", 300 * MB))
        val e = Einstellung("x", parallel = 8, pruefen = true)
        assertFailsWith<Abgebrochen> { messe(zugang(), e, d, 60, { true }) { v, f, s, z -> v.hochladen(f, "$ordner/${f.name}", s, z) } }
        var gross = 0L
        val r = messe(zugang(), e, d, 1, nie) { v, f, s, z ->
            // Das große Video wird künstlich gebremst, damit das Zeitlimit mitten hineinfällt.
            v.hochladen(f, "$ordner/${f.name}", s) { z(it); if (f.name == "gross.mp4") { gross += it; Thread.sleep(20) } }
        }
        assertTrue(r.zeitlimit); assertTrue(gross > 0)
        assertEquals(1, r.dateien); assertEquals(3L * MB, r.bytes); assertTrue(r.sekunden < 1.0)
    }

    @Test fun `fremder Ordner gleichen Namens wird abgelehnt`() {
        File(daten, "$ordner/messapp-test/hoch").mkdirs()
        File(daten, "$ordner/messapp-test/hoch/wichtig.jpg").writeText("x")
        val lauf = Messlauf(Umgebung(zugang(), ordner, File(tmp, "h")) {})
        assertFails { lauf.verbindungTesten() }
        assertFails { lauf.allesAufraeumen() }
        assertTrue(File(daten, "$ordner/messapp-test/hoch/wichtig.jpg").exists())
        val fremd = File(tmp, "fremd").apply { mkdirs(); File(this, "x").writeText("x") }
        assertFails { Messlauf(Umgebung(zugang(), "", fremd) {}).vorbereiten(null) }
    }
}
