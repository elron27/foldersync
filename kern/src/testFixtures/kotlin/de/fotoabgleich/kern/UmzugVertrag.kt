package de.fotoabgleich.kern

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Was gilt, wenn Dateien auf dem NAS verschoben oder umbenannt werden. Jede Verbindungsart führt dieselben Testfälle aus. */
abstract class UmzugVertrag : VertragBasis() {
    private val klein = ruhig.copy(reserveHandy = 0)
    private val neueZeit = 1_650_000_000_000L
    private val zumHandy = listOf(Richtung.ZUM_HANDY, Richtung.BEIDE)
    private fun lauf(richtung: Richtung = Richtung.BEIDE, loeschen: Boolean = false, stoerung: Stoerung? = null, filter: List<Filter> = emptyList(), art: Verbindungsart = art(), takt: Takt = klein, ablage: Handyablage = OrdnerAblage(handy)) =
        abgleich(paar = Paar(kennung, filter, richtung = richtung, loeschen = loeschen), stoerung = stoerung, takt = takt, ablage = ablage.takeIf { richtung.runter }, art = art)

    private fun handyDateien() = handy.walkTopDown().onEnter { it.name != Namen.ORDNER }.filter { it.isFile }.map { it.relativeTo(handy).path }.toSortedSet()
    private fun aufHandy(pfad: String) = File(handy, pfad).readBytes()
    private fun handyKorb() = File(handy, Namen.PAPIERKORB).walkTopDown().filter { it.isFile }.toList()
    private fun verschiebe(von: String, nach: String, seite: File = nas) { File(seite, nach).parentFile.mkdirs(); assertTrue(File(seite, von).renameTo(File(seite, nach)), "$von nach $nach") }
    private fun ruhe(richtung: Richtung = Richtung.BEIDE, loeschen: Boolean = false) { val vorher = bild(handy) to bild(nas); val r = lauf(richtung, loeschen).erfolgreich(); assertEquals(0, r.dateien + r.geloescht + r.verschoben + r.uebernommen, "${r.meldungen}"); assertEquals(vorher, bild(handy) to bild(nas)) }
    private fun neuAnfangen() { for (o in listOf(handy, nas)) o.listFiles()!!.filter { it.name != Namen.ORDNER }.forEach { it.deleteRecursively() }; File(nas, Namen.PAPIERKORB).deleteRecursively(); File(handy, Namen.ORDNER).deleteRecursively(); gedaechtnis.leere() }

    @Test @DisplayName("[SR-36c78f/AK-t9gs] auf dem NAS verschobenes Foto zieht auf dem Handy mit um")
    fun verschoben() {
        for (richtung in zumHandy) for (loeschen in listOf(false, true)) {
            val d = inhalt(90_000); amNas("Wandern/a ä.jpg", d); amNas("Wandern/b.jpg", inhalt(70_000)); lauf(richtung, loeschen).erfolgreich(); verschiebe("Wandern/a ä.jpg", "Events/Fest/a ä.jpg")
            val r = lauf(richtung, loeschen).erfolgreich(); assertEquals(listOf(1, 0, 0), listOf(r.verschoben, r.dateien, r.geloescht))
            assertEquals(setOf("Events/Fest/a ä.jpg", "Wandern/b.jpg"), handyDateien()); assertEquals(handyDateien(), nasDateien()); assertContentEquals(d, aufHandy("Events/Fest/a ä.jpg"))
            ruhe(richtung, loeschen)
            // Zurück an den alten Platz geht es genauso, und der leere Ordner verschwindet.
            verschiebe("Events/Fest/a ä.jpg", "Wandern/a ä.jpg"); File(nas, "Events").deleteRecursively(); assertEquals(1, lauf(richtung, loeschen).erfolgreich().verschoben); assertEquals(setOf("Wandern/a ä.jpg", "Wandern/b.jpg"), handyDateien()); assertFalse(File(handy, "Events").exists()); ruhe(richtung, loeschen); neuAnfangen()
        }
    }
    @Test @DisplayName("[SR-36c78f/AK-bn1t] ein auf dem NAS umbenannter Ordner heißt auch auf dem Handy neu, ohne Nachfrage und ohne Papierkorb")
    fun ordner() {
        for (loeschen in listOf(true, false)) {
            val alle = (1..30).associate { "$it.jpg" to inhalt(200 + it % 3) }; alle.forEach { (n, d) -> amNas("alt/$n", d) }; lauf(loeschen = loeschen).erfolgreich(); assertTrue(File(nas, "alt").renameTo(File(nas, "neu")))
            val r = lauf(loeschen = loeschen).erfolgreich(); assertEquals(listOf(30, 0, 0), listOf(r.verschoben, r.dateien, r.geloescht)); assertEquals(0, handyKorb().size); assertFalse(File(handy, "alt").exists())
            assertEquals(alle.keys.map { "neu/$it" }.toSet(), handyDateien().toSet()); alle.forEach { (n, d) -> assertContentEquals(d, aufHandy("neu/$n")) }; ruhe(loeschen = loeschen); neuAnfangen()
        }
    }
    @Test @DisplayName("[SR-36c78f/AK-ryr5] ein neues Foto gleicher Größe mit anderem Inhalt gilt nicht als verschoben")
    fun andererInhalt() {
        for (richtung in zumHandy) {
            val alt = inhalt(5_000); val neu = inhalt(5_000); amNas("o/a.jpg", alt); amNas("x.jpg", inhalt(10)); lauf(richtung).erfolgreich(); assertTrue(File(nas, "o/a.jpg").delete()); amNas("p/a.jpg", neu)
            val r = lauf(richtung).erfolgreich(); assertEquals(0 to 1, r.verschoben to r.geholt); assertContentEquals(alt, aufHandy("o/a.jpg")); assertContentEquals(neu, aufHandy("p/a.jpg")); assertEquals(listOf("o/a.jpg"), r.meldungen.filter { it.art == Meldungsart.FEHLT_AM_NAS }.map { it.pfad }.takeIf { richtung.hoch } ?: listOf("o/a.jpg")); neuAnfangen()
        }
    }
    @Test @DisplayName("[SR-36c78f/AK-sb3j] eine Kopie auf dem NAS kommt auf dem Handy dazu")
    fun kopiert() {
        val d = inhalt(5_000); amNas("o/a.jpg", d); lauf().erfolgreich(); amNas("p/a.jpg", d); val r = lauf().erfolgreich(); assertEquals(0 to 1, r.verschoben to r.geholt); assertContentEquals(d, aufHandy("o/a.jpg")); assertContentEquals(d, aufHandy("p/a.jpg")); ruhe()
        // Eine der beiden verschwindet, die andere zieht um: Nur eine kann umziehen.
        assertTrue(File(nas, "o/a.jpg").delete()); verschiebe("p/a.jpg", "q/a.jpg"); val s = lauf().erfolgreich(); assertEquals(1 to 0, s.verschoben to s.dateien); assertContentEquals(d, aufHandy("q/a.jpg")); assertEquals(2, handyDateien().size); ruhe()
    }
    @Test @DisplayName("[SR-36c78f/AK-nh13] vom Handy zum NAS bleibt auf dem Handy alles an seinem Platz")
    fun nurZumNas() { val d = foto("o/a.jpg"); lauf(Richtung.ZUM_NAS).erfolgreich(); val vorher = bild(handy); verschiebe("o/a.jpg", "p/a.jpg"); val r = lauf(Richtung.ZUM_NAS).erfolgreich(); assertEquals(0, r.verschoben + r.dateien); assertEquals(vorher, bild(handy)); assertContentEquals(d, lies("p/a.jpg")) }
    @Test @DisplayName("[SR-36c78f/AK-zb9v] liegt am neuen Platz auf dem Handy eine andere Datei, bleiben beide")
    fun belegt() {
        for (richtung in zumHandy) for (loeschen in listOf(false, true)) {
            val d = inhalt(5_000); amNas("o/a.jpg", d); for (i in 1..3) amNas("$i.jpg", inhalt(60 + i)); lauf(richtung, loeschen).erfolgreich(); verschiebe("o/a.jpg", "p/a.jpg"); val andere = foto("p/a.jpg", inhalt(4_000))
            repeat(2) { assertEquals(0, lauf(richtung, loeschen).let { it.verschoben + it.geloescht + it.dateien }) }; assertContentEquals(d, aufHandy("o/a.jpg")); assertContentEquals(andere, aufHandy("p/a.jpg")); assertContentEquals(d, lies("p/a.jpg")); assertEquals(0, handyKorb().size)
            // Ist der Platz frei, zieht das Foto um.
            assertTrue(File(handy, "p/a.jpg").delete()); assertEquals(1, lauf(richtung, loeschen).erfolgreich().verschoben); assertContentEquals(d, aufHandy("p/a.jpg")); assertFalse(File(handy, "o/a.jpg").exists()); ruhe(richtung, loeschen); neuAnfangen()
        }
    }
    @Test @DisplayName("[SR-36c78f/AK-bddc] nach einem Abbruch an jeder Stelle liegt das Foto am neuen Platz")
    fun abbruch() {
        for (loeschen in listOf(false, true)) for (absturz in listOf(true, false)) for (nachher in listOf(true, false)) {
            var stelle = 1
            while (true) {
                val a = inhalt(300); val b = inhalt(300); amNas("o/a.jpg", a); amNas("o/b.jpg", b); for (i in 1..3) amNas("x$i.jpg", inhalt(10 + i)); lauf(loeschen = loeschen).erfolgreich(); assertTrue(File(nas, "o").renameTo(File(nas, "p")))
                val s = Stoerung(stelle++, absturz, nachher); lauf(loeschen = loeschen, stoerung = s); val fertig = !s.ausgeloest; val wo = "Stelle $stelle, $loeschen, $absturz, $nachher"
                lauf(loeschen = loeschen).erfolgreich(); val soll = setOf("p/a.jpg", "p/b.jpg", "x1.jpg", "x2.jpg", "x3.jpg"); assertEquals(soll, handyDateien(), wo); assertEquals(soll, nasDateien(), wo); assertEquals(0, handyKorb().size, wo)
                assertContentEquals(a, aufHandy("p/a.jpg"), wo); assertContentEquals(b, aufHandy("p/b.jpg"), wo); assertContentEquals(a, lies("p/a.jpg"), wo); ruhe(loeschen = loeschen); neuAnfangen()
                if (fertig) break
            }
        }
    }
    @Test @DisplayName("[SR-36c78f/AK-k4n0] das Protokoll nennt den neuen und den bisherigen Platz")
    fun protokoll() { amNas("o/a.jpg", inhalt(50)); amNas("b.jpg", inhalt(60)); lauf().erfolgreich(); verschiebe("o/a.jpg", "p/neu.jpg"); assertEquals(listOf(Meldung("p/neu.jpg", Meldungsart.HANDY_VERSCHOBEN, "Vorher: o/a.jpg")), lauf().erfolgreich().meldungen) }

    @Test fun `auch mit neuer Zeit auf dem NAS und nach einem Lauf, in dem es fehlte, erkennt die App das Foto`() {
        for (richtung in zumHandy) {
            val d = inhalt(5_000); amNas("o/a.jpg", d); amNas("b.jpg", inhalt(60)); lauf(richtung).erfolgreich(); assertTrue(File(nas, "o/a.jpg").delete()); assertEquals(0, lauf(richtung).erfolgreich().verschoben); amNas("p/a.jpg", d, neueZeit)
            val r = lauf(richtung).erfolgreich(); assertEquals(1 to 0, r.verschoben to r.dateien); assertEquals(setOf("b.jpg", "p/a.jpg"), handyDateien()); ruhe(richtung); neuAnfangen()
        }
    }
    @Test fun `ein auf dem Handy geaendertes Foto bleibt dort liegen`() {
        for (richtung in zumHandy) for (groesse in listOf(5_000, 6_000)) {
            val d = inhalt(5_000); amNas("o/a.jpg", d); amNas("b.jpg", inhalt(60)); lauf(richtung).erfolgreich(); verschiebe("o/a.jpg", "p/a.jpg"); val neu = foto("o/a.jpg", inhalt(groesse), neueZeit)
            assertEquals(0, lauf(richtung).erfolgreich().verschoben); assertContentEquals(neu, aufHandy("o/a.jpg")); assertContentEquals(d, aufHandy("p/a.jpg")); ruhe(richtung); neuAnfangen()
        }
    }
    @Test fun `ein auf dem Handy nur angefasstes Foto zieht mit um`() { for (richtung in zumHandy) { amNas("o/a.jpg", inhalt(5_000)); lauf(richtung).erfolgreich(); verschiebe("o/a.jpg", "p/a.jpg"); File(handy, "o/a.jpg").setLastModified(neueZeit); assertEquals(1, lauf(richtung).erfolgreich().verschoben); assertEquals(setOf("p/a.jpg"), handyDateien()); ruhe(richtung); neuAnfangen() } }
    @Test fun `auf dem Handy geloescht und auf dem NAS verschoben kommt nicht als Umzug zurueck`() { amNas("o/a.jpg", inhalt(500)); amNas("b.jpg", inhalt(60)); lauf().erfolgreich(); assertTrue(File(handy, "o/a.jpg").delete()); verschiebe("o/a.jpg", "p/a.jpg"); assertEquals(0, lauf().erfolgreich().verschoben) }
    @Test fun `gleiche Inhalte ziehen nach ihrem Namen um`() {
        val d = inhalt(500); val n = listOf("1.jpg", "2.jpg", "3.jpg"); n.forEach { amNas("o/$it", d) }; lauf().erfolgreich(); n.forEach { File(handy, "o/$it").setLastModified(1_600_000_000_000) }; assertTrue(File(nas, "o").renameTo(File(nas, "p"))); val r = lauf(takt = klein.copy(verbindungen = 1)).erfolgreich()
        assertEquals(n.map { "p/$it" to "Vorher: o/$it" }.toSet(), r.meldungen.map { it.pfad to it.grund }.toSet())
    }
    @Test fun `leere Dateien ziehen nicht um`() { amNas("o/a.jpg", ByteArray(0)); amNas("b.jpg", inhalt(60)); lauf().erfolgreich(); verschiebe("o/a.jpg", "p/a.jpg"); assertEquals(0, lauf().erfolgreich().verschoben); assertEquals(setOf("b.jpg", "o/a.jpg", "p/a.jpg"), handyDateien()) }
    @Test fun `ein Ordner mit anderem Inhalt bleibt auf dem Handy, und ein vorhandener wird in seiner Schreibweise benutzt`() {
        amNas("o/a.jpg", inhalt(500)); amNas("b.jpg", inhalt(60)); lauf(Richtung.ZUM_HANDY).erfolgreich(); foto("o/eigenes.jpg"); foto("wandern/c.jpg"); verschiebe("o/a.jpg", "Wandern/a.jpg"); File(nas, "o").delete()
        assertEquals(1, lauf(Richtung.ZUM_HANDY).erfolgreich().verschoben); assertEquals(setOf("b.jpg", "o/eigenes.jpg", "wandern/a.jpg", "wandern/c.jpg"), handyDateien()); ruhe(Richtung.ZUM_HANDY)
    }
    @Test fun `an einen ausgeschlossenen Platz verschoben bleibt das Foto auf dem Handy, wo es ist`() { amNas("o/a.jpg", inhalt(500)); amNas("b.jpg", inhalt(60)); lauf().erfolgreich(); verschiebe("o/a.jpg", "privat/a.jpg"); val r = lauf(filter = listOf(Filter(Filterart.ORDNER, "privat", true))).erfolgreich(); assertEquals(0, r.verschoben + r.dateien); assertEquals(setOf("b.jpg", "o/a.jpg"), handyDateien()) }
    @Test fun `taucht das Foto am alten Platz wieder auf, ist das neue nur eine Kopie`() {
        val d = inhalt(500); amNas("o/a.jpg", d); amNas("b.jpg", inhalt(60)); lauf().erfolgreich(); verschiebe("o/a.jpg", "p/a.jpg"); val echt = art()
        val r = lauf(art = { val z = echt.verbinde(); object : Ziel by z { override fun liste(stopp: () -> Boolean) = z.liste(stopp).also { amNas("o/a.jpg", d) } } }).erfolgreich(); assertEquals(0 to 1, r.verschoben to r.geholt); assertEquals(setOf("b.jpg", "o/a.jpg", "p/a.jpg"), handyDateien()); ruhe()
    }
    @Test fun `laesst sich das Foto auf dem Handy nicht verschieben, kommt es vom NAS`() {
        for (loeschen in listOf(false, true)) {
            val d = inhalt(500); amNas("o/a.jpg", d); for (i in 1..3) amNas("$i.jpg", inhalt(60 + i)); lauf(loeschen = loeschen).erfolgreich(); verschiebe("o/a.jpg", "p/a.jpg"); val echt = OrdnerAblage(handy)
            val r = lauf(loeschen = loeschen, ablage = object : Handyablage by echt { override fun verschiebe(datei: Eintrag, ziel: String): Boolean = throw Fehler(Fehlerart.DATEI) }).erfolgreich()
            assertEquals(listOf(0, 1, if (loeschen) 1 else 0), listOf(r.verschoben, r.geholt, r.geloescht)); assertContentEquals(d, aufHandy("p/a.jpg")); ruhe(loeschen = loeschen); neuAnfangen()
        }
    }
    @Test fun `kommt es weder durch Umziehen noch durch Holen an, bleibt es mit eingeschaltetem Loeschen am alten Platz`() {
        val d = inhalt(500); amNas("o/a.jpg", d); for (i in 1..3) amNas("$i.jpg", inhalt(60 + i)); lauf(loeschen = true).erfolgreich(); verschiebe("o/a.jpg", "p/a.jpg"); val echt = OrdnerAblage(handy)
        val r = lauf(loeschen = true, ablage = object : Handyablage by echt { override fun ordner(pfad: String): String = if (pfad == "p") throw Fehler(Fehlerart.DATEI) else echt.ordner(pfad) })
        assertEquals(listOf(0, 0, 0), listOf(r.verschoben, r.geholt, r.geloescht)); assertContentEquals(d, aufHandy("o/a.jpg")); assertEquals(0, handyKorb().size)
        assertEquals(1, lauf(loeschen = true).erfolgreich().verschoben); ruhe(loeschen = true)
    }
    @Test fun `ein neues Foto am alten Platz auf dem NAS kommt aufs Handy, auch wenn das bisherige dort gerade geloescht wurde`() {
        amNas("o/a.jpg", inhalt(500)); for (i in 1..3) amNas("$i.jpg", inhalt(60 + i)); lauf(loeschen = true).erfolgreich(); verschiebe("o/a.jpg", "p/a.jpg"); foto("p/a.jpg", inhalt(4_000)); lauf(loeschen = true)
        val neu = inhalt(700); amNas("o/a.jpg", neu); assertTrue(File(handy, "o/a.jpg").delete()); assertEquals(1, lauf(loeschen = true).geholt); assertContentEquals(neu, aufHandy("o/a.jpg")); assertEquals(0, lauf(loeschen = true).let { it.dateien + it.geloescht + it.verschoben })
    }
    @Test fun `ueber ein auf dem Handy geaendertes Foto verschoben bleibt es auf dem Handy, wo es ist`() {
        val d = inhalt(500); amNas("o/a.jpg", d, neueZeit); amNas("p/a.jpg", inhalt(600)); for (i in 1..3) amNas("$i.jpg", inhalt(60 + i)); lauf(Richtung.ZUM_HANDY, loeschen = true).erfolgreich()
        val eigenes = foto("p/a.jpg", inhalt(900)); assertTrue(File(nas, "p/a.jpg").delete()); verschiebe("o/a.jpg", "p/a.jpg")
        repeat(2) { assertEquals(0, lauf(Richtung.ZUM_HANDY, loeschen = true).let { it.geloescht + it.dateien + it.verschoben }) }; assertContentEquals(d, aufHandy("o/a.jpg")); assertContentEquals(eigenes, aufHandy("p/a.jpg")); assertEquals(0, handyKorb().size)
    }
    @Test fun `verschoben wird nur genau die erwartete Datei, nie auf einen belegten Namen und nie im Ordner der App`() {
        foto("a.jpg"); foto("b.jpg"); val o = OrdnerAblage(handy); val e = Eintrag("a.jpg", 50_000, 1_700_000_000_000)
        assertFalse(o.verschiebe(e.copy(groesse = 1), "c.jpg")); assertFalse(o.verschiebe(e.copy(zeit = 5), "c.jpg")); assertFalse(o.verschiebe(e.copy(pfad = "fehlt.jpg"), "c.jpg")); assertEquals(Fehlerart.NAME_BELEGT, assertFailsWith<Fehler> { o.verschiebe(e, "b.jpg") }.art)
        for (p in listOf("", "../a.jpg", "o/../a.jpg", Namen.MARKER)) { assertFailsWith<IllegalArgumentException> { o.verschiebe(e, p) }; assertFailsWith<IllegalArgumentException> { o.verschiebe(e.copy(pfad = p), "c.jpg") } }
        assertEquals(setOf("a.jpg", "b.jpg"), handyDateien()); assertTrue(o.verschiebe(e, "c.jpg")); assertEquals(1_700_000_000_000, File(handy, "c.jpg").lastModified())
    }
}
