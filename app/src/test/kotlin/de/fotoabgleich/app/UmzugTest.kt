package de.fotoabgleich.app

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import de.fotoabgleich.app.ui.Seite
import de.fotoabgleich.app.ui.Weg
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Meldung
import de.fotoabgleich.kern.Meldungsart
import de.fotoabgleich.kern.Richtung
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Auf dem NAS verschobene Fotos, von der Datenbank bis zur Oberfläche. Die Regeln selbst prüfen die Tests des Kerns. */
class UmzugTest : AppTest() {
    @get:Rule(order = 1) val ui = createAndroidComposeRule<HauptActivity>()
    private fun warte(text: String, teil: Boolean = true) = ui.waitUntil("\"$text\" erscheint", 15_000) { ui.onAllNodesWithText(text, teil).fetchSemanticsNodes().isNotEmpty() }
    private fun zu(s: Seite) { ui.runOnUiThread { HauptActivity::class.java.getDeclaredField("weg").apply { isAccessible = true }.let { (it.get(ui.activity) as Weg).neu(s) } }; ui.waitForIdle() }
    private fun bild(name: String) = System.getenv("BILDER_ORDNER")?.let { o ->
        Thread.sleep(300); ui.waitForIdle(); val b = ui.activity.window.decorView.let { v -> android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }
        File(o, "umzug").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun SR_36c78f_AK_k4n0_das_Protokoll_nennt_den_neuen_und_den_bisherigen_Platz() {
        for (i in 1..3) foto("Bilder", "Wandern/IMG_$i.jpg"); foto("Bilder", "Events/Fest.jpg")
        val a = paar("Bilder") { it.copy(richtung = Richtung.BEIDE) }; vonHand(a); assertEquals(Ergebnis.ERFOLGREICH, letzter(a)!!.ergebnis)
        assertTrue(File(nas, "Bilder/Wandern").renameTo(File(nas, "Bilder/Alpen 2026"))); jetzt += 60_000; vonHand(a)
        val r = letzter(a)!!; assertEquals(listOf(3, 0, 0), listOf(r.verschoben, r.dateien, r.geloescht)); assertEquals(Ergebnis.ERFOLGREICH, r.ergebnis)
        assertEquals((1..3).map { Meldung("Alpen 2026/IMG_$it.jpg", Meldungsart.HANDY_VERSCHOBEN, "Vorher: Wandern/IMG_$it.jpg") }, r.meldungen)
        assertEquals(amNas("Bilder"), handy("Bilder").walk().filter { it.isFile && ".fotoabgleich" !in it.path }.map { it.relativeTo(handy("Bilder")).path }.sorted().toList())
        zu(Seite.Protokoll(null)); warte("3 auf dem Handy verschoben"); bild("1-verlauf")
        zu(Seite.LaufDetail(app.ablage.letzterLauf(a)!!.id)); warte("3 Dateien auf dem Handy verschoben."); warte("Alpen 2026/IMG_1.jpg"); warte("Vorher: Wandern/IMG_1.jpg"); bild("2-abgleich")
    }
    @Test fun `beendet Android die App, nennt das Protokoll den Umzug trotzdem, aber nicht als angekommen`() {
        foto("A", "a.jpg"); val a = paar("A"); vonHand(a); val l = app.ablage.beginneLauf(app.ablage.paar(a)!!, Anlass.HAND, true, jetzt + 60_000)
        app.ablage.merkeAngekommen(l, listOf(Meldung("b.jpg", Meldungsart.GEHOLT), Meldung("p/c.jpg", Meldungsart.HANDY_VERSCHOBEN, "Vorher: o/c.jpg")), 5); app.ablage.schliesseVerwaisteLaeufe()
        val b = app.ablage.lauf(l)!!.bericht; assertEquals(listOf(1, 1, 1), listOf(b.dateien, b.geholt, b.verschoben))
    }
}
