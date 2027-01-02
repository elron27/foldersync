package de.fotoabgleich.smb

import de.fotoabgleich.kern.Abgleich
import de.fotoabgleich.kern.Bericht
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.OrdnerAblage
import de.fotoabgleich.kern.OrdnerQuelle
import de.fotoabgleich.kern.Paar
import de.fotoabgleich.kern.Richtung
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.File
import kotlin.test.assertEquals

/**
 * Nur zum Vergleichen von Hand: misst gegen testserver/wlan.py, dessen Port in SMB_WLAN_PORT steht.
 * Für die Zielwerte der Anforderungen zählt allein die Messung am echten Gerät.
 */
@EnabledIfEnvironmentVariable(named = "SMB_WLAN_PORT", matches = "\\d+")
class TempoTest : AbgleichVertragBasis() {
    private fun lauf(was: String, voll: Boolean, paar: Paar = Paar("k")): Bericht {
        val t = System.nanoTime()
        val r = Abgleich(paar, OrdnerQuelle(handy), SmbArt(Server.zugang(port = System.getenv("SMB_WLAN_PORT").toInt()), name), gedaechtnis, takt.copy(grossAb = 64L shl 20, fortsetzBlock = 16L shl 20), handyablage = if (paar.richtung.runter) OrdnerAblage(handy) else null).laufe(voll)
        val s = (System.nanoTime() - t) / 1e9
        assertEquals(Ergebnis.ERFOLGREICH, r.ergebnis, r.text)
        println("TEMPO %-34s %6.1f s  %5.1f MB/s".format(was, s, r.bytes / 1e6 / s))
        return r
    }

    /** Wie SR-25fdaf/AK-s4pm: 100 Fotos zu 4 MB mit Prüfung der Kopie. */
    @Test fun fotos() = repeat(3) { runde -> repeat(100) { foto("$runde/$it.jpg", 4_000_000) }; lauf("100 Fotos zu 4 MB mit Pruefung", true) }

    /** Der Weg vom NAS zum Handy, mit denselben Mengen. */
    @Test fun holen() = repeat(3) { runde ->
        repeat(100) { i -> File(nas, "$runde/$i.jpg").apply { parentFile.mkdirs(); writeBytes(java.util.Random(runde * 100L + i).let { z -> ByteArray(4_000_000).also(z::nextBytes) }); setLastModified(1_700_000_000_000) } }
        lauf("100 Fotos zu 4 MB holen", false, Paar("k", richtung = Richtung.ZUM_HANDY))
    }

    @Test fun messen() {
        repeat(20) { foto("$it.jpg", 6_000_000) }
        lauf("20 Fotos zu 6 MB mit Pruefung", true)
        foto("v.mp4", 200_000_000)
        lauf("Video 200 MB ohne Zuruecklesen", true, Paar("k", grosseVideosPruefen = false))
        foto("w.mp4", 200_000_000)
        lauf("Video 200 MB mit Zuruecklesen", true)
        val klein = ByteArray(10) { 1 }
        for (o in listOf(handy, nas)) for (i in 0 until 5_000) File(o, "viele/${i % 20}/$i.jpg").apply { if (i < 20) parentFile.mkdirs(); writeBytes(klein); setLastModified(1_700_000_000_000) }
        lauf("5.000 erster Abgleich, alles gleich", true)
        lauf("5.000 vollstaendig, nichts neu", true)
        repeat(11) { foto("neu$it.jpg", 6_000_000) }
        lauf("11 neue Fotos, Vollpruefung", true)
        repeat(11) { foto("neuer$it.jpg", 6_000_000) }
        lauf("11 neue Fotos, schnell", false)
    }
}
