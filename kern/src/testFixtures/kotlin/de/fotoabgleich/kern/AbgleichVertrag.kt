package de.fotoabgleich.kern

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Was der Abgleich leisten muss, unabhängig von der Verbindungsart. Jede Verbindungsart führt dieselben Testfälle aus.
 * [nas] ist der Ordner hinter dem Ziel, damit die Tests am Abgleich vorbei nachsehen können.
 */
abstract class AbgleichVertrag {
    abstract val nas: File
    abstract fun art(): Verbindungsart

    protected lateinit var handy: File
    protected val gedaechtnis = GedaechtnisImSpeicher()
    protected val ruhig = Takt(ruhezeitMs = 0, wiederverbinden = listOf(1, 1), grossAb = 4_000_000, fortsetzBlock = 1_000_000)
    private val zufall = Random(7)
    protected open val kennung = "test-paar"

    @BeforeEach fun einrichten() {
        handy = Files.createTempDirectory("handy").toFile()
        art().verbinde().use { Abgleich.richteEin(it, kennung) }
    }
    @AfterEach fun aufraeumen() { handy.deleteRecursively() }

    protected fun inhalt(n: Int) = ByteArray(n).also(zufall::nextBytes)
    protected fun foto(pfad: String, daten: ByteArray = inhalt(50_000), zeit: Long = 1_700_000_000_000): ByteArray {
        File(handy, pfad).apply { parentFile.mkdirs(); writeBytes(daten); setLastModified(zeit) }; return daten
    }
    protected fun amNas(pfad: String, daten: ByteArray, zeit: Long = 1_600_000_000_000) = File(nas, pfad).apply { parentFile.mkdirs(); writeBytes(daten); setLastModified(zeit) }
    protected fun lies(pfad: String) = File(nas, pfad).readBytes()
    protected fun abgleich(
        voll: Boolean = true, filter: List<Filter> = emptyList(), quelle: Quelle = OrdnerQuelle(handy), stoerung: Stoerung? = null, takt: Takt = ruhig,
        paar: Paar = Paar(kennung, filter), uhr: () -> Long = System::currentTimeMillis, stopp: () -> Boolean = { false }, melde: (Fortschritt) -> Unit = {},
    ): Bericht = Abgleich(paar, quelle, stoerung?.um(art()) ?: art(), stoerung?.um(gedaechtnis) ?: gedaechtnis, takt, uhr, stopp, melde).laufe(voll)
    protected fun Bericht.erfolgreich() = apply { assertEquals(Ergebnis.ERFOLGREICH, ergebnis, "$text $meldungen") }
    protected fun Bericht.grund(pfad: String) = meldungen.single { it.pfad == pfad && it.art.offen }.grund
    /** Alles, was dem Nutzer gehört: ohne den Ordner der App. */
    protected fun nasDateien() = nas.walkTopDown().onEnter { it.name != Namen.ORDNER }.filter { it.isFile }.map { it.relativeTo(nas).path }.toSortedSet()
    protected fun teile() = File(nas, Namen.TEILE).list().orEmpty().toList()
    protected fun fassungen() = File(nas, Namen.FASSUNGEN).walkTopDown().filter { it.isFile }.toList()
    private fun bild(ordner: File) = ordner.walkTopDown().filter { it.isFile }.associate { it.relativeTo(ordner).path to (it.readBytes().toList().hashCode() to it.lastModified()) }

    @Test @DisplayName("[SR-51e590/AK-vzfp] neues Foto liegt bytegleich am Ziel")
    fun neu() { val d = foto("a.jpg"); val r = abgleich().erfolgreich(); assertEquals(1, r.dateien); assertContentEquals(d, lies("a.jpg")) }

    @Test @DisplayName("[SR-51e590/AK-gmpz] geänderte Fassung wird übertragen")
    fun geaendert() { foto("a.jpg"); abgleich(); val d = foto("a.jpg", zeit = 1_700_000_100_000); abgleich().erfolgreich(); assertContentEquals(d, lies("a.jpg")) }

    @Test @DisplayName("[SR-51e590/AK-fy4f] zweiter Abgleich ohne Änderung überträgt nichts")
    fun zweiter() { repeat(5) { foto("o/$it.jpg") }; abgleich().erfolgreich(); val r = abgleich().erfolgreich(); assertEquals(0, r.dateien); assertEquals(0, r.bytes) }

    @Test @DisplayName("[SR-b28b8b/AK-zg2d] Unterordner der zweiten Ebene") fun unterordner() { val d = foto("x/y/a.jpg"); abgleich().erfolgreich(); assertContentEquals(d, lies("x/y/a.jpg")) }

    @Test @DisplayName("[SR-2b65de/AK-g82h] auf dem Handy gelöschtes Foto bleibt am NAS")
    fun handyLoeschen() { val d = foto("a.jpg"); foto("b.jpg"); abgleich(); File(handy, "a.jpg").delete(); repeat(3) { abgleich().erfolgreich() }; assertContentEquals(d, lies("a.jpg")) }

    @Test @DisplayName("[SR-2b65de/AK-qk2j] am NAS gelöschtes Foto bleibt auf dem Handy")
    fun nasLoeschen() { val d = foto("a.jpg"); abgleich(); File(nas, "a.jpg").delete(); abgleich(); assertContentEquals(d, File(handy, "a.jpg").readBytes()) }

    @Test @DisplayName("[SR-048fe9/AK-bgcd] am NAS gelöschtes oder verschobenes Foto kommt nicht von selbst wieder")
    fun nichtWieder() {
        foto("weg.jpg"); foto("umgezogen.jpg"); abgleich()
        File(nas, "weg.jpg").delete(); File(nas, "album").mkdir(); File(nas, "umgezogen.jpg").renameTo(File(nas, "album/umgezogen.jpg"))
        val r = abgleich().erfolgreich()
        assertEquals(0, r.dateien); assertEquals(setOf("album/umgezogen.jpg"), nasDateien())
        assertEquals(setOf("weg.jpg", "umgezogen.jpg"), gedaechtnis.staende().filter { it.fehltAmNas }.map { it.pfad }.toSet())
        assertEquals(setOf("weg.jpg", "umgezogen.jpg"), r.meldungen.filter { it.art == Meldungsart.FEHLT_AM_NAS }.map { it.pfad }.toSet())
    }

    @Test @DisplayName("[SR-048fe9/AK-kt4k] auf Wunsch wird es erneut hochgeladen")
    fun aufWunschWieder() {
        val d = foto("weg.jpg"); abgleich(); File(nas, "weg.jpg").delete(); abgleich()
        gedaechtnis.merke(gedaechtnis.staende().map { it.copy(erneut = true) })
        abgleich().erfolgreich(); assertContentEquals(d, lies("weg.jpg")); assertFalse(gedaechtnis.staende().single().let { it.erneut || it.fehltAmNas })
    }

    @Test @DisplayName("[SR-97cc5f/AK-w3tp] andere Größe wird übertragen")
    fun groesse() { foto("a.jpg"); abgleich(); val d = foto("a.jpg", inhalt(60_000)); abgleich().erfolgreich(); assertContentEquals(d, lies("a.jpg")) }

    @Test @DisplayName("[SR-97cc5f/AK-hf45] bis 2 Sekunden Abweichung wird nicht übertragen")
    fun toleranz() { foto("a.jpg"); abgleich(); File(handy, "a.jpg").setLastModified(1_700_000_002_000); assertEquals(0, abgleich().erfolgreich().dateien) }

    @Test @DisplayName("[SR-97cc5f/AK-r1zw] gleiche Größe, anderer Inhalt und neuere Zeit wird übertragen")
    fun gleicheGroesse() { foto("a.jpg"); abgleich(); val d = foto("a.jpg", zeit = 1_700_000_002_001); assertEquals(1, abgleich().erfolgreich().dateien); assertContentEquals(d, lies("a.jpg")) }

    @Test @DisplayName("[SR-97cc5f/AK-b091] Versatz einer Seite um eine Stunde überträgt nichts")
    fun stunde() {
        repeat(8) { foto("$it.jpg") }; abgleich()
        nas.listFiles()!!.filter { it.isFile }.forEach { it.setLastModified(it.lastModified() + 3_600_000) }; assertEquals(0, abgleich().erfolgreich().dateien)
        handy.listFiles()!!.forEach { it.setLastModified(it.lastModified() + 3_600_000) }; assertEquals(0, abgleich().erfolgreich().dateien)
    }

    @Test @DisplayName("[SR-e3a5ec/AK-ms5r] ersetzte Fassung liegt bytegleich im Aufbewahrungsordner")
    fun fassung() { val alt = foto("o/a.jpg"); abgleich(); foto("o/a.jpg", zeit = 1_700_000_100_000); abgleich().erfolgreich(); val f = fassungen().single(); assertContentEquals(alt, f.readBytes()); assertTrue(f.path.endsWith("/o/a.jpg")) }

    @Test @DisplayName("[SR-e3a5ec/AK-z2fb] vor 29 Tagen ersetzte Fassung ist noch da")
    fun fassung29Tage() {
        val tag = 24 * 3_600_000L; val jetzt = System.currentTimeMillis()
        val alt = foto("a.jpg"); abgleich(uhr = { jetzt - 30 * tag }); foto("a.jpg", zeit = 1_700_000_100_000); abgleich(uhr = { jetzt - 29 * tag }).erfolgreich()
        foto("b.jpg"); abgleich(uhr = { jetzt }).erfolgreich(); assertContentEquals(alt, fassungen().single().readBytes())
    }

    @Test @DisplayName("[SR-d26e09/AK-bs5b] vorhandene gleiche Dateien werden übernommen")
    fun uebernehmen() {
        repeat(4) { amNas("o/$it.jpg", foto("o/$it.jpg")) }
        val r = abgleich().erfolgreich(); assertEquals(0, r.dateien); assertEquals(4, r.uebernommen); assertEquals(4, gedaechtnis.staende().size)
        assertEquals(0, abgleich().erfolgreich().uebernommen)
    }

    @Test @DisplayName("[SR-d26e09/AK-x4r0] erster Abgleich überschreibt nichts")
    fun ersterUeberschreibtNichts() {
        val a = inhalt(50_000); val b = inhalt(70); foto("a.jpg"); foto("b.jpg"); amNas("a.jpg", a); amNas("b.jpg", b)
        assertEquals(Ergebnis.UNVOLLSTAENDIG, abgleich().ergebnis); assertContentEquals(a, lies("a.jpg")); assertContentEquals(b, lies("b.jpg")); assertEquals(0, fassungen().size)
    }

    @Test @DisplayName("[SR-6539cd/AK-wh1b] unbekannte Datei bleibt und steht im Protokoll")
    fun unbekannt() { foto("davor.jpg"); abgleich(); val d = inhalt(50_000); amNas("bild.jpg", d); foto("bild.jpg"); val r = abgleich(); assertContentEquals(d, lies("bild.jpg")); assertEquals(Meldungsart.BELEGT, r.meldungen.single { it.pfad == "bild.jpg" }.art) }

    @Test @DisplayName("[SR-6539cd/AK-q8zd] auch bei anderer Groß- und Kleinschreibung")
    fun gross() { val d = inhalt(999); amNas("BILD.JPG", d); foto("bild.jpg"); abgleich(); assertContentEquals(d, lies("BILD.JPG")); assertEquals(setOf("BILD.JPG"), nasDateien()) }

    private fun marker() = File(nas, Namen.MARKER)
    @Test @DisplayName("[SR-9f63c2/AK-sgsh] ohne Markerdatei ändert sich nichts")
    fun ohneMarker() { foto("a.jpg"); marker().delete(); val vorher = bild(nas); val r = abgleich(); assertEquals(Fehlerart.MARKER_FEHLT, r.fehlerart); assertEquals(Ergebnis.FEHLGESCHLAGEN, r.ergebnis); assertEquals(vorher, bild(nas)); assertFalse(marker().exists()) }

    @Test @DisplayName("[SR-9f63c2/AK-tjdv] fremde Markerdatei bricht ab")
    fun fremderMarker() {
        foto("a.jpg"); marker().writeText("Kennung: jemand-anders\n"); val vorher = bild(nas); assertEquals(Fehlerart.MARKER_FREMD, abgleich().fehlerart); assertEquals(vorher, bild(nas))
        art().verbinde().use { z -> assertEquals(Fehlerart.MARKER_FREMD, assertFailsWith<Fehler> { Abgleich.richteEin(z, kennung) }.art); Abgleich.richteEin(z, kennung, uebernehmen = true) }
        abgleich().erfolgreich()
    }

    private fun bestand(n: Int, davonGeaendert: Int) {
        repeat(n) { foto("$it.jpg", inhalt(20)) }; abgleich().erfolgreich()
        repeat(davonGeaendert) { foto("$it.jpg", inhalt(21)) }
    }
    private fun ersetzenTest(n: Int, geaendert: Int, offen: Int) {
        bestand(n, geaendert); foto("neu.jpg"); val r = abgleich()
        assertEquals(offen, r.ersetzenOffen); assertEquals(if (offen > 0) Ergebnis.ERSETZEN_OFFEN else Ergebnis.ERFOLGREICH, r.ergebnis)
        assertEquals(if (offen > 0) 0 else geaendert, fassungen().size); assertTrue("neu.jpg" in nasDateien())
    }
    @Test @DisplayName("[SR-fe5522/AK-v391] 26 von 1.000 geänderten Dateien brauchen eine Bestätigung") fun masse26() = ersetzenTest(1000, 26, 26)
    @Test @DisplayName("[SR-fe5522/AK-vyms] 25 von 1.000 nicht") fun masse25() = ersetzenTest(1000, 25, 0)
    @Test @DisplayName("[SR-fe5522/AK-ryxz] 5 von 40 brauchen eine Bestätigung") fun masse5() { ersetzenTest(40, 5, 5) }
    @Test @DisplayName("[SR-fe5522/AK-f28c] ohne Bestätigung wird nichts ersetzt, mit Bestätigung alles")
    fun bestaetigen() {
        bestand(40, 6); repeat(2) { assertEquals(6, abgleich().ersetzenOffen) }; assertEquals(0, fassungen().size)
        gedaechtnis.freigegebeneErsetzungen = 6; assertEquals(6, abgleich().erfolgreich().dateien); assertEquals(0, gedaechtnis.freigegebeneErsetzungen); assertEquals(6, fassungen().size)
    }
    @Test fun `viele kleine Laeufe zaehlen innerhalb von 24 Stunden zusammen`() {
        bestand(40, 2); abgleich().erfolgreich(); repeat(2) { foto("$it.jpg", inhalt(22)) }; abgleich().erfolgreich()
        foto("7.jpg", inhalt(22)); assertEquals(1, abgleich().ersetzenOffen)
        assertEquals(0, abgleich(uhr = { System.currentTimeMillis() + 25 * 3_600_000L }).ersetzenOffen)
    }

    @Test @DisplayName("[SR-273f77/AK-m470] Änderungsdatum bleibt erhalten")
    fun zeit() { foto("a.jpg", zeit = 1_670_000_000_123); abgleich(); assertTrue(zeitGleich(1_670_000_000_123, File(nas, "a.jpg").lastModified())) }

    @Test @DisplayName("[SR-6f6522/AK-g68y] Vorschau nennt drei neue und eine vorhandene Datei")
    fun vorschau() {
        repeat(3) { foto("n$it.jpg") }; amNas("da.jpg", foto("da.jpg"))
        val v = Abgleich(Paar(kennung, bestaetigt = false), OrdnerQuelle(handy), art(), gedaechtnis, ruhig).vorschau()
        assertEquals(3, v.uebertragen.size); assertEquals(listOf("da.jpg"), v.uebernehmen)
    }
    @Test @DisplayName("[SR-6f6522/AK-vq4h] ohne Bestätigung bleibt der Zielordner unverändert")
    fun unbestaetigt() {
        foto("n.jpg"); val vorher = bild(nas); val paar = Paar(kennung, bestaetigt = false)
        Abgleich(paar, OrdnerQuelle(handy), art(), gedaechtnis, ruhig).vorschau()
        assertEquals(Ergebnis.VORSCHAU_OFFEN, abgleich(paar = paar).ergebnis); assertEquals(vorher, bild(nas)); assertEquals(0, gedaechtnis.staende().size)
    }

    @Test @DisplayName("[SR-5d14a7/AK-zfsq] unterbrochenes großes Video wird fortgesetzt")
    fun fortsetzen() {
        val d = foto("v.mp4", inhalt(20_000_000)); var halb = false
        val a = abgleich(stopp = { halb }) { if (it.phase == Phase.UEBERTRAGEN && it.bytes > 10_000_000) halb = true }
        assertEquals(Ergebnis.ABGEBROCHEN, a.ergebnis); assertEquals(emptySet(), nasDateien())
        val schon = gedaechtnis.teile().single().bestaetigt; assertTrue(schon >= 9_000_000)
        val zaehler = Stoerung(Int.MAX_VALUE, false); abgleich(stoerung = zaehler).erfolgreich()
        assertEquals(20_000_000 - schon, zaehler.geschrieben.get()); assertContentEquals(d, lies("v.mp4")); assertEquals(emptyList(), teile()); assertEquals(0, gedaechtnis.teile().size)
    }
    @Test @DisplayName("[SR-5d14a7/AK-ch1c] nach Änderung der Quelle beginnt es von vorn")
    fun fortsetzenGeaendert() {
        foto("v.mp4", inhalt(12_000_000)); var halb = false
        abgleich(stopp = { halb }) { if (it.bytes > 6_000_000) halb = true }
        val d = foto("v.mp4", inhalt(12_000_000), 1_700_000_500_000); abgleich().erfolgreich(); assertContentEquals(d, lies("v.mp4")); assertEquals(emptyList(), teile())
    }

    @Test @DisplayName("[SR-b9f3b5/AK-tq3q] laufende Aufnahme wird erst nach ihrem Ende übertragen")
    fun aufnahme() {
        val f = File(handy, "v.mp4"); f.writeBytes(inhalt(100_000)); val laeuft = java.util.concurrent.atomic.AtomicBoolean(true)
        val kamera = kotlin.concurrent.thread { while (laeuft.get()) { f.appendBytes(inhalt(10_000)); Thread.sleep(20) } }
        val r = abgleich(takt = ruhig.copy(ruhezeitMs = 300)); laeuft.set(false); kamera.join()
        assertEquals(Ergebnis.UNVOLLSTAENDIG, r.ergebnis); assertEquals(emptySet(), nasDateien())
        abgleich(takt = ruhig.copy(ruhezeitMs = 300)).erfolgreich(); assertContentEquals(f.readBytes(), lies("v.mp4"))
    }
    @Test @DisplayName("[SR-b9f3b5/AK-c99p] Änderung während der Übertragung")
    fun waehrenddessen() {
        foto("a.jpg", inhalt(3_000_000)); var einmal = true
        val r = abgleich { if (it.bytes > 0 && einmal) { einmal = false; RandomAccessFile(File(handy, "a.jpg"), "rw").use { f -> f.seek(2_900_000); f.write(inhalt(50)) } } }
        assertEquals(emptySet(), nasDateien()); assertTrue("geändert" in r.grund("a.jpg")); assertEquals(Ergebnis.UNVOLLSTAENDIG, r.ergebnis); assertEquals(emptyList(), teile())
    }
    @Test @DisplayName("[SR-b9f3b5/AK-mvp9] Papierkorb wird nicht übertragen")
    fun papierkorb() { foto(".trashed-1700000000-a.jpg"); foto(".pending-1700000000-b.mp4"); foto("gut.jpg"); foto(".Gallery2/recycle/c.jpg"); abgleich().erfolgreich(); assertEquals(setOf("gut.jpg"), nasDateien()) }

    @Test @DisplayName("[SR-1ddbad/AK-ms1r] nach einem Abbruch fehlen keine Dateien und keine ist doppelt")
    fun abbruchEndstand() = abbruchNachDrei { soll, _ -> assertEquals(soll.keys.toSortedSet(), nasDateien()); soll.forEach { (p, d) -> assertContentEquals(d, lies(p)) } }
    @Test @DisplayName("[SR-1ddbad/AK-hf5j] schon übertragene Dateien werden nicht erneut übertragen")
    fun abbruchNichtErneut() = abbruchNachDrei { _, r -> assertEquals(7, r.dateien) }
    private fun abbruchNachDrei(pruefe: (Map<String, ByteArray>, Bericht) -> Unit) {
        val soll = (0..9).associate { "$it.jpg" to foto("$it.jpg") }; var halt = false
        val einzeln = ruhig.copy(verbindungen = 1)
        val a = abgleich(takt = einzeln, stopp = { halt }) { if (it.phase == Phase.UEBERTRAGEN && it.fertig == 3) halt = true }
        assertEquals(Ergebnis.ABGEBROCHEN, a.ergebnis); assertEquals(3, a.dateien); pruefe(soll, abgleich().erfolgreich())
    }

    @Test @DisplayName("[SR-a14f47/AK-pt66] verfälschtes Byte am Ziel")
    fun verfaelscht() {
        foto("a.jpg")
        val falsch = Verbindungsart { val z = art().verbinde(); object : Ziel by z { override fun teildatei(name: String, fortsetzen: Boolean, voraus: Int): Teildatei { val t = z.teildatei(name, fortsetzen, voraus); return object : Teildatei by t {
            override fun schreibe(position: Long, puffer: ByteArray, laenge: Int, bestaetigt: (Long) -> Unit) { val b = puffer.copyOf(); if (position == 0L) b[1000] = (b[1000] + 1).toByte(); t.schreibe(position, b, laenge, bestaetigt) } } } } }
        val r = Abgleich(Paar(kennung), OrdnerQuelle(handy), falsch, gedaechtnis, ruhig).laufe(true)
        assertEquals(Ergebnis.UNVOLLSTAENDIG, r.ergebnis); assertTrue("weicht" in r.grund("a.jpg")); assertEquals(emptySet(), nasDateien()); assertEquals(0, gedaechtnis.staende().size); assertEquals(emptyList(), teile())
    }
    @Test @DisplayName("[SR-a14f47/AK-ynyb] abgeschaltete Prüfung gilt nur für große Videos")
    fun ohnePruefung() {
        foto("v.mp4", inhalt(5_000_000)); foto("a.jpg", inhalt(70_000)); val z = Stoerung(Int.MAX_VALUE, false)
        abgleich(paar = Paar(kennung, grosseVideosPruefen = false), stoerung = z).erfolgreich(); assertEquals(70_000, z.gelesen.get())
    }

    @Test @DisplayName("[SR-e973ca/AK-spg1] Prozessende bei jedem Schritt hinterlässt keine unvollständige neue Datei")
    fun absturzNeu() = ueberall(absturz = true, vorher = { foto("a.jpg", inhalt(300_000)) }, aendern = { foto("b/c.jpg", inhalt(300_000)) })
    @Test @DisplayName("[SR-e973ca/AK-zz9z] Verbindungsabriss bei jedem Schritt des Ersetzens")
    fun abrissErsetzen() = ueberall(absturz = false, vorher = { foto("a.jpg", inhalt(300_000)) }, aendern = { foto("a.jpg", inhalt(300_000), 1_700_000_900_000) })
    @Test @DisplayName("[SR-e973ca/AK-s7f7] vorläufige Dateien sind nach dem nächsten Abgleich weg")
    fun absturzErsetzen() = ueberall(absturz = true, vorher = { foto("a.jpg", inhalt(300_000)); amNas("fremd.txt", inhalt(10)) }, aendern = { foto("a.jpg", inhalt(300_000), 1_700_000_900_000) })

    /** Stört denselben Abgleich nacheinander an jedem einzelnen Zugriff, einmal davor und einmal danach. */
    private fun ueberall(absturz: Boolean, vorher: () -> Unit, aendern: () -> Unit) {
        var schritt = 0; var nachher = false
        while (true) {
            if (!nachher) schritt++
            vorher(); abgleich(); val altNas = nasDateien().associateWith { lies(it).toList() }; aendern()
            val s = Stoerung(schritt, absturz, nachher); val handyVorher = bild(handy)
            val gestoert = abgleich(stoerung = s, takt = ruhig.copy(verbindungen = 1, wiederverbinden = if (absturz) listOf(1) else emptyList()))
            val neuHandy = handy.walkTopDown().filter { it.isFile }.associate { it.relativeTo(handy).path to it.readBytes().toList() }
            for (p in nasDateien()) { val d = lies(p).toList(); assertTrue(d == altNas[p] || d == neuHandy[p], "Schritt $schritt: $p ist weder alt noch neu") }
            for (p in altNas.keys) assertTrue(File(nas, p).exists(), "Schritt $schritt: $p fehlt")
            assertEquals(handyVorher, bild(handy))
            if (s.ausgeloest && !absturz) assertTrue(gestoert.ergebnis != Ergebnis.ERFOLGREICH || nachher || gestoert.dateien > 0)
            abgleich().erfolgreich()
            assertEquals(neuHandy, nasDateien().filter { it in neuHandy }.associateWith { lies(it).toList() }); assertEquals(altNas.keys + neuHandy.keys, nasDateien()); assertEquals(emptyList(), teile())
            val ende = !s.ausgeloest
            nas.listFiles()!!.filter { it.name != Namen.ORDNER }.forEach { it.deleteRecursively() }; File(nas, Namen.FASSUNGEN).deleteRecursively(); handy.listFiles()!!.forEach { it.deleteRecursively() }
            (gedaechtnis as? GedaechtnisImSpeicher)?.leere()
            if (ende) { assertTrue(schritt > 10); return }
            nachher = !nachher
        }
    }

    @Test @DisplayName("[SR-768cfc/AK-z7pd] leere Datei ersetzt keine mit Inhalt")
    fun leer() { val d = foto("a.jpg"); abgleich(); foto("a.jpg", ByteArray(0), 1_700_000_900_000); val r = abgleich(); assertContentEquals(d, lies("a.jpg")); assertTrue("leer" in r.grund("a.jpg")) }

    @Test @DisplayName("[SR-7a1217/AK-v6hm] Einschlussfilter auf Endung")
    fun einEndung() { foto("a.jpg"); foto("b.JPG"); foto("c.txt"); abgleich(filter = listOf(Filter(Filterart.ENDUNG, "jpg", false))).erfolgreich(); assertEquals(setOf("a.jpg", "b.JPG"), nasDateien()) }
    @Test @DisplayName("[SR-7a1217/AK-rddb] Einschlussfilter auf Namensteil")
    fun einName() { foto("Urlaub1.jpg"); foto("o/mein urlaub.jpg"); foto("x.jpg"); abgleich(filter = listOf(Filter(Filterart.NAMENSTEIL, "urlaub", false))); assertEquals(setOf("Urlaub1.jpg", "o/mein urlaub.jpg"), nasDateien()) }
    @Test @DisplayName("[SR-7a1217/AK-r4sc] Einschlussfilter auf Ordner")
    fun einOrdner() { foto("A/1.jpg"); foto("A/b/2.jpg"); foto("AB/3.jpg"); foto("4.jpg"); abgleich(filter = listOf(Filter(Filterart.ORDNER, "a", false))); assertEquals(setOf("A/1.jpg", "A/b/2.jpg"), nasDateien()) }
    @Test @DisplayName("[SR-9064d3/AK-sg1v] Ausschlussfilter auf Endung")
    fun ausEndung() { foto("a.jpg"); foto("b.mp4"); foto("c.MP4"); abgleich(filter = listOf(Filter(Filterart.ENDUNG, ".mp4", true))); assertEquals(setOf("a.jpg"), nasDateien()) }
    @Test @DisplayName("[SR-9064d3/AK-pmwg] Ausschluss gewinnt gegen Einschluss")
    fun ausGewinnt() { foto("Entwurf1.jpg"); foto("a.jpg"); abgleich(filter = listOf(Filter(Filterart.ENDUNG, "jpg", false), Filter(Filterart.NAMENSTEIL, "entwurf", true))); assertEquals(setOf("a.jpg"), nasDateien()) }
    @Test @DisplayName("[SR-9064d3/AK-nk83] Ausschlussfilter auf Ordner")
    fun ausOrdner() { foto("A/1.jpg"); foto("A/b/2.jpg"); foto("3.jpg"); abgleich(filter = listOf(Filter(Filterart.ORDNER, "A/", true))); assertEquals(setOf("3.jpg"), nasDateien()) }

    @Test @DisplayName("[SR-fc72bf/AK-cp2z] Protokoll nennt Anzahl und Datenmenge")
    fun protokoll() { foto("a.jpg", inhalt(1000)); foto("b.jpg", inhalt(2000)); val t = System.currentTimeMillis(); val r = abgleich().erfolgreich(); assertEquals(2, r.dateien); assertEquals(3000, r.bytes); assertTrue(r.beginn >= t && r.dauerMs >= 0) }
    @Test @DisplayName("[SR-fc72bf/AK-vy0y] übersprungene Datei steht mit Grund im Protokoll")
    fun protokollFehler() {
        repeat(5) { foto("$it.jpg") }
        val q = object : OrdnerQuelle(handy) { override fun oeffne(pfad: String) = if (pfad == "3.jpg") throw java.io.IOException("EIO") else super.oeffne(pfad) }
        val r = abgleich(quelle = q); assertEquals(4, r.dateien); assertEquals(Ergebnis.UNVOLLSTAENDIG, r.ergebnis); assertTrue("nicht lesbar" in r.grund("3.jpg"))
    }
    @Test @DisplayName("[SR-fc72bf/AK-q19r] Prüfen, Übertragen und Geschwindigkeit getrennt")
    fun protokollZeiten() { foto("a.jpg", inhalt(3_000_000)); val r = abgleich(); assertTrue(r.uebertragenMs > 0); assertEquals(r.dauerMs, r.pruefenMs + r.uebertragenMs); assertEquals(r.bytes / 1e3 / r.uebertragenMs, assertNotNull(r.mbProSekunde), 0.01) }
    @Test @DisplayName("[SR-fc72bf/AK-w6m6] ohne Übertragung keine Geschwindigkeit")
    fun protokollOhne() { assertNull(abgleich().erfolgreich().mbProSekunde) }

    @Test @DisplayName("[SR-e9634b/AK-rcxg] neues Foto ohne Auflisten des NAS")
    fun schnell() {
        val q = ZaehlendeQuelle(handy); repeat(200) { foto("$it.jpg", inhalt(10)) }; abgleich(quelle = q).erfolgreich()
        val d = foto("neu.jpg"); q.geaendert = setOf("neu.jpg", "3.jpg"); var gelistet = false
        val ohneListe = Verbindungsart { val z = art().verbinde(); object : Ziel by z { override fun liste(stopp: () -> Boolean): List<Eintrag> { gelistet = true; return z.liste(stopp) } } }
        val r = Abgleich(Paar(kennung), q, ohneListe, gedaechtnis, ruhig).laufe(false).erfolgreich()
        assertFalse(gelistet); assertFalse(r.vollstaendigGeprueft); assertEquals(1, r.dateien); assertContentEquals(d, lies("neu.jpg"))
    }
    @Test @DisplayName("[SR-e9634b/AK-bcyb] vollständige Prüfung findet den Rest")
    fun schnellDannVoll() {
        val q = ZaehlendeQuelle(handy); foto("a.jpg"); abgleich(quelle = q); val d = foto("a.jpg", zeit = 1_700_000_900_000); q.geaendert = emptySet()
        assertEquals(0, abgleich(voll = false, quelle = q).dateien); assertEquals(1, abgleich(quelle = q).erfolgreich().dateien); assertContentEquals(d, lies("a.jpg"))
    }
    @Test fun `ohne verlaessliche Marke prueft auch der schnelle Abgleich vollstaendig`() {
        val q = ZaehlendeQuelle(handy); foto("a.jpg"); assertTrue(abgleich(voll = false, quelle = q).erfolgreich().vollstaendigGeprueft)
        q.geaendert = null; foto("b.jpg"); assertEquals(1, abgleich(voll = false, quelle = q).erfolgreich().dateien)
    }
    @Test fun `was ein schneller Abgleich nicht schafft, holt der naechste nach`() {
        foto("x.jpg"); val q0 = ZaehlendeQuelle(handy); abgleich(quelle = q0); foto("a.jpg"); var kaputt = true
        val q = object : OrdnerQuelle(handy) { override fun marke() = "2"; override fun geaendertSeit(marke: String) = Aenderungen(if (kaputt) setOf("a.jpg") else emptySet()); override fun oeffne(pfad: String) = if (kaputt) throw java.io.IOException() else super.oeffne(pfad) }
        assertEquals(Ergebnis.UNVOLLSTAENDIG, abgleich(voll = false, quelle = q).ergebnis); kaputt = false
        assertEquals(1, abgleich(voll = false, quelle = q).erfolgreich().dateien)
    }

    @Test @DisplayName("[SR-fbd91d/AK-gb7t] drei neue Fotos gelten als nicht übertragen")
    fun offene() { foto("a.jpg"); abgleich(); repeat(3) { foto("n$it.jpg") }; foto("x.txt"); assertEquals(3, nichtUebertragen(OrdnerQuelle(handy).liste { false }, listOf(Filter(Filterart.ENDUNG, "jpg", false)), gedaechtnis.staende())) }

    @Test fun `gleicher Name nach dem Loeschen auf dem Handy ersetzt das alte Foto nicht`() {
        val alt = foto("IMG_0001.jpg"); foto("b.jpg"); abgleich(); File(handy, "IMG_0001.jpg").delete(); abgleich()
        foto("IMG_0001.jpg", inhalt(40_000), 1_700_000_900_000); val r = abgleich(); assertContentEquals(alt, lies("IMG_0001.jpg")); assertEquals(1, r.meldungen.count { it.art == Meldungsart.BELEGT })
    }
    @Test fun `aus dem Papierkorb zurueckgeholtes Foto gilt wieder als abgeglichen`() { val d = foto("a.jpg"); abgleich(); File(handy, "a.jpg").delete(); abgleich(); foto("a.jpg", d, 1_700_000_900_000); assertEquals(0, abgleich().erfolgreich().dateien); assertFalse(gedaechtnis.staende().single().handyWeg) }
    @Test fun `auf beiden Seiten geaendert bleibt die Fassung am NAS, auch bei gleicher Groesse`() {
        foto("a.jpg"); foto("b.jpg"); abgleich(); val a = inhalt(50_000); val b = inhalt(9); amNas("a.jpg", a); amNas("b.jpg", b); foto("a.jpg", zeit = 1_700_000_900_000); foto("b.jpg", inhalt(8))
        val r = abgleich(); assertContentEquals(a, lies("a.jpg")); assertContentEquals(b, lies("b.jpg")); assertEquals(2, r.meldungen.count { it.art == Meldungsart.BELEGT }); assertEquals(0, fassungen().size)
    }
    @Test fun `schwierige Namen kommen an`() {
        val namen = listOf("Ümläut ß 漢字 🎉.jpg", "a:b?c.jpg", "punkt.", "o./x .jpg", "100%.jpg", "-rf.jpg", "#1 @home.jpg"); namen.forEach { foto(it) }
        val r = abgleich().erfolgreich(); assertEquals(namen.size, r.dateien); assertEquals(namen.map(Namen::zielPfad).toSortedSet(), nasDateien()); assertEquals(0, abgleich().erfolgreich().dateien)
    }
    @Test fun `leere Datei und Blockgrenzen`() { val d = listOf(0, 1, 65_535, 65_536, 1_048_575, 1_048_576, 1_048_577, 4_000_000, 9_000_001).associate { "$it.bin" to foto("$it.bin", inhalt(it)) }; abgleich().erfolgreich(); d.forEach { (p, b) -> assertContentEquals(b, lies(p), p) } }
    @Test fun `Ordner am Ziel mit dem Namen der Datei wird gemeldet`() { foto("a.jpg"); foto("b.jpg"); File(nas, "a.jpg").mkdir(); val r = abgleich(); assertEquals(1, r.dateien); assertEquals(Meldungsart.BELEGT, r.meldungen.single { it.pfad == "a.jpg" }.art) }
    @Test fun `Ordner von Synology und der App werden nicht gelistet`() { amNas("@eaDir/a.jpg/x", inhalt(5)); amNas("unter/${Namen.ORDNER}/x", inhalt(5)); amNas("ok.jpg", inhalt(5)); art().verbinde().use { z -> assertEquals(listOf("ok.jpg"), z.liste { false }.map { it.pfad }) } }

    /** Eine Quelle mit Medienindex, der nur [geaendert] nennt. */
    private open inner class MitIndex(val geaendert: Set<String> = emptySet()) : OrdnerQuelle(handy) { override fun marke(): String? = "1"; override fun geaendertSeit(marke: String): Aenderungen? = Aenderungen(geaendert) }

    @Test fun `ein vergebener Name bleibt auch im schnellen Abgleich offen`() {
        foto("a.jpg", inhalt(100)); amNas("a.jpg", inhalt(200))
        assertEquals(Ergebnis.UNVOLLSTAENDIG, abgleich(quelle = MitIndex()).ergebnis)
        val r = abgleich(voll = false, quelle = MitIndex()); assertFalse(r.vollstaendigGeprueft); assertEquals(Ergebnis.UNVOLLSTAENDIG, r.ergebnis)
    }

    @Test fun `nach einem nicht lesbaren Ordner prueft der naechste Abgleich wieder alles`() {
        foto("a.jpg"); val kaputt = object : OrdnerQuelle(handy) {
            override fun marke() = "1"; override fun geaendertSeit(marke: String) = Aenderungen(emptySet())
            override fun liste(stopp: () -> Boolean) = super.liste(stopp).let { Auflistung(it.dateien.filter { e -> e.pfad != "b/x.jpg" }, it.unfertig, listOf(Meldung("b", Meldungsart.FEHLER, "nicht lesbar"))) }
        }
        val d = foto("b/x.jpg"); assertEquals(Ergebnis.UNVOLLSTAENDIG, abgleich(quelle = kaputt).ergebnis)
        val r = abgleich(voll = false, quelle = MitIndex()).erfolgreich(); assertTrue(r.vollstaendigGeprueft); assertContentEquals(d, lies("b/x.jpg"))
    }

    @Test fun `ein Abriss an beliebiger Stelle beim Ersetzen wird im selben Lauf geheilt`() {
        var schritt = 1
        while (true) {
            val alt = foto("a$schritt.jpg", inhalt(3000)); abgleich().erfolgreich()
            val neu = foto("a$schritt.jpg", inhalt(4000), 1_700_000_500_000)
            val s = Stoerung(schritt, absturz = false, nachher = schritt % 2 == 0)
            val r = abgleich(stoerung = s)
            // Beim Verbinden und Auflisten gibt es keinen zweiten Versuch, dort darf der Lauf scheitern. Halb fertig meldet er nie.
            if (r.ergebnis != Ergebnis.FEHLGESCHLAGEN) { r.erfolgreich(); assertContentEquals(neu, lies("a$schritt.jpg")); assertEquals(1, fassungen().count { it.name == "a$schritt.jpg" && it.readBytes().contentEquals(alt) }, "Schritt $schritt") }
            if (!s.ausgeloest) break
            abgleich().erfolgreich(); gedaechtnis.leere(); nas.walkBottomUp().filter { it.isFile && it.name.startsWith("a") }.forEach { it.delete() }; handy.listFiles()!!.forEach { it.delete() }
            schritt++
        }
        assertTrue(schritt > 15, "$schritt")
    }

    @Test fun `ein einzelner gesperrter Unterordner haelt die anderen Dateien nicht auf`() {
        foto("gesperrt/a.jpg"); val d = foto("z.jpg")
        val art = Verbindungsart { val z = art().verbinde(); object : Ziel by z { override fun ordnerAnlegen(pfad: String) = if (pfad == "gesperrt") throw Fehler(Fehlerart.KEIN_SCHREIBRECHT) else z.ordnerAnlegen(pfad) } }
        val r = Abgleich(Paar(kennung), OrdnerQuelle(handy), art, gedaechtnis, ruhig).laufe(true)
        assertEquals(Ergebnis.UNVOLLSTAENDIG, r.ergebnis, r.text); assertTrue("Schreibrecht" in r.grund("gesperrt/a.jpg")); assertContentEquals(d, lies("z.jpg"))
    }
}
