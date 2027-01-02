package de.fotoabgleich.app

import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import de.fotoabgleich.app.ui.Seite
import de.fotoabgleich.app.ui.Weg
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fehler
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.Filter
import de.fotoabgleich.kern.Filterart
import de.fotoabgleich.kern.Richtung
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TAG = 24 * 3_600_000L

/** Löschungen übertragen, von der Datenbank bis zur Oberfläche. Die Regeln selbst prüfen die Tests des Kerns. */
class LoeschenTest : AppTest() {
    @get:Rule(order = 1) val ui = createAndroidComposeRule<HauptActivity>()

    private fun warte(text: String, teil: Boolean = true) = ui.waitUntil("\"$text\" erscheint", 15_000) { ui.onAllNodesWithText(text, teil).fetchSemanticsNodes().isNotEmpty() }
    private fun tippe(text: String) { val m = hasText(text) and isEnabled(); ui.waitUntil("\"$text\" lässt sich antippen", 15_000) { ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }; ui.onAllNodes(m)[0].performClick(); ui.waitForIdle() }
    /** Seiten laden ihre Teile nacheinander. Die gesuchte Zeile kann deshalb nach der Seite erscheinen. */
    private fun rolle(text: String) { ui.waitUntil("\"$text\" lässt sich anrollen", 15_000) { ui.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().size == 1 && runCatching { ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, true)) }.isSuccess }; ui.waitForIdle() }
    private fun zu(s: Seite) { ui.runOnUiThread { HauptActivity::class.java.getDeclaredField("weg").apply { isAccessible = true }.let { (it.get(ui.activity) as Weg).neu(s) } }; ui.waitForIdle() }

    private fun amHandy(name: String) = handy(name).walk().filter { it.isFile && ".fotoabgleich" !in it.path }.map { it.relativeTo(handy(name)).path }.sorted().toList()
    private fun korb(ordner: File) = File(ordner, ".fotoabgleich/papierkorb").walk().filter { it.isFile }.map { it.name }.sorted().toList()
    private fun lauf(id: Long) { jetzt += 60_000; vonHand(id) }
    /** Ein abgeglichenes Ordnerpaar, das Löschungen überträgt. */
    private fun abgeglichen(n: Int, richtung: Richtung = Richtung.BEIDE): Long {
        repeat(n) { foto("A", "%02d.jpg".format(it)) }
        return paar("A") { it.copy(richtung = richtung, loeschen = true) }.also { vonHand(it); assertEquals(Ergebnis.ERFOLGREICH, letzter(it)!!.ergebnis) }
    }
    private fun loesche(ordner: File, vararg namen: String) = namen.forEach { assertTrue(File(ordner, it).delete()) }

    @Test fun SR_2b65de_AK_kfhx_bei_einem_neuen_Ordnerpaar_sind_Loeschungen_ausgeschaltet() {
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, true); org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "MANUFACTURER", "Google")
        konto(); handy("A"); File(nas, "A").mkdirs(); zu(Seite.PaarBearbeiten(null))
        for (t in listOf("Ordner wählen", "DCIM", "A", "Diesen Ordner wählen", "NAS-Ordner wählen", "A", "Diesen Ordner wählen", "Vorschau ansehen")) tippe(t)
        warte("Abgleich starten"); assertEquals(false, app.ablage.paare().single().loeschen)
    }
    @Test fun `der Schalter wirkt erst fuer das, was danach geloescht wird, und gilt nach dem Speichern`() {
        repeat(10) { foto("A", "%02d.jpg".format(it)) }; val a = paar("A"); vonHand(a); loesche(handy("A"), "00.jpg")
        zu(Seite.PaarBearbeiten(a)); rolle("Löschungen"); tippe("Löschungen"); tippe("Löschungen übertragen"); warte("nur um Platz zu schaffen"); tippe("Übernehmen"); ui.onNodeWithText("Die App löscht nichts", true).assertDoesNotExist()
        tippe("Speichern"); ui.waitUntil(5_000) { app.ablage.paar(a)!!.loeschen }; assertTrue(app.ablage.paar(a)!!.bestaetigt)
        lauf(a); loesche(handy("A"), "01.jpg"); lauf(a)
        assertEquals(1, letzter(a)!!.geloescht); assertEquals((0..9).filter { it != 1 }.map { "%02d.jpg".format(it) }, amNas("A")); assertEquals(listOf("01.jpg"), korb(File(nas, "A")))
        zu(Seite.Protokoll(null)); warte("1 in den Papierkorb"); zu(Seite.LaufDetail(app.ablage.letzterLauf(a)!!.id)); warte("1 Datei in den Papierkorb verschoben."); warte("01.jpg")
    }
    @Test fun `andere Filter oder erneutes Einschalten loeschen nicht, was vorher schon fehlte`() {
        val a = abgeglichen(20); loesche(handy("A"), "00.jpg")
        app.laeufer.aendere(app.ablage.paar(a)!!.copy(filter = listOf(Filter(Filterart.ENDUNG, "tmp", true)))); repeat(2) { lauf(a) }; assertEquals(20, amNas("A").size)
        loesche(handy("A"), "01.jpg"); for (an in listOf(false, true)) app.laeufer.aendere(app.ablage.paar(a)!!.copy(loeschen = an)); repeat(2) { lauf(a) }; assertEquals(20, amNas("A").size)
        loesche(handy("A"), "02.jpg"); lauf(a); assertEquals(19, amNas("A").size)
    }
    @Test fun `wer Loeschungen waehrend eines Laufs ausschaltet, beendet ihn`() {
        val a = abgeglichen(20); loesche(handy("A"), "00.jpg")
        beimVerbinden = { beimVerbinden = {}; app.laeufer.aendere(app.ablage.paar(a)!!.copy(loeschen = false)) }; lauf(a)
        assertEquals(Ergebnis.ABGEBROCHEN, letzter(a)!!.ergebnis); lauf(a); assertEquals(20, amNas("A").size)
    }

    @Test fun `viele Loeschungen warten auf die Zustimmung`() {
        val a = abgeglichen(10); val weg = (0..5).map { "%02d.jpg".format(it) }.toTypedArray(); loesche(handy("A"), *weg); lauf(a)
        assertEquals(Ergebnis.LOESCHEN_OFFEN, letzter(a)!!.ergebnis); assertEquals(6, letzter(a)!!.loeschenOffen); assertEquals(10, amNas("A").size)
        zu(Seite.Start); warte("Bitte entscheiden."); tippe("Ansehen und entscheiden"); warte("6 Dateien wurden auf einer Seite gelöscht"); tippe("Entscheiden"); tippe("Löschen")
        ui.waitUntil(5_000) { app.ablage.gedaechtnis(a).freigegebeneLoeschungen.size == 6 }; lauf(a)
        assertEquals(Ergebnis.ERFOLGREICH, letzter(a)!!.ergebnis); assertEquals(4, amNas("A").size); assertEquals(6, korb(File(nas, "A")).size)
    }
    @Test fun `abgelehnte Loeschungen bleiben auf der anderen Seite, ohne noch einmal zu fragen`() {
        val a = abgeglichen(3); loesche(handy("A"), "00.jpg", "01.jpg", "02.jpg"); lauf(a); assertEquals(3, letzter(a)!!.loeschenOffen)
        zu(Seite.Paar(a)); tippe("Entscheiden"); tippe("Behalten"); ui.waitUntil(5_000) { !app.ablage.gedaechtnis(a).loeschenBereit }
        repeat(2) { lauf(a); assertEquals(Ergebnis.ERFOLGREICH, letzter(a)!!.ergebnis); assertEquals(3, amNas("A").size); assertEquals(emptyList(), amHandy("A")) }
    }

    @Test fun `der Papierkorb zeigt beide Seiten und holt mit einem Tippen zurueck`() {
        val a = abgeglichen(20); loesche(handy("A"), "00.jpg"); loesche(File(nas, "A"), "01.jpg"); lauf(a); assertEquals(listOf("00.jpg"), korb(File(nas, "A"))); assertEquals(listOf("01.jpg"), korb(handy("A")))
        zu(Seite.Paar(a)); rolle("Papierkorb"); tippe("Papierkorb"); warte("2 Dateien im Papierkorb."); warte("Auf dem NAS", false); warte("Auf dem Handy", false); warte("noch 30 Tage")
        tippe("00.jpg"); warte("1 Datei im Papierkorb."); assertEquals("00.jpg", File(nas, "A/00.jpg").readText()); tippe("Alle zurückholen"); tippe("Zurückholen"); warte("Der Papierkorb ist leer.")
        lauf(a); assertEquals(20, amNas("A").size); assertEquals(20, amHandy("A").size); assertEquals(0, letzter(a)!!.geloescht)
    }
    @Test fun `ohne NAS zeigt der Papierkorb das Handy und nennt den Grund`() {
        val a = abgeglichen(20); loesche(File(nas, "A"), "01.jpg"); lauf(a); beimVerbinden = { throw Fehler(Fehlerart.NICHT_ERREICHBAR) }
        zu(Seite.Papierkorb(a)); warte("Den Papierkorb auf dem NAS kann die App gerade nicht zeigen"); warte("01.jpg"); beimVerbinden = {}; tippe("Noch einmal versuchen"); warte("1 Datei im Papierkorb.")
    }
    @Test fun `liegt am alten Platz schon etwas anderes, bleibt beides und die App sagt es`() {
        val a = abgeglichen(20, Richtung.ZUM_NAS); loesche(handy("A"), "00.jpg"); lauf(a); File(nas, "A/00.jpg").writeText("etwas anderes")
        zu(Seite.Papierkorb(a)); tippe("00.jpg"); ui.waitUntil("Die Meldung erscheint", 15_000) { ui.onAllNodesWithText("00.jpg", true).fetchSemanticsNodes().size >= 2 }
        assertEquals("etwas anderes", File(nas, "A/00.jpg").readText()); assertEquals(listOf("00.jpg"), korb(File(nas, "A")))
    }
    @Test fun `nach 30 Tagen leert sich der Papierkorb auf beiden Seiten, auch wenn Loeschungen wieder aus sind`() {
        val a = abgeglichen(20); loesche(handy("A"), "00.jpg"); loesche(File(nas, "A"), "01.jpg"); lauf(a); app.laeufer.aendere(app.ablage.paar(a)!!.copy(loeschen = false, richtung = Richtung.ZUM_NAS)); app.ablage.bestaetige(a)
        jetzt += 29 * TAG; lauf(a); assertEquals(1 to 1, korb(File(nas, "A")).size to korb(handy("A")).size)
        jetzt += 2 * TAG; lauf(a); assertEquals(0 to 0, korb(File(nas, "A")).size to korb(handy("A")).size)
    }

    @Test fun `zwei Ordnerpaare mit gemeinsamem Ordner uebertragen nicht beide Loeschungen`() {
        val a = abgeglichen(3); val b = app.ablage.speichere(Ordnerpaar(kontoId = konto(), handyOrdner = handy("A/Unter").path, nasOrdner = "Woanders"), jetzt)
        kotlin.test.assertFailsWith<IllegalStateException> { app.laeufer.aendere(app.ablage.paar(b)!!.copy(loeschen = true)) }; assertEquals(false, app.ablage.paar(b)!!.loeschen)
        app.laeufer.aendere(app.ablage.paar(a)!!.copy(loeschen = false)); app.laeufer.aendere(app.ablage.paar(b)!!.copy(loeschen = true)); assertTrue(app.ablage.paar(b)!!.loeschen)
    }
    @Test fun `waehrend eines Abgleichs wird nichts zurueckgeholt`() {
        val a = abgeglichen(20); loesche(handy("A"), "00.jpg"); lauf(a); val p = app.ablage.paar(a)!!; val was = app.laeufer.papierkorb(p, false); var fehler: Throwable? = null
        beimVerbinden = { beimVerbinden = {}; fehler = runCatching { app.laeufer.holeZurueck(p, was) }.exceptionOrNull() }; lauf(a)
        assertTrue("Gerade läuft ein Abgleich" in fehler!!.message!!); assertEquals(listOf("00.jpg"), korb(File(nas, "A"))); app.laeufer.holeZurueck(p, was); assertEquals(emptyList(), korb(File(nas, "A")))
    }

    /** Schreibt Bilder der Ansichten zum Löschen, wenn BILDER_ORDNER gesetzt ist. Sie dienen nur der Durchsicht. */
    @Test fun `Bilder zum Loeschen`() {
        val o = System.getenv("BILDER_ORDNER")?.let { File(it, "loeschen").apply { mkdirs() } }
        fun bild(name: String) { ui.waitForIdle(); Thread.sleep(300); ui.waitForIdle(); o?.let { val v = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { d -> d.isShowing }?.window?.decorView ?: ui.activity.window.decorView; val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888); v.draw(android.graphics.Canvas(b)); File(it, "$name.png").outputStream().use { s -> b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, s) } } }
        jetzt = System.currentTimeMillis() - 10 * TAG
        for ((ordner, n) in listOf("Wandern" to 24, "Garten" to 12, "Zoo" to 8)) repeat(n) { foto("Bilder", "$ordner/IMG_10%02d.jpg".format(it)) }
        val a = paar("Bilder") { it.copy(richtung = Richtung.BEIDE) }; vonHand(a)
        zu(Seite.PaarBearbeiten(a)); rolle("Die App löscht nichts"); bild("1-bearbeiten"); tippe("Löschungen"); bild("1a-schalter-aus"); tippe("Löschungen übertragen"); bild("2-schalter-an"); tippe("Übernehmen"); tippe("Speichern"); ui.waitUntil(5_000) { app.ablage.paar(a)!!.loeschen }; lauf(a)
        loesche(handy("Bilder"), "Wandern/IMG_1003.jpg", "Garten/IMG_1001.jpg"); lauf(a); jetzt += 6 * TAG; loesche(File(nas, "Bilder"), "Zoo/IMG_1002.jpg"); lauf(a)
        zu(Seite.Papierkorb(a)); warte("3 Dateien im Papierkorb."); bild("3-papierkorb"); zu(Seite.Paar(a)); rolle("Papierkorb"); bild("4-ordnerpaar"); zu(Seite.LaufDetail(app.ablage.letzterLauf(a)!!.id)); warte("in den Papierkorb verschoben."); bild("5-verlauf")
        jetzt = System.currentTimeMillis() - TAG / 24; loesche(handy("Bilder"), *(10..22).map { "Wandern/IMG_10$it.jpg" }.toTypedArray()); lauf(a); assertEquals(13, letzter(a)!!.loeschenOffen)
        zu(Seite.Start); warte("Bitte entscheiden."); bild("6-start-nachfrage"); zu(Seite.Paar(a)); warte("13 Dateien wurden"); warte("wartet auf Bestätigung zum Löschen."); bild("7-nachfrage"); tippe("Entscheiden"); warte("auch auf der anderen Seite löschen?"); bild("8-entscheiden")
    }
}
