package de.fotoabgleich.app

import android.Manifest.permission.READ_MEDIA_IMAGES
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import de.fotoabgleich.app.ui.Seite
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fehler
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.Fortschritt
import de.fotoabgleich.kern.Phase
import de.fotoabgleich.kern.Zeitplan
import org.junit.Rule
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import java.time.LocalTime
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OberflaecheTest : AppTest() {
    @get:Rule(order = 1) val ui = createAndroidComposeRule<HauptActivity>()

    private fun warte(text: String, teil: Boolean = true) = ui.waitUntil("\"$text\" erscheint", 15_000) { ui.onAllNodesWithText(text, teil).fetchSemanticsNodes().isNotEmpty() }
    private fun tippe(text: String) { warte(text, false); ui.onAllNodesWithText(text)[0].performClick(); ui.waitForIdle() }
    private fun rolle(text: String) = ui.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(hasText(text, true))
    private fun zu(s: Seite) { ui.runOnUiThread { HauptActivity::class.java.getDeclaredField("weg").apply { isAccessible = true }.let { (it.get(ui.activity) as de.fotoabgleich.app.ui.Weg).neu(s) } }; ui.waitForIdle() }
    private fun gestartet(): Intent? = shadowOf(ui.activity).nextStartedActivity
    private fun akku(frei: Boolean) = shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, frei)
    private fun hersteller(name: String) = ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", name)

    @Test fun `von der leeren App bis zum ersten Abgleich`() {
        foto("Kamera", "a.jpg"); foto("Kamera", "b.jpg"); java.io.File(nas, "Handy").mkdirs(); java.io.File(nas, "Handy/b.jpg").writeBytes("b.jpg".toByteArray())
        tippe("NAS verbinden")
        for ((feld, wert) in listOf("Adresse des NAS" to "nas.example", "Freigegebener Ordner" to "fotos", "Benutzer" to "ich", "Passwort" to "geheim")) { rolle(feld); ui.onNode(hasText(feld) and androidx.compose.ui.test.hasSetTextAction()).performTextInput(wert) }
        tippe("Speichern"); tippe("Ordnerpaar anlegen")
        tippe("Vom Handy"); tippe("DCIM"); tippe("Kamera"); tippe("Diesen Ordner wählen")
        tippe("Auf das NAS"); tippe("Handy"); tippe("Diesen Ordner wählen"); tippe("Weiter zur Vorschau")
        warte("Abgleich starten", false)
        assertEquals(listOf("b.jpg"), amNas("Handy"))
        ui.onNodeWithText("1 (5 Byte)").assertIsDisplayed()
        tippe("Abgleich starten")
        ui.waitUntil(5_000) { app.ablage.paare().single().bestaetigt }
        val auftrag = app.getSystemService(android.app.job.JobScheduler::class.java).let { js -> ui.waitUntil(5_000) { js.allPendingJobs.isNotEmpty() }; js.allPendingJobs.single() }
        assertTrue(auftrag.isUserInitiated); val id = app.ablage.paare().single().id
        assertEquals(listOf(id), auftrag.extras.getLongArray(Plan.PAARE)!!.toList())
        vonHand(id); warte("Alles übertragen"); assertEquals(listOf("a.jpg", "b.jpg"), amNas("Handy"))
        assertEquals("geheim", app.tresor.entschluessele(app.ablage.passwort(konto())!!))
    }

    @Test fun SR_190af4_AK_xk10_Fortschritt_nennt_uebertragene_und_offene_Dateien() {
        repeat(10) { foto("A", "$it.jpg") }; val a = paar("A"); app.laeufer.takt = app.laeufer.takt.copy(verbindungen = 1)
        val halt = java.util.concurrent.CountDownLatch(1); val n = java.util.concurrent.atomic.AtomicInteger()
        zielHuelle = { z -> object : de.fotoabgleich.kern.Ziel by z { override fun teildatei(name: String, fortsetzen: Boolean, voraus: Int): de.fotoabgleich.kern.Teildatei { if (n.incrementAndGet() == 5) halt.await(); return z.teildatei(name, fortsetzen, voraus) } } }
        val t = thread { vonHand(a) }
        try { warte("4 übertragen, noch 6 offen") } finally { halt.countDown() }
        t.join(); assertEquals(10, letzter(a)!!.dateien)
    }

    @Test fun SR_2d11cf_AK_mthx_vor_der_ersten_Verbindung_fragt_die_App_nach_dem_Netzrecht() {
        // Robolectric kennt Android 17 noch nicht, nur die Versionsnummer ist hier 37.
        val alt = Build.VERSION.SDK_INT; var verbunden = false; beimVerbinden = { verbunden = true }
        tippe("NAS verbinden")
        for ((feld, wert) in listOf("Adresse des NAS" to "nas.example", "Freigegebener Ordner" to "fotos", "Benutzer" to "ich", "Passwort" to "geheim")) { rolle(feld); ui.onNode(hasText(feld) and androidx.compose.ui.test.hasSetTextAction()).performTextInput(wert) }
        try {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 37)
            tippe("Verbindung testen")
            assertEquals(listOf(LOKALES_NETZ), shadowOf(ui.activity).lastRequestedPermission?.requestedPermissions?.toList()); assertEquals(false, verbunden)
        } finally { ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", alt) }
    }

    @Test fun SR_e9f716_AK_m87b_der_Hinweis_fuehrt_zur_passenden_Einstellung() {
        paar("A"); rechte(alleDateien = false); zu(Seite.Start); warte("darf die Fotos noch nicht lesen")
        ui.onNodeWithText("darf die Fotos noch nicht lesen", true).performClick()
        gestartet()!!.let { assertEquals(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, it.action); assertEquals("package:${app.packageName}", it.dataString) }
    }
    @Test fun `bei nur ausgewaehlten Fotos fragt der Hinweis das volle Recht ab`() {
        paar("A"); rechte(ohne = arrayOf(READ_MEDIA_IMAGES)); tippe("Zugriff erlauben")
        assertTrue(READ_MEDIA_IMAGES in shadowOf(ui.activity).lastRequestedPermission!!.requestedPermissions)
    }

    private fun planEinschalten(): Long { val a = paar("A"); zu(Seite.PaarBearbeiten(a)); tippe("Stündlich"); tippe("Speichern"); return a }
    @Test fun SR_dd047d_AK_rk8x_beim_Zeitplan_fuehrt_ein_Hinweis_zur_Akkueinstellung() {
        akku(false); hersteller("Google"); planEinschalten()
        warte("Android schränkt die App zurzeit ein"); tippe("Einschränkung aufheben")
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, gestartet()!!.action)
    }
    @Test fun SR_dd047d_AK_pp83_Honor_zeigt_beim_ersten_Zeitplan_die_Anleitung() { akku(true); hersteller("HONOR"); planEinschalten(); warte("App-Start bei Honor"); ui.onNodeWithText("automatische Verwaltung ausschalten", true).assertIsDisplayed() }
    @Test fun `ohne Beschraenkung und ohne Honor erscheint keine Anleitung`() { akku(true); hersteller("Google"); val a = planEinschalten(); ui.waitUntil(5_000) { app.ablage.paar(a)!!.zeitplan != null }; ui.waitForIdle(); ui.onNodeWithText("Abgleich im Hintergrund").assertDoesNotExist() }
    @Test fun SR_dd047d_AK_djjv_nennt_jeden_ausgebliebenen_Abgleich_und_zeigt_die_Anleitung() {
        akku(true); hersteller("HONOR"); app.laeufer.zone = { java.time.ZoneOffset.UTC }; jetzt = java.time.Instant.parse("2027-03-01T12:00:00Z").toEpochMilli()
        paar("A", Zeitplan.Taeglich(LocalTime.of(20, 0))); jetzt += 7 * 24 * 3_600_000L; zu(Seite.Start)
        warte("An diesen Tagen lief kein Abgleich"); val text = (1..6).joinToString(", ") { "$it.3." }
        ui.onNodeWithText("A: $text", true).assertIsDisplayed(); tippe("Einstellungen prüfen"); warte("App-Start bei Honor")
    }

    @Test fun `viele Ersetzungen muessen erst erlaubt werden`() {
        repeat(10) { foto("A", "$it.jpg") }; val a = paar("A"); vonHand(a)
        repeat(5) { foto("A", "$it.jpg", "andere $it".toByteArray()) }; jetzt += 1000; vonHand(a)
        assertEquals(Ergebnis.ERSETZEN_OFFEN, letzter(a)!!.ergebnis); zu(Seite.Paar(a))
        tippe("Ersetzen erlauben"); tippe("Ersetzen"); ui.waitUntil(5_000) { app.ablage.gedaechtnis(a).freigegebeneErsetzungen == 5 }
        jetzt += 1000; vonHand(a); assertEquals(5, letzter(a)!!.dateien); assertEquals("andere 0", java.io.File(nas, "A/0.jpg").readText())
    }
    @Test fun `auf dem NAS Geloeschtes laesst sich wieder hochladen`() {
        foto("A", "a.jpg"); val a = paar("A"); vonHand(a); java.io.File(nas, "A/a.jpg").delete(); jetzt += 1000; vonHand(a); assertEquals(emptyList(), amNas("A"))
        zu(Seite.Paar(a)); tippe("Auf dem NAS nicht mehr da"); tippe("a.jpg"); warte("Wird beim nächsten Abgleich hochgeladen"); jetzt += 1000; vonHand(a); assertEquals(listOf("a.jpg"), amNas("A"))
    }
    @Test fun `gespeichertes Passwort geht an keine andere Adresse`() {
        konto(); zu(Seite.KontoBearbeiten(1)); warte("nas.example"); ui.onNodeWithText("nas.example").performTextReplacement("fremd.example")
        warte("bitte das Passwort neu eingeben"); var n = 0; beimVerbinden = { n++ }; tippe("Verbindung testen"); tippe("Speichern"); assertEquals(0, n); assertEquals("nas.example", app.ablage.konten().single().adresse)
    }
    @Test fun `ein fremder Zielordner wird nur nach Rueckfrage uebernommen`() {
        paar("A"); app.ablage.loeschePaar(1); foto("A", "a.jpg"); zu(Seite.PaarBearbeiten(null))
        tippe("Vom Handy"); tippe("DCIM"); tippe("A"); tippe("Diesen Ordner wählen"); tippe("Auf das NAS"); tippe("A"); tippe("Diesen Ordner wählen"); tippe("Weiter zur Vorschau")
        warte("Ordner übernehmen?"); assertEquals(emptyList(), app.ablage.paare()); tippe("Übernehmen"); warte("Abgleich starten"); assertEquals("A", app.ablage.paare().single().nasOrdner)
    }

    /** Schreibt Bilder aller Ansichten, wenn BILDER_ORDNER gesetzt ist. Sie dienen nur der Durchsicht. */
    @Test fun `Bilder aller Ansichten`() {
        val ordner = System.getenv("BILDER_ORDNER")?.let { java.io.File(it).apply { mkdirs() } }
        akku(false); hersteller("HONOR")
        repeat(3) { foto("Camera", "IMG_$it.jpg", ByteArray(2_000_000)) }; repeat(2) { foto("WhatsApp", "W_$it.jpg") }
        jetzt = System.currentTimeMillis()
        fun bild(name: String) { ui.waitForIdle(); Thread.sleep(300); ui.waitForIdle(); ordner?.let { o -> val b = ui.activity.window.decorView.let { v -> android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }; java.io.File(o, "$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } } }
        bild("01-leer"); zu(Seite.KontoBearbeiten(null)); bild("02-konto")
        val a = paar("Camera", Zeitplan.Taeglich(LocalTime.of(20, 0))); val b = paar("WhatsApp", bestaetigt = false); warte("Zurück"); zu(Seite.Start); warte("3 Dateien"); bild("03-start")
        zu(Seite.Vorschau(b)); warte("Abgleich starten"); bild("04-vorschau")
        vonHand(a); app.ablage.bestaetige(b); java.io.File(nas, "WhatsApp/W_0.jpg").writeText("fremd"); vonHand(b); java.io.File(nas, "Camera/IMG_1.jpg").delete(); jetzt += 60_000; vonHand(a)
        beimVerbinden = { throw Fehler(Fehlerart.NICHT_ERREICHBAR) }; jetzt += 60_000; foto("Camera", "IMG_9.jpg"); vonHand(a)
        zu(Seite.Start); warte("fehlgeschlagen"); bild("05-start-fehler"); zu(Seite.Paar(a)); warte("nicht mehr da"); bild("06-paar"); zu(Seite.PaarBearbeiten(a)); warte("Täglich"); bild("07-bearbeiten")
        zu(Seite.LaufDetail(app.ablage.laeufe(b).first().id)); warte("Ergebnis"); bild("08-lauf"); zu(Seite.Protokoll(null)); warte("Camera"); bild("09-protokoll")
        zu(Seite.Einstellungen); warte("Installierte Version"); bild("10-einstellungen"); zu(Seite.Hintergrund); bild("11-hintergrund"); zu(Seite.FehltAmNas(a)); warte("IMG_1"); bild("12-fehlt")
        @Suppress("UNCHECKED_CAST") val aktiv = app.laeufer.aktiv as kotlinx.coroutines.flow.MutableStateFlow<Map<Long, Fortschritt?>>
        aktiv.value = mapOf(a to Fortschritt(Phase.UEBERTRAGEN, 37, 112, 410_000_000, 980_000_000), b to null); zu(Seite.Start); warte("37 übertragen"); bild("13-laeuft"); aktiv.value = emptyMap()
    }
}
