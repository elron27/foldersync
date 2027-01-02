package de.fotoabgleich.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.widget.Toast
import de.fotoabgleich.kern.hex
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** Ein Ordner mit latest.json und APK. null, wenn es die Datei nicht gibt. */
fun interface UpdateOrdner { fun oeffne(name: String): InputStream? }

class Angebot(val versionCode: Long, val versionName: String, val apk: String, val sha256: String)

class UpdateFehler(text: String) : Exception(text)

/** Sucht ein Update in einem Ordner, den der Nutzer gewählt hat. Baut keine Netzwerkverbindung auf. */
class AppUpdate(private val context: Context, private val ordner: UpdateOrdner) {
    private val pm = context.packageManager
    private val eigene: PackageInfo get() = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    /** Name und Zertifikate der APK, null, wenn Android sie nicht lesen kann. Im Test ersetzbar. */
    internal var liesApk: (File) -> Ausweis? = { f -> pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNING_CERTIFICATES)?.ausweis() }
    internal var eigener: () -> Ausweis = { eigene.ausweis() }

    data class Ausweis(val paket: String, val versionCode: Long, val zertifikate: Set<String>)
    private fun PackageInfo.ausweis() = Ausweis(packageName, longVersionCode, signingInfo?.apkContentsSigners.orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex() }.toSet())

    /** null, wenn die App schon auf dem Stand des Ordners ist. */
    fun suche(): Angebot? {
        val text = try { ordner.oeffne("latest.json")?.use { it.readBytes().decodeToString() } } catch (_: IOException) { null } ?: throw UpdateFehler("Die Datei latest.json fehlt im gewählten Ordner oder ist nicht lesbar")
        val a = try {
            JSONObject(text).run { Angebot(getLong("versionCode"), getString("versionName"), getString("apk"), getString("sha256").trim().lowercase()) }
        } catch (_: JSONException) { throw UpdateFehler("Die Datei latest.json ist unvollständig oder beschädigt") }
        if (a.versionCode <= eigener().versionCode) return null
        try { ordner.oeffne(a.apk)?.close() ?: throw IOException() } catch (_: IOException) { throw UpdateFehler("Die Datei ${a.apk} fehlt im gewählten Ordner oder ist nicht lesbar") }
        return a
    }

    /** Kopiert die APK zu sich und prüft genau diese Kopie. */
    fun hole(a: Angebot): File {
        val ziel = File(context.cacheDir, "update.apk")
        val md = MessageDigest.getInstance("SHA-256")
        try {
            (ordner.oeffne(a.apk) ?: throw IOException()).use { ein -> ziel.outputStream().use { aus ->
                val p = ByteArray(1 shl 16)
                while (true) { val n = ein.read(p); if (n < 0) break; md.update(p, 0, n); aus.write(p, 0, n) }
            } }
        } catch (_: IOException) { ziel.delete(); throw UpdateFehler("Die Datei ${a.apk} ist nicht lesbar") }
        fun weise(text: String): Nothing { ziel.delete(); throw UpdateFehler(text) }
        if (md.digest().hex() != a.sha256) weise("Die Prüfsumme der APK passt nicht zur latest.json. Die Datei ist beschädigt oder noch nicht vollständig kopiert")
        val neu = liesApk(ziel) ?: weise("Die APK ist nicht lesbar")
        val ich = eigener()
        if (neu.paket != ich.paket) weise("Die APK gehört zu einer anderen App")
        if (neu.zertifikate.isEmpty() || neu.zertifikate != ich.zertifikate) weise("Die APK ist mit einem anderen Schlüssel signiert als diese App")
        if (neu.versionCode <= ich.versionCode) weise("Die APK ist nicht neuer als diese App")
        return ziel
    }

    /** Öffnet den Installationsdialog von Android. */
    fun installiere(apk: File) {
        val pi = pm.packageInstaller
        val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(context.packageName) })
        pi.openSession(id).use { s ->
            s.openWrite("app", 0, apk.length()).use { aus -> apk.inputStream().use { it.copyTo(aus) }; s.fsync(aus) }
            // Android trägt das Ergebnis in die Absicht ein, deshalb muss sie veränderbar sein.
            s.commit(PendingIntent.getBroadcast(context, id, Intent(context, Empfaenger::class.java).setAction(INSTALLATION), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
        }
    }

    companion object {
        const val INSTALLATION = "de.fotoabgleich.app.INSTALLATION"

        fun nachInstallation(c: Context, i: Intent) {
            when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
                else -> Toast.makeText(c, "Installation gescheitert: ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unbekannter Grund"}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** Der über die Ordnerauswahl des Systems gewählte Ordner. */
class SafOrdner(private val context: Context, private val baum: Uri) : UpdateOrdner {
    override fun oeffne(name: String): InputStream? {
        val kinder = DocumentsContract.buildChildDocumentsUriUsingTree(baum, DocumentsContract.getTreeDocumentId(baum))
        val id = try {
            context.contentResolver.query(kinder, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                generateSequence { if (c.moveToNext()) c.getString(0) to c.getString(1) else null }.firstOrNull { it.second == name }?.first
            }
        } catch (_: SecurityException) { throw FileNotFoundException("Zugriff auf den Ordner verloren") } catch (_: IllegalArgumentException) { null } ?: return null
        return context.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(baum, id))
    }
}
