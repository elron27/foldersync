package de.fotoabgleich.kern

import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FortschrittTest {
    @Test fun `die Geschwindigkeit folgt den letzten zehn Sekunden`() {
        var s = 0.0; var bytes = 0L; val t = Tempomesser { (s * 1e9).toLong() }
        assertNull(t.melde(0)); s = 0.5; assertNull(t.melde(5))
        repeat(40) { s += 0.5; bytes += 50; t.melde(bytes) }; assertEquals(100.0, t.melde(bytes)!!, 1.0)
        // Danach geht es viermal so schnell, nach einem ganzen Fenster zählt nur noch das.
        repeat(24) { s += 0.5; bytes += 200; t.melde(bytes) }; assertEquals(400.0, t.melde(bytes)!!, 4.0)
        // Ein verworfener Versuch zählt zurück, die Anzeige wird dabei nicht negativ.
        assertEquals(0.0, t.melde(0))
    }

    @Test fun `die Restzeit ergibt sich aus Rest und Geschwindigkeit`() {
        assertEquals(30_000, Fortschritt(Phase.UEBERTRAGEN, bytes = 1_000, bytesGesamt = 4_000, bytesProSekunde = 100.0).restMs)
        assertNull(Fortschritt(Phase.UEBERTRAGEN, bytesGesamt = 4_000).restMs)
        assertNull(Fortschritt(Phase.UEBERTRAGEN, bytesGesamt = 4_000, bytesProSekunde = 0.0).restMs)
    }

    @Test fun `offene Dateien zaehlen je Ordner der obersten Ebene`() {
        fun e(p: String, g: Long = 1) = Eintrag(p, g, 1_000)
        val staende = listOf("Wandern/a.jpg", "Wandern/Alpen/b.jpg", "x.jpg").map { Stand(it, 1, 1_000, it, 1, 1_000, "") }
        val liste = Auflistung(listOf(e("Wandern/a.jpg"), e("Wandern/Alpen/b.jpg", 2), e("Wandern/c.jpg"), e("x.jpg"), e("Events/d.jpg"), e("Events/d.tmp"), e(".pending-1-y.jpg"), e("Wandern/.nomedia")))
        assertEquals(
            setOf(Ordnerstand("Wandern", 3, 2), Ordnerstand("", 1, 0), Ordnerstand("Events", 1, 1)),
            ordnerstaende(liste, listOf(Filter(Filterart.ENDUNG, "tmp", true)), staende).toSet(),
        )
    }

    @Test fun `eine uebersprungene Datei zaehlt nicht als angekommen`(@org.junit.jupiter.api.io.TempDir ordner: java.io.File) {
        val handy = ordner.resolve("handy").apply { mkdirs() }; val nas = ordner.resolve("nas").apply { mkdirs() }
        handy.resolve("a.jpg").apply { writeText("a"); setLastModified(1_700_000_000_000) }; handy.resolve("frisch.jpg").apply { writeText("b"); setLastModified(1_700_000_000_001) }
        val paar = Paar("k"); Abgleich.richteEin(OrdnerZiel(nas), paar.kennung); val f = ConcurrentLinkedQueue<Fortschritt>()
        val b = Abgleich(paar, OrdnerQuelle(handy), Verbindungsart { OrdnerZiel(nas) }, GedaechtnisImSpeicher(), Takt(verbindungen = 1, ruhezeitMs = 0), melde = { f += it; if (it.datei == "a.jpg" && it.fertig == 1) handy.resolve("frisch.jpg").appendText("wächst noch") }).laufe(true)
        assertEquals(Ergebnis.UNVOLLSTAENDIG, b.ergebnis); assertEquals(1, b.dateien)
        f.last().let { assertEquals(1 to 1, it.fertig to it.offen); assertEquals(listOf(Ordnerstand("", 2, 1)), it.ordner) }
    }

    @Test fun `ein Lauf meldet den Stand je Ordner und jede angekommene Datei`(@org.junit.jupiter.api.io.TempDir ordner: java.io.File) {
        val handy = ordner.resolve("handy"); val nas = ordner.resolve("nas").apply { mkdirs() }
        for (p in listOf("Wandern/a.jpg", "Wandern/Alpen/b.jpg", "x.jpg")) handy.resolve(p).apply { parentFile.mkdirs(); writeText(p); setLastModified(1_700_000_000_000) }
        val paar = Paar("k"); Abgleich.richteEin(OrdnerZiel(nas), paar.kennung)
        val f = ConcurrentLinkedQueue<Fortschritt>(); val da = ConcurrentLinkedQueue<Pair<String, Long>>()
        val b = Abgleich(paar, OrdnerQuelle(handy), Verbindungsart { OrdnerZiel(nas) }, GedaechtnisImSpeicher(), Takt(ruhezeitMs = 0), melde = { f += it }, angekommen = { m, n -> da += m.pfad to n }).laufe(true)
        assertEquals(Ergebnis.ERFOLGREICH, b.ergebnis, b.text)
        val erster = f.first { it.phase == Phase.UEBERTRAGEN }; assertEquals(setOf(Ordnerstand("Wandern", 2, 2), Ordnerstand("", 1, 1)), erster.ordner.toSet())
        assertTrue(f.any { x -> x.ordner.isNotEmpty() && x.ordner.all { it.offen == 0 } })
        assertEquals(setOf("Wandern/a.jpg" to 13L, "Wandern/Alpen/b.jpg" to 19L, "x.jpg" to 5L), da.toSet()); assertEquals(3, da.size)
    }
}
