package de.fotoabgleich.app

import android.Manifest.permission.READ_MEDIA_IMAGES
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.test.assertCountEquals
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
import de.fotoabgleich.kern.Ordnerstand
import de.fotoabgleich.kern.Phase
import de.fotoabgleich.kern.Richtung
import de.fotoabgleich.kern.Zeitplan
import org.junit.Rule
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.LocalTime
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OberflaecheTest : AppTest() {
    @get:Rule(order = 1) val ui = createAndroidComposeRule<HauptActivity>()

    private fun warte(text: String, teil: Boolean = true) = ui.waitUntil("\"$text\" erscheint", 15_000) { ui.onAllNodesWithText(text, teil).fetchSemanticsNodes().isNotEmpty() }
    /** Wartet, bis sich der Text antippen lässt: Solange eine Ordnerliste lädt, ist der Knopf darunter gesperrt. */
    private fun tippe(text: String) { val m = hasText(text) and androidx.compose.ui.test.isEnabled(); ui.waitUntil("\"$text\" lässt sich antippen", 15_000) { ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }; ui.onAllNodes(m)[0].performClick(); ui.waitForIdle() }
    private fun rolle(text: String) { geladen(); ui.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(hasText(text, true)) }
    /** Eine Seite, die erst noch Daten liest, ist einen Augenblick lang leer. */
    private fun geladen() = ui.waitUntil("Seite ist geladen", 15_000) { ui.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
    private fun zu(s: Seite) { ui.runOnUiThread { HauptActivity::class.java.getDeclaredField("weg").apply { isAccessible = true }.let { (it.get(ui.activity) as de.fotoabgleich.app.ui.Weg).neu(s) } }; ui.waitForIdle() }
    private fun gestartet(): Intent? = shadowOf(ui.activity).nextStartedActivity
    private fun akku(frei: Boolean) = shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, frei)
    private fun hersteller(name: String) = ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", name)

    @Test fun `von der leeren App bis zum ersten Abgleich`() {
        akku(true); hersteller("Google")
        foto("Kamera", "a.jpg"); foto("Kamera", "b.jpg"); java.io.File(nas, "Handy").mkdirs(); java.io.File(nas, "Handy/b.jpg").writeBytes("b.jpg".toByteArray())
        tippe("NAS verbinden")
        for ((feld, wert) in listOf("Adresse des NAS" to "nas.example", "Freigegebener Ordner" to "fotos", "Benutzer" to "ich", "Passwort" to "geheim")) { rolle(feld); ui.onNode(hasText(feld) and androidx.compose.ui.test.hasSetTextAction()).performTextInput(wert) }
        tippe("Speichern"); tippe("Ordnerpaar anlegen")
        tippe("Ordner wählen"); tippe("DCIM"); tippe("Kamera"); tippe("Diesen Ordner wählen")
        tippe("NAS-Ordner wählen"); tippe("Handy"); tippe("Diesen Ordner wählen"); tippe("Vorschau ansehen")
        warte("Abgleich starten", false)
        assertEquals(listOf("b.jpg"), amNas("Handy"))
        ui.onNodeWithText("bekommt 1, 5\u00a0Byte", true).assertIsDisplayed()
        tippe("Abgleich starten")
        ui.waitUntil(5_000) { app.ablage.paare().single().bestaetigt }
        val auftrag = app.getSystemService(android.app.job.JobScheduler::class.java).let { js -> ui.waitUntil(5_000) { js.allPendingJobs.any { it.isUserInitiated } }; js.allPendingJobs.single { it.isUserInitiated } }
        val id = app.ablage.paare().single().id
        assertEquals(listOf(id), auftrag.extras.getLongArray(Plan.PAARE)!!.toList())
        vonHand(id); warte("Auf dem Handy ist nichts Neues"); assertEquals(listOf("a.jpg", "b.jpg"), amNas("Handy"))
        assertEquals("geheim", app.tresor.entschluessele(app.ablage.passwort(konto())!!))
    }

    @Test fun SR_190af4_AK_xk10_Fortschritt_nennt_uebertragene_und_offene_Dateien() {
        repeat(10) { foto("A", "$it.jpg") }; val a = paar("A"); app.laeufer.takt = app.laeufer.takt.copy(verbindungen = 1)
        val halt = java.util.concurrent.CountDownLatch(1); val n = java.util.concurrent.atomic.AtomicInteger()
        zielHuelle = { z -> object : de.fotoabgleich.kern.Ziel by z { override fun teildatei(name: String, fortsetzen: Boolean, voraus: Int): de.fotoabgleich.kern.Teildatei { if (n.incrementAndGet() == 5) halt.await(); return z.teildatei(name, fortsetzen, voraus) } } }
        val t = thread { vonHand(a) }
        try { warte("4 von 10 Dateien sind auf dem NAS angekommen, 6 sind noch offen") } finally { halt.countDown() }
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
        tippe("Zugriff erlauben")
        gestartet()!!.let { assertEquals(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, it.action); assertEquals("package:${app.packageName}", it.dataString) }
    }
    @Test fun `bei nur ausgewaehlten Fotos fragt der Hinweis das volle Recht ab`() {
        paar("A"); rechte(ohne = arrayOf(READ_MEDIA_IMAGES)); tippe("Zugriff erlauben")
        assertTrue(READ_MEDIA_IMAGES in shadowOf(ui.activity).lastRequestedPermission!!.requestedPermissions)
    }

    private fun planEinschalten(): Long { val a = paar("A"); zu(Seite.PaarBearbeiten(a)); tippe("nur von Hand"); tippe("Stündlich"); tippe("Übernehmen"); tippe("Speichern"); return a }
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

    @Test fun SR_fe69c3_AK_tzsn_ein_neues_Ordnerpaar_gleicht_beim_Laden_ab() {
        akku(true); hersteller("HONOR"); konto(); handy("A"); java.io.File(nas, "A").mkdirs(); zu(Seite.PaarBearbeiten(null)); richteEin("A"); warte("beim Anstecken"); tippe("Vorschau ansehen")
        warte("App-Start bei Honor"); tippe("Fertig"); warte("Abgleich starten"); assertEquals(Zeitplan.BeimLaden, app.ablage.paare().single().zeitplan)
    }
    @Test fun `vom stuendlichen Zeitplan auf beim Laden umstellen`() {
        akku(true); hersteller("Google"); val a = paar("A", Zeitplan.Stuendlich) { it.copy(nurBeimLaden = true) }; zu(Seite.PaarBearbeiten(a)); tippe("stündlich"); tippe("Beim Laden"); ui.onNodeWithText("Nur beim Laden").assertDoesNotExist(); tippe("Übernehmen")
        warte("beim Anstecken"); tippe("Speichern"); ui.waitUntil(5_000) { app.ablage.paar(a)!!.let { it.zeitplan == Zeitplan.BeimLaden && !it.nurBeimLaden } }
    }

    private fun aufsNas(pfad: String, daten: ByteArray = pfad.toByteArray()) = java.io.File(nas, pfad).apply { parentFile!!.mkdirs(); writeBytes(daten); setLastModified(1_700_000_000_000) }
    private fun waehle(text: String) { rolle(text); tippe(text) }
    private fun richteEin(ordner: String) { tippe("Ordner wählen"); tippe("DCIM"); tippe(ordner); tippe("Diesen Ordner wählen"); tippe("NAS-Ordner wählen"); tippe(ordner); tippe("Diesen Ordner wählen") }
    @Test fun SR_598716_AK_ycqg_ein_neues_Ordnerpaar_geht_vom_Handy_zum_NAS() {
        akku(true); hersteller("Google")
        konto(); handy("A"); java.io.File(nas, "A").mkdirs(); zu(Seite.PaarBearbeiten(null)); richteEin("A"); tippe("Vorschau ansehen"); warte("Abgleich starten")
        assertEquals(Richtung.ZUM_NAS, app.ablage.paare().single().richtung)
    }
    @Test fun SR_598716_AK_b9b5_jedes_Ordnerpaar_zeigt_seine_Richtung() {
        akku(true); hersteller("Google")
        konto(); for (n in listOf("A", "B")) { foto(n, "$n.jpg"); java.io.File(nas, n).mkdirs() }
        zu(Seite.PaarBearbeiten(null)); richteEin("A"); tippe("Vorschau ansehen"); warte("Abgleich starten")
        zu(Seite.PaarBearbeiten(null)); richteEin("B"); waehle("Beide"); rolle("Beide Fassungen behalten"); tippe("Vorschau ansehen"); warte("Abgleich starten")
        assertEquals(listOf("A" to Richtung.ZUM_NAS, "B" to Richtung.BEIDE), app.ablage.paare().map { it.nasOrdner to it.richtung })
        zu(Seite.Paar(1)); warte("DCIM/A"); rolle("Vom Handy zum NAS"); zu(Seite.Paar(2)); warte("DCIM/B"); rolle("In beide Richtungen")
        app.ablage.paare().forEach { app.ablage.bestaetige(it.id) }; vonHand(1, 2)
        zu(Seite.Start); warteAufZeile("A, 1 Datei, vom Handy zum NAS, aktuell"); warteAufZeile("B, 1 Datei, in beide Richtungen, aktuell")
    }
    @Test fun `eine neue Richtung fuehrt ueber die Vorschau`() {
        foto("A", "h.jpg"); val a = paar("A"); vonHand(a); aufsNas("A/n.jpg"); zu(Seite.PaarBearbeiten(a)); waehle("Beide"); rolle("kommt nicht von selbst zurück"); tippe("Vorschau ansehen")
        warte("1 Datei zum Handy."); assertEquals(false, app.ablage.paar(a)!!.bestaetigt); tippe("Abgleich starten"); ui.waitUntil(5_000) { app.ablage.paar(a)!!.bestaetigt }
        jetzt += 1000; vonHand(a); zu(Seite.Protokoll(null)); warte("1 zum Handy")
    }
    @Test fun `die Vorschau sagt, wenn der Platz auf dem Handy nicht reicht`() {
        aufsNas("A/n.jpg"); val a = paar("A", bestaetigt = false) { it.copy(richtung = Richtung.ZUM_HANDY) }; app.laeufer.ablageFuer = { object : de.fotoabgleich.kern.OrdnerAblage(it) { override fun freierPlatz() = 1_000L } }
        zu(Seite.Vorschau(a)); warte("reicht der freie Speicherplatz nicht")
    }
    @Test fun `ohne gelungenen Abgleich behauptet kein Ordner, aktuell zu sein`() {
        foto("A", "h.jpg"); val a = paar("A") { it.copy(richtung = Richtung.ZUM_HANDY) }; vonHand(a); zu(Seite.Start); warteAufZeile("A, 1 Datei, vom NAS zum Handy, aktuell"); warte("Abgeglichen bis")
        beimVerbinden = { throw Fehler(Fehlerart.NICHT_ERREICHBAR) }; jetzt += 1000; vonHand(a); zu(Seite.Paar(a)); zu(Seite.Start); warteAufZeile("A, 1 Datei, vom NAS zum Handy, nicht geprüft")
    }
    // Den Dialog dahinter prüft kein Test: Mit einem Textfeld im Dialog kommt Compose in Robolectric nie zur Ruhe.
    @Test fun `nur wer vom NAS holt, kann auf dem Handy einen neuen Ordner anlegen`() {
        konto(); handy("A"); zu(Seite.PaarBearbeiten(null)); tippe("Ordner wählen"); tippe("DCIM"); warte("A", false); ui.onNodeWithText("Neuer Ordner").assertDoesNotExist(); tippe("Abbrechen")
        waehle("Zum Handy"); rolle("Hole"); tippe("Ordner wählen"); warte("Neuer Ordner", false); tippe("DCIM"); warte("Neuer Ordner", false)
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
        warte("bitte das Passwort neu eingeben"); var n = 0; beimVerbinden = { n++ }; for (k in listOf("Verbindung testen", "Speichern")) { warte(k, false); ui.onNodeWithText(k).performClick(); ui.waitForIdle() }; assertEquals(0, n); assertEquals("nas.example", app.ablage.konten().single().adresse)
    }
    @Test fun `ein fremder Zielordner wird nur nach Rueckfrage uebernommen`() {
        akku(true); hersteller("Google")
        paar("A"); app.ablage.loeschePaar(1); foto("A", "a.jpg"); zu(Seite.PaarBearbeiten(null))
        tippe("Ordner wählen"); tippe("DCIM"); tippe("A"); tippe("Diesen Ordner wählen"); tippe("NAS-Ordner wählen"); tippe("A"); tippe("Diesen Ordner wählen"); tippe("Vorschau ansehen")
        warte("Ordner übernehmen?"); assertEquals(emptyList(), app.ablage.paare()); tippe("Übernehmen"); warte("Abgleich starten"); assertEquals("A", app.ablage.paare().single().nasOrdner)
    }

    @Test fun `die Startseite zeigt je Unterordner die Zahl der offenen Dateien`() {
        foto("Bilder", "Wandern/a.jpg"); foto("Bilder", "Events/b.jpg"); val a = paar("Bilder"); vonHand(a); repeat(2) { foto("Bilder", "Wandern/neu$it.jpg") }
        zu(Seite.Start); warteAufZeile("Wandern, 3 Dateien, vom Handy zum NAS, 2 zum NAS"); warteAufZeile("Events, 1 Datei, vom Handy zum NAS, aktuell"); warte("2 Dateien warten")
    }
    private fun warteAufZeile(text: String) { val m = androidx.compose.ui.test.hasContentDescription(text); ui.waitUntil("\"$text\" erscheint", 15_000) { runCatching { ui.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction())[0].performScrollToNode(m) }; ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() } }

    @Test fun `nach einem Lauf zeigt die Startseite keine alte Zahl`() {
        foto("A", "a.jpg"); val a = paar("A"); zu(Seite.Start); warte("1 Datei wartet")
        val halt = java.util.concurrent.CountDownLatch(1); val lauf = Thread.currentThread(); val echt = app.laeufer.quelleFuer
        // Das Auflisten für die Startseite bleibt hängen, wie bei sehr vielen Dateien. Der Lauf selbst kommt durch.
        app.laeufer.quelleFuer = { o -> val q = echt(o); object : de.fotoabgleich.kern.Quelle by q { override fun liste(stopp: () -> Boolean) = q.also { if (Thread.currentThread() != lauf) halt.await() }.liste(stopp) } }
        try { vonHand(a); warte("Gesichert bis"); ui.onNodeWithText("1 Datei wartet", true).assertDoesNotExist() } finally { halt.countDown() }
        warteAufZeile("A, 1 Datei, vom Handy zum NAS, aktuell")
    }

    @Test fun `ein geloeschter Ordner gilt nicht als gesichert`() {
        foto("A", "a.jpg"); val a = paar("A"); vonHand(a); zu(Seite.Start); warte("Gesichert bis")
        handy("A").deleteRecursively(); ui.runOnUiThread { ui.activity.recreate() }; warte("Ein Ordner fehlt"); ui.onNodeWithText("Gesichert bis", true).assertDoesNotExist()
    }
    @Test fun `waehrend eines Laufs gelten offene Ordner anderer Ordnerpaare nicht als aktuell`() {
        foto("A", "a.jpg"); foto("B", "b.jpg"); foto("C", "c.jpg"); val a = paar("A"); paar("B"); val c = paar("C"); vonHand(c)
        @Suppress("UNCHECKED_CAST") val aktiv = app.laeufer.aktiv as kotlinx.coroutines.flow.MutableStateFlow<Map<Long, Fortschritt?>>
        aktiv.value = mapOf(a to Fortschritt(Phase.UEBERTRAGEN, 0, 1, 0, 10, "a.jpg", 10, null, listOf(Ordnerstand("", 1, 1)))); zu(Seite.Start); warte("1 weiterer Ordner ist schon aktuell"); aktiv.value = emptyMap()
    }

    @Test fun `viele Ordner bleiben auf der Startseite zugeklappt`() {
        repeat(14) { foto("Bilder", "Ordner%02d/a.jpg".format(it)) }; val a = paar("Bilder"); vonHand(a); foto("Bilder", "Ordner13/neu.jpg")
        zu(Seite.Start); warteAufZeile("Ordner13, 2 Dateien, vom Handy zum NAS, 1 zum NAS"); rolle("Alle 14 Ordner")
        ui.onAllNodes(androidx.compose.ui.test.hasContentDescription("Ordner12", true)).assertCountEquals(0)
        tippe("Alle 14 Ordner"); warteAufZeile("Ordner12, 1 Datei, vom Handy zum NAS, aktuell")
    }

    @Test fun `der Verlauf nennt je Ordner die angekommenen Dateien`() {
        foto("Bilder", "Wandern/a.jpg"); foto("Bilder", "Wandern/b.jpg"); foto("Bilder", "c.jpg"); val a = paar("Bilder"); vonHand(a)
        zu(Seite.Protokoll(null)); warte("3 Dateien angekommen"); warte("Wandern"); warte("2 Dateien", false); tippe("Wandern"); warte("b.jpg")
        jetzt += 60_000; vonHand(a); warte("nichts Neues"); warte("3 Dateien angekommen")
    }

    /** Schreibt Bilder aller Ansichten, wenn BILDER_ORDNER gesetzt ist. Sie dienen nur der Durchsicht. */
    @Test fun `Bilder aller Ansichten, hell`() = bilder("hell")
    @Config(qualifiers = "+night") @Test fun `Bilder aller Ansichten, dunkel`() = bilder("dunkel")
    private fun bilder(art: String) {
        val ordner = System.getenv("BILDER_ORDNER")?.let { java.io.File(it, art).apply { mkdirs() } }
        akku(true); hersteller("Google"); jetzt = System.currentTimeMillis() - 26 * 3_600_000L
        fun bild(name: String) { ui.waitForIdle(); Thread.sleep(300); ui.waitForIdle(); ordner?.let { o -> val b = ui.activity.window.decorView.let { v -> android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }; java.io.File(o, "$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } } }
        bild("01-leer"); zu(Seite.KontoBearbeiten(null)); bild("02-konto")
        fun malen(ordner: String, n: Int, neu: Boolean = false) = repeat(n) { i -> foto("Bilder", "$ordner/IMG_${if (neu) 9 else 1}${"%03d".format(i)}.jpg", landschaft(ordner.hashCode() + i)) }
        listOf("Wandern" to 12, "Events" to 6, "Familie" to 9, "Garten" to 4, "Geburtstage" to 7, "Haustiere" to 5, "Radtouren" to 3, "Kochen" to 2, "Zoo" to 4, "Winter" to 3).forEach { (o, n) -> malen(o, n) }
        konto(); java.io.File(nas, "Fotos").mkdirs(); zu(Seite.PaarBearbeiten(null)); tippe("Ordner wählen"); tippe("DCIM"); tippe("Bilder"); tippe("Diesen Ordner wählen"); tippe("NAS-Ordner wählen"); tippe("Fotos"); tippe("Diesen Ordner wählen"); warte("10 Unterordner gefunden"); bild("04-einrichten-neu")
        val a = paar("Bilder", Zeitplan.Taeglich(LocalTime.of(2, 0))); repeat(2) { foto("WhatsApp", "W_$it.jpg", landschaft(it)) }
        zu(Seite.Start); warte("Noch nicht gesichert"); warteAufZeile("Wandern, 12 Dateien, vom Handy zum NAS, 12 zum NAS"); bild("03-vor-dem-ersten"); zu(Seite.PaarBearbeiten(a)); warte("10 Unterordner gefunden"); bild("04-einrichten"); tippe("täglich um 02:00 Uhr"); bild("05-zeitplan"); tippe("Beim Laden"); bild("05b-beim-laden"); tippe("Übernehmen"); bild("05c-satz")
        vonHand(a); jetzt += 24 * 3_600_000L; malen("Wandern", 8, true); malen("Events", 3, true); vonHand(a)
        zu(Seite.Start); warte("nichts Neues"); warteAufZeile("Zoo, 4 Dateien, vom Handy zum NAS, aktuell".replace("Zoo, 4", "Events, 9")); bild("06-gesichert")
        zu(Seite.Protokoll(null)); warte("11 Dateien angekommen"); Thread.sleep(1500); bild("07-verlauf"); zu(Seite.LaufDetail(app.ablage.laeufe(a).first().id)); warte("sind angekommen"); Thread.sleep(1000); bild("08-lauf")
        malen("Familie", 5, true); foto("Bilder", "Garten/neu.jpg", landschaft(3)); beimVerbinden = { throw Fehler(Fehlerart.NICHT_ERREICHBAR) }; jetzt += 3_600_000; vonHand(a)
        zu(Seite.Start); warte("antwortet nicht"); warteAufZeile("Familie, 14 Dateien, vom Handy zum NAS, 5 zum NAS, gestört"); ui.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(hasText("antwortet nicht", true)); bild("09-fehler")
        beimVerbinden = {}; zu(Seite.Paar(a)); warte("Zuletzt fehlgeschlagen"); bild("10-ordnerpaar"); jetzt += 60_000; vonHand(a)
        val b = paar("WhatsApp", bestaetigt = false); zu(Seite.Vorschau(b)); warte("Abgleich starten"); bild("11-vorschau"); zu(Seite.Einstellungen); warte("Ordnerpaare"); bild("12-einstellungen")
        akku(false); hersteller("HONOR"); zu(Seite.Hintergrund); bild("13-hintergrund"); akku(true); app.ablage.loeschePaar(b)
        @Suppress("UNCHECKED_CAST") val aktiv = app.laeufer.aktiv as kotlinx.coroutines.flow.MutableStateFlow<Map<Long, Fortschritt?>>
        aktiv.value = mapOf(a to Fortschritt(Phase.UEBERTRAGEN, 152, 412, 1_900_000_000, 5_200_000_000, "Events/Video_0412.mp4", 480_000_000, 62e6, listOf(Ordnerstand("Wandern", 120, 0), Ordnerstand("Events", 210, 178), Ordnerstand("Familie", 82, 82)))); zu(Seite.Start); warte("152 von 412"); warte("7 weitere Ordner"); bild("14-laeuft"); aktiv.value = emptyMap()
        // Beide Richtungen
        zu(Seite.PaarBearbeiten(a)); warte("10 Unterordner gefunden"); waehle("Beide"); warte("Gleiche"); bild("15-richtung"); tippe("Auf beiden Seiten geändert"); bild("16-konflikt"); tippe("Übernehmen")
        for (i in 0 until 3) aufsNas("Bilder/Urlaub/IMG_$i.jpg", landschaft(i + 40)); aufsNas("Bilder/Events/vom-pc.jpg", landschaft(60)); malen("Radtouren", 5, true); tippe("Vorschau ansehen"); warte("5 Dateien zum NAS, 4\u00a0zum\u00a0Handy."); bild("17-vorschau-beide"); app.ablage.bestaetige(a)
        jetzt = System.currentTimeMillis() - 3_600_000; vonHand(a); zu(Seite.Start); warte("nichts Neues"); warteAufZeile("Events, 10 Dateien, in beide Richtungen, aktuell"); ui.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(hasText("nichts Neues", true)); bild("18-start-beide")
        zu(Seite.Protokoll(null)); warte("Dateien angekommen"); Thread.sleep(1500); bild("19-verlauf-beide"); zu(Seite.LaufDetail(app.ablage.laeufe(a).first().id)); warte("sind angekommen"); Thread.sleep(1000); bild("20-lauf-beide"); zu(Seite.Paar(a)); warte("ist aktuell"); bild("21-ordnerpaar-beide")
        aktiv.value = mapOf(a to Fortschritt(Phase.UEBERTRAGEN, 31, 48, 190_000_000, 320_000_000, "Urlaub/IMG_1.jpg", 8_000_000, 62e6, listOf(Ordnerstand("Wandern", 20, 0), Ordnerstand("Events", 9, 3, 2), Ordnerstand("Urlaub", 19, 0, 12)))); zu(Seite.Start); warte("31 von 48"); bild("22-laeuft-beide"); aktiv.value = emptyMap()
        // Lange Namen mit Trennzeichen und der Hinweis zum Akku
        app.ablage.loeschePaar(a); foto("Foto-Wanderungen_Sommer", "a.jpg", landschaft(9)); val c = paar("Foto-Wanderungen_Sommer", Zeitplan.Taeglich(LocalTime.of(2, 0))); vonHand(c); akku(false); zu(Seite.Start); warte("schränkt die App"); bild("23-hinweis"); zu(Seite.Paar(c)); warte("ist aktuell"); bild("24-langer-name"); akku(true)
    }
    /** Ein gezeichnetes Bild, damit die Vorschaubilder etwas zeigen. */
    private fun landschaft(n: Int): ByteArray {
        val w = 800; val h = 600; val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); val z = java.util.Random(n.toLong())
        val p = android.graphics.Paint(); val ton = Math.floorMod(n * 137, 360); var i = 0; fun farbe(hell: Float) = android.graphics.Color.HSVToColor(floatArrayOf((ton + 50f * i++) % 360, 0.45f, hell))
        p.color = farbe(0.9f); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        repeat(3) { i -> p.color = farbe(0.75f - i * 0.2f); val x = z.nextInt(w).toFloat(); val y = 180f + i * 110; c.drawPath(android.graphics.Path().apply { moveTo(-200f, h.toFloat()); lineTo(x, y); lineTo(w + 200f, h.toFloat()); close() }, p) }
        return java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }
}
