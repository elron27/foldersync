package de.fotoabgleich.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import de.fotoabgleich.kern.Netz
import java.net.InetSocketAddress
import java.net.Socket

/** Sucht das WLAN heraus. Ohne Internet bleibt bei Android sonst der Mobilfunk das Standardnetz, und dort gibt es kein NAS. */
class Netzwerk(private val context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    @Suppress("DEPRECATION") // Die Alternative liefert ein Netz erst über einen Rückruf.
    fun wlan(): Network? = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(TRANSPORT_WIFI) == true }

    fun beschreibe(n: Network?): Netz? {
        val k = n?.let(cm::getNetworkCapabilities) ?: return null
        return Netz(k.hasTransport(TRANSPORT_WIFI), !k.hasCapability(NET_CAPABILITY_NOT_METERED), wlanName())
    }

    /** null ohne Standortrecht oder bei ausgeschalteter Ortung. */
    @Suppress("DEPRECATION") // Der Nachfolger verrät den Namen nur in einem Rückruf.
    fun wlanName(): String? = context.getSystemService(WifiManager::class.java).connectionInfo?.ssid?.removeSurrounding("\"")
        ?.takeIf { it.isNotEmpty() && it != WifiManager.UNKNOWN_SSID }

    /** Bindet jede Verbindung fest an [netz]. Der Name wird auch nur dort aufgelöst. */
    fun oeffne(netz: Network): (String, Int) -> Socket = { adresse, port ->
        val ziel = netz.getByName(adresse)
        val s = Socket()
        try { netz.bindSocket(s); s.connect(InetSocketAddress(ziel, port), 8_000) } catch (x: Exception) { s.close(); throw x }
        s
    }

    companion object {
        /** Ohne Internet-Prüfung, denn das NAS braucht keines. */
        fun nurWlan(unbegrenzt: Boolean): NetworkRequest = NetworkRequest.Builder().addTransportType(TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED).apply { if (unbegrenzt) addCapability(NET_CAPABILITY_NOT_METERED) }.build()
    }
}
