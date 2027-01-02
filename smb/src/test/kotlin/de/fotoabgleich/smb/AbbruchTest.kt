package de.fotoabgleich.smb

import de.fotoabgleich.kern.Abgleich
import de.fotoabgleich.kern.Bericht
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.GedaechtnisImSpeicher
import de.fotoabgleich.kern.Namen
import de.fotoabgleich.kern.OrdnerQuelle
import de.fotoabgleich.kern.Paar
import de.fotoabgleich.kern.Stoerung
import de.fotoabgleich.kern.Takt
import de.fotoabgleich.kern.hex
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Große und harte Abbrüche gegen Samba. */
class AbbruchTest : AbgleichVertragBasis() {
    private fun nutzerdateien() = nas.walkTopDown().onEnter { it.name != Namen.ORDNER }.filter { it.isFile }.associateBy { it.relativeTo(nas).invariantSeparatorsPath }

    private fun summe(f: File) = MessageDigest.getInstance("SHA-256").let { md -> f.inputStream().use { e -> val b = ByteArray(65536); while (true) { val n = e.read(b); if (n < 0) break; md.update(b, 0, n) } }; md.digest().hex() }

    @Test @DisplayName("[SR-1ddbad/AK-gtz7] 20.000 Dateien, dreimal unterbrochen, am Ende alles gleich und nichts doppelt")
    fun zwanzigtausend() {
        val anzahl = 20_000
        fun inhalt(i: Int) = "Foto $i ".repeat(20 + i % 50).toByteArray()
        fun pfad(i: Int) = "ordner${i % 40}/IMG_$i.jpg"
        for (i in 0 until anzahl) File(handy, pfad(i)).apply { if (i < 40) parentFile.mkdirs(); writeBytes(inhalt(i)); setLastModified(1_700_000_000_000 + i * 1000L) }
        val art = SmbArt(Server.zugang(), name)
        fun lauf(stoerung: Stoerung? = null, stopp: () -> Boolean = { false }): Bericht =
            Abgleich(Paar("k"), OrdnerQuelle(handy), stoerung?.um(art) ?: art, stoerung?.um(gedaechtnis) ?: gedaechtnis, if (stoerung == null) takt else takt.copy(wiederverbinden = emptyList()), stopp = stopp).laufe(true)
        fun zwischenstand(r: Bericht, vorher: Int): Int {
            assertFalse(r.ergebnis == Ergebnis.ERFOLGREICH, "nicht unterbrochen: ${r.text}")
            val da = nutzerdateien().size; assertTrue(da in vorher + 1 until anzahl, "$vorher, dann $da: ${r.ergebnis} ${r.text}"); return da
        }
        var da = zwischenstand(lauf(Stoerung(20_000, absturz = true)), 0)
        val grenze = da + 4_000
        da = zwischenstand(lauf { gedaechtnis.staende().size > grenze }, da)
        da = zwischenstand(lauf(Stoerung(20_000, absturz = false)), da)
        val r = lauf(); assertEquals(Ergebnis.ERFOLGREICH, r.ergebnis, r.text + r.meldungen.take(5)); assertTrue(r.dateien <= anzahl - da, "${r.dateien} erneut übertragen, $da waren da")
        val ziel = nutzerdateien(); assertEquals((0 until anzahl).map(::pfad).toSet(), ziel.keys)
        for (i in 0 until anzahl) assertContentEquals(inhalt(i), ziel.getValue(pfad(i)).readBytes(), pfad(i))
        assertEquals(emptyList(), teile()); assertFalse(File(nas, Namen.FASSUNGEN).exists())
    }

    @Test @DisplayName("[SR-e973ca/AK-hktm] [SR-e973ca/AK-spg1] Prozess mitten in der Übertragung beendet: Handy unverändert, am Ziel nichts Halbes")
    fun prozessBeendet() {
        foto("v.mp4", 120_000_000); val quelle = File(handy, "v.mp4"); val zeit = quelle.lastModified(); val summe = summe(quelle)
        val p = ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), "de.fotoabgleich.smb.Laufprozess", handy.path, name)
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        try {
            val ende = System.nanoTime() + 30_000_000_000
            fun teil() = File(nas, Namen.TEILE).listFiles().orEmpty().sumOf { it.length() }
            while (teil() < 20_000_000) { assertTrue(p.isAlive && System.nanoTime() < ende, "keine laufende Übertragung"); Thread.sleep(1) }
            assertTrue(p.isAlive)
        } finally { p.destroyForcibly().waitFor(10, TimeUnit.SECONDS) }
        assertEquals(137, p.exitValue(), "Der Prozess endete von selbst")
        assertFalse(File(nas, "v.mp4").exists()); assertEquals(1, teile().size)
        assertEquals(summe, summe(quelle)); assertEquals(zeit, quelle.lastModified()); assertEquals(listOf("v.mp4"), handy.list()!!.toList())
        val r = Abgleich(Paar("k"), OrdnerQuelle(handy), SmbArt(Server.zugang(), name), gedaechtnis, takt).laufe(true); assertEquals(Ergebnis.ERFOLGREICH, r.ergebnis, r.text + r.meldungen)
        assertEquals(summe, summe(File(nas, "v.mp4"))); assertEquals(emptyList(), teile())
    }
}

/** Ein Abgleich in einem eigenen Prozess, den der Test hart beenden kann. */
object Laufprozess {
    @JvmStatic fun main(a: Array<String>) {
        val r = Abgleich(Paar("k"), OrdnerQuelle(File(a[0])), SmbArt(Server.zugang(), a[1]), GedaechtnisImSpeicher(), Takt(ruhezeitMs = 0)).laufe(true)
        exitProcess(if (r.ergebnis == Ergebnis.ERFOLGREICH) 0 else 1)
    }
}
