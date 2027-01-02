package de.fotoabgleich.kern

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Zufällige Folgen aus Anlegen, Ändern, Löschen und Umbenennen auf beiden Seiten, dazwischen Abgleiche mit Abstürzen und Abrissen.
 * Nach jedem Abgleich gilt: Auf dem Handy ist nichts anders, und jeder Inhalt, der am NAS lag, liegt dort noch irgendwo.
 */
@Execution(ExecutionMode.CONCURRENT)
class ZufallTest {
    @ParameterizedTest(name = "Zufallsfolgen {0}") @DisplayName("Zufallsfolgen mit Stoerungen verlieren nichts")
    @ValueSource(ints = [1, 2, 3, 4, 5, 6, 7, 8])
    fun zufall(saat: Int) = repeat(150) { nr -> folge(saat * 100_000L + nr) }

    private fun File.summe() = MessageDigest.getInstance("SHA-1").digest(readBytes()).hex()

    private fun folge(saat: Long) {
        val z = Random(saat)
        val handy = Files.createTempDirectory("zh").toFile(); val nas = Files.createTempDirectory("zn").toFile()
        try {
            val g = GedaechtnisImSpeicher(); val art = Verbindungsart { OrdnerZiel(nas) }
            art.verbinde().use { Abgleich.richteEin(it, "k") }
            val takt = Takt(ruhezeitMs = 0, wiederverbinden = listOf(1), grossAb = 300_000, fortsetzBlock = 65_536, verbindungen = 1 + z.nextInt(3))
            var uhr = 1_700_000_000_000L
            val namen = listOf("a.jpg", "A.JPG", "b.jpg", "o/a.jpg", "o/c.mp4", "o/p/d.jpg", "e:f.jpg")
            val bekannt = HashSet<String>()
            fun dateien(o: File) = o.walkTopDown().filter { it.isFile }.toList()
            // Ein NAS hat nie zwei Namen, die sich nur in Groß- und Kleinschreibung unterscheiden.
            fun ort(seite: File) = namen[z.nextInt(namen.size)].let { n ->
                if (seite == handy) File(handy, n) else File(nas, Namen.zielPfad(n)).let { f -> f.parentFile.listFiles()?.firstOrNull { it.name.equals(f.name, true) } ?: f }
            }
            fun aendere(seite: File) {
                val f = ort(seite)
                when (z.nextInt(6)) {
                    0, 1, 2 -> { f.parentFile.mkdirs(); f.writeBytes(ByteArray(if (z.nextInt(6) == 0) 0 else if (z.nextInt(8) == 0) 400_000 else 100 + z.nextInt(3)).also(z::nextBytes)); bekannt += f.summe(); f.setLastModified(uhr) }
                    3 -> f.delete()
                    4 -> if (f.exists()) ort(seite).let { it.parentFile.mkdirs(); f.renameTo(it) }
                    5 -> if (f.exists()) f.setLastModified(uhr + 3_600_000)
                }
            }
            repeat(8) { runde ->
                repeat(1 + z.nextInt(4)) { uhr += 1_000L * z.nextInt(100_000); aendere(handy) }
                if (z.nextInt(3) == 0) aendere(nas)
                if (z.nextInt(6) == 0) g.merke(g.staende().filter { it.fehltAmNas }.map { it.copy(erneut = true) })
                if (z.nextInt(4) == 0) g.freigegebeneErsetzungen = 5
                val letzte = runde == 7
                val s = if (!letzte && z.nextInt(3) > 0) Stoerung(1 + z.nextInt(60), z.nextBoolean(), z.nextBoolean()) else null
                val handyVorher = dateien(handy).associate { it.path to (it.summe() to it.lastModified()) }
                val nasVorher = dateien(nas).filter { !Namen.istTeil(it.name) }.map { it.summe() }.toSet()
                val r = Abgleich(Paar("k"), OrdnerQuelle(handy), s?.um(art) ?: art, s?.um(g) ?: g, takt, { uhr }).laufe(true)
                val wo = "Saat $saat, Runde $runde: ${r.ergebnis} ${r.text}"
                assertTrue(r.fehlerart != Fehlerart.INTERN || "Absturz" in r.text, wo)
                assertEquals(handyVorher, dateien(handy).associate { it.path to (it.summe() to it.lastModified()) }, wo)
                val nachher = dateien(nas).filter { !Namen.istTeil(it.name) }
                val inhalte = nachher.map { it.summe() }.toSet()
                assertTrue(inhalte.containsAll(nasVorher), "$wo: ein Inhalt am NAS ist verschwunden")
                nachher.filter { it.name != "ordnerpaar.txt" }.forEach { assertTrue(it.summe() in bekannt, "$wo: ${it.name} ist unvollständig") }
                if (letzte) {
                    assertEquals(0, File(nas, Namen.TEILE).list()!!.size, wo)
                    val gemeldet = r.meldungen.filter { it.art.offen || it.art == Meldungsart.FEHLT_AM_NAS || it.art == Meldungsart.AM_NAS_GEAENDERT }.map { it.pfad }.toSet()
                    for (f in dateien(handy)) {
                        val p = f.relativeTo(handy).path
                        val ziel = g.staende().find { it.pfad == p }?.nasPfad ?: Namen.zielPfad(p)
                        assertTrue(p in gemeldet || File(nas, ziel).let { z1 -> z1.parentFile.listFiles().orEmpty().firstOrNull { it.name.equals(z1.name, true) } ?: z1 }.let { it.exists() && (it.readBytes().contentEquals(f.readBytes()) || it.length() == f.length()) }, "$wo: $p fehlt am NAS und wird nicht gemeldet. Stand ${g.staende()} am NAS ${dateien(nas)} auf dem Handy ${dateien(handy)}")
                    }
                }
            }
        } finally { handy.deleteRecursively(); nas.deleteRecursively() }
    }
}
