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
 * Nach jedem Abgleich gilt: Jeder Inhalt, der am NAS lag, liegt dort noch irgendwo. Auf dem Handy ist nichts anders, wenn nur gesichert wird,
 * sonst liegt auch dort jeder Inhalt noch so oft wie zuvor. Ein Name verschwindet nur, wenn die Datei auf dem NAS dort auch nicht mehr liegt.
 */
@Execution(ExecutionMode.CONCURRENT)
class ZufallTest {
    @ParameterizedTest(name = "Zufallsfolgen {0}") @DisplayName("Zufallsfolgen mit Stoerungen verlieren nichts")
    @ValueSource(ints = [1, 2, 3, 4, 5, 6, 7, 8])
    fun zufall(saat: Int) = repeat(150) { nr -> folge(saat * 100_000L + nr) }

    @ParameterizedTest(name = "Zufallsfolgen mit Holen {0}") @DisplayName("Zufallsfolgen in beide Richtungen verlieren nichts und kommen zur Ruhe")
    @ValueSource(ints = [1, 2, 3, 4, 5, 6, 7, 8])
    fun zufallMitHolen(saat: Int) = repeat(150) { nr -> folge(saat * 200_000L + nr, if (nr % 4 == 0) Richtung.ZUM_HANDY else Richtung.BEIDE, Konfliktregel.entries[nr % 3]) }

    @ParameterizedTest(name = "Zufallsfolgen mit Loeschen {0}") @DisplayName("Zufallsfolgen mit Löschen verlieren keinen Inhalt und kommen zur Ruhe")
    @ValueSource(ints = [1, 2, 3, 4, 5, 6, 7, 8])
    fun zufallMitLoeschen(saat: Int) = repeat(150) { nr -> folge(saat * 300_000L + nr, Richtung.entries[nr % 3], Konfliktregel.entries[nr / 3 % 3], loeschen = true) }

    private fun File.summe() = MessageDigest.getInstance("SHA-1").digest(readBytes()).hex()

    private fun folge(saat: Long, richtung: Richtung = Richtung.ZUM_NAS, regel: Konfliktregel = Konfliktregel.BEIDE_BEHALTEN, loeschen: Boolean = false) {
        val z = Random(saat)
        val handy = Files.createTempDirectory("zh").toFile(); val nas = Files.createTempDirectory("zn").toFile()
        try {
            val g = GedaechtnisImSpeicher(); val art = Verbindungsart { OrdnerZiel(nas) }
            art.verbinde().use { Abgleich.richteEin(it, "k") }
            val takt = Takt(ruhezeitMs = 0, wiederverbinden = listOf(1), grossAb = 300_000, fortsetzBlock = 65_536, verbindungen = 1 + z.nextInt(3), reserveHandy = 0)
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
            for (runde in 0..7) {
                repeat(1 + z.nextInt(4)) { uhr += 1_000L * z.nextInt(if (loeschen) 10_000 else 100_000); aendere(handy) }
                if (z.nextInt(3) == 0 || richtung.runter) aendere(nas)
                if (z.nextInt(6) == 0) g.merke(g.staende().filter { it.fehltAmNas }.map { it.copy(erneut = true) })
                if (z.nextInt(4) == 0) g.freigegebeneErsetzungen = 5
                if (loeschen && z.nextInt(3) == 0) g.freigegebeneLoeschungen = namen.toSet()
                val letzte = runde == 7
                val s = if (!letzte && z.nextInt(3) > 0) Stoerung(1 + z.nextInt(60), z.nextBoolean(), z.nextBoolean()) else null
                val handyVorher = dateien(handy).associate { it.path to (it.summe() to it.lastModified()) }
                val nasVorher = dateien(nas).filter { !Namen.istTeil(it.name) }.map { it.summe() }.toSet()
                val amNasVorher = dateien(nas).map { it.relativeTo(nas).path }
                val ablage = if (richtung.runter) OrdnerAblage(handy) else null
                fun lauf(s: Stoerung?) = Abgleich(Paar("k", richtung = richtung, konfliktregel = regel, loeschen = loeschen), OrdnerQuelle(handy), s?.um(art) ?: art, s?.um(g) ?: g, takt, { uhr }, handyablage = ablage?.let { s?.um(it) ?: it }).laufe(true)
                val r = lauf(s)
                val wo = "Saat $saat, $richtung, $regel, Runde $runde: ${r.ergebnis} ${r.text}"
                assertTrue(r.fehlerart != Fehlerart.INTERN || "Absturz" in r.text, wo)
                val handyNachher = dateien(handy).associate { it.path to (it.summe() to it.lastModified()) }
                if (!richtung.runter) assertEquals(handyVorher, handyNachher, wo) else {
                    val eigene = handyNachher.filterKeys { !Namen.istTeil(File(it).name) }
                    if (!loeschen) {
                        val vorher = handyVorher.filterKeys { !Namen.istTeil(File(it).name) }
                        for (p in vorher.keys - eigene.keys) assertTrue(amNasVorher.none { it.equals(Namen.zielPfad(File(p).relativeTo(handy).path), true) }, "$wo: $p ist auf dem Handy verschwunden")
                        val jetztDa = eigene.values.groupingBy { it.first }.eachCount()
                        vorher.values.groupingBy { it.first }.eachCount().forEach { (inhalt, n) -> assertTrue(jetztDa.getOrDefault(inhalt, 0) >= n, "$wo: eine Datei auf dem Handy ist verschwunden") }
                    }
                    assertTrue(eigene.values.map { it.first }.containsAll(handyVorher.filterKeys { !Namen.istTeil(File(it).name) }.values.map { it.first }), "$wo: ein Inhalt auf dem Handy ist verschwunden")
                    eigene.forEach { (p, i) -> assertTrue(i.first in bekannt, "$wo: $p ist auf dem Handy unvollständig") }
                }
                val nachher = dateien(nas).filter { !Namen.istTeil(it.name) }
                val inhalte = nachher.map { it.summe() }.toSet()
                assertTrue(inhalte.containsAll(nasVorher), "$wo: ein Inhalt am NAS ist verschwunden")
                nachher.filter { it.name != "ordnerpaar.txt" }.forEach { assertTrue(it.summe() in bekannt, "$wo: ${it.name} ist unvollständig") }
                if (letzte) {
                    if (richtung.runter) { ruhe(handy, nas, g, richtung, r, wo) { lauf(null) }; continue }
                    assertEquals(0, File(nas, Namen.TEILE).list()!!.size, wo)
                    val gemeldet = r.meldungen.filter { it.art.offen || it.art == Meldungsart.FEHLT_AM_NAS || it.art == Meldungsart.AM_NAS_GEAENDERT }.map { it.pfad }.toSet()
                    for (f in dateien(handy)) {
                        val p = f.relativeTo(handy).path
                        val ziel = g.staende().find { it.pfad == p }?.nasPfad ?: Namen.zielPfad(p)
                        assertTrue(p in gemeldet || r.ergebnis == Ergebnis.LOESCHEN_OFFEN || File(nas, ziel).let { z1 -> z1.parentFile.listFiles().orEmpty().firstOrNull { it.name.equals(z1.name, true) } ?: z1 }.let { it.exists() && (it.readBytes().contentEquals(f.readBytes()) || it.length() == f.length()) }, "$wo: $p fehlt am NAS und wird nicht gemeldet. Stand ${g.staende()} am NAS ${dateien(nas)} auf dem Handy ${dateien(handy)}")
                    }
                }
            }
        } finally { handy.deleteRecursively(); nas.deleteRecursively() }
    }

    /** Ein zweiter ungestörter Abgleich hat nichts mehr zu übertragen, und jede nicht gemeldete Datei ist auf beiden Seiten da. */
    private fun ruhe(handy: File, nas: File, g: Gedaechtnis, richtung: Richtung, r: Bericht, wo: String, lauf: () -> Bericht) {
        fun bild(o: File) = o.walkTopDown().onEnter { it.name != "teile" }.filter { it.isFile }.associate { it.path to it.summe() }
        // War ein Name belegt und die andere Datei dazu wurde in diesem Lauf gelöscht oder ist umgezogen, ist er erst jetzt frei. Die wartende Datei kommt dann einen Lauf später.
        if (r.geloescht + r.verschoben > 0 && r.meldungen.any { it.art == Meldungsart.BELEGT }) { lauf() }
        val vorher = bild(handy) + bild(nas); val zweiter = lauf()
        assertEquals(0, zweiter.dateien + zweiter.geloescht, "$wo: kommt nicht zur Ruhe ${zweiter.meldungen}, zuvor ${r.meldungen}"); assertEquals(vorher, bild(handy) + bild(nas), wo)
        assertEquals(0, File(handy, Namen.TEILE).list().orEmpty().size, wo)
        // Eine angefangene große Ersetzung darf liegen bleiben, bis der Nutzer sie bestätigt.
        if (r.ergebnis == Ergebnis.ERSETZEN_OFFEN) return
        assertEquals(0, File(nas, Namen.TEILE).list().orEmpty().size, wo)
        val gemeldet = (r.meldungen + zweiter.meldungen).filter { it.art.offen }.flatMapTo(HashSet()) { listOf(Namen.schluessel(it.pfad), Namen.schluessel(Namen.zielPfad(it.pfad))) }
        val staende = g.staende()
        fun eigene(o: File) = o.walkTopDown().onEnter { it.name != Namen.ORDNER }.filter { it.isFile }.map { it.relativeTo(o).path to it }.toList()
        for ((p, f) in eigene(nas)) {
            val s = staende.filter { Namen.schluessel(it.nasPfad) == Namen.schluessel(p) }
            val da = s.any { it.handyWeg || File(handy, it.pfad).let { h -> h.exists() && (richtung == Richtung.ZUM_HANDY || h.length() == f.length()) } }
            assertTrue(da || Namen.schluessel(p) in gemeldet || s.any { Namen.schluessel(it.pfad) in gemeldet }, "$wo: $p vom NAS fehlt auf dem Handy und wird nicht gemeldet. $s, ${eigene(handy)} ${r.meldungen}")
        }
    }
}
