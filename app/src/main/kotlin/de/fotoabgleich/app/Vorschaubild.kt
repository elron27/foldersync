package de.fotoabgleich.app

import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.util.Size
import de.fotoabgleich.kern.Namen
import java.io.File
import java.io.IOException

/** Ein kleines Bild zu einem Foto oder Video auf dem Handy. null, wenn es die Datei nicht mehr gibt oder Android sie nicht lesen kann. */
fun vorschaubild(datei: File, kante: Int): Bitmap? = try {
    when {
        datei.length() == 0L -> null
        Namen.istVideo(datei.name) -> ThumbnailUtils.createVideoThumbnail(datei, Size(kante, kante), null)
        else -> ThumbnailUtils.createImageThumbnail(datei, Size(kante, kante), null)
    }
} catch (_: IOException) { null } catch (_: RuntimeException) { null }
