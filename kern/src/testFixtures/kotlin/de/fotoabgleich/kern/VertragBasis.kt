package de.fotoabgleich.kern

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import java.io.File
import java.nio.file.Files
import java.util.Random
import kotlin.test.assertEquals

/**
 * Ein eingerichtetes Ordnerpaar für die Tests, unabhängig von der Verbindungsart.
 * [nas] ist der Ordner hinter dem Ziel, damit die Tests am Abgleich vorbei nachsehen können.
 */
abstract class VertragBasis {
    abstract val nas: File
    abstract fun art(): Verbindungsart

    protected lateinit var handy: File
    protected val gedaechtnis = GedaechtnisImSpeicher()
    protected val ruhig = Takt(ruhezeitMs = 0, wiederverbinden = listOf(1, 1), grossAb = 4_000_000, fortsetzBlock = 1_000_000)
    private val zufall = Random(7)
    protected open val kennung = "test-paar"

    @BeforeEach fun einrichten() {
        handy = Files.createTempDirectory("handy").toFile()
        art().verbinde().use { Abgleich.richteEin(it, kennung) }
    }
    @AfterEach fun aufraeumen() { handy.deleteRecursively() }

    protected fun inhalt(n: Int) = ByteArray(n).also(zufall::nextBytes)
    protected fun foto(pfad: String, daten: ByteArray = inhalt(50_000), zeit: Long = 1_700_000_000_000): ByteArray {
        File(handy, pfad).apply { parentFile.mkdirs(); writeBytes(daten); setLastModified(zeit) }; return daten
    }
    protected fun amNas(pfad: String, daten: ByteArray, zeit: Long = 1_600_000_000_000) = File(nas, pfad).apply { parentFile.mkdirs(); writeBytes(daten); setLastModified(zeit) }
    protected fun lies(pfad: String) = File(nas, pfad).readBytes()
    protected fun abgleich(
        voll: Boolean = true, filter: List<Filter> = emptyList(), quelle: Quelle = OrdnerQuelle(handy), stoerung: Stoerung? = null, takt: Takt = ruhig,
        paar: Paar = Paar(kennung, filter), uhr: () -> Long = System::currentTimeMillis, stopp: () -> Boolean = { false },
        ablage: Handyablage? = null, art: Verbindungsart = art(), melde: (Fortschritt) -> Unit = {},
    ): Bericht = Abgleich(paar, quelle, stoerung?.um(art) ?: art, stoerung?.um(gedaechtnis) ?: gedaechtnis, takt, uhr, stopp, melde, handyablage = ablage?.let { stoerung?.um(it) ?: it }).laufe(voll)
    protected fun Bericht.erfolgreich() = apply { assertEquals(Ergebnis.ERFOLGREICH, ergebnis, "$text $meldungen") }
    protected fun Bericht.grund(pfad: String) = meldungen.single { it.pfad == pfad && it.art.offen }.grund
    /** Alles, was dem Nutzer gehört: ohne den Ordner der App. */
    protected fun nasDateien() = nas.walkTopDown().onEnter { it.name != Namen.ORDNER }.filter { it.isFile }.map { it.relativeTo(nas).path }.toSortedSet()
    protected fun teile() = File(nas, Namen.TEILE).list().orEmpty().toList()
    protected fun fassungen() = File(nas, Namen.FASSUNGEN).walkTopDown().filter { it.isFile }.toList()
    protected fun bild(ordner: File) = ordner.walkTopDown().filter { it.isFile }.associate { it.relativeTo(ordner).path to (it.readBytes().toList().hashCode() to it.lastModified()) }
}
