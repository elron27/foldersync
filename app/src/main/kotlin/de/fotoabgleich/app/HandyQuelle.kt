package de.fotoabgleich.app

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import de.fotoabgleich.kern.Aenderungen
import de.fotoabgleich.kern.Auflistung
import de.fotoabgleich.kern.Fehler
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.OrdnerQuelle
import java.io.File

const val LOKALES_NETZ = "android.permission.ACCESS_LOCAL_NETWORK"

fun Context.darf(recht: String) = checkSelfPermission(recht) == PERMISSION_GRANTED
fun Context.darfLokalesNetz() = Build.VERSION.SDK_INT < 37 || darf(LOKALES_NETZ)

/** Was zum unveränderten Lesen fehlt. "Nur ausgewählte Fotos" gilt als fehlend, sonst sähen Lücken wie gelöschte Fotos aus. */
fun Context.fehlendesLeserecht(): Fehlerart? = when {
    !Environment.isExternalStorageManager() -> Fehlerart.BERECHTIGUNG_DATEIEN
    !darf(READ_MEDIA_IMAGES) || !darf(READ_MEDIA_VIDEO) -> Fehlerart.BERECHTIGUNG_MEDIEN
    // Ohne dieses Recht entfernt Android den Aufnahmeort beim Lesen, ohne etwas zu melden.
    !darf(ACCESS_MEDIA_LOCATION) -> Fehlerart.BERECHTIGUNG_STANDORT
    else -> null
}

/**
 * Liest über Dateipfade, weil nur so das unveränderte Original und alle Unterordner zugänglich sind.
 * Der Medienindex von Android hilft beim Finden von Änderungen und kennt den Papierkorb.
 */
class HandyQuelle(private val context: Context, wurzel: File) : OrdnerQuelle(wurzel) {
    private val resolver = context.contentResolver
    private val tabelle = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val anfang = wurzel.path.trimEnd('/') + "/"
    /** Eine SD-Karte hat einen eigenen Index. Dort wird immer vollständig geprüft. */
    private val imIndex = anfang.startsWith(Environment.getExternalStorageDirectory().path + "/")

    override fun hindernis(): Fehler? = context.fehlendesLeserecht()?.let(::Fehler) ?: super.hindernis()

    override fun liste(stopp: () -> Boolean): Auflistung {
        val unfertig = unfertig()
        val l = super.liste(stopp)
        return Auflistung(l.dateien, unfertig, l.fehler)
    }

    /**
     * IS_PENDING hilft hier nicht: Android setzt es auch bei fertigen Dateien, die eine App direkt über den Pfad geschrieben hat, bis zum nächsten Einlesen.
     * Wirklich unfertige Aufnahmen heißen ".pending-…" und fallen über [de.fotoabgleich.kern.Namen] weg.
     */
    private fun unfertig(): Set<String> = if (!imIndex) emptySet() else pfade("${MediaColumns.IS_TRASHED}=1", null).orEmpty().toSet()

    /** Version und Zähler des Medienindex. Wird der Index neu aufgebaut, ändert sich die Version. */
    override fun marke(): String? = if (!imIndex) null else runCatching {
        MediaStore.getVersion(context, MediaStore.VOLUME_EXTERNAL_PRIMARY) + "|" + MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }.getOrNull()

    override fun geaendertSeit(marke: String): Aenderungen? {
        val jetzt = marke() ?: return null
        if (jetzt.substringBeforeLast('|') != marke.substringBeforeLast('|')) return null
        val zaehler = marke.substringAfterLast('|').toLongOrNull() ?: return null
        val unfertig = unfertig()
        return pfade("${MediaColumns.GENERATION_MODIFIED}>?", arrayOf("$zaehler"))?.let { Aenderungen(it.toSet() - unfertig) }
    }

    /** Pfade relativ zum Ordner, null bei einem Fehler des Medienindex. */
    private fun pfade(wo: String, werte: Array<String>?): List<String>? = runCatching {
        val frage = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, wo)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, werte)
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        resolver.query(tabelle, arrayOf(MediaColumns.DATA), frage, null)?.use { c ->
            buildList { while (c.moveToNext()) c.getString(0)?.takeIf { it.startsWith(anfang) }?.let { add(it.removePrefix(anfang)) } }
        }
    }.getOrNull()
}
