package de.fotoabgleich.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.PersistableBundle
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Legt fest, wann Android die App wecken soll. Alle Aufträge überstehen einen Neustart des Handys. */
object Plan {
    const val TAKT = 1
    const val LADEN = 2
    const val WACHE = 3
    const val HAND = 1000
    const val PAARE = "paare"
    private const val MINUTE = 60_000L

    private fun auftrag(c: Context, nummer: Int) = JobInfo.Builder(nummer, ComponentName(c, AbgleichDienst::class.java))

    /**
     * Ein fester Takt statt eines Weckers je Ordnerpaar: Android verschiebt Hintergrundarbeit ohnehin,
     * und wer an der Reihe ist, steht in der Datenbank. Kommt das WLAN erst später dazu, startet der Takt dann.
     */
    fun richteEin(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java)
        val noetig = c.app.ablage.paare().any { it.zeitplan != null }
        if (!noetig) { listOf(TAKT, LADEN, WACHE).forEach(js::cancel); return }
        val soll = listOf(
            auftrag(c, TAKT).setPeriodic(30 * MINUTE).setRequiredNetwork(Netzwerk.nurWlan(unbegrenzt = true)),
            auftrag(c, LADEN).setPeriodic(15 * MINUTE).setRequiredNetwork(Netzwerk.nurWlan(unbegrenzt = true)).setRequiresCharging(true),
            auftrag(c, WACHE).setPeriodic(12 * 60 * MINUTE),
        ).map { it.setPersisted(true).build() }
        // Ein erneutes Einplanen würde den Takt von vorn beginnen lassen, deshalb nur, was fehlt oder aus einer älteren Version der App einen anderen Takt hat.
        for (a in soll) if (js.getPendingJob(a.id)?.intervalMillis != a.intervalMillis) js.schedule(a)
    }

    enum class Start { LAEUFT_AN, KEIN_WLAN, ABGELEHNT }

    /** Von Hand gestartet: Android erlaubt dafür lange Übertragungen, auch wenn die App danach in den Hintergrund geht. */
    fun starteVonHand(c: Context, paare: List<Long>): Start {
        if (c.app.laeufer.netz.wlan() == null) return Start.KEIN_WLAN
        val extras = PersistableBundle().apply { putLongArray(PAARE, paare.toLongArray()) }
        val a = auftrag(c, HAND + if (paare.size == 1) paare[0].toInt() else 0).setUserInitiated(true).setExtras(extras)
            .setRequiredNetwork(Netzwerk.nurWlan(unbegrenzt = false)).setEstimatedNetworkBytes(JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), JobInfo.NETWORK_BYTES_UNKNOWN.toLong()).build()
        return if (c.getSystemService(JobScheduler::class.java).schedule(a) == JobScheduler.RESULT_SUCCESS) Start.LAEUFT_AN else Start.ABGELEHNT
    }
}

class AbgleichDienst : JobService() {
    private val stopps = ConcurrentHashMap<Int, AtomicBoolean>()

    override fun onStartJob(p: JobParameters): Boolean {
        val app = app
        val stopp = AtomicBoolean().also { stopps[p.jobId] = it }
        if (p.jobId >= Plan.HAND) zeigeFortschritt(p, stopp)
        thread(name = "auftrag-${p.jobId}") {
            try {
                app.strom.seit()
                when (p.jobId) {
                    Plan.WACHE -> app.meldungen.pruefeWarnungen(app.ablage)
                    Plan.TAKT, Plan.LADEN -> app.laeufer.laufeFaellige(p.network, getSystemService(BatteryManager::class.java).isCharging, stopp::get)
                    else -> app.laeufer.laufeAlle(p.extras.getLongArray(Plan.PAARE)!!.toList(), Anlass.HAND, p.network, stopp = stopp::get)
                }
            } finally {
                stopps.remove(p.jobId, stopp)
                // Hat Android den Auftrag schon beendet, zählt die Antwort von onStopJob.
                if (!stopp.getAndSet(true)) jobFinished(p, false)
            }
        }
        return true
    }

    private fun zeigeFortschritt(p: JobParameters, stopp: AtomicBoolean) {
        val paare = p.extras.getLongArray(Plan.PAARE)!!.toList()
        val namen = app.ablage.paare().associate { it.id to it.name }
        fun zeige() {
            val aktiv = app.laeufer.aktiv.value
            val jetzt = paare.firstOrNull { aktiv[it] != null } ?: paare.first()
            setNotification(p, p.jobId, app.meldungen.laufend(namen[jetzt] ?: "", aktiv[jetzt]), JOB_END_NOTIFICATION_POLICY_REMOVE)
        }
        zeige()
        thread(name = "anzeige-${p.jobId}", isDaemon = true) { while (!stopp.get()) { Thread.sleep(1000); if (!stopp.get()) runCatching(::zeige) } }
    }

    override fun onStopJob(p: JobParameters): Boolean {
        stopps.remove(p.jobId)?.set(true)
        // Den Abbruch durch den Nutzer achten, sonst beim nächsten passenden Zeitpunkt weitermachen.
        return p.jobId >= Plan.HAND && p.stopReason != JobParameters.STOP_REASON_USER
    }
}

/** Der Knopf "Abbrechen" in der Benachrichtigung und die Rückmeldung der Installation. */
class Empfaenger : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            ABBRECHEN -> c.app.laeufer.brichAlleAb()
            AppUpdate.INSTALLATION -> AppUpdate.nachInstallation(c, i)
        }
    }
    companion object { const val ABBRECHEN = "de.fotoabgleich.app.ABBRECHEN" }
}

/** Nach einem Update startet die App kurz, dabei stellt [FotoApp] den Zeitplan sicher. */
class NachUpdate : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = Unit }
