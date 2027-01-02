package de.fotoabgleich.app

import android.content.Context
import android.media.MediaScannerConnection
import de.fotoabgleich.kern.Eintrag
import de.fotoabgleich.kern.OrdnerAblage
import java.io.File

/**
 * Legt Dateien vom NAS auf dem Handy ab. Der Ordner der App beginnt mit einem Punkt, deshalb zeigt die Galerie
 * weder halbfertige Dateien noch aufbewahrte Fassungen.
 */
class HandyAblage(private val context: Context, wurzel: File) : OrdnerAblage(wurzel) {
    /** Ohne diesen Hinweis erschiene das Foto in der Galerie erst, wenn Android den Speicher von selbst neu einliest. */
    override fun angekommen(pfad: String) = MediaScannerConnection.scanFile(context, arrayOf(File(wurzel, pfad).path), null, null)

    // Ebenso muss die Galerie erfahren, dass ein Foto weg ist.
    override fun verschiebe(datei: Eintrag, ziel: String) = super.verschiebe(datei, ziel).also { if (it) angekommen(datei.pfad) }
    override fun inPapierkorb(datei: Eintrag, ziel: String) = super.inPapierkorb(datei, ziel).also { if (it) angekommen(datei.pfad) }
}
