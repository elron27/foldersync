package de.fotoabgleich.app

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.app.AppOpsManager
import android.app.NotificationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Environment
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import de.fotoabgleich.kern.Abgleich
import de.fotoabgleich.kern.OrdnerZiel
import de.fotoabgleich.kern.Takt
import de.fotoabgleich.kern.Verbindungsart
import de.fotoabgleich.kern.Ziel
import de.fotoabgleich.kern.Zeitplan
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import javax.crypto.spec.SecretKeySpec

/**
 * Die echte App in Robolectric (Android 16, neuere Fassungen bildet Robolectric noch nicht nach).
 * Ersetzt sind der Keystore durch einen festen Schlüssel, das NAS durch einen Ordner und Androids Netzverwaltung.
 */
@RunWith(RobolectricTestRunner::class)
abstract class AppTest {
    @get:Rule(order = 0) val tmp = TemporaryFolder()
    protected val app: FotoApp get() = ApplicationProvider.getApplicationContext()
    protected lateinit var speicher: File
    protected lateinit var nas: File
    protected lateinit var wlan: Network
    /** Wird vor jeder Verbindung gerufen und kann stören. */
    @Volatile protected var beimVerbinden: () -> Unit = {}
    @Volatile protected var zielHuelle: (Ziel) -> Ziel = { it }
    protected var jetzt = 1_800_000_000_000L

    @Before fun grundlage() {
        speicher = tmp.newFolder("sdcard"); nas = tmp.newFolder("nas")
        ShadowEnvironment.addExternalDir("sdcard"); ShadowEnvironment.setExternalStorageDirectory(speicher.toPath())
        app.tresor = Tresor { SecretKeySpec(ByteArray(32) { 5 }, "AES") }
        val verbindung = Verbindungsart { beimVerbinden(); zielHuelle(OrdnerZiel(nas)) }
        app.laeufer.verbindung = { _, ordner, _ -> if (ordner.isEmpty()) verbindung else Verbindungsart { beimVerbinden(); zielHuelle(OrdnerZiel(File(nas, ordner))) } }
        app.laeufer.takt = Takt(ruhezeitMs = 0, wiederverbinden = emptyList())
        app.laeufer.uhr = { jetzt }
        // Androids eigener Weg zu kleinen Bildern stürzt in Robolectric ab, ihn prüft der Emulator.
        app.bilder = { f, _ -> f.takeIf { it.isFile }?.readBytes()?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }) } }
        rechte()
        imWlan()
    }

    protected fun rechte(alleDateien: Boolean = true, vararg ohne: String) {
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode("android:manage_external_storage", Process.myUid(), app.packageName, if (alleDateien) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_ERRORED)
        shadowOf(app).grantPermissions(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION, POST_NOTIFICATIONS)
        shadowOf(app).denyPermissions(*ohne)
        check(Environment.isExternalStorageManager() == alleDateien)
    }

    protected fun imWlan(transport: Int = NetworkCapabilities.TRANSPORT_WIFI, begrenzt: Boolean = false, name: String? = null) {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        shadowOf(cm).clearAllNetworks()
        wlan = ShadowNetwork.newInstance(100)
        @Suppress("DEPRECATION") shadowOf(cm).addNetwork(wlan, null)
        val k = ShadowNetworkCapabilities.newInstance()
        shadowOf(k).addTransportType(transport)
        if (!begrenzt) shadowOf(k).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        shadowOf(cm).setNetworkCapabilities(wlan, k)
        @Suppress("DEPRECATION") shadowOf(app.getSystemService(WifiManager::class.java).connectionInfo).setSSID(name ?: WifiManager.UNKNOWN_SSID)
    }

    protected fun konto(passwort: String = "geheim") = app.ablage.konten().firstOrNull()?.id ?: app.ablage.speichere(Konto(0, "nas.example", 445, "fotos", "ich"), app.tresor.verschluessele(passwort))
    protected fun handy(name: String) = File(speicher, "DCIM/$name").apply { mkdirs() }
    protected fun foto(ordner: String, name: String, daten: ByteArray = name.toByteArray()) = File(handy(ordner), name).apply { parentFile!!.mkdirs(); writeBytes(daten); setLastModified(1_700_000_000_000) }
    protected fun paar(name: String, zeitplan: Zeitplan? = null, bestaetigt: Boolean = true, aendere: (Ordnerpaar) -> Ordnerpaar = { it }): Long {
        handy(name); File(nas, name).mkdirs()
        val p = aendere(Ordnerpaar(kontoId = konto(), handyOrdner = handy(name).path, nasOrdner = name, zeitplan = zeitplan))
        val id = app.ablage.speichere(p, jetzt)
        Abgleich.richteEin(OrdnerZiel(File(nas, name)), p.kennung)
        if (bestaetigt) app.ablage.bestaetige(id)
        return id
    }
    protected fun vonHand(vararg paare: Long) = app.laeufer.laufeAlle(paare.toList(), Anlass.HAND, app.laeufer.netz.wlan()) { false }
    protected fun letzter(paar: Long) = app.ablage.letzterLauf(paar)?.let { app.ablage.lauf(it.id) }?.bericht
    protected fun amNas(name: String) = File(nas, name).walk().filter { it.isFile && ".fotoabgleich" !in it.path }.map { it.relativeTo(File(nas, name)).path }.sorted().toList()
    protected val meldungen get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.filter { it.channelId == Meldungen.PROBLEM }
    protected fun android.app.Notification.inhalt() = "${extras.getCharSequence("android.title")} ${extras.getCharSequence("android.text")}"
}
