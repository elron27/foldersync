package de.fotoabgleich.app

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.app.job.JobScheduler
import android.net.NetworkCapabilities
import android.os.Build
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fehler
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.Meldung
import de.fotoabgleich.kern.Meldungsart
import de.fotoabgleich.kern.Fortschritt
import de.fotoabgleich.kern.Richtung
import de.fotoabgleich.kern.Zeitplan
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val STUNDE = 3_600_000L

class LaeuferTest : AppTest() {
    private fun nasAus() { beimVerbinden = { throw Fehler(Fehlerart.NICHT_ERREICHBAR) } }
    private fun faellige(laedt: Boolean = false) = app.laeufer.faellige(app.laeufer.netz.wlan() ?: wlan, laedt)
    private fun nachPlan(laedt: Boolean = false) = app.laeufer.laufeFaellige(wlan, laedt) { false }

    // ---- Von Hand ----

    @Test fun `ein waehrend des Auflistens geloeschter Ordner gilt als nicht lesbar`() {
        val a = paar("A"); val echt = app.laeufer.quelleFuer
        app.laeufer.quelleFuer = { o -> val q = echt(o); object : de.fotoabgleich.kern.Quelle by q { override fun liste(stopp: () -> Boolean) = q.also { o.deleteRecursively() }.liste(stopp) } }
        assertNull(app.laeufer.ordner(app.ablage.paar(a)!!))
    }
    @Test fun SR_190af4_AK_cnn4_nur_das_gestartete_Ordnerpaar_laeuft() {
        foto("A", "a.jpg"); foto("B", "b.jpg"); val a = paar("A"); val b = paar("B")
        vonHand(a)
        assertEquals(listOf("a.jpg"), amNas("A")); assertEquals(emptyList(), amNas("B")); assertNull(letzter(b))
    }
    @Test fun SR_190af4_AK_wgkz_alle_abgleichen_erledigt_beide() {
        foto("A", "a.jpg"); foto("B", "b.jpg"); val a = paar("A"); val b = paar("B")
        vonHand(a, b)
        assertEquals(listOf("a.jpg"), amNas("A")); assertEquals(listOf("b.jpg"), amNas("B")); assertEquals(Ergebnis.ERFOLGREICH, letzter(b)!!.ergebnis)
        assertEquals(emptyMap<Long, Fortschritt?>(), app.laeufer.aktiv.value)
    }
    @Test fun `ohne WLAN gibt es keinen Start von Hand`() { imWlan(NetworkCapabilities.TRANSPORT_CELLULAR); assertEquals(Plan.Start.KEIN_WLAN, Plan.starteVonHand(app, listOf(paar("A")))) }

    /** Startet einen Lauf, der beim ersten Verbinden wartet, bis [waehrend] fertig ist. */
    private fun angehalten(paare: List<Long>, waehrend: () -> Unit) {
        val da = CountDownLatch(1); val weiter = CountDownLatch(1)
        beimVerbinden = { da.countDown(); weiter.await(20, TimeUnit.SECONDS) }
        val t = thread { vonHand(*paare.toLongArray()) }
        assertTrue(da.await(20, TimeUnit.SECONDS))
        try { waehrend() } finally { weiter.countDown(); t.join(20_000) }
    }
    @Test fun SR_c90bca_AK_ktkf_ein_zweiter_Start_desselben_Ordnerpaars_tut_nichts() {
        foto("A", "a.jpg"); val a = paar("A", Zeitplan.Stuendlich); jetzt += STUNDE
        angehalten(listOf(a)) { vonHand(a); nachPlan(); assertEquals(1, app.ablage.laeufe().size) }
        assertEquals(Ergebnis.ERFOLGREICH, app.ablage.laeufe().single().bericht.ergebnis)
    }
    // Der beendete Prozess ist nachgestellt: Der Lauf steht noch als laufend in der Datenbank, der Arbeitsspeicher ist leer.
    @Test fun SR_c90bca_AK_k07q_nach_einem_beendeten_Prozess_laeuft_der_naechste_Abgleich() {
        foto("A", "a.jpg"); val a = paar("A"); app.ablage.beginneLauf(app.ablage.paar(a)!!, Anlass.HAND, true, jetzt - 1000)
        app.ablage.schliesseVerwaisteLaeufe()
        assertEquals(Ergebnis.ABGEBROCHEN, letzter(a)!!.ergebnis)
        vonHand(a); assertEquals(Ergebnis.ERFOLGREICH, letzter(a)!!.ergebnis); assertEquals(listOf("a.jpg"), amNas("A"))
    }
    // Auch hier ist der beendete Prozess nachgestellt: Was der Läufer bis dahin notiert hat, steht schon in der Datenbank.
    @Test fun `nach einem beendeten Prozess nennt das Protokoll die schon angekommenen Dateien`() {
        val a = paar("A"); val id = app.ablage.beginneLauf(app.ablage.paar(a)!!, Anlass.HAND, true, jetzt)
        app.ablage.merkeAngekommen(id, listOf(Meldung("Wandern/a.jpg", Meldungsart.UEBERTRAGEN), Meldung("b.jpg", Meldungsart.ERSETZT)), 30); app.ablage.merkeAngekommen(id, listOf(Meldung("c.jpg", Meldungsart.UEBERTRAGEN)), 10)
        app.ablage.schliesseVerwaisteLaeufe()
        assertEquals(3 to 40L, letzter(a)!!.let { it.dateien to it.bytes }); assertEquals(setOf("Wandern/a.jpg", "b.jpg", "c.jpg"), app.ablage.angekommen(app.ablage.laeufe(a)).map { it.pfad }.toSet())
    }
    @Test fun `waehrend eines langen Laufs notiert der Laeufer, was angekommen ist, und am Ende steht jede Datei einmal da`() {
        repeat(4) { foto("A", "$it.jpg") }; val a = paar("A"); app.laeufer.takt = app.laeufer.takt.copy(verbindungen = 1)
        var mittendrin = -1; var n = 0
        zielHuelle = { z -> object : de.fotoabgleich.kern.Ziel by z { override fun teildatei(name: String, fortsetzen: Boolean, voraus: Int): de.fotoabgleich.kern.Teildatei { Thread.sleep(600); if (++n == 4) mittendrin = app.ablage.angekommen(app.ablage.laeufe(a)).size; return z.teildatei(name, fortsetzen, voraus) } } }
        vonHand(a); assertTrue(mittendrin in 1..3, "$mittendrin"); assertEquals(4, letzter(a)!!.dateien); assertEquals(listOf("0.jpg", "1.jpg", "2.jpg", "3.jpg"), app.ablage.angekommen(app.ablage.laeufe(a)).map { it.pfad }.sorted())
    }
    private fun amHandy(name: String) = handy(name).walk().filter { it.isFile }.map { it.relativeTo(handy(name)).path }.sorted().toList()
    private fun aufsNas(pfad: String, text: String = pfad) = java.io.File(nas, pfad).apply { parentFile!!.mkdirs(); writeText(text); setLastModified(1_700_000_000_000) }
    @Test fun `in beide Richtungen kommt auf beiden Seiten alles an und steht im Protokoll`() {
        val a = paar("A") { it.copy(richtung = Richtung.BEIDE) }; foto("A", "h.jpg"); aufsNas("A/Wandern/n.jpg")
        assertEquals(listOf(1, 1), app.laeufer.vorschau(app.ablage.paar(a)!!) { false }.let { listOf(it.uebertragen.size, it.holen.size) }); assertEquals(listOf("h.jpg"), amHandy("A"))
        vonHand(a); val b = letzter(a)!!; assertEquals(listOf<Any>(Ergebnis.ERFOLGREICH, 1, 1), listOf<Any>(b.ergebnis, b.hochgeladen, b.geholt))
        assertEquals(listOf("Wandern/n.jpg", "h.jpg"), amHandy("A")); assertEquals(listOf("Wandern/n.jpg", "h.jpg"), amNas("A"))
        assertEquals(setOf("h.jpg" to false, "Wandern/n.jpg" to true), app.ablage.angekommen(listOf(app.ablage.letzterLauf(a)!!)).map { it.pfad to it.zumHandy }.toSet())
        // Was auf dem Handy gelöscht wird, kommt nicht wieder, und auf dem NAS bleibt es liegen.
        java.io.File(handy("A"), "Wandern/n.jpg").delete(); jetzt += 1000; vonHand(a); assertEquals(0, letzter(a)!!.dateien); assertEquals(listOf("h.jpg"), amHandy("A")); assertEquals(2, amNas("A").size)
    }
    @Test fun `vom NAS zum Handy bleibt das NAS unveraendert`() {
        val a = paar("A") { it.copy(richtung = Richtung.ZUM_HANDY) }; foto("A", "h.jpg"); aufsNas("A/n.jpg"); vonHand(a)
        assertEquals(listOf("h.jpg", "n.jpg"), amHandy("A")); assertEquals(listOf("n.jpg"), amNas("A")); assertEquals(0, app.laeufer.offen(app.ablage.paar(a)!!))
    }
    @Test fun `vom Handy zum NAS wird auf dem Handy nichts angelegt`() {
        val a = paar("A"); foto("A", "h.jpg"); aufsNas("A/n.jpg"); app.laeufer.ablageFuer = { error("Zugriff auf das Handy") }; vonHand(a)
        assertEquals(Ergebnis.ERFOLGREICH, letzter(a)!!.ergebnis); assertEquals(listOf("h.jpg"), amHandy("A"))
    }
    @Test fun `eine neue Richtung beendet einen Abgleich nach den alten Regeln`() {
        val a = paar("A") { it.copy(richtung = Richtung.BEIDE) }; aufsNas("A/n.jpg")
        beimVerbinden = { beimVerbinden = {}; app.laeufer.aendere(app.ablage.paar(a)!!.copy(richtung = Richtung.ZUM_NAS)) }; vonHand(a)
        assertEquals(Ergebnis.ABGEBROCHEN, letzter(a)!!.ergebnis); assertEquals(emptyList(), amHandy("A"))
    }
    @Test fun `wer nicht mehr vom NAS holt, behaelt keine Reste`() {
        val a = paar("A") { it.copy(richtung = Richtung.BEIDE) }; val ablage = de.fotoabgleich.kern.OrdnerAblage(handy("A")); ablage.ordnerAnlegen(de.fotoabgleich.kern.Namen.TEILE)
        val teil = java.io.File(handy("A"), "${de.fotoabgleich.kern.Namen.TEILE}/${de.fotoabgleich.kern.Namen.teilName("n.jpg")}").apply { writeText("halb") }; val fremd = java.io.File(teil.parentFile, "notiz.txt").apply { writeText("x") }
        app.laeufer.aendere(app.ablage.paar(a)!!.copy(richtung = Richtung.ZUM_NAS)); assertEquals(listOf(false, true), listOf(teil.exists(), fremd.exists()))
    }

    @Test fun SR_ed76c4_AK_kx8c_Abbrechen_beendet_den_Lauf_und_steht_im_Protokoll() {
        foto("A", "a.jpg"); val a = paar("A")
        angehalten(listOf(a)) { app.laeufer.brichAb(a) }
        assertEquals(Ergebnis.ABGEBROCHEN, letzter(a)!!.ergebnis); assertEquals("abgebrochen", letzter(a)!!.ergebnis.text); assertEquals(emptyList(), amNas("A"))
        beimVerbinden = {}; vonHand(a); assertEquals(Ergebnis.ERFOLGREICH, letzter(a)!!.ergebnis)
    }
    @Test fun SR_ed76c4_AK_b8vf_alle_abbrechen_beginnt_kein_weiteres_Ordnerpaar() {
        foto("A", "a.jpg"); foto("B", "b.jpg"); val a = paar("A"); val b = paar("B")
        angehalten(listOf(a, b)) { assertEquals(setOf(a, b), app.laeufer.aktiv.value.keys); app.laeufer.brichAlleAb() }
        assertEquals(Ergebnis.ABGEBROCHEN, letzter(a)!!.ergebnis); assertNull(letzter(b)); assertEquals(emptyList(), amNas("B"))
    }
    @Test fun `ein neuer Start waehrend einer laufenden Runde bleibt abbrechbar`() {
        foto("A", "a.jpg"); foto("B", "b.jpg"); val a = paar("A"); val b = paar("B")
        val inB = CountDownLatch(1); val weiterB = CountDownLatch(1); val inA2 = CountDownLatch(1); val weiterA2 = CountDownLatch(1)
        beimVerbinden = { when {
            app.ablage.letzterLauf(b)?.bericht?.ergebnis == Ergebnis.LAEUFT -> { inB.countDown(); weiterB.await(20, TimeUnit.SECONDS) }
            app.ablage.laeufe(a).size == 2 -> { inA2.countDown(); weiterA2.await(20, TimeUnit.SECONDS) }
        } }
        val runde = thread { vonHand(a, b) }; assertTrue(inB.await(20, TimeUnit.SECONDS))
        val zweiter = thread { vonHand(a) }
        while (a !in app.laeufer.aktiv.value) Thread.sleep(5)
        weiterB.countDown(); runde.join(20_000); assertTrue(inA2.await(20, TimeUnit.SECONDS))
        assertTrue(a in app.laeufer.aktiv.value); vonHand(a); assertEquals(2, app.ablage.laeufe(a).size)
        app.laeufer.brichAb(a); weiterA2.countDown(); zweiter.join(20_000); assertEquals(Ergebnis.ABGEBROCHEN, letzter(a)!!.ergebnis)
    }
    @Test fun SR_fbd91d_AK_qk4j_ein_Lauf_mit_Fehlern_aendert_den_letzten_vollstaendigen_Abgleich_nicht() {
        foto("A", "a.jpg"); val a = paar("A"); vonHand(a); val zuvor = app.ablage.paar(a)!!.zuletztVollstaendig!!
        jetzt += STUNDE; foto("A", "b.jpg"); nasAus(); vonHand(a)
        assertEquals(Ergebnis.FEHLGESCHLAGEN, letzter(a)!!.ergebnis); assertEquals(zuvor, app.ablage.paar(a)!!.zuletztVollstaendig); assertEquals(1, app.laeufer.offen(app.ablage.paar(a)!!))
    }
    @Test fun `nicht mehr lesbares Passwort nennt den Grund`() { val a = paar("A"); app.tresor = Tresor { javax.crypto.spec.SecretKeySpec(ByteArray(32), "AES") }; vonHand(a); assertEquals(Fehlerart.PASSWORT_FEHLT, letzter(a)!!.fehlerart) }

    // ---- Rechte ----

    private fun nichtsOhne(recht: Fehlerart) {
        val a = paar("A"); foto("A", "a.jpg"); vonHand(a)
        assertEquals(Ergebnis.FEHLGESCHLAGEN, letzter(a)!!.ergebnis); assertEquals(recht, letzter(a)!!.fehlerart); assertEquals(emptyList(), amNas("A"))
    }
    @Test fun SR_e9f716_AK_stdq_ohne_Leserecht_wird_nichts_uebertragen() { rechte(alleDateien = false); nichtsOhne(Fehlerart.BERECHTIGUNG_DATEIEN) }
    @Test fun SR_e9f716_AK_hctp_nur_ausgewaehlte_Fotos_reichen_nicht() { rechte(ohne = arrayOf(READ_MEDIA_IMAGES)); shadowOf(app).grantPermissions(READ_MEDIA_VISUAL_USER_SELECTED); nichtsOhne(Fehlerart.BERECHTIGUNG_MEDIEN) }
    @Test fun SR_4ae884_AK_hh9v_ohne_Recht_auf_Standortdaten_wird_nichts_uebertragen() { rechte(ohne = arrayOf(ACCESS_MEDIA_LOCATION)); nichtsOhne(Fehlerart.BERECHTIGUNG_STANDORT); assertTrue("Standortdaten" in Fehlerart.BERECHTIGUNG_STANDORT.text) }
    // Robolectric kennt Android 17 noch nicht, nur die Versionsnummer ist hier 37.
    private fun android17(tu: () -> Unit) { val alt = Build.VERSION.SDK_INT; try { ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 37); tu() } finally { ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", alt) } }
    @Test fun SR_2d11cf_AK_c9gw_fehlendes_Netzrecht_heisst_nicht_NAS_nicht_erreichbar() = android17 { nichtsOhne(Fehlerart.BERECHTIGUNG_NETZ); assertTrue("Berechtigung" in letzter(1)!!.text && "fehlt" in letzter(1)!!.text) }
    @Test fun SR_b459b7_AK_pwr1_Verbindungstest_nennt_die_fehlende_Berechtigung() = android17 { assertEquals(Fehlerart.BERECHTIGUNG_NETZ, assertFailsWith<Fehler> { app.laeufer.teste(Konto(0, "nas", 445, "x", "y"), "z") }.art) }

    // ---- Zeitplan. Geprüft wird die Entscheidung der App, nicht das Wecken durch Android. ----

    private fun stuendlich(aendere: (Ordnerpaar) -> Ordnerpaar = { it }): Long { foto("A", "a.jpg"); return paar("A", Zeitplan.Stuendlich, aendere = aendere).also { jetzt += STUNDE } }

    @Test fun `stuendlicher Plan laeuft einmal je Stunde`() {
        val a = stuendlich(); nachPlan(); assertEquals(listOf("a.jpg"), amNas("A")); nachPlan(); assertEquals(1, app.ablage.laeufe().size)
        jetzt += STUNDE; nachPlan(); assertEquals(2, app.ablage.laeufe().size); assertEquals(Anlass.ZEITPLAN, app.ablage.letzterLauf(a)!!.anlass)
    }
    @Test fun SR_25b5b7_AK_g2zj_kein_Start_ueber_Mobilfunk_oder_begrenztes_WLAN() {
        stuendlich()
        imWlan(NetworkCapabilities.TRANSPORT_CELLULAR); assertEquals(emptyList(), app.laeufer.faellige(wlan, false)); assertEquals(emptyList(), app.laeufer.faellige(null, false))
        imWlan(begrenzt = true); assertEquals(emptyList(), faellige())
    }
    @Test fun SR_25b5b7_AK_gj77_Start_im_WLAN_ohne_Standortrecht() { val a = stuendlich(); assertEquals(listOf(a), faellige()); nachPlan(); assertEquals(Ergebnis.ERFOLGREICH, letzter(a)!!.ergebnis) }
    @Test fun SR_25b5b7_AK_t308_kein_Start_im_falschen_WLAN() { stuendlich { it.copy(wlans = setOf("A")) }; imWlan(name = "B"); assertEquals(emptyList(), faellige()); imWlan(name = null); assertEquals(emptyList(), faellige()) }
    @Test fun SR_25b5b7_AK_y8r0_Start_im_gewaehlten_WLAN() { val a = stuendlich { it.copy(wlans = setOf("A")) }; imWlan(name = "A"); assertEquals(listOf(a), faellige()) }
    @Test fun SR_2e0c93_AK_bdkm_kein_Start_ohne_Laden() { stuendlich { it.copy(nurBeimLaden = true) }; assertEquals(emptyList(), faellige(laedt = false)) }
    @Test fun SR_2e0c93_AK_zdvd_Start_beim_Laden() { val a = stuendlich { it.copy(nurBeimLaden = true) }; assertEquals(listOf(a), faellige(laedt = true)) }
    // Ob Android nach dem Anstecken wirklich weckt, zeigt erst der Test am Handy.
    private fun strom(an: Boolean, prozent: Int = 50) { app.strom.lies = { an to prozent } }
    private fun beimLaden(): Long { strom(false); foto("A", "a.jpg"); return paar("A", Zeitplan.BeimLaden) }
    @Test fun SR_3c70f8_AK_qm41_Anstecken_startet_den_Abgleich() { val a = beimLaden(); strom(true); nachPlan(); assertEquals(listOf("a.jpg"), amNas("A")); assertEquals(Anlass.ZEITPLAN, app.ablage.letzterLauf(a)!!.anlass) }
    @Test fun SR_3c70f8_AK_k2gm_ohne_Ladegeraet_kein_Start() { beimLaden(); assertEquals(emptyList(), faellige()); jetzt += 30 * STUNDE; assertEquals(emptyList(), faellige()) }
    @Test fun SR_3c70f8_AK_ywxv_am_selben_Ladegeraet_kein_zweiter_Start() {
        val a = beimLaden(); strom(true); nachPlan(); repeat(22) { jetzt += STUNDE; assertEquals(emptyList(), faellige(laedt = true)) }
        // Nach fast einem Tag am Strom ist er wieder an der Reihe.
        jetzt += STUNDE; assertEquals(listOf(a), faellige(laedt = true))
    }
    @Test fun SR_3c70f8_AK_c4xm_kommt_das_WLAN_spaeter_startet_er_dann() {
        val a = beimLaden(); strom(true); imWlan(NetworkCapabilities.TRANSPORT_CELLULAR); assertEquals(emptyList(), app.laeufer.faellige(wlan, true))
        jetzt += STUNDE; imWlan(); assertEquals(listOf(a), faellige())
    }
    @Test fun SR_3c70f8_AK_t73m_erneutes_Anstecken_startet_erneut() {
        val a = beimLaden(); strom(true); nachPlan(); jetzt += STUNDE; strom(false); assertEquals(emptyList(), faellige()); jetzt += STUNDE; strom(true); assertEquals(listOf(a), faellige())
        // Auch wenn die App das Abstecken nicht mitbekommen hat.
        nachPlan(); jetzt += STUNDE; strom(true, 40); assertEquals(listOf(a), faellige())
    }
    @Test fun `beim Laden unterbrochen geht es weiter, bei ausgeschaltetem NAS nach drei Stunden`() {
        val a = beimLaden(); strom(true); var n = 0; app.laeufer.laufeFaellige(wlan, true) { n++ > 2 }; assertEquals(Ablage.TEXT_UNTERBROCHEN, letzter(a)!!.text); assertEquals(listOf(a), faellige())
        nasAus(); nachPlan(); jetzt += STUNDE; assertEquals(emptyList(), faellige()); jetzt += STUNDE; assertEquals(emptyList(), faellige()); jetzt += STUNDE; assertEquals(listOf(a), faellige())
    }
    @Test fun `der Abgleich beim Laden meldet keine ausgebliebenen Termine, warnt aber nach sieben Tagen`() {
        val a = beimLaden(); jetzt += 8 * 24 * STUNDE; assertEquals(emptyList(), app.laeufer.ausgeblieben(app.ablage.paar(a)!!))
        assertTrue(de.fotoabgleich.kern.warnungFaellig(jetzt, null, app.ablage.paar(a)!!.zeitplanSeit))
    }
    @Test fun `ein Auftrag mit altem Takt wird ersetzt, ein passender bleibt`() {
        val js = app.getSystemService(JobScheduler::class.java); paar("A", Zeitplan.BeimLaden)
        js.schedule(android.app.job.JobInfo.Builder(Plan.LADEN, android.content.ComponentName(app, AbgleichDienst::class.java)).setPeriodic(STUNDE).setPersisted(true).build())
        Plan.richteEin(app); val neu = js.getPendingJob(Plan.LADEN)!!; assertEquals(STUNDE / 4, neu.intervalMillis); assertTrue(neu.isRequireCharging)
        Plan.richteEin(app); assertTrue(neu === js.getPendingJob(Plan.LADEN))
    }
    @Test fun `ohne bestaetigte Vorschau startet kein Zeitplan`() { paar("A", Zeitplan.Stuendlich, bestaetigt = false); jetzt += STUNDE; assertEquals(emptyList(), faellige()) }
    @Test fun SR_e9634b_AK_xbfb_faellige_Vollpruefung_laeuft_sobald_das_Handy_laedt() {
        val a = paar("A", Zeitplan.Taeglich(LocalTime.MIDNIGHT)); app.laeufer.zone = { java.time.ZoneOffset.UTC }
        jetzt += 24 * STUNDE; nachPlan(); assertTrue(letzter(a)!!.vollstaendigGeprueft)
        jetzt += 24 * STUNDE; nachPlan(laedt = false)
        // Ohne Medienindex prüft der Test immer alles. Für diesen Fall zählt, wann die letzte Prüfung war.
        app.ablage.writableDatabase.execSQL("UPDATE paar SET geprueft=${jetzt - 24 * STUNDE}")
        jetzt += 4 * STUNDE; assertEquals(emptyList(), faellige(laedt = false)); assertEquals(listOf(a), faellige(laedt = true))
        nachPlan(laedt = true); assertTrue(letzter(a)!!.vollstaendigGeprueft); assertEquals(emptyList(), faellige(laedt = true))
    }
    @Test fun `von Android unterbrochen geht es beim naechsten Wecken weiter, bei ausgeschaltetem NAS nach drei Stunden`() {
        val a = paar("A", Zeitplan.Taeglich(LocalTime.MIDNIGHT)); app.laeufer.zone = { java.time.ZoneOffset.UTC }; jetzt += 24 * STUNDE
        var n = 0; app.laeufer.laufeFaellige(wlan, false) { n++ > 2 }
        assertEquals(Ergebnis.ABGEBROCHEN, letzter(a)!!.ergebnis); assertEquals(Ablage.TEXT_UNTERBROCHEN, letzter(a)!!.text); assertEquals(listOf(a), faellige())
        nasAus(); nachPlan(); assertEquals(Fehlerart.NICHT_ERREICHBAR, letzter(a)!!.fehlerart); assertEquals(emptyList(), faellige())
        jetzt += 3 * STUNDE; assertEquals(listOf(a), faellige())
    }
    // Ob Android nach einem Neustart wirklich weckt, zeigt erst der Test am Handy.
    @Test fun SR_07e844_AK_nywy_die_Auftraege_ueberstehen_einen_Neustart() {
        val js = app.getSystemService(JobScheduler::class.java)
        Plan.richteEin(app); assertEquals(0, js.allPendingJobs.size)
        val a = paar("A", Zeitplan.Taeglich(LocalTime.of(20, 0))); Plan.richteEin(app)
        assertEquals(setOf(Plan.TAKT, Plan.LADEN, Plan.WACHE), js.allPendingJobs.map { it.id }.toSet()); assertTrue(js.allPendingJobs.all { it.isPersisted && it.isPeriodic })
        assertTrue(js.getPendingJob(Plan.LADEN)!!.isRequireCharging)
        app.ablage.loeschePaar(a); Plan.richteEin(app); assertEquals(0, js.allPendingJobs.size)
    }

    // ---- Benachrichtigungen ----

    @Test fun SR_2f4570_AK_rn28_Benachrichtigung_nennt_Ordnerpaar_und_Fehler() {
        stuendlich(); nasAus(); nachPlan()
        val m = meldungen.single().inhalt(); assertTrue("A" in m && "nicht erreichbar" in m, m)
    }
    @Test fun SR_2f4570_AK_wh00_Antippen_oeffnet_das_Protokoll_dieses_Abgleichs() {
        val a = stuendlich(); nasAus(); nachPlan()
        val i = shadowOf(meldungen.single().contentIntent).savedIntent
        assertEquals(HauptActivity::class.java.name, i.component!!.className); assertEquals(app.ablage.letzterLauf(a)!!.id, i.getLongExtra(Meldungen.ZU_LAUF, 0))
    }
    @Test fun SR_2f4570_AK_n8rd_ohne_Fehler_keine_Benachrichtigung() {
        stuendlich(); nachPlan(); assertEquals(0, meldungen.size)
        jetzt += STUNDE; nasAus(); nachPlan(); assertEquals(1, meldungen.size)
        jetzt += STUNDE; beimVerbinden = {}; nachPlan(); assertEquals(0, meldungen.size)
    }
    private fun warnen(tage: Int): List<String> { val a = stuendlich(); nachPlan(); app.meldungen.pruefeWarnungen(app.ablage, app.ablage.paar(a)!!.zuletztVollstaendig!! + tage * 24 * STUNDE); return meldungen.map { it.inhalt() } }
    @Test fun SR_7d046f_AK_grgv_nach_sieben_Tagen_warnt_die_App() { val m = warnen(7); assertTrue("A" in m.single() && "7 Tagen" in m.single(), "$m") }
    @Test fun SR_7d046f_AK_xv5b_nach_sechs_Tagen_warnt_sie_nicht() = assertEquals(emptyList(), warnen(6))
}
