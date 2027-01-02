package de.fotoabgleich.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import de.fotoabgleich.kern.Ladevorgang
import kotlin.concurrent.thread

/** Merkt sich, seit wann das Handy am Strom hängt, auch über das Ende der App hinaus. */
class Strom(private val app: FotoApp) {
    /** Ob das Handy am Strom hängt, und der Ladestand in Prozent. */
    internal var lies: () -> Pair<Boolean, Int> = {
        val i = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        (i != null && i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) to (i?.run { getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 0)
    }

    /** Schaut nach und gibt zurück, seit wann das Handy am Strom hängt, oder null. Mit [geradeGewechselt] beginnt ein neuer Ladevorgang. */
    @Synchronized fun seit(geradeGewechselt: Boolean = false): Long? {
        val alt = app.ablage.einstellung(NAME)?.split(' ')?.takeIf { it.size == 3 }?.let { (seit, stand, gesehen) -> Ladevorgang(seit.toLong(), stand.toInt(), gesehen.toLong()) }
        val (amStrom, prozent) = lies()
        val neu = Ladevorgang.beobachte(alt.takeIf { !geradeGewechselt }, app.laeufer.uhr(), amStrom, prozent)
        if (neu != alt) app.ablage.merkeEinstellung(NAME, neu?.run { "$seit $hoechststand $gesehen" } ?: "")
        return neu?.seit
    }

    /** Solange die App im Speicher ist, meldet Android jeden Wechsel sofort. Verlassen kann sie sich darauf nicht. */
    fun hoereZu() {
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val ergebnis = goAsync()
                thread(name = "strom") { try { seit(geradeGewechselt = true) } finally { ergebnis.finish() } }
            }
        }, IntentFilter().apply { addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED) }, Context.RECEIVER_NOT_EXPORTED)
    }

    private companion object { const val NAME = "ladevorgang" }
}
