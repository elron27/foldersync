package de.fotoabgleich.app

import de.fotoabgleich.kern.Filter
import de.fotoabgleich.kern.Filterart
import de.fotoabgleich.kern.Konfliktregel
import de.fotoabgleich.kern.Richtung
import de.fotoabgleich.kern.Stand
import de.fotoabgleich.kern.Teilstand
import de.fotoabgleich.kern.Zeitplan
import org.junit.Test
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AblageTest : AppTest() {
    private val voll = { p: Ordnerpaar -> p.copy(richtung = Richtung.BEIDE, konfliktregel = Konfliktregel.HANDY_GEWINNT, filter = listOf(Filter(Filterart.ENDUNG, "tmp", true), Filter(Filterart.ORDNER, "Ä/b \"c\"", false)), grosseVideosPruefen = false, nurBeimLaden = true, wlans = setOf("A, B", "C")) }

    @Test fun SR_b28b8b_AK_d3s6_zwei_Ordnerpaare_stehen_in_der_Liste() {
        paar("Kamera"); paar("Bilder")
        assertEquals(listOf("Kamera" to "Kamera", "Bilder" to "Bilder"), app.ablage.paare().map { it.name to it.nasOrdner })
    }

    @Test fun SR_b28b8b_AK_wyn9_Ordnerpaar_ist_nach_einem_Neustart_unveraendert_da() {
        val l = paar("Laden", Zeitplan.BeimLaden); assertEquals(Zeitplan.BeimLaden, app.ablage.paar(l)!!.zeitplan); app.ablage.loeschePaar(l)
        val id = paar("Kamera", Zeitplan.Taeglich(LocalTime.of(3, 5)), aendere = voll)
        val vorher = app.ablage.paar(id)
        app.ablage.close()
        val neu = Ablage(app)
        assertEquals(vorher, neu.paar(id)); assertEquals(app.tresor.entschluessele(neu.passwort(vorher!!.kontoId)!!), "geheim")
        neu.close()
    }

    @Test fun SR_b28b8b_AK_dh3c_Loeschen_eines_Ordnerpaars_laesst_alle_Dateien_stehen() {
        foto("Kamera", "a.jpg"); val id = paar("Kamera"); vonHand(id)
        fun bild() = (speicher.walk() + nas.walk()).filter { it.isFile }.associate { it.path to it.readBytes().toList() }
        val vorher = bild(); assertTrue(vorher.size >= 3)
        app.ablage.loeschePaar(id)
        assertEquals(vorher, bild()); assertEquals(emptyList(), app.ablage.paare()); assertEquals(emptyList(), app.ablage.gedaechtnis(id).staende())
        assertEquals("Kamera", app.ablage.laeufe().single().name)
    }

    @Test fun SR_11cabe_AK_ht1y_Passwort_steht_in_keiner_Datei_der_App_im_Klartext() = pruefeDateien()
    // Der Keystore ist hier ersetzt, das Systemprotokoll ist das von Robolectric. Export gibt es in Stufe 1 nicht.
    @Test fun SR_11cabe_AK_qgrc_Passwort_steht_weder_im_Protokoll_noch_in_der_Sicherung() {
        pruefeDateien()
        val i = app.applicationInfo
        assertEquals(0, i.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP)
        assertFalse(ShadowLog.getLogs().any { GEHEIM in "${it.msg} ${it.throwable?.stackTraceToString()}" })
        assertFalse(app.ablage.laeufe().any { GEHEIM in it.toString() })
    }
    private fun pruefeDateien() {
        foto("Kamera", "a.jpg"); konto(GEHEIM); val id = paar("Kamera")
        vonHand(id)
        beimVerbinden = { throw de.fotoabgleich.kern.Fehler(de.fotoabgleich.kern.Fehlerart.ANMELDUNG) }; vonHand(id)
        val dateien = app.dataDir.walk().filter { it.isFile }.toList() + File(app.getDatabasePath("x").parent!!).walk().filter { it.isFile }
        assertTrue(dateien.any { it.name == "fotoabgleich.db" })
        for (f in dateien) for (kodierung in listOf(Charsets.UTF_8, Charsets.UTF_16LE)) assertFalse(GEHEIM.toByteArray(kodierung).toList().let { g -> f.readBytes().toList().windowed(g.size).any { it == g } }, f.path)
        assertEquals(GEHEIM, app.tresor.entschluessele(app.ablage.passwort(konto())!!))
    }

    @Test fun `Tresor verschluesselt jedes Mal anders und meldet einen fremden Schluessel`() {
        val a = app.tresor.verschluessele("x"); assertNotEquals(a.toList(), app.tresor.verschluessele("x").toList())
        assertNull(Tresor { javax.crypto.spec.SecretKeySpec(ByteArray(32), "AES") }.entschluessele(a)); assertNull(app.tresor.entschluessele(ByteArray(3)))
    }

    @Test fun `Gedaechtnis gibt alles unveraendert zurueck und trennt die Ordnerpaare`() {
        val a = app.ablage.gedaechtnis(paar("A")); val b = app.ablage.gedaechtnis(paar("B"))
        val s = Stand("ä/'x\".jpg", 1, 2, "ä/ｘ.jpg", 3, 4, "abc", fehltAmNas = true, erneut = true, handyWeg = true)
        a.merke(listOf(s, Stand("y", 1, 1, "y", 1, 1, "s"))); a.merke(listOf(s.copy(erneut = false)))
        assertEquals(setOf(s.copy(erneut = false), Stand("y", 1, 1, "y", 1, 1, "s")), a.staende().toSet()); assertEquals(emptyList(), b.staende())
        a.merkeTeil(Teilstand("v", 9, 8, 1)); a.merkeTeil(Teilstand("v", 9, 8, 5)); assertEquals(listOf(Teilstand("v", 9, 8, 5)), a.teile()); a.vergissTeil("v"); assertEquals(emptyList(), a.teile())
        a.marke = "m|1"; a.freigegebeneErsetzungen = 7; a.nachholen = setOf("p", "q"); a.nachholen = setOf("q")
        assertEquals(listOf("m|1", 7, setOf("q")), listOf(a.marke, a.freigegebeneErsetzungen, a.nachholen)); assertEquals(listOf(null, 0, emptySet<String>()), listOf(b.marke, b.freigegebeneErsetzungen, b.nachholen))
        a.merkeErsetzung(1000); a.merkeErsetzung(2000); assertEquals(1, a.ersetzungenSeit(1500)); assertEquals(0, b.ersetzungenSeit(0))
    }

    @Test fun `geaenderte Filter verlangen eine vollstaendige Pruefung`() {
        val id = paar("A"); app.ablage.gedaechtnis(id).marke = "m"
        app.ablage.speichere(app.ablage.paar(id)!!.copy(nurBeimLaden = true)); assertEquals("m", app.ablage.gedaechtnis(id).marke)
        app.ablage.speichere(app.ablage.paar(id)!!.copy(filter = listOf(Filter(Filterart.ENDUNG, "x", true)))); assertNull(app.ablage.gedaechtnis(id).marke)
    }
    @Test fun `ein laufender Abgleich setzt nach geaendertem Filter keine alte Marke`() {
        val id = paar("A"); val imLauf = app.ablage.gedaechtnis(id)
        app.ablage.speichere(app.ablage.paar(id)!!.copy(filter = listOf(Filter(Filterart.ENDUNG, "x", true)))); imLauf.marke = "alt"; assertNull(app.ablage.gedaechtnis(id).marke)
    }

    @Test fun `eine neue Richtung verlangt Vorschau, vollstaendige Pruefung und neue Erlaubnis`() {
        val id = paar("A"); val g = app.ablage.gedaechtnis(id)
        fun stelle(r: Richtung, k: Konfliktregel = Konfliktregel.BEIDE_BEHALTEN): List<Any?> { app.ablage.bestaetige(id); g.freigegebeneErsetzungen = 2; app.ablage.gedaechtnis(id).marke = "m"; app.ablage.speichere(app.ablage.paar(id)!!.copy(richtung = r, konfliktregel = k)); return app.ablage.paar(id)!!.let { listOf(it.richtung, it.konfliktregel, it.bestaetigt, app.ablage.gedaechtnis(id).marke, g.freigegebeneErsetzungen) } }
        assertEquals(listOf(Richtung.BEIDE, Konfliktregel.BEIDE_BEHALTEN, false, null, 0), stelle(Richtung.BEIDE))
        assertEquals(listOf(Richtung.BEIDE, Konfliktregel.NAS_GEWINNT, true, "m", 0), stelle(Richtung.BEIDE, Konfliktregel.NAS_GEWINNT))
        // Fällt nur ein Weg weg, kommt nichts Unerwartetes dazu.
        assertEquals(listOf(Richtung.ZUM_HANDY, Konfliktregel.BEIDE_BEHALTEN, true, null, 0), stelle(Richtung.ZUM_HANDY))
        assertEquals(listOf(Richtung.ZUM_NAS, Konfliktregel.BEIDE_BEHALTEN, false, null, 0), stelle(Richtung.ZUM_NAS))
        val imLauf = app.ablage.gedaechtnis(id); app.ablage.speichere(app.ablage.paar(id)!!.copy(richtung = Richtung.BEIDE)); imLauf.marke = "alt"; assertNull(app.ablage.gedaechtnis(id).marke)
    }

    @Test fun `ein benutztes Konto laesst sich nicht loeschen`() {
        val id = paar("A"); val k = app.ablage.paar(id)!!.kontoId
        assertFalse(app.ablage.loescheKonto(k)); app.ablage.loeschePaar(id); assertTrue(app.ablage.loescheKonto(k)); assertEquals(emptyList(), app.ablage.konten())
    }
    private companion object { const val GEHEIM = "Zq7-unverwechselbar-91" }

    @Test fun `jeder Ordner behaelt seine Farbe`() {
        val zehn = (0 until ORDNERFARBEN_ANZAHL).map { 1L to "Ordner$it" }
        val erst = app.ablage.farbnummern(zehn); assertEquals(ORDNERFARBEN_ANZAHL, erst.values.toSet().size)
        // Neue Ordner und ein anderes Ordnerpaar mit gleichen Namen ändern nichts an den vergebenen Farben, auch nicht nach einem Neustart.
        val mehr = app.ablage.farbnummern(listOf(1L to "Aaa", 2L to "Ordner0", 2L to "") + zehn.reversed())
        assertEquals(erst, mehr.filterKeys { it in erst }); assertEquals(3, mehr.filterKeys { it !in erst }.values.toSet().size)
        Ablage(app).use { assertEquals(mehr, it.farbnummern(mehr.keys.toList())) }
    }
}
