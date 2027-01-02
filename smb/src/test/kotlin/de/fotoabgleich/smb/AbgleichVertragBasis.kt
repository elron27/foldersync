package de.fotoabgleich.smb

import de.fotoabgleich.kern.Abgleich
import de.fotoabgleich.kern.GedaechtnisImSpeicher
import de.fotoabgleich.kern.Namen
import de.fotoabgleich.kern.Takt
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import java.io.File
import java.nio.file.Files
import java.util.Random

/** Ein eingerichteter Zielordner auf dem Testserver und ein leerer Handy-Ordner. */
abstract class AbgleichVertragBasis {
    protected val name = "s" + System.nanoTime()
    protected val nas = File(Server.ordner, "daten/$name").apply { mkdirs() }
    protected val handy: File = Files.createTempDirectory("handy").toFile()
    protected val gedaechtnis = GedaechtnisImSpeicher()
    protected val takt = Takt(ruhezeitMs = 0, grossAb = 8_000_000, fortsetzBlock = 2_000_000, wiederverbinden = listOf(50, 50))
    private val zufall = Random(3)
    protected fun foto(pfad: String, groesse: Int): ByteArray = ByteArray(groesse).also(zufall::nextBytes).also { d -> File(handy, pfad).apply { parentFile.mkdirs(); writeBytes(d); setLastModified(1_700_000_000_000) } }
    protected fun teile() = File(nas, Namen.TEILE).list().orEmpty().toList()
    @BeforeEach fun einrichten() = SmbArt(Server.zugang(), name).verbinde().use { Abgleich.richteEin(it, "k") }
    @AfterEach fun aufraeumen() { nas.deleteRecursively(); handy.deleteRecursively() }
}
