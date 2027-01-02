package de.fotoabgleich.kern

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Liest einen Ordner über normale Dateipfade. Auf Android gilt das für den Vollzugriff auf Dateien. */
open class OrdnerQuelle(protected val wurzel: File) : Quelle {
    override fun hindernis(): Fehler? = if (wurzel.list() == null) Fehler(Fehlerart.HANDY_ORDNER, wurzel.name) else null

    override fun liste(stopp: () -> Boolean): Auflistung {
        val dateien = ArrayList<Eintrag>()
        val fehler = ArrayList<Meldung>()
        val basis = wurzel.toPath()
        fun rel(p: Path) = basis.relativize(p).joinToString("/")
        Files.walkFileTree(basis, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(p: Path, a: BasicFileAttributes): FileVisitResult {
                if (stopp()) throw Abgebrochen()
                return if (p != basis && Namen.handyOrdnerAuslassen(p.fileName.toString())) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE
            }
            override fun visitFile(p: Path, a: BasicFileAttributes): FileVisitResult {
                if (a.isRegularFile) dateien += Eintrag(rel(p), a.size(), a.lastModifiedTime().toMillis())
                return FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(p: Path, x: IOException): FileVisitResult {
                if (p == basis) throw Fehler(Fehlerart.HANDY_ORDNER, wurzel.name, x)
                // Zwischen Auflisten und Ansehen gelöscht ist kein Fehler.
                if (x !is NoSuchFileException) fehler += Meldung(rel(p), Meldungsart.FEHLER, "Auf dem Handy nicht lesbar")
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(p: Path, x: IOException?): FileVisitResult {
                if (x != null) fehler += Meldung(rel(p), Meldungsart.FEHLER, "Der Ordner ließ sich nicht vollständig lesen")
                return FileVisitResult.CONTINUE
            }
        })
        return Auflistung(dateien, fehler = fehler)
    }

    override fun eintrag(pfad: String): Eintrag? = try {
        val a = Files.readAttributes(File(wurzel, pfad).toPath(), BasicFileAttributes::class.java)
        if (a.isRegularFile) Eintrag(pfad, a.size(), a.lastModifiedTime().toMillis()) else null
    } catch (_: NoSuchFileException) { null }

    override fun oeffne(pfad: String): InputStream = File(wurzel, pfad).inputStream()
}
