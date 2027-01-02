package de.fotoabgleich.smb

import de.fotoabgleich.kern.Abgleich
import de.fotoabgleich.kern.AbgleichVertrag
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fehler
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.GedaechtnisImSpeicher
import de.fotoabgleich.kern.Namen
import de.fotoabgleich.kern.OrdnerQuelle
import de.fotoabgleich.kern.OrdnerZiel
import de.fotoabgleich.kern.Paar
import de.fotoabgleich.kern.LoeschenVertrag
import de.fotoabgleich.kern.UmzugVertrag
import de.fotoabgleich.kern.RichtungenVertrag
import de.fotoabgleich.kern.Takt
import de.fotoabgleich.kern.Verbindungsart
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Laufen gegen echte Samba-Server aus testserver/start.sh. SMB_PORT ist der erste Port, SMB_DATEN der Arbeitsordner. */
internal object Server {
    val port = System.getenv("SMB_PORT")?.toInt() ?: error("SMB_PORT fehlt, siehe README.md")
    val ordner = File(System.getenv("SMB_DATEN") ?: error("SMB_DATEN fehlt"))
    fun zugang(plus: Int = 0, freigabe: String = "test", passwort: String = "nur-fuer-tests", port: Int = this.port + plus) = Zugang("127.0.0.1", port, freigabe, "messtest", passwort)
}

abstract class SambaVertrag(private val plus: Int, private val dialekt: String) : AbgleichVertrag() {
    private val name = "t ä" + System.nanoTime()
    override val nas: File = File(Server.ordner, "daten/$name").apply { mkdirs(); deleteOnExit() }
    override fun art() = SmbArt(Server.zugang(plus), name)
    @Test fun `spricht die erwartete Fassung von SMB`() = art().verbinde().use { assertEquals(dialekt, it.dialekt) }
}

/** SMB 3.1.1. Zusammen mit OrdnerTest im Modul kern belegt das: Die Abgleichlogik kennt die Verbindungsart nicht. */
class SambaTest : SambaVertrag(0, "SMB_3_1_1") {
    @Test @DisplayName("[SR-03987c/AK-db6t] derselbe Ablauf liefert über SMB und über eine zweite Verbindungsart dasselbe Ergebnis")
    fun zweiArten() {
        val zweites = java.nio.file.Files.createTempDirectory("zweite-art").toFile()
        try {
            val arten = listOf(art() to GedaechtnisImSpeicher(), Verbindungsart { OrdnerZiel(zweites) } to GedaechtnisImSpeicher())
            fun beide(): List<List<Any?>> = arten.map { (art, g) ->
                val r = Abgleich(Paar(kennung), OrdnerQuelle(handy), art, g, Takt(ruhezeitMs = 0)).laufe(true)
                listOf(r.ergebnis, r.dateien, r.bytes, r.meldungen.map { it.art to it.pfad }.sortedBy { it.toString() })
            }
            arten[1].first.verbinde().use { Abgleich.richteEin(it, kennung) }
            foto("a.jpg", inhalt(1000)); foto("Urlaub/ä b.jpg", inhalt(200_000)); foto("v.mp4", inhalt(3_000_000))
            beide().let { (a, b) -> assertEquals(a, b); assertEquals(3, a[1]) }
            foto("a.jpg", inhalt(1500)); foto("neu.jpg", inhalt(10)); File(handy, "v.mp4").delete()
            for (o in listOf(nas, zweites)) File(o, "neu.jpg").writeText("fremd")
            beide().let { (a, b) -> assertEquals(a, b); assertEquals(1, a[1]) }
            fun inhalt(o: File) = o.walk().filter { it.isFile && Namen.ORDNER !in it.path }.associate { it.relativeTo(o).path to it.readBytes().toList() }
            assertEquals(inhalt(nas), inhalt(zweites)); assertEquals(4, inhalt(nas).size)
        } finally { zweites.deleteRecursively() }
    }
}
class SambaVerschluesseltTest : SambaVertrag(1, "SMB_3_1_1")
class SambaSmb2Test : SambaVertrag(2, "SMB_2_1")

class VerbindungTest {
    private fun art(x: () -> Unit) = assertFailsWith<Fehler> { x() }.art

    @Test @DisplayName("[SR-b459b7/AK-j3d8] gültige Angaben mit Schreibrecht funktionieren")
    fun gut() = SmbArt(Server.zugang()).verbinde().use { val vorher = File(Server.ordner, "daten").list()!!.filter { "probe" in it }; it.pruefeSchreibrecht(); assertEquals(vorher, File(Server.ordner, "daten").list()!!.filter { "probe" in it }) }
    @Test @DisplayName("[SR-b459b7/AK-pnxb] ausgeschaltetes NAS ist nicht erreichbar")
    fun aus() { val frei = ServerSocket(0).use { it.localPort }; assertEquals(Fehlerart.NICHT_ERREICHBAR, art { SmbArt(Server.zugang(port = frei)).verbinde() }); assertEquals(Fehlerart.NICHT_ERREICHBAR, art { SmbArt(Zugang("gibt-es-nicht.invalid", 445, "x", "x", "x")).verbinde() }) }
    @Test @DisplayName("[SR-b459b7/AK-nyjb] falsches Passwort")
    fun passwort() = assertEquals(Fehlerart.ANMELDUNG, art { SmbArt(Server.zugang(passwort = "falsch")).verbinde() })
    @Test @DisplayName("[SR-b459b7/AK-v0qb] unbekannte Freigabe")
    fun freigabe() = assertEquals(Fehlerart.FREIGABE, art { SmbArt(Server.zugang(freigabe = "gibtsnicht")).verbinde() })
    @Test @DisplayName("[SR-b459b7/AK-ts8n] fehlendes Schreibrecht")
    fun schreibrecht() = SmbArt(Server.zugang(freigabe = "nurlesen")).verbinde().use { z -> assertEquals(Fehlerart.KEIN_SCHREIBRECHT, art { z.pruefeSchreibrecht() }) }
    @Test @DisplayName("[SR-d17263/AK-nbx2] Server nur mit SMB 1 wird abgelehnt")
    fun smb1() = assertEquals(Fehlerart.NUR_SMB1, art { SmbArt(Server.zugang(3)).verbinde() })
    @Test @DisplayName("[SR-d17263/AK-kfvm] Ordner der Freigabe lassen sich auflisten")
    fun ordner() {
        val name = "ordner" + System.nanoTime(); val o = File(Server.ordner, "daten/$name").apply { listOf("B", "a", "@eaDir", Namen.ORDNER).forEach { File(this, it).mkdirs() } }
        for (plus in 0..2) SmbArt(Server.zugang(plus)).verbinde().use { assertTrue(name in it.unterordner("")); assertEquals(listOf("a", "B"), it.unterordner(name)) }
        o.deleteRecursively()
    }
}

/** Alle Zusagen für das Holen vom NAS und für beide Richtungen gegen Samba mit SMB 3.1.1. */
class SambaRichtungenTest : RichtungenVertrag() {
    private val name = "r ä" + System.nanoTime()
    override val nas: File = File(Server.ordner, "daten/$name").apply { mkdirs(); deleteOnExit() }
    override fun art() = SmbArt(Server.zugang(), name)
}

/** Alle Zusagen für das Löschen gegen Samba mit SMB 3.1.1. */
class SambaLoeschenTest : LoeschenVertrag() {
    private val name = "l ä" + System.nanoTime()
    override val nas: File = File(Server.ordner, "daten/$name").apply { mkdirs(); deleteOnExit() }
    override fun art() = SmbArt(Server.zugang(), name)
}

/** Auf dem NAS verschobene Dateien gegen Samba mit SMB 3.1.1. */
class SambaUmzugTest : UmzugVertrag() {
    private val name = "u ä" + System.nanoTime()
    override val nas: File = File(Server.ordner, "daten/$name").apply { mkdirs(); deleteOnExit() }
    override fun art() = SmbArt(Server.zugang(), name)
}

/** Abriss der echten Verbindung, volles Ziel, große Mengen. */
class SambaStoerungTest : AbgleichVertragBasis() {
    /** Leitet zum Server weiter und trennt alle Verbindungen, sobald [nach] Byte zum NAS geflossen sind. */
    private inner class Trenner(private val nach: Long, private val einmal: Boolean = true) : AutoCloseable {
        val server = ServerSocket(0); private val offen = CopyOnWriteArrayList<Socket>(); private val bytes = AtomicLong(); @Volatile var getrennt = 0
        init { thread(isDaemon = true) { while (true) {
            val a = try { server.accept() } catch (_: Exception) { break }
            val b = Socket("127.0.0.1", Server.port); offen += a; offen += b
            thread(isDaemon = true) { leite(a, b, true) }; thread(isDaemon = true) { leite(b, a, false) }
        } } }
        private fun leite(von: Socket, nachS: Socket, zaehlen: Boolean) { try { val p = ByteArray(65536); while (true) {
            val n = von.getInputStream().read(p); if (n < 0) break; nachS.getOutputStream().write(p, 0, n)
            if (zaehlen && bytes.addAndGet(n.toLong()) > nach && (getrennt == 0 || !einmal)) { getrennt++; offen.forEach { it.close() } }
        } } catch (_: Exception) { } finally { von.close(); nachS.close() } }
        override fun close() = server.close()
    }

    @Test fun `nach einem Abriss mitten im Video geht es ueber eine neue Verbindung weiter`() {
        val d = foto("v.mp4", 30_000_000); repeat(6) { foto("$it.jpg", 800_000) }
        Trenner(20_000_000).use { t ->
            val r = Abgleich(Paar("k"), OrdnerQuelle(handy), SmbArt(Server.zugang(port = t.server.localPort), name), gedaechtnis, takt).laufe(true)
            assertEquals(1, t.getrennt); assertEquals(Ergebnis.ERFOLGREICH, r.ergebnis, r.text + r.meldungen); assertEquals(7, r.dateien)
        }
        assertContentEquals(d, File(nas, "v.mp4").readBytes()); assertEquals(emptyList(), teile())
    }

    @Test fun `bleibt das NAS weg, scheitert der Lauf und der naechste setzt fort`() {
        val d = foto("v.mp4", 30_000_000)
        Trenner(15_000_000, einmal = false).use { t ->
            val r = Abgleich(Paar("k"), OrdnerQuelle(handy), SmbArt(Server.zugang(port = t.server.localPort), name), gedaechtnis, takt).laufe(true)
            assertEquals(Ergebnis.FEHLGESCHLAGEN, r.ergebnis); assertTrue(r.fehlerart in setOf(Fehlerart.VERBINDUNG_WEG, Fehlerart.NICHT_ERREICHBAR), r.text)
        }
        assertFalse(File(nas, "v.mp4").exists()); assertEquals(1, gedaechtnis.teile().size)
        val r = Abgleich(Paar("k"), OrdnerQuelle(handy), SmbArt(Server.zugang(), name), gedaechtnis, takt).laufe(true)
        assertEquals(Ergebnis.ERFOLGREICH, r.ergebnis); assertContentEquals(d, File(nas, "v.mp4").readBytes()); assertEquals(emptyList(), teile())
    }

    @Test fun `eine tote Verbindung sperrt ihre Teildatei nicht fuer die neue`() {
        val d = foto("a.jpg", 300_000); val art = SmbArt(Server.zugang(), name)
        art.verbinde().use { tot -> tot.teildatei(Namen.teilName("a.jpg"), false, 1).use { t ->
            t.schreibe(0, ByteArray(1000), 1000) {}
            val r = Abgleich(Paar("k"), OrdnerQuelle(handy), art, gedaechtnis, takt).laufe(true); assertEquals(Ergebnis.ERFOLGREICH, r.ergebnis, r.text + r.meldungen)
        } }
        assertContentEquals(d, File(nas, "a.jpg").readBytes())
    }

    @Test @DisplayName("[SR-91b29f/AK-v73w] volles Ziel hält an, entfernt die Teildatei und lässt alles andere unverändert") fun voll() = vollesZiel { }
    @Test @DisplayName("[SR-91b29f/AK-fdfk] mit neuem Platz überträgt der nächste Abgleich den Rest") fun wiederPlatz() = vollesZiel { ordner ->
        File(ordner, "ballast").delete()
        val r = Abgleich(Paar("k"), OrdnerQuelle(handy), SmbArt(Server.zugang(freigabe = "voll"), ordner.name), gedaechtnis, takt).laufe(true)
        assertEquals(Ergebnis.ERFOLGREICH, r.ergebnis, r.text); handy.listFiles()!!.forEach { assertContentEquals(it.readBytes(), File(ordner, it.name).readBytes()) }
    }
    private fun vollesZiel(danach: (File) -> Unit) = synchronized(Server) {
        val ordner = File(Server.ordner, "voll/$name").apply { mkdirs() }
        try {
            val art = SmbArt(Server.zugang(freigabe = "voll"), ordner.name); art.verbinde().use { Abgleich.richteEin(it, "k") }
            val ballast = ByteArray(3_500_000) { 7 }; File(ordner, "ballast").writeBytes(ballast); repeat(4) { foto("$it.jpg", 1_000_000) }
            val r = Abgleich(Paar("k"), OrdnerQuelle(handy), art, gedaechtnis, takt).laufe(true)
            assertEquals(Fehlerart.PLATZ, r.fehlerart, r.text); assertEquals(Ergebnis.FEHLGESCHLAGEN, r.ergebnis); assertTrue("Speicherplatz" in r.text)
            assertEquals(emptyList(), File(ordner, Namen.TEILE).list()!!.toList()); assertContentEquals(ballast, File(ordner, "ballast").readBytes())
            handy.listFiles()!!.forEach { f -> File(ordner, f.name).let { if (it.exists()) assertContentEquals(f.readBytes(), it.readBytes()) } }
            danach(ordner)
        } finally { ordner.deleteRecursively() }
    }
}
