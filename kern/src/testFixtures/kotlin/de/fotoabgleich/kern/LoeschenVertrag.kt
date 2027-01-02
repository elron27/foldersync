package de.fotoabgleich.kern

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Was gilt, wenn das Übertragen von Löschungen eingeschaltet ist. Jede Verbindungsart führt dieselben Testfälle aus. */
abstract class LoeschenVertrag : VertragBasis() {
    private val klein = ruhig.copy(reserveHandy = 0)
    private var jetzt = 1_800_000_000_000L
    private fun lauf(
        richtung: Richtung = Richtung.BEIDE, loeschen: Boolean = true, filter: List<Filter> = emptyList(), stoerung: Stoerung? = null, quelle: Quelle = OrdnerQuelle(handy), art: Verbindungsart = art(), voll: Boolean = true,
    ) = abgleich(voll, paar = Paar(kennung, filter, richtung = richtung, loeschen = loeschen), stoerung = stoerung, takt = klein, ablage = if (richtung.runter) OrdnerAblage(handy) else null, quelle = quelle, art = art, uhr = { jetzt })
    /** Gleicht ab, bis das Löschen scharf ist. */
    private fun bereit(richtung: Richtung = Richtung.BEIDE) { lauf(richtung).erfolgreich(); assertTrue(gedaechtnis.loeschenBereit) }

    private fun korb(seite: File) = File(seite, Namen.PAPIERKORB).walkTopDown().filter { it.isFile }.associate { Abgleich.urspruenglich(it.relativeTo(seite).path) to it.readBytes().toList() }
    private fun handyDateien() = handy.walkTopDown().onEnter { it.name != Namen.ORDNER }.filter { it.isFile }.map { it.relativeTo(handy).path }.toSortedSet()
    private fun weg(seite: File, pfad: String) = assertTrue(File(seite, pfad).delete(), pfad)
    private fun viele(n: Int, ordner: String = "o") = (1..n).associate { "$ordner/$it.jpg".let { p -> p to foto(p, inhalt(200 + it)) } }
    private fun stimmeZu(r: Bericht) { gedaechtnis.freigegebeneLoeschungen = r.meldungen.filter { it.art == Meldungsart.LOESCHEN_WARTET }.map { it.pfad }.toSet() }
    private val zumNas = listOf(Richtung.ZUM_NAS, Richtung.BEIDE)
    private val zumHandy = listOf(Richtung.ZUM_HANDY, Richtung.BEIDE)
    private fun neuAnfangen() { for (o in listOf(handy, nas)) o.listFiles()!!.filter { it.name != Namen.ORDNER }.forEach { it.deleteRecursively() }; File(nas, Namen.PAPIERKORB).deleteRecursively(); File(handy, Namen.ORDNER).deleteRecursively(); gedaechtnis.leere() }

    @Test @DisplayName("[SR-b47113/AK-fg2g] auf dem Handy gelöschtes Foto liegt auf dem NAS im Papierkorb")
    fun vomHandy() {
        for (richtung in zumNas) {
            val d = foto("Wandern/a ä.jpg"); foto("Wandern/b.jpg"); bereit(richtung); weg(handy, "Wandern/a ä.jpg")
            val r = lauf(richtung).erfolgreich(); assertEquals(mapOf("Wandern/a ä.jpg" to d.toList()), korb(nas)); assertEquals(setOf("Wandern/b.jpg"), nasDateien()); assertEquals(setOf("Wandern/b.jpg"), handyDateien())
            assertEquals(1, r.geloescht); assertEquals(0, r.dateien); assertEquals(Meldungsart.NAS_PAPIERKORB, r.meldungen.single().art)
            assertEquals(listOf("Wandern/b.jpg"), gedaechtnis.staende().map { it.pfad }); assertEquals(0, lauf(richtung).erfolgreich().geloescht); neuAnfangen()
        }
    }
    @Test @DisplayName("[SR-b47113/AK-wfsn] auf dem NAS gelöschtes Foto liegt auf dem Handy im Papierkorb")
    fun vomNas() {
        for (richtung in zumHandy) {
            val d = inhalt(900); amNas("o/a.jpg", d); amNas("o/b.jpg", inhalt(800)); bereit(richtung); weg(nas, "o/a.jpg")
            val r = lauf(richtung).erfolgreich(); assertEquals(mapOf("o/a.jpg" to d.toList()), korb(handy)); assertEquals(setOf("o/b.jpg"), handyDateien()); assertEquals(setOf("o/b.jpg"), nasDateien())
            assertEquals(1, r.geloescht); assertEquals(Meldungsart.HANDY_PAPIERKORB, r.meldungen.single().art); assertEquals(0, lauf(richtung).erfolgreich().let { it.geloescht + it.dateien }); neuAnfangen()
        }
    }
    @Test @DisplayName("[SR-b47113/AK-d9pv] vor dem Einschalten Gelöschtes bleibt auf der anderen Seite")
    fun vorDemEinschalten() {
        for (richtung in Richtung.entries) {
            // Zweimal vor einem Abgleich ohne den Schalter gelöscht, zweimal erst danach.
            for (n in listOf("h1", "h2", "n1", "n2", "x")) { val d = foto("$n.jpg"); amNas("$n.jpg", d, 1_700_000_000_000) }; lauf(richtung, loeschen = false).erfolgreich()
            weg(handy, "h1.jpg"); weg(nas, "n1.jpg"); lauf(richtung, loeschen = false).erfolgreich(); weg(handy, "h2.jpg"); weg(nas, "n2.jpg")
            repeat(3) { assertEquals(0, lauf(richtung).erfolgreich().let { it.geloescht + it.dateien }) }
            assertEquals(setOf("h1.jpg", "h2.jpg", "x.jpg"), nasDateien(), "$richtung"); assertEquals(setOf("n1.jpg", "n2.jpg", "x.jpg"), handyDateien(), "$richtung"); neuAnfangen()
        }
    }
    @Test @DisplayName("[SR-b47113/AK-zs4m] eine auf der anderen Seite geänderte Datei bleibt")
    fun geaendertBleibt() {
        for (richtung in Richtung.entries) {
            for (n in listOf("h.jpg", "hz.jpg", "n.jpg", "x.jpg")) { val d = foto(n); amNas(n, d, 1_700_000_000_000) }; bereit(richtung)
            val nasNeu = inhalt(700); val handyNeu = inhalt(600)
            weg(handy, "h.jpg"); amNas("h.jpg", nasNeu, 1_750_000_000_000); weg(handy, "hz.jpg"); File(nas, "hz.jpg").setLastModified(1_750_000_000_000); weg(nas, "n.jpg"); foto("n.jpg", handyNeu, 1_750_000_000_000)
            repeat(2) { assertEquals(0, lauf(richtung).erfolgreich().geloescht, "$richtung") }
            assertContentEquals(nasNeu, lies("h.jpg")); assertTrue(File(nas, "hz.jpg").exists()); assertContentEquals(handyNeu, File(handy, "n.jpg").readBytes()); if (richtung.hoch) assertContentEquals(handyNeu, lies("n.jpg")); neuAnfangen()
        }
    }
    @Test @DisplayName("[SR-b47113/AK-rq0c] ein leer gewordener Unterordner verschwindet mit")
    fun leereOrdner() {
        foto("Reise/Alpen/a.jpg"); foto("Reise/Alpen/b.jpg"); foto("x.jpg"); foto("Voll/c.jpg"); bereit(); amNas("Voll/fremd.part", inhalt(5)); File(handy, "Reise").deleteRecursively(); File(handy, "Voll").deleteRecursively(); lauf().erfolgreich()
        assertFalse(File(nas, "Reise").exists()); assertTrue(File(nas, "Voll/fremd.part").exists()); assertEquals(3, korb(nas).size)
        amNas("N/a.jpg", inhalt(50)); lauf().erfolgreich(); assertTrue(File(handy, "N/a.jpg").exists()); File(nas, "N").deleteRecursively(); lauf().erfolgreich(); assertFalse(File(handy, "N").exists()); assertEquals(1, korb(handy).size)
    }
    @Test @DisplayName("[SR-b47113/AK-v7ff] vom Handy zum NAS löscht nichts auf dem Handy")
    fun nurInDerRichtung() {
        val d = foto("a.jpg"); foto("b.jpg"); bereit(Richtung.ZUM_NAS); weg(nas, "a.jpg"); repeat(2) { assertEquals(0, lauf(Richtung.ZUM_NAS).erfolgreich().geloescht) }; assertContentEquals(d, File(handy, "a.jpg").readBytes()); assertFalse(File(handy, Namen.ORDNER).exists()); neuAnfangen()
        amNas("a.jpg", d); amNas("b.jpg", inhalt(9)); bereit(Richtung.ZUM_HANDY); weg(handy, "a.jpg"); repeat(2) { assertEquals(0, lauf(Richtung.ZUM_HANDY).erfolgreich().geloescht) }; assertContentEquals(d, lies("a.jpg"))
    }

    @Test @DisplayName("[SR-1f2cb5/AK-rsby] ist ein Unterordner auf dem Handy nicht lesbar, bleibt auf dem NAS alles")
    fun unlesbar() {
        foto("gut/a.jpg"); foto("zu/b.jpg"); foto("c.jpg"); bereit(); val vorher = bild(nas); weg(handy, "zu/b.jpg"); weg(handy, "c.jpg")
        val echt = OrdnerQuelle(handy); val quelle = object : Quelle by echt { override fun liste(stopp: () -> Boolean) = Auflistung(echt.liste(stopp).dateien, fehler = listOf(Meldung("zu", Meldungsart.FEHLER, "nicht lesbar"))) }
        assertEquals(0, lauf(quelle = quelle).geloescht); assertEquals(vorher, bild(nas))
        // Sobald alles lesbar ist, zählt es wieder.
        assertEquals(2, lauf().erfolgreich().geloescht)
    }
    @Test @DisplayName("[SR-1f2cb5/AK-m5r3] bricht die Liste des NAS ab, bleibt auf dem Handy alles")
    fun abriss() {
        viele(5); bereit(); val vorher = bild(handy); weg(nas, "o/1.jpg")
        val echt = art(); val art = Verbindungsart { val z = echt.verbinde(); object : Ziel by z { override fun liste(stopp: () -> Boolean): List<Eintrag> = throw Fehler(Fehlerart.VERBINDUNG_WEG) } }
        assertEquals(Ergebnis.FEHLGESCHLAGEN, lauf(art = art).ergebnis); assertEquals(vorher, bild(handy))
    }
    @Test @DisplayName("[SR-1f2cb5/AK-yd4v] ein leerer Zielordner ohne Markerdatei löscht nichts auf dem Handy")
    fun leererZielordner() { viele(3); bereit(); val vorher = bild(handy); nas.listFiles()!!.forEach { it.deleteRecursively() }; val r = lauf(); assertEquals(Fehlerart.MARKER_FEHLT, r.fehlerart); assertEquals(vorher, bild(handy)) }
    @Test fun `verschwindet waehrend des Laufs ein Recht, wird nichts geloescht`() {
        viele(5); bereit(); weg(handy, "o/1.jpg"); val echt = OrdnerQuelle(handy); var n = 0
        val r = lauf(quelle = object : Quelle by echt { override fun hindernis() = if (n++ == 0) null else Fehler(Fehlerart.BERECHTIGUNG_DATEIEN) }); assertEquals(Fehlerart.BERECHTIGUNG_DATEIEN, r.fehlerart); assertTrue(File(nas, "o/1.jpg").exists())
    }
    @Test fun `was waehrend des Laufs wieder auftaucht, bleibt`() {
        viele(5); bereit(); val d = File(handy, "o/1.jpg").readBytes(); weg(handy, "o/1.jpg"); val echt = OrdnerQuelle(handy)
        lauf(quelle = object : Quelle by echt { override fun liste(stopp: () -> Boolean) = echt.liste(stopp).also { foto("o/1.jpg", d) } }); assertContentEquals(d, lies("o/1.jpg")); assertEquals(0, lauf().erfolgreich().geloescht)
    }

    @Test @DisplayName("[SR-b2d43c/AK-rw36] 26 von 1.000 Löschungen warten auf die Zustimmung, neue Fotos nicht")
    fun massenhaft() {
        val alle = viele(1_000); bereit(); for (i in 1..26) weg(handy, "o/$i.jpg"); val neu = foto("neu.jpg")
        val r = lauf(); assertEquals(Ergebnis.LOESCHEN_OFFEN, r.ergebnis); assertEquals(26, r.loeschenOffen); assertEquals(0, r.geloescht); assertEquals(emptyMap(), korb(nas)); for (i in 1..26) assertContentEquals(alle["o/$i.jpg"], lies("o/$i.jpg")); assertContentEquals(neu, lies("neu.jpg"))
        foto("o/26.jpg", alle["o/26.jpg"]!!); assertEquals(25, lauf().erfolgreich().geloescht)
        // Die Grenze gilt für 24 Stunden zusammen, nicht für jeden Lauf.
        weg(handy, "o/27.jpg"); assertEquals(1, lauf().loeschenOffen); jetzt += 25 * 3_600_000L; assertEquals(1, lauf().erfolgreich().geloescht)
    }
    @Test @DisplayName("[SR-b2d43c/AK-wxnw] würde eine Seite leer, fragt die App auch bei wenigen")
    fun allesWeg() {
        for (richtung in Richtung.entries) {
            for (i in 1..3) { val d = foto("$i.jpg"); amNas("$i.jpg", d, 1_700_000_000_000) }; bereit(richtung); val (hier, dort) = if (richtung.hoch) handy to nas else nas to handy; for (i in 1..3) weg(hier, "$i.jpg")
            repeat(2) { val r = lauf(richtung); assertEquals(Ergebnis.LOESCHEN_OFFEN, r.ergebnis); assertEquals(3, r.loeschenOffen) }; for (i in 1..3) assertTrue(File(dort, "$i.jpg").exists()); assertEquals(emptyMap(), korb(dort)); neuAnfangen()
        }
    }
    @Test @DisplayName("[SR-b2d43c/AK-rqx4] nach der Zustimmung liegen sie im Papierkorb")
    fun zugestimmt() { val alle = viele(30); bereit(); for (i in 1..10) weg(handy, "o/$i.jpg"); val r = lauf(); assertEquals(10, r.loeschenOffen); stimmeZu(r); assertEquals(10, lauf().erfolgreich().geloescht); assertEquals((1..10).associate { "o/$it.jpg" to alle["o/$it.jpg"]!!.toList() }, korb(nas)); assertEquals(emptySet(), gedaechtnis.freigegebeneLoeschungen) }
    @Test fun `die Zustimmung gilt nicht fuer mehr als gezeigt`() { viele(30); bereit(); for (i in 1..10) weg(handy, "o/$i.jpg"); stimmeZu(lauf()); weg(handy, "o/11.jpg"); assertEquals(11, lauf().loeschenOffen); assertEquals(30, nasDateien().size) }
    @Test @DisplayName("[SR-b2d43c/AK-fg0d] nach der Ablehnung bleiben sie")
    fun abgelehnt() { viele(30); bereit(); for (i in 1..10) weg(handy, "o/$i.jpg"); assertEquals(10, lauf().loeschenOffen); gedaechtnis.loeschenBereit = false; repeat(3) { assertEquals(0, lauf().erfolgreich().let { it.geloescht + it.dateien }) }; assertEquals(30, nasDateien().size); weg(handy, "o/11.jpg"); assertEquals(1, lauf().erfolgreich().geloescht) }
    @Test @DisplayName("[SR-b2d43c/AK-pf2d] ein umbenannter Ordner zieht ohne Nachfrage um")
    fun umbenannt() {
        val alle = viele(30, "alt"); bereit(); assertTrue(File(handy, "alt").renameTo(File(handy, "neu"))); val r = lauf().erfolgreich(); assertEquals(30, r.geloescht); assertEquals(alle.keys.map { it.replace("alt/", "neu/") }.toSet(), nasDateien().toSet()); assertFalse(File(nas, "alt").exists())
        // Umgekehrt genauso, und danach ist Ruhe.
        assertTrue(File(nas, "neu").renameTo(File(nas, "drei"))); lauf().erfolgreich(); assertEquals(alle.keys.map { it.replace("alt/", "drei/") }.toSet(), handyDateien().toSet()); assertEquals(0, lauf().erfolgreich().let { it.geloescht + it.dateien })
    }

    @Test fun `eine Zustimmung gilt nur fuer die gezeigten Dateien und verfaellt`() {
        val alle = viele(40); bereit(); for (i in 1..10) weg(handy, "o/$i.jpg"); stimmeZu(lauf()); for (i in 1..10) foto("o/$i.jpg", alle["o/$i.jpg"]!!); for (i in 21..30) weg(handy, "o/$i.jpg")
        assertEquals(10, lauf().loeschenOffen); assertEquals(40, nasDateien().size); assertEquals(emptySet(), gedaechtnis.freigegebeneLoeschungen)
    }
    @Test @DisplayName("[SR-b47113/AK-nq3r] ein Foto, das auf dem Handy nur an einen nicht übertragenen Ort verschoben wurde, bleibt auf dem NAS")
    fun verschobenUndNichtGesichert() {
        val filter = listOf(Filter(Filterart.ORDNER, "privat", true)); val d = foto("o/a.jpg"); for (i in 1..3) foto("o/$i.jpg"); lauf(filter = filter).erfolgreich()
        File(handy, "privat").mkdirs(); assertTrue(File(handy, "o/a.jpg").renameTo(File(handy, "privat/a.jpg"))); val r = lauf(filter = filter).erfolgreich(); assertEquals(Meldungsart.BEHALTEN, r.meldungen.single().art)
        repeat(2) { assertEquals(0, lauf(filter = filter).erfolgreich().geloescht) }; assertContentEquals(d, lies("o/a.jpg")); assertEquals(emptyMap(), korb(nas))
    }
    @Test fun `verschoben auf einen belegten Namen bleibt ein Foto auf dem NAS, bis es dort ankommt`() {
        val d = foto("o/a.jpg"); for (i in 1..3) foto("o/$i.jpg"); bereit(Richtung.ZUM_NAS); amNas("neu/a.jpg", inhalt(33)); File(handy, "neu").mkdirs(); assertTrue(File(handy, "o/a.jpg").renameTo(File(handy, "neu/a.jpg")))
        repeat(2) { val r = lauf(Richtung.ZUM_NAS); assertEquals(Ergebnis.UNVOLLSTAENDIG, r.ergebnis); assertEquals(0, r.geloescht) }; assertContentEquals(d, lies("o/a.jpg"))
        weg(nas, "neu/a.jpg"); lauf(Richtung.ZUM_NAS).erfolgreich(); assertContentEquals(d, lies("neu/a.jpg")); assertFalse(File(nas, "o/a.jpg").exists())
    }
    @Test fun `im Papierkorb des Handys gilt ein Foto als geloescht`() { foto("o/a.jpg"); for (i in 1..3) foto("o/$i.jpg"); bereit(); assertTrue(File(handy, "o/a.jpg").renameTo(File(handy, "o/.trashed-1800000000-a.jpg"))); assertEquals(1, lauf().erfolgreich().geloescht) }
    @Test fun `Beiwerk von Computern macht einen Ordner nicht voll`() { for (i in 1..3) foto("$i.jpg"); bereit(); amNas("desktop.ini", inhalt(9)); for (i in 1..3) weg(nas, "$i.jpg"); val r = lauf(); assertEquals(3, r.loeschenOffen); assertEquals(3, handyDateien().size) }
    @Test fun `auf dem NAS Geloeschtes zaehlt auch, wenn der erste Lauf danach das Handy nicht ganz lesen konnte`() {
        foto("a.jpg"); for (i in 1..3) foto("$i.jpg"); bereit(); weg(nas, "a.jpg"); val echt = OrdnerQuelle(handy)
        lauf(quelle = object : Quelle by echt { override fun liste(stopp: () -> Boolean) = Auflistung(echt.liste(stopp).dateien, fehler = listOf(Meldung("zu", Meldungsart.FEHLER, "nicht lesbar"))) }); assertEquals(4, handyDateien().size); assertEquals(1, lauf().erfolgreich().geloescht); assertEquals(3, handyDateien().size)
    }

    @Test @DisplayName("[SR-3d6dd7/AK-bh5b] nach 29 Tagen liegt Gelöschtes noch im Papierkorb") fun nach29() = nachTagen(29) { d -> assertEquals(mapOf("o/a.jpg" to d.toList()), korb(nas)) }
    @Test @DisplayName("[SR-3d6dd7/AK-gttw] nach 31 Tagen ist es endgültig gelöscht")
    fun nach31() = nachTagen(31) { _ -> assertEquals(emptyMap(), korb(nas)); assertTrue(File(nas, Namen.PAPIERKORB).list()!!.single() == "fremd"); assertTrue(File(nas, "b.jpg").exists()); assertTrue(File(nas, Namen.MARKER).exists()) }
    private fun nachTagen(tage: Int, pruefe: (ByteArray) -> Unit) {
        val d = foto("o/a.jpg"); foto("b.jpg"); bereit(); weg(handy, "o/a.jpg"); lauf().erfolgreich(); File(nas, Namen.PAPIERKORB + "/fremd").mkdirs(); jetzt += tage * 24 * 3_600_000L; lauf(loeschen = false).erfolgreich(); pruefe(d)
    }
    @Test fun `auf dem Handy leert sich der Papierkorb genauso`() {
        amNas("o/a.jpg", inhalt(9)); amNas("b.jpg", inhalt(8)); bereit(); weg(nas, "o/a.jpg"); lauf().erfolgreich(); val ort = OrdnerAblage(handy)
        Abgleich.raeumePapierkorb(ort, jetzt + 29 * 24 * 3_600_000L); assertEquals(1, korb(handy).size); Abgleich.raeumePapierkorb(ort, jetzt + 31 * 24 * 3_600_000L); assertEquals(0, korb(handy).size); assertEquals(setOf("b.jpg"), handyDateien())
    }

    private fun holeZurueck(seite: File) = if (seite == handy) OrdnerAblage(handy).let { o -> Abgleich.holeZurueck(o, o.papierkorb().single().pfad) } else art().verbinde().use { z -> Abgleich.holeZurueck(z, z.papierkorb().single().pfad) }
    @Test @DisplayName("[SR-0d6791/AK-hgdn] Zurückgeholtes liegt wieder an seinem Platz")
    fun zurueck() {
        for (seite in listOf(nas, handy)) { val andere = if (seite == nas) handy else nas; val d = foto("Ö/a b.jpg"); foto("x.jpg"); bereit(); weg(andere, "Ö/a b.jpg"); lauf().erfolgreich(); assertFalse(File(seite, "Ö").exists()); holeZurueck(seite); assertContentEquals(d, File(seite, "Ö/a b.jpg").readBytes()); assertEquals(emptyMap(), korb(seite)); neuAnfangen() }
    }
    @Test @DisplayName("[SR-0d6791/AK-k7ry] Zurückgeholtes kommt beim nächsten Abgleich auch auf die andere Seite")
    fun zurueckAufBeide() {
        for (seite in listOf(nas, handy)) { val andere = if (seite == nas) handy else nas; val d = foto("o/a.jpg"); foto("x.jpg"); bereit(); weg(andere, "o/a.jpg"); lauf().erfolgreich(); holeZurueck(seite); assertEquals(1, lauf().erfolgreich().dateien); for (s in listOf(nas, handy)) assertContentEquals(d, File(s, "o/a.jpg").readBytes()); assertEquals(0, lauf().erfolgreich().let { it.geloescht + it.dateien }); neuAnfangen() }
    }
    @Test @DisplayName("[SR-0d6791/AK-p9d8] ein belegter Name wird beim Zurückholen nicht überschrieben")
    fun zurueckBelegt() {
        for (seite in listOf(nas, handy)) { val andere = if (seite == nas) handy else nas; val d = foto("a.jpg"); foto("x.jpg"); bereit(); weg(andere, "a.jpg"); lauf().erfolgreich(); val neu = inhalt(77); File(seite, "a.jpg").writeBytes(neu); assertEquals(Fehlerart.NAME_BELEGT, assertFailsWith<Fehler> { holeZurueck(seite) }.art); assertContentEquals(neu, File(seite, "a.jpg").readBytes()); assertEquals(mapOf("a.jpg" to d.toList()), korb(seite)); neuAnfangen() }
    }

    @Test fun `auf beiden Seiten geloescht wird vergessen, und ein neues Foto unter dem Namen kommt an`() {
        foto("a.jpg"); foto("b.jpg"); bereit(); weg(handy, "a.jpg"); weg(nas, "a.jpg"); assertEquals(0, lauf().erfolgreich().geloescht); assertEquals(listOf("b.jpg"), gedaechtnis.staende().map { it.pfad }); val d = inhalt(70); amNas("a.jpg", d); assertEquals(1, lauf().erfolgreich().geholt); assertContentEquals(d, File(handy, "a.jpg").readBytes())
    }
    @Test fun `eine nur anders geschriebene Datei gilt nicht als geloescht`() { val d = foto("A.JPG"); foto("x.jpg"); bereit(); assertTrue(File(handy, "A.JPG").renameTo(File(handy, "a.jpg"))); repeat(2) { assertEquals(0, lauf().geloescht) }; assertContentEquals(d, lies("A.JPG")) }
    @Test fun `ein Filter macht aus Vorhandenem nichts Geloeschtes`() { foto("a.tmp"); foto("x.jpg"); bereit(); repeat(2) { assertEquals(0, lauf(filter = listOf(Filter(Filterart.ENDUNG, "tmp", true))).geloescht) }; assertTrue("a.tmp" in nasDateien()); assertTrue("a.tmp" in handyDateien()) }
    @Test fun `auch ein Lauf ohne vollstaendige Pruefung findet Geloeschtes`() { foto("a.jpg"); foto("b.jpg"); val q = ZaehlendeQuelle(handy); lauf(Richtung.ZUM_NAS, quelle = q).erfolgreich(); weg(handy, "a.jpg"); val r = lauf(Richtung.ZUM_NAS, quelle = q, voll = false).erfolgreich(); assertTrue(r.vollstaendigGeprueft); assertEquals(1, r.geloescht) }
    @Test fun `ein Abbruch an jeder Stelle verliert nichts und der naechste Lauf macht weiter`() {
        for (absturz in listOf(true, false)) for (nachher in listOf(true, false)) {
            var stelle = 1
            while (true) {
                val a = foto("o/a.jpg", inhalt(300)); val b = inhalt(200); foto("o/b.jpg", b); foto("x.jpg", inhalt(10)); foto("y.jpg", inhalt(11)); bereit(); weg(handy, "o/a.jpg"); weg(nas, "o/b.jpg")
                val s = Stoerung(stelle++, absturz, nachher); lauf(stoerung = s); val fertig = !s.ausgeloest
                lauf().erfolgreich(); assertEquals(setOf("x.jpg", "y.jpg"), nasDateien()); assertEquals(setOf("x.jpg", "y.jpg"), handyDateien()); assertEquals(mapOf("o/a.jpg" to a.toList()), korb(nas), "Stelle $stelle"); assertEquals(mapOf("o/b.jpg" to b.toList()), korb(handy), "Stelle $stelle"); neuAnfangen()
                if (fertig) break
            }
        }
    }
    @Test fun `in den Papierkorb kommt nur genau die erwartete Datei, und nur dort loescht die App`() {
        foto("a.jpg"); lauf(loeschen = false).erfolgreich(); val ziel = Namen.PAPIERKORB + "/2027-01-01_00-00-00_0000"
        art().verbinde().use { z ->
            for (o in listOf<Schreibort>(z, OrdnerAblage(handy))) {
                if (o is Handyablage) o.ordner(ziel) else o.ordnerAnlegen(ziel)
                val e = Eintrag("a.jpg", 50_000, 1_700_000_000_000)
                assertFalse(o.inPapierkorb(e.copy(groesse = 1), "$ziel/a.jpg")); assertFalse(o.inPapierkorb(e.copy(zeit = 5), "$ziel/a.jpg")); assertFalse(o.inPapierkorb(e.copy(pfad = "fehlt.jpg"), "$ziel/a.jpg"))
                for (p in listOf("a.jpg", Namen.MARKER, Namen.PAPIERKORB + "/../ordnerpaar.txt", Namen.PAPIERKORB + "/")) { assertFailsWith<IllegalArgumentException> { o.entferneAusPapierkorb(p) }; assertFailsWith<IllegalArgumentException> { o.inPapierkorb(e, p) } }
                assertFalse(o.entferneLeerenOrdner(Namen.ORDNER))
            }
        }
        assertEquals(setOf("a.jpg"), nasDateien()); assertEquals(setOf("a.jpg"), handyDateien())
    }
}
