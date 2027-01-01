package de.fotoabgleich.mess

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.text.Normalizer
import kotlin.math.abs

class Vergleich(val gleich: Int, val neu: List<Eintrag>, val geaendert: List<Eintrag>, val nurNas: List<Eintrag>)

/** SMB unterscheidet Groß- und Kleinschreibung nicht, Umlaute können verschieden kodiert sein. */
private fun schluessel(pfad: String) = Normalizer.normalize(pfad, Normalizer.Form.NFC).lowercase()

/** Vergleicht nach Größe und Änderungszeit mit 2 Sekunden Toleranz, ohne Dateiinhalte zu lesen. */
fun vergleiche(handy: List<Eintrag>, nas: List<Eintrag>): Vergleich {
    val amNas = HashMap<String, Eintrag>(nas.size * 2)
    nas.forEach { amNas[schluessel(it.pfad)] = it }
    var gleich = 0
    val neu = ArrayList<Eintrag>()
    val geaendert = ArrayList<Eintrag>()
    for (h in handy) {
        val n = amNas.remove(schluessel(h.pfad))
        when {
            n == null -> neu += h
            n.groesse != h.groesse || abs(n.zeit - h.zeit) > 2000 -> geaendert += h
            else -> gleich++
        }
    }
    return Vergleich(gleich, neu, geaendert, amNas.values.toList())
}

/** Listet alle Dateien unter [wurzel]. Ein Lesefehler bricht ab, statt Dateien still auszulassen. */
fun listeHandy(wurzel: File): List<Eintrag> {
    val basis = wurzel.toPath()
    val ergebnis = ArrayList<Eintrag>()
    Files.walkFileTree(basis, object : SimpleFileVisitor<Path>() {
        override fun visitFile(datei: Path, a: BasicFileAttributes): FileVisitResult {
            if (a.isRegularFile) {
                ergebnis += Eintrag(basis.relativize(datei).toString().replace(File.separatorChar, '/'), a.size(), a.lastModifiedTime().toMillis())
            }
            return FileVisitResult.CONTINUE
        }
        override fun visitFileFailed(datei: Path, x: IOException): FileVisitResult = throw x
    })
    return ergebnis
}
