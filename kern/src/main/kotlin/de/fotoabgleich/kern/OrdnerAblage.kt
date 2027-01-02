package de.fotoabgleich.kern

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Legt Dateien über normale Dateipfade ab. Auf Android gilt das für den Vollzugriff auf Dateien. */
open class OrdnerAblage(protected val wurzel: File) : Handyablage {
    private fun f(pfad: String) = if (pfad.isEmpty()) wurzel else File(wurzel, pfad)

    override fun ordner(pfad: String): String = pfad.split('/').filter { it.isNotEmpty() }.fold("") { oben, name ->
        val da = f(oben).list().orEmpty()
        val echt = da.firstOrNull { it == name } ?: da.firstOrNull { Namen.schluessel(it) == Namen.schluessel(name) } ?: name
        (if (oben.isEmpty()) echt else "$oben/$echt").also {
            val o = f(it)
            // Ein zweiter Strang kann den Ordner gerade angelegt haben. Es zählt, dass er danach da ist.
            if (!o.isDirectory && !o.mkdir() && !o.isDirectory) throw Fehler(Fehlerart.DATEI, "der Ordner $it ließ sich auf dem Handy nicht anlegen")
        }
    }

    override fun ordnerAnlegen(pfad: String) { try { ordner(pfad) } catch (x: Fehler) { throw Fehler(Fehlerart.HANDY_SCHREIBEN, wurzel.name, x) } }
    override fun dateinamen(ordner: String) = f(ordner).listFiles().orEmpty().filter { it.isFile }.map { it.name }
    override fun freierPlatz() = wurzel.usableSpace
    override fun entferneTeil(name: String) { require(Namen.istTeil(name)); f("${Namen.TEILE}/$name").delete() }

    override fun inPapierkorb(datei: Eintrag, ziel: String): Boolean {
        require(Namen.imPapierkorb(ziel))
        return benenneUm(datei, ziel)
    }
    override fun verschiebe(datei: Eintrag, ziel: String): Boolean {
        require(listOf(datei.pfad, ziel).none { p -> p.isEmpty() || p.split('/').any { it == Namen.ORDNER || it == ".." } })
        return benenneUm(datei, ziel)
    }
    private fun benenneUm(datei: Eintrag, ziel: String): Boolean {
        val von = f(datei.pfad); val nach = f(ziel)
        if (!von.isFile || von.length() != datei.groesse || !zeitGleich(von.lastModified(), datei.zeit)) return false
        if (nach.exists()) throw Fehler(Fehlerart.NAME_BELEGT)
        aufHandy { Files.move(von.toPath(), nach.toPath(), ATOMIC_MOVE) }
        return true
    }
    override fun papierkorb() = f(Namen.PAPIERKORB).let { o -> o.walkTopDown().filter { it.isFile }.map { Eintrag("${Namen.PAPIERKORB}/${it.relativeTo(o).invariantSeparatorsPath}", it.length(), it.lastModified()) }.toList() }
    override fun ausPapierkorb(pfad: String, ziel: String) {
        require(Namen.imPapierkorb(pfad))
        val nach = f(ziel)
        if (nach.exists()) throw Fehler(Fehlerart.NAME_BELEGT)
        aufHandy { Files.move(f(pfad).toPath(), nach.toPath(), ATOMIC_MOVE) }
    }
    override fun entferneAusPapierkorb(pfad: String) { require(Namen.imPapierkorb(pfad)); f(pfad).takeIf { it.isFile }?.delete() }
    override fun entferneLeerenOrdner(pfad: String): Boolean { require(pfad.isNotEmpty()); val o = f(pfad); return !o.exists() || o.isDirectory && o.list()?.isEmpty() == true && o.delete() }

    override fun teildatei(name: String, fortsetzen: Boolean, voraus: Int): Teildatei {
        require(Namen.istTeil(name))
        val datei = f("${Namen.TEILE}/$name")
        val offen = aufHandy { RandomAccessFile(datei, "rw").also { if (!fortsetzen) it.setLength(0) } }
        return object : Teildatei {
            private var ort = datei
            override val groesse get() = aufHandy { offen.length() }
            override val block = 1 shl 20
            override fun schreibe(position: Long, puffer: ByteArray, laenge: Int, bestaetigt: (Long) -> Unit) {
                aufHandy { offen.seek(position); offen.write(puffer, 0, laenge) }
                bestaetigt(position + laenge)
            }
            override fun warte() = aufHandy { offen.fd.sync() }
            override fun lies(stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit) = aufHandy {
                FileInputStream(ort).use { ein ->
                    val p = ByteArray(block)
                    while (true) { if (stopp()) throw Abgebrochen(); val n = ein.read(p); if (n < 0) break; nimm(p, n) }
                }
            }
            // Gelingt das nicht, merkt sich der Abgleich die Zeit, die das Handy vergeben hat.
            override fun setzeZeit(ms: Long) { ort.setLastModified(ms) }
            override fun stand() = ort.length() to ort.lastModified()
            override fun fertig(ziel: String, ersetzen: Boolean) {
                val z = f(ziel)
                if (z.isDirectory || !ersetzen && z.exists()) throw Fehler(Fehlerart.NAME_BELEGT)
                aufHandy { if (ersetzen) Files.move(ort.toPath(), z.toPath(), ATOMIC_MOVE, REPLACE_EXISTING) else Files.move(ort.toPath(), z.toPath(), ATOMIC_MOVE) }
                ort = z
            }
            override fun verwirf() { datei.delete() }
            override fun close() = offen.close()
        }
    }

    private fun <T> aufHandy(tu: () -> T): T = try { tu() } catch (x: Fehler) { throw x } catch (x: Abgebrochen) { throw x } catch (x: IOException) {
        throw if ("ENOSPC" in x.message.orEmpty() || "No space left" in x.message.orEmpty()) Fehler(Fehlerart.PLATZ_HANDY, ursache = x)
        else Fehler(Fehlerart.DATEI, "auf dem Handy nicht schreibbar", x)
    }
}
