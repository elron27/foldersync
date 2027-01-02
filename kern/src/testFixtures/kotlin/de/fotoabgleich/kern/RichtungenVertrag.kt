package de.fotoabgleich.kern

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Was der Abgleich vom NAS zum Handy und in beide Richtungen leisten muss. Jede Verbindungsart führt dieselben Testfälle aus. */
abstract class RichtungenVertrag : VertragBasis() {
    private fun lauf(
        richtung: Richtung = Richtung.BEIDE, regel: Konfliktregel = Konfliktregel.BEIDE_BEHALTEN, filter: List<Filter> = emptyList(), stoerung: Stoerung? = null, takt: Takt = klein,
        ablage: Handyablage = OrdnerAblage(handy), quelle: Quelle = OrdnerQuelle(handy), voll: Boolean = true, art: Verbindungsart = art(), stopp: () -> Boolean = { false }, melde: (Fortschritt) -> Unit = {},
    ) = abgleich(voll, paar = Paar(kennung, filter, richtung = richtung, konfliktregel = regel), stoerung = stoerung, takt = takt, ablage = ablage, quelle = quelle, art = art, stopp = stopp, melde = melde)
    private val klein = ruhig.copy(reserveHandy = 0)

    private fun aufHandy(pfad: String) = File(handy, pfad).readBytes()
    private fun handyDateien() = handy.walkTopDown().onEnter { it.name != Namen.ORDNER }.filter { it.isFile }.map { it.relativeTo(handy).path }.toSortedSet()
    private fun handyTeile() = File(handy, Namen.TEILE).list().orEmpty().toList()
    private fun handyFassungen() = File(handy, Namen.FASSUNGEN).walkTopDown().filter { it.isFile }.toList()
    /** Danach darf es nichts mehr zu tun geben, sonst pendelten Dateien hin und her. */
    private fun ruhe(richtung: Richtung = Richtung.BEIDE, regel: Konfliktregel = Konfliktregel.BEIDE_BEHALTEN) {
        val vorher = bild(handy) to bild(nas); val r = lauf(richtung, regel).erfolgreich()
        assertEquals(0, r.dateien); assertEquals(0, r.uebernommen); assertEquals(vorher, bild(handy) to bild(nas))
    }

    @Test @DisplayName("[SR-598716/AK-dznt] vom Handy zum NAS kommt nichts aufs Handy")
    fun nurZumNas() { amNas("nas.jpg", inhalt(500)); foto("handy.jpg"); lauf(Richtung.ZUM_NAS).erfolgreich(); assertEquals(setOf("handy.jpg"), handyDateien()); assertEquals(setOf("handy.jpg", "nas.jpg"), nasDateien()) }
    @Test @DisplayName("[SR-598716/AK-x58c] vom NAS zum Handy geht nichts zum NAS")
    fun nurZumHandy() {
        amNas("nas.jpg", inhalt(500)); foto("handy.jpg"); val r = lauf(Richtung.ZUM_HANDY).erfolgreich(); assertEquals(setOf("nas.jpg"), nasDateien()); assertEquals(setOf("handy.jpg", "nas.jpg"), handyDateien()); assertEquals(1 to 1, r.dateien to r.geholt)
        // Auch eine Änderung auf dem Handy bleibt dort.
        val d = foto("nas.jpg", inhalt(600)); val n = lies("nas.jpg"); assertEquals(0, lauf(Richtung.ZUM_HANDY).erfolgreich().dateien); assertContentEquals(d, aufHandy("nas.jpg")); assertContentEquals(n, lies("nas.jpg"))
    }

    @Test @DisplayName("[SR-eecc89/AK-dpx5] neues Foto vom NAS liegt bytegleich auf dem Handy")
    fun neuVomNas() {
        val a = inhalt(300_000); val v = inhalt(9_000_001); amNas("Wandern/Alpen/a.jpg", a); amNas("v.mp4", v); val h = foto("h.jpg")
        val r = lauf().erfolgreich(); assertContentEquals(a, aufHandy("Wandern/Alpen/a.jpg")); assertContentEquals(v, aufHandy("v.mp4")); assertContentEquals(h, lies("h.jpg"))
        assertEquals(3 to 2, r.dateien to r.geholt); assertEquals(1, r.hochgeladen); assertEquals(setOf("Wandern/Alpen/a.jpg", "v.mp4"), r.meldungen.filter { it.art == Meldungsart.GEHOLT }.map { it.pfad }.toSet())
        assertEquals(emptyList(), handyTeile()); ruhe()
    }
    @Test @DisplayName("[SR-eecc89/AK-pq99] auf dem NAS geänderte Datei kommt aufs Handy")
    fun geaendertAmNas() {
        for (richtung in listOf(Richtung.ZUM_HANDY, Richtung.BEIDE)) {
            val p = "$richtung.jpg"; val alt = inhalt(50_000); amNas(p, alt); lauf(richtung).erfolgreich()
            // Einmal gleich groß, einmal größer.
            val neu = inhalt(50_000); amNas(p, neu, 1_600_000_900_000); val r = lauf(richtung).erfolgreich(); assertContentEquals(neu, aufHandy(p)); assertEquals(1, r.geholt); assertEquals(Meldungsart.HANDY_ERSETZT, r.meldungen.single().art)
            val neuer = inhalt(60_000); amNas(p, neuer, 1_600_000_950_000); lauf(richtung).erfolgreich(); assertContentEquals(neuer, aufHandy(p))
            assertTrue(handyFassungen().any { it.name == p && it.readBytes().contentEquals(alt) }); assertEquals(0, fassungen().size); ruhe(richtung)
        }
    }
    @Test @DisplayName("[SR-eecc89/AK-gjs3] auf dem Handy gelöschtes Foto kommt nicht zurück")
    fun geloeschtBleibtWeg() {
        for (richtung in listOf(Richtung.ZUM_HANDY, Richtung.BEIDE)) {
            val p = "$richtung.jpg"; val d = inhalt(900); amNas(p, d); lauf(richtung).erfolgreich(); File(handy, p).delete()
            repeat(3) { assertEquals(0, lauf(richtung).erfolgreich().dateien) }; assertFalse(File(handy, p).exists()); assertContentEquals(d, lies(p))
        }
        foto("vom-handy.jpg"); lauf().erfolgreich(); File(handy, "vom-handy.jpg").delete(); repeat(2) { lauf().erfolgreich() }; assertFalse(File(handy, "vom-handy.jpg").exists())
    }
    @Test fun `ein neues Foto unter dem Namen eines auf beiden Seiten geloeschten kommt an`() {
        amNas("IMG_1.jpg", inhalt(900)); lauf().erfolgreich(); File(handy, "IMG_1.jpg").delete(); File(nas, "IMG_1.jpg").delete(); repeat(2) { lauf().erfolgreich() }
        val d = inhalt(800); amNas("IMG_1.jpg", d); lauf().erfolgreich(); assertContentEquals(d, aufHandy("IMG_1.jpg")); ruhe()
    }
    @Test fun `ein fremdes Foto mit fast gleichem Namen ersetzt das abgeglichene nicht`() {
        val formen = listOf(java.text.Normalizer.Form.NFC, java.text.Normalizer.Form.NFD)
        for ((i, form) in formen.withIndex()) for (richtung in listOf(Richtung.BEIDE, Richtung.ZUM_HANDY)) {
            fun name(f: java.text.Normalizer.Form) = java.text.Normalizer.normalize("Grüße $i $richtung.jpg", f)
            val d = inhalt(900); amNas(name(form), d); lauf(richtung); val fremd = inhalt(800); amNas(name(formen[1 - i]), fremd)
            repeat(2) { val r = lauf(richtung); assertEquals(0, r.dateien); assertTrue(r.meldungen.any { it.pfad == name(formen[1 - i]) && it.art == Meldungsart.UEBERSPRUNGEN }) }
            assertContentEquals(d, aufHandy(name(form))); assertContentEquals(d, lies(name(form))); assertContentEquals(fremd, lies(name(formen[1 - i])))
        }
        assertEquals(emptyList(), handyFassungen())
    }
    @Test fun `auf dem Handy unbemerkt geaendert und auf dem NAS geaendert wird beim naechsten Mal zum Konflikt`() {
        amNas("a.jpg", inhalt(900)); lauf().erfolgreich(); val zeit = File(handy, "a.jpg").lastModified()
        val h = foto("a.jpg", inhalt(900), zeit); val n = inhalt(700); amNas("a.jpg", n, 1_600_000_900_000)
        assertEquals(Meldungsart.BELEGT, lauf().meldungen.single().art); assertContentEquals(h, aufHandy("a.jpg"))
        lauf().erfolgreich(); assertContentEquals(h, aufHandy("a.jpg")); assertContentEquals(n, aufHandy("a (NAS).jpg")); assertContentEquals(n, lies("a.jpg")); assertContentEquals(h, lies("a (Handy).jpg")); ruhe()
    }
    @Test fun `die Vorschau kuendigt vom NAS zum Handy nichts fuer das NAS an`() {
        amNas("a.jpg", inhalt(900)); lauf(Richtung.ZUM_HANDY).erfolgreich(); File(handy, "a.jpg").setLastModified(1_650_000_000_000); amNas("a.jpg", lies("a.jpg"), 1_660_000_000_000)
        val v = Abgleich(Paar(kennung, emptyList(), richtung = Richtung.ZUM_HANDY), OrdnerQuelle(handy), art(), gedaechtnis, klein, handyablage = OrdnerAblage(handy)).vorschau()
        assertEquals(emptyList(), v.uebertragen)
    }
    @Test fun `ein Ordner namens alt kommt dem Aufbewahren nicht in die Quere`() {
        for (i in 0 until 12) { amNas("$i.jpg", inhalt(400_000)) }; lauf().erfolgreich()
        val neu = (0 until 12).associate { i -> "$i.jpg" to inhalt(400_001) } + (0 until 12).associate { i -> "alt/$i.jpg" to inhalt(400_002) }
        neu.forEach { (p, d) -> amNas(p, d, 1_600_000_900_000) }; gedaechtnis.freigegebeneErsetzungen = 12; lauf().erfolgreich(); neu.forEach { (p, d) -> assertContentEquals(d, aufHandy(p)) }
    }
    @Test @DisplayName("[SR-eecc89/AK-qwvz] verfälschtes Byte auf dem Handy")
    fun verfaelscht() {
        val alt = inhalt(4_000); amNas("da.jpg", alt); lauf().erfolgreich(); amNas("da.jpg", inhalt(5_000)); amNas("a.jpg", inhalt(50_000))
        val falsch = object : Handyablage by OrdnerAblage(handy) { override fun teildatei(name: String, fortsetzen: Boolean, voraus: Int): Teildatei { val t = OrdnerAblage(handy).teildatei(name, fortsetzen, voraus); return object : Teildatei by t {
            override fun schreibe(position: Long, puffer: ByteArray, laenge: Int, bestaetigt: (Long) -> Unit) { val b = puffer.copyOf(); if (position == 0L) b[1000] = (b[1000] + 1).toByte(); t.schreibe(position, b, laenge, bestaetigt) } } } }
        val r = lauf(ablage = falsch); assertEquals(Ergebnis.UNVOLLSTAENDIG, r.ergebnis); assertTrue("weicht" in r.grund("a.jpg")); assertTrue("weicht" in r.grund("da.jpg"))
        assertEquals(setOf("da.jpg"), handyDateien()); assertContentEquals(alt, aufHandy("da.jpg")); assertEquals(emptyList(), handyTeile()); lauf().erfolgreich(); assertEquals(setOf("a.jpg", "da.jpg"), handyDateien())
    }
    @Test @DisplayName("[SR-eecc89/AK-rnsk] zu wenig Platz auf dem Handy")
    fun platz() {
        foto("da.jpg"); lauf().erfolgreich(); val neu = foto("neu.jpg"); val vorher = bild(handy); amNas("gross.mp4", inhalt(5_000_000))
        val voll = object : Handyablage by OrdnerAblage(handy) { override fun freierPlatz() = 3_000_000L }
        val r = lauf(ablage = voll); assertEquals(Ergebnis.FEHLGESCHLAGEN, r.ergebnis); assertEquals(Fehlerart.PLATZ_HANDY, r.fehlerart); assertTrue("fehlen 2 MB" in r.text, r.text)
        assertEquals(vorher, bild(handy)); assertContentEquals(neu, lies("neu.jpg"), "gesichert wird trotzdem")
    }
    @Test @DisplayName("[SR-eecc89/AK-rnsk] die Reserve auf dem Handy bleibt frei")
    fun reserve() { amNas("a.jpg", inhalt(1_000)); val r = lauf(takt = ruhig.copy(reserveHandy = Long.MAX_VALUE / 2)); assertEquals(Fehlerart.PLATZ_HANDY, r.fehlerart); assertEquals(emptySet(), handyDateien()) }
    @Test @DisplayName("[SR-eecc89/AK-zpzp] Änderungsdatum bleibt erhalten")
    fun zeit() { val vorEinemJahr = System.currentTimeMillis() - 365L * 24 * 3_600_000; amNas("a.jpg", inhalt(10), vorEinemJahr); lauf(Richtung.ZUM_HANDY).erfolgreich(); assertTrue(zeitGleich(vorEinemJahr, File(handy, "a.jpg").lastModified())) }
    @Test @DisplayName("[SR-eecc89/AK-cfk1] geholtes Foto geht nicht zurück zum NAS")
    fun nichtZurueck() {
        amNas("o/a.jpg", inhalt(7_000)); lauf().erfolgreich(); val r = lauf().erfolgreich(); assertEquals(0, r.dateien); assertEquals(setOf("o/a.jpg"), nasDateien()); ruhe()
        // Auch nicht, wenn das Ordnerpaar danach nur noch sichert.
        assertEquals(0, lauf(Richtung.ZUM_NAS).erfolgreich().dateien)
    }

    private val einzeln = klein.copy(verbindungen = 1)
    /** Beendet den Prozess nacheinander bei jedem Zugriff auf NAS, Handy und Gedächtnis, davor und danach. */
    private fun ueberall(richtung: Richtung, regel: Konfliktregel = Konfliktregel.BEIDE_BEHALTEN, absturz: Boolean = true, vorher: () -> Unit, aendern: () -> Unit, endstand: () -> Unit) {
        var schritt = 0; var nachher = false
        while (true) {
            if (!nachher) schritt++
            vorher(); lauf(richtung).erfolgreich(); val alt = handyDateien().associateWith { aufHandy(it).toList() }; val altNas = nasDateien().associateWith { lies(it).toList() }; aendern()
            val neu = (handyDateien().map { aufHandy(it).toList() } + nasDateien().map { lies(it).toList() }).toSet()
            val s = Stoerung(schritt, absturz, nachher); lauf(richtung, regel, stoerung = s, takt = if (absturz) einzeln else einzeln.copy(wiederverbinden = emptyList()))
            val wo = "Schritt $schritt, nachher $nachher"
            for (p in handyDateien()) assertTrue(aufHandy(p).toList().let { it == alt[p] || it in neu }, "$wo: $p ist auf dem Handy weder alt noch neu")
            for (p in nasDateien()) assertTrue(lies(p).toList().let { it == altNas[p] || it in neu }, "$wo: $p ist auf dem NAS weder alt noch neu")
            assertTrue(handyDateien().containsAll(alt.keys) && nasDateien().containsAll(altNas.keys), "$wo: eine Datei fehlt")
            lauf(richtung, regel).erfolgreich(); try { endstand(); ruhe(richtung, regel) } catch (x: Throwable) { throw AssertionError("$wo: Handy ${handyDateien()} NAS ${nasDateien()} ${x.message}", x) }
            assertEquals(emptyList(), handyTeile(), wo); assertEquals(emptyList(), teile(), wo)
            nas.listFiles()!!.filter { it.name != Namen.ORDNER }.forEach { it.deleteRecursively() }; File(nas, Namen.FASSUNGEN).deleteRecursively(); handy.listFiles()!!.forEach { it.deleteRecursively() }; gedaechtnis.leere()
            if (!s.ausgeloest) { assertTrue(schritt > if (absturz) 10 else 5, "$schritt"); return }
            nachher = !nachher
        }
    }
    @Test @DisplayName("[SR-eecc89/AK-whs7] Prozessende bei jedem Schritt des Holens")
    fun absturzHolen() {
        var a = ByteArray(0); var b = a
        ueberall(Richtung.BEIDE, vorher = { amNas("a.jpg", inhalt(200_000)) }, aendern = { a = inhalt(200_000); b = inhalt(150_000); amNas("a.jpg", a, 1_600_000_900_000); amNas("o/b.jpg", b) }) {
            assertEquals(setOf("a.jpg", "o/b.jpg"), handyDateien()); assertEquals(setOf("a.jpg", "o/b.jpg"), nasDateien()); assertContentEquals(a, aufHandy("a.jpg")); assertContentEquals(b, aufHandy("o/b.jpg"))
        }
    }
    @Test fun `Verbindungsabriss bei jedem Schritt des Holens`() {
        var a = ByteArray(0)
        ueberall(Richtung.ZUM_HANDY, absturz = false, vorher = { amNas("a.jpg", inhalt(200_000)) }, aendern = { a = inhalt(210_000); amNas("a.jpg", a) }) { assertEquals(setOf("a.jpg"), handyDateien()); assertContentEquals(a, aufHandy("a.jpg")) }
    }
    @Test fun `Prozessende bei jedem Schritt eines Konflikts hinterlaesst weder Luecken noch Dubletten`() {
        for (gleichGross in listOf(true, false)) {
            var h = ByteArray(0); var n = h
            ueberall(Richtung.BEIDE, vorher = { foto("a.jpg", inhalt(3_000)) }, aendern = { h = foto("a.jpg", inhalt(4_000), 1_700_000_900_000); n = inhalt(if (gleichGross) 4_000 else 5_000); amNas("a.jpg", n) }) {
                assertEquals(setOf("a.jpg", "a (NAS).jpg"), handyDateien()); assertEquals(setOf("a.jpg", "a (Handy).jpg"), nasDateien())
                assertContentEquals(h, aufHandy("a.jpg")); assertContentEquals(n, aufHandy("a (NAS).jpg")); assertContentEquals(n, lies("a.jpg")); assertContentEquals(h, lies("a (Handy).jpg"))
            }
        }
    }
    @Test fun `Prozessende bei jedem Schritt eines Konflikts mit Gewinner`() {
        for (regel in listOf(Konfliktregel.NAS_GEWINNT, Konfliktregel.HANDY_GEWINNT)) {
            var h = ByteArray(0); var n = h
            ueberall(Richtung.BEIDE, regel, vorher = { foto("a.jpg", inhalt(3_000)) }, aendern = { h = foto("a.jpg", inhalt(4_000)); n = inhalt(5_000); amNas("a.jpg", n) }) {
                val gewinner = if (regel == Konfliktregel.NAS_GEWINNT) n else h; val (verlierer, ablage) = if (regel == Konfliktregel.NAS_GEWINNT) h to handyFassungen() else n to fassungen()
                assertContentEquals(gewinner, lies("a.jpg")); assertContentEquals(gewinner, aufHandy("a.jpg")); assertTrue(ablage.any { it.readBytes().contentEquals(verlierer) }); assertEquals(setOf("a.jpg"), handyDateien()); assertEquals(setOf("a.jpg"), nasDateien())
            }
        }
    }

    private fun konflikt(pfad: String = "o/a.jpg"): Pair<ByteArray, ByteArray> {
        foto(pfad); lauf().erfolgreich(); val h = foto(pfad, inhalt(51_000)); val n = inhalt(52_000); amNas(pfad, n); return h to n
    }
    @Test @DisplayName("[SR-093c09/AK-mb1x] beide Fassungen bleiben auf beiden Seiten bytegleich")
    fun konfliktBeide() {
        val (h, n) = konflikt(); lauf().erfolgreich()
        assertContentEquals(h, aufHandy("o/a.jpg")); assertContentEquals(n, aufHandy("o/a (NAS).jpg")); assertContentEquals(n, lies("o/a.jpg")); assertContentEquals(h, lies("o/a (Handy).jpg")); ruhe()
        // Jede Fassung bleibt mit ihrer Kopie verbunden.
        val h2 = foto("o/a.jpg", inhalt(53_000)); val n2 = inhalt(54_000); amNas("o/a.jpg", n2); val r = lauf().erfolgreich()
        assertEquals(0, r.meldungen.count { it.art == Meldungsart.KONFLIKT }); assertContentEquals(h2, lies("o/a (Handy).jpg")); assertContentEquals(n2, aufHandy("o/a (NAS).jpg")); assertEquals(2, handyDateien().size); assertEquals(2, nasDateien().size); ruhe()
    }
    @Test @DisplayName("[SR-093c09/AK-bbwy] das Protokoll nennt Datei und Behandlung")
    fun konfliktProtokoll() { konflikt(); val m = lauf().meldungen.single { it.art == Meldungsart.KONFLIKT }; assertEquals("o/a.jpg", m.pfad); assertTrue("a (Handy).jpg" in m.grund && "a (NAS).jpg" in m.grund && "beide Fassungen bleiben" in m.grund) }
    @Test @DisplayName("[SR-093c09/AK-g4v9] NAS gewinnt")
    fun konfliktNas() {
        val (h, n) = konflikt(); val r = lauf(regel = Konfliktregel.NAS_GEWINNT).erfolgreich()
        assertContentEquals(n, aufHandy("o/a.jpg")); assertContentEquals(n, lies("o/a.jpg")); assertContentEquals(h, handyFassungen().single().readBytes()); assertTrue("gilt die Fassung vom NAS" in r.meldungen.single { it.art == Meldungsart.KONFLIKT }.grund); ruhe(regel = Konfliktregel.NAS_GEWINNT)
    }
    @Test @DisplayName("[SR-093c09/AK-g4v9] Handy gewinnt")
    fun konfliktHandy() {
        val (h, n) = konflikt(); val r = lauf(regel = Konfliktregel.HANDY_GEWINNT).erfolgreich()
        assertContentEquals(h, aufHandy("o/a.jpg")); assertContentEquals(h, lies("o/a.jpg")); assertContentEquals(n, fassungen().single().readBytes()); assertTrue("gilt die Fassung vom Handy" in r.meldungen.single { it.art == Meldungsart.KONFLIKT }.grund); ruhe(regel = Konfliktregel.HANDY_GEWINNT)
    }
    @Test fun `auf beiden Seiten gleich geaendert ist kein Konflikt`() { foto("a.jpg"); lauf().erfolgreich(); amNas("a.jpg", foto("a.jpg", inhalt(70))); val r = lauf().erfolgreich(); assertEquals(0, r.dateien); assertEquals(0, r.meldungen.size); ruhe() }
    @Test fun `vergebene Namen fuer die zweite Fassung werden uebersprungen`() {
        foto("a (NAS).jpg"); amNas("A (HANDY).jpg", inhalt(33)); lauf().erfolgreich(); val (h, n) = konflikt("a.jpg"); lauf().erfolgreich()
        assertContentEquals(h, lies("a (Handy 2).jpg")); assertContentEquals(n, aufHandy("a (NAS 2).jpg")); ruhe()
    }
    @Test fun `nur in einer Richtung bleibt bei einem Konflikt jede Seite, wie sie ist`() { val (h, n) = konflikt(); val r = lauf(Richtung.ZUM_HANDY); assertEquals(Meldungsart.BELEGT, r.meldungen.single().art); assertContentEquals(h, aufHandy("o/a.jpg")); assertContentEquals(n, lies("o/a.jpg")) }
    @Test @DisplayName("[SR-6539cd/AK-wh1b] unbekannte gleichnamige Dateien bleiben in jeder Richtung, auch wenn eine Seite gewinnen soll")
    fun unbekannt() {
        val h = foto("a.jpg", inhalt(10)); val n = inhalt(11); amNas("a.jpg", n); val g = foto("b.jpg", inhalt(10)); val m = inhalt(10); amNas("b.jpg", m)
        for (richtung in listOf(Richtung.BEIDE, Richtung.ZUM_HANDY)) for (regel in Konfliktregel.entries) { val r = lauf(richtung, regel); assertEquals(2, r.meldungen.count { it.art == Meldungsart.BELEGT }); assertEquals(0, r.dateien) }
        assertContentEquals(h, aufHandy("a.jpg")); assertContentEquals(n, lies("a.jpg")); assertContentEquals(g, aufHandy("b.jpg")); assertContentEquals(m, lies("b.jpg"))
    }

    @Test @DisplayName("[SR-d26e09/AK-bs5b] vorhandene gleiche Dateien werden auch vom NAS her übernommen")
    fun uebernehmen() { for (r in listOf(Richtung.ZUM_HANDY, Richtung.BEIDE)) { gedaechtnis.leere(); repeat(3) { amNas("$it.jpg", foto("$it.jpg")) }; val b = lauf(r).erfolgreich(); assertEquals(0, b.dateien); assertEquals(3, b.uebernommen) } }
    @Test @DisplayName("[SR-2b65de/AK-qk2j] am NAS gelöschtes Foto bleibt auf dem Handy")
    fun nasLoeschen() { for (r in listOf(Richtung.ZUM_HANDY, Richtung.BEIDE)) { val d = inhalt(50); amNas("a.jpg", d); lauf(r).erfolgreich(); File(nas, "a.jpg").delete(); repeat(2) { assertEquals(0, lauf(r).erfolgreich().dateien) }; assertContentEquals(d, aufHandy("a.jpg")); assertEquals(emptySet(), nasDateien()); File(handy, "a.jpg").delete(); gedaechtnis.leere() } }
    @Test @DisplayName("[SR-97cc5f/AK-b091] Versatz der Zeiten am NAS überträgt nichts")
    fun stunde() { repeat(8) { amNas("$it.jpg", inhalt(99)) }; lauf().erfolgreich(); nas.listFiles()!!.filter { it.isFile }.forEach { it.setLastModified(it.lastModified() + 3_600_000) }; assertEquals(0, lauf().erfolgreich().dateien); assertEquals(0, lauf(Richtung.ZUM_HANDY).erfolgreich().dateien); ruhe() }
    @Test @DisplayName("[SR-fe5522/AK-f28c] auch auf dem Handy wird ohne Bestätigung nicht massenhaft ersetzt")
    fun masse() {
        repeat(40) { amNas("$it.jpg", inhalt(20)) }; lauf().erfolgreich(); val vorher = bild(handy); repeat(4) { amNas("$it.jpg", inhalt(21)) }; foto("20.jpg", inhalt(22)); val mitFoto = bild(handy)
        val r = lauf(); assertEquals(5, r.ersetzenOffen); assertEquals(Ergebnis.ERSETZEN_OFFEN, r.ergebnis); assertEquals(mitFoto, bild(handy)); assertEquals(vorher.size, mitFoto.size)
        gedaechtnis.freigegebeneErsetzungen = 5; assertEquals(5, lauf().erfolgreich().dateien); assertEquals(0, gedaechtnis.freigegebeneErsetzungen); ruhe()
    }
    @Test @DisplayName("[SR-768cfc/AK-z7pd] leere Datei vom NAS ersetzt keine mit Inhalt")
    fun leer() { val d = inhalt(40); amNas("a.jpg", d); lauf().erfolgreich(); amNas("a.jpg", ByteArray(0)); val r = lauf(); assertContentEquals(d, aufHandy("a.jpg")); assertTrue("leer" in r.grund("a.jpg")) }
    @Test @DisplayName("[SR-6f6522/AK-vq4h] die Vorschau nennt beide Richtungen und ändert nichts")
    fun vorschau() {
        amNas("n.jpg", inhalt(30)); amNas("m.jpg", inhalt(40)); foto("h.jpg", inhalt(50)); amNas("da.jpg", foto("da.jpg")); val vorher = bild(handy) to bild(nas)
        fun v(r: Richtung) = Abgleich(Paar(kennung, bestaetigt = false, richtung = r), OrdnerQuelle(handy), art(), gedaechtnis, klein, handyablage = OrdnerAblage(handy)).vorschau()
        v(Richtung.BEIDE).let { assertEquals(listOf("h.jpg"), it.uebertragen.map { e -> e.pfad }); assertEquals(setOf("n.jpg", "m.jpg"), it.holen.map { e -> e.pfad }.toSet()); assertEquals(70, it.bytesHolen); assertEquals(listOf("da.jpg"), it.uebernehmen) }
        v(Richtung.ZUM_HANDY).let { assertEquals(0, it.uebertragen.size); assertEquals(2, it.holen.size) }; v(Richtung.ZUM_NAS).let { assertEquals(1, it.uebertragen.size); assertEquals(0, it.holen.size) }
        assertEquals(vorher, bild(handy) to bild(nas))
    }
    @Test @DisplayName("[SR-7a1217/AK-v6hm] Filter gelten auch vom NAS her")
    fun filter() { amNas("a.jpg", inhalt(5)); amNas("b.txt", inhalt(5)); amNas("A/c.jpg", inhalt(5)); lauf(filter = listOf(Filter(Filterart.ENDUNG, "jpg", false), Filter(Filterart.ORDNER, "a", true))).erfolgreich(); assertEquals(setOf("a.jpg"), handyDateien()) }
    @Test fun `Beiwerk, Verborgenes und Papierkoerbe kommen nicht aufs Handy`() {
        for (p in listOf("Thumbs.db", ".nomedia", "o/.DS_Store", ".verborgen/a.jpg", ".trashed-1-a.jpg", "b.mp4.part", "@eaDir/a.jpg", "#recycle/a.jpg", "gut.jpg")) amNas(p, inhalt(5)); lauf().erfolgreich(); assertEquals(setOf("gut.jpg"), handyDateien())
    }
    @Test fun `Ordner in anderer Schreibweise werden auf dem Handy nicht doppelt angelegt`() { foto("wandern/a.jpg"); val d = inhalt(60); amNas("Wandern/b.jpg", d); lauf().erfolgreich(); assertEquals(setOf("wandern/a.jpg", "wandern/b.jpg"), handyDateien()); assertContentEquals(d, aufHandy("wandern/b.jpg")); ruhe() }
    @Test fun `Foto im Papierkorb des Handys verhindert nur das eigene Zurueckkommen`() {
        foto("a.jpg"); amNas("b.jpg", inhalt(70)); lauf().erfolgreich(); val q = object : OrdnerQuelle(handy) { override fun liste(stopp: () -> Boolean) = super.liste(stopp).let { Auflistung(it.dateien, setOf("a.jpg")) } }
        amNas("c.jpg", inhalt(70)); assertEquals(1, lauf(quelle = q).erfolgreich().geholt); assertEquals(setOf("a.jpg", "b.jpg", "c.jpg"), handyDateien())
    }
    @Test fun `eine inzwischen aufgetauchte Datei auf dem Handy wird nicht ueberschrieben`() {
        amNas("a.jpg", inhalt(90)); val d = inhalt(91)
        val ablage = object : Handyablage by OrdnerAblage(handy) { override fun ordner(pfad: String): String { File(handy, "a.jpg").writeBytes(d); return OrdnerAblage(handy).ordner(pfad) } }
        val r = lauf(ablage = ablage); assertEquals(Meldungsart.BELEGT, r.meldungen.single().art); assertContentEquals(d, aufHandy("a.jpg")); assertEquals(emptyList(), handyTeile())
    }
    @Test fun `Aenderung am NAS waehrend des Holens`() {
        amNas("a.jpg", inhalt(3_000_000)); var einmal = true
        val r = lauf { if (it.bytes > 0 && einmal) { einmal = false; amNas("a.jpg", inhalt(3_000_000), 1_600_000_900_000) } }
        assertEquals(emptySet(), handyDateien()); assertEquals(Ergebnis.UNVOLLSTAENDIG, r.ergebnis); assertEquals(emptyList(), handyTeile()); lauf().erfolgreich()
    }
    @Test fun `ein Abbruch des Nutzers beim Holen laesst nichts Halbes zurueck`() {
        amNas("v.mp4", inhalt(12_000_000)); var halt = false
        assertEquals(Ergebnis.ABGEBROCHEN, lauf(stopp = { halt }) { if (it.bytes > 2_000_000) halt = true }.ergebnis); assertEquals(emptySet(), handyDateien()); assertEquals(emptyList(), handyTeile()); lauf().erfolgreich()
    }
    @Test fun `auch der schnelle Abgleich sieht Neues auf dem NAS`() { val q = ZaehlendeQuelle(handy); foto("a.jpg"); lauf(quelle = q).erfolgreich(); amNas("b.jpg", inhalt(5)); val r = lauf(quelle = q, voll = false).erfolgreich(); assertEquals(1, r.geholt); assertTrue(r.vollstaendigGeprueft) }
    @Test fun `der Fortschritt trennt die Richtungen je Ordner`() {
        foto("A/1.jpg"); amNas("A/2.jpg", inhalt(9)); amNas("B/3.jpg", inhalt(9)); val f = java.util.concurrent.ConcurrentLinkedQueue<Fortschritt>(); lauf { f += it }.erfolgreich()
        assertEquals(setOf(Ordnerstand("A", 2, 1, 1), Ordnerstand("B", 1, 0, 1)), f.first { it.phase == Phase.UEBERTRAGEN }.ordner.toSet()); assertTrue(f.last().ordner.all { it.offen == 0 && it.holen == 0 && it.fertig == it.gesamt })
    }
    @Test fun `schwierige Namen kommen auch aufs Handy`() { val namen = listOf("Ümläut ß 漢字 🎉.jpg", "100%.jpg", "-rf.jpg", "#1 @home.jpg", "ohne-endung"); namen.forEach { amNas(it, inhalt(20)) }; lauf().erfolgreich(); assertEquals(namen.toSortedSet(), handyDateien()); ruhe() }
    @Test fun `ohne Zugang zum Ablegen auf dem Handy beginnt nichts`() { amNas("a.jpg", inhalt(5)); foto("b.jpg"); assertEquals(Fehlerart.HANDY_SCHREIBEN, abgleich(paar = Paar(kennung, richtung = Richtung.BEIDE)).fehlerart); assertEquals(setOf("a.jpg"), nasDateien()) }
}
