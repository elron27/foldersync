package de.fotoabgleich.kern

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ZeitplanTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun t(s: String): Instant = LocalDateTime.parse(s).atZone(zone).toInstant()
    private val nachts = Zeitplan.Taeglich(LocalTime.of(2, 30))
    private val frueher = t("2026-01-01T00:00:00")

    @Test fun `taeglich ist einmal je Termin faellig`() {
        assertFalse(nachts.faellig(t("2027-01-05T02:29:00"), t("2027-01-04T02:40:00"), frueher, zone))
        assertTrue(nachts.faellig(t("2027-01-05T02:30:00"), t("2027-01-04T02:40:00"), frueher, zone))
        assertFalse(nachts.faellig(t("2027-01-05T09:00:00"), t("2027-01-05T02:40:00"), frueher, zone))
        assertTrue(nachts.faellig(t("2027-01-05T09:00:00"), null, frueher, zone))
        assertFalse(nachts.faellig(t("2027-01-05T09:00:00"), null, t("2027-01-05T08:00:00"), zone), "gerade erst eingeschaltet")
    }
    @Test fun `stuendlich ist nach jeder vollen Stunde faellig`() {
        assertFalse(Zeitplan.Stuendlich.faellig(t("2027-01-05T09:59:00"), t("2027-01-05T09:01:00"), frueher, zone))
        assertTrue(Zeitplan.Stuendlich.faellig(t("2027-01-05T10:00:00"), t("2027-01-05T09:59:00"), frueher, zone))
    }
    @Test fun `Zeitumstellung verschiebt den taeglichen Termin nicht`() {
        // Am 28.03.2027 gibt es 02:30 Uhr nicht, am 31.10.2027 zweimal.
        for (tag in listOf("2027-03-28", "2027-10-31")) {
            val mittag = t("${tag}T12:00:00"); val termin = nachts.letzterTermin(mittag, zone)
            assertTrue(Duration.between(termin, mittag).toHours() in 8..11, tag)
            assertEquals(emptyList(), nachts.ausgeblieben(mittag, listOf(termin.minus(Duration.ofHours(23))), termin.minus(Duration.ofHours(30)), zone))
        }
    }
    @Test fun `jeder ausgebliebene Tag wird genannt, der laufende noch nicht`() {
        val jetzt = t("2027-01-09T10:00:00")
        val fehlt = nachts.ausgeblieben(jetzt, listOf(t("2027-01-04T05:00:00")), t("2027-01-02T00:00:00"), zone)
        assertEquals(listOf(2, 3, 5, 6, 7, 8), fehlt.map { it.atZone(zone).dayOfMonth })
    }
    @Test fun `Warnung nach sieben, nicht nach sechs Tagen`() {
        val tag = 24 * 3_600_000L; val jetzt = 1_800_000_000_000
        assertTrue(warnungFaellig(jetzt, jetzt - 7 * tag, 0)); assertFalse(warnungFaellig(jetzt, jetzt - 6 * tag, 0))
        assertFalse(warnungFaellig(jetzt, null, jetzt - 6 * tag)); assertTrue(warnungFaellig(jetzt, null, jetzt - 7 * tag))
    }
    @Test fun `vollstaendige Pruefung beim Laden, spaetestens nach drei Tagen auch ohne`() {
        val h = 3_600_000L; val jetzt = 1_800_000_000_000
        assertFalse(Vollpruefung.jetztVoll(jetzt, jetzt - 10 * h, true)); assertTrue(Vollpruefung.jetztVoll(jetzt, jetzt - 24 * h, true))
        assertFalse(Vollpruefung.jetztVoll(jetzt, jetzt - 48 * h, false)); assertTrue(Vollpruefung.jetztVoll(jetzt, jetzt - 72 * h, false)); assertTrue(Vollpruefung.jetztVoll(jetzt, null, false))
    }
    @Test fun `ein Ladevorgang beginnt beim Anstecken und nach einer verpassten Unterbrechung neu`() {
        val m = 60_000L
        fun Ladevorgang?.dann(nach: Long, amStrom: Boolean, prozent: Int) = Ladevorgang.beobachte(this, nach * m, amStrom, prozent)
        assertEquals(null, null.dann(0, false, 50))
        val a = null.dann(10, true, 50); assertEquals(10 * m, a!!.seit)
        val b = a.dann(25, true, 60)!!; assertEquals(10 * m, b.seit); assertEquals(60, b.hoechststand)
        assertEquals(10 * m, b.dann(40, true, 58)!!.seit, "kleine Schwankung"); assertEquals(40 * m, b.dann(40, true, 57)!!.seit, "gesunken")
        assertEquals(10 * m, b.dann(25 + 119, true, 60)!!.seit); assertEquals((25 + 120) * m, b.dann(25 + 120, true, 60)!!.seit, "lange nicht geweckt")
        assertEquals(50 * m, b.dann(40, false, 60).dann(50, true, 60)!!.seit, "abgesteckt gesehen")
    }
    @Test fun `Netzregel`() {
        val daheim = Netz(true, false, "A")
        assertTrue(netzErlaubt(daheim.copy(name = null), emptySet())); assertTrue(netzErlaubt(daheim, setOf("A"))); assertFalse(netzErlaubt(daheim, setOf("B"))); assertFalse(netzErlaubt(daheim.copy(name = null), setOf("A")))
        assertFalse(netzErlaubt(daheim.copy(begrenzt = true), emptySet())); assertFalse(netzErlaubt(Netz(false, false, null), emptySet())); assertFalse(netzErlaubt(null, emptySet()))
    }
    @Test fun `Grenze fuer Ersetzungen`() = assertEquals(listOf(4, 4, 4, 5, 25, 25), listOf(0, 40, 49, 50, 250, 20_000).map(::ersetzenOhneRueckfrage))
}
