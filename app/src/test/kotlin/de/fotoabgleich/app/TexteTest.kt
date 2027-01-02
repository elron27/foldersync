package de.fotoabgleich.app

import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.assertEquals

class TexteTest {
    private fun ms(t: String) = LocalDateTime.parse(t).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun `ein Tag heisst heute, gestern oder wie im Kalender`() {
        val jetzt = ms("2027-01-02T08:00")
        for ((t, soll) in listOf("2027-01-02T00:00" to "heute", "2027-01-01T23:59" to "gestern", "2026-12-31T12:00" to "31. Dezember", "2026-05-03T12:00" to "3. Mai 2026")) assertEquals(soll, tagText(ms(t), jetzt))
    }
    @Test fun `die Restzeit ist nur grob`() {
        for ((s, soll) in listOf(5 to "Noch unter einer Minute.", 50 to "Noch etwa eine Minute.", 100 to "Noch etwa 2 Minuten.", 3_590 to "Noch etwa eine Stunde.", 9_000 to "Noch etwa 3 Stunden.")) assertEquals(soll, restzeit(s * 1000L), "$s s")
    }
    @Test fun `die Einheit steht nur bei Bedarf zweimal da`() { assertEquals("1,9 von 5,2 GB", geschafft(1_900_000_000, 5_200_000_000)); assertEquals("410 MB von 5,2 GB", geschafft(410_000_000, 5_200_000_000)) }
    @Test fun `Zahlen sind deutsch gegliedert`() { assertEquals("1 Datei", dateien(1)); assertEquals("20.000 Dateien", dateien(20_000)) }
    @Test fun `lange Namen brechen nach dem Trennzeichen um`() { for ((n, soll) in listOf("Foto-Wanderungen_Sommer" to "Foto-|Wanderungen_|Sommer", "Öl-Übung" to "Öl-|Übung", "Wandern" to "Wandern", "Mai - Juni" to "Mai - Juni")) assertEquals(soll, de.fotoabgleich.app.ui.umbrechbar(n).replace('\u200B', '|')) }
}
