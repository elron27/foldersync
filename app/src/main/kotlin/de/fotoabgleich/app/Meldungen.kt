package de.fotoabgleich.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import de.fotoabgleich.kern.Bericht
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fortschritt
import de.fotoabgleich.kern.Meldungsart
import de.fotoabgleich.kern.Phase
import de.fotoabgleich.kern.warnungFaellig

/** Android-Benachrichtigungen. Gemeldet wird nur, was den Nutzer braucht, nie ein Erfolg. */
class Meldungen(private val context: Context) {
    private val nm = context.getSystemService(NotificationManager::class.java)
    /** Solange die App zu sehen ist, steht der Fehler dort. */
    @Volatile var appSichtbar = false

    init {
        nm.createNotificationChannel(NotificationChannel(PROBLEM, "Probleme beim Abgleich", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(LAUF, "Laufender Abgleich", NotificationManager.IMPORTANCE_LOW))
    }

    private fun oeffne(kennzahl: Int, extras: Intent.() -> Unit) = PendingIntent.getActivity(
        context, kennzahl, Intent(context, HauptActivity::class.java).apply(extras).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
    private fun bau(kanal: String, titel: String, text: String) = Notification.Builder(context, kanal).setSmallIcon(R.drawable.hinweis).setContentTitle(titel).setContentText(text)

    fun nachLauf(p: Ordnerpaar, laufId: Long, b: Bericht) {
        val text = when {
            b.ergebnis == Ergebnis.FEHLGESCHLAGEN -> b.text
            b.ergebnis == Ergebnis.ERSETZEN_OFFEN -> "${b.ersetzenOffen} geänderte Dateien warten auf die Bestätigung"
            b.ergebnis == Ergebnis.LOESCHEN_OFFEN -> "${dateien(b.loeschenOffen)} ${if (b.loeschenOffen == 1) "wartet" else "warten"} auf die Bestätigung zum Löschen"
            b.ergebnis == Ergebnis.UNVOLLSTAENDIG -> b.meldungen.count { it.art == Meldungsart.FEHLER }.takeIf { it > 0 }?.let { "$it Dateien konnten nicht übertragen werden" }
            else -> null
        }
        val nummer = (p.id * 10).toInt()
        if (text == null) { if (b.ergebnis != Ergebnis.ABGEBROCHEN) nm.cancel(nummer); return }
        if (appSichtbar) return
        nm.notify(nummer, bau(PROBLEM, "${p.name}: Abgleich ${if (b.ergebnis == Ergebnis.FEHLGESCHLAGEN) "fehlgeschlagen" else "nicht fertig"}", text).setStyle(Notification.BigTextStyle().bigText(text))
            // Bei stündlichem Zeitplan soll dasselbe Problem nicht jede Stunde klingeln.
            .setOnlyAlertOnce(true).setAutoCancel(true).setContentIntent(oeffne(nummer) { putExtra(ZU_LAUF, laufId) }).build())
    }

    /** Läuft unabhängig vom WLAN, denn gerade ohne NAS soll die Warnung kommen. Höchstens einmal am Tag je Ordnerpaar. */
    fun pruefeWarnungen(ablage: Ablage, jetzt: Long = System.currentTimeMillis()) {
        for (p in ablage.paare()) {
            if (p.zeitplan == null || !warnungFaellig(jetzt, p.zuletztVollstaendig, p.zeitplanSeit) || jetzt - ablage.gewarnt(p.id) < 23 * 3_600_000L) continue
            val text = (p.zuletztVollstaendig?.let { "Der letzte vollständige Abgleich war am ${datum(it)}." } ?: "Es gab noch keinen vollständigen Abgleich.") + if (p.richtung.hoch) " Neue Fotos liegen womöglich nur auf dem Handy." else " Neue Fotos vom NAS fehlen womöglich auf dem Handy."
            val nummer = (p.id * 10 + 1).toInt()
            nm.notify(nummer, bau(PROBLEM, "${p.name}: seit mindestens 7 Tagen nicht ${if (p.richtung.hoch) "gesichert" else "abgeglichen"}", text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(oeffne(nummer) { putExtra(ZU_PAAR, p.id) }).build())
            ablage.merkeWarnung(p.id, jetzt)
        }
    }

    /** Die Anzeige, die Android für lange Übertragungen von Hand verlangt. */
    fun laufend(name: String, f: Fortschritt?): Notification {
        val abbrechen = PendingIntent.getBroadcast(context, 0, Intent(context, Empfaenger::class.java).setAction(Empfaenger.ABBRECHEN), PendingIntent.FLAG_IMMUTABLE)
        return bau(LAUF, "Abgleich $name".trim(), f.text()).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(oeffne(0) { })
            .addAction(Notification.Action.Builder(null, "Abbrechen", abbrechen).build())
            .apply { if (f != null && f.phase == Phase.UEBERTRAGEN && f.bytesGesamt > 0) setProgress(1000, (f.bytes * 1000 / f.bytesGesamt).toInt(), false) else setProgress(0, 0, true) }.build()
    }

    companion object {
        const val PROBLEM = "problem"
        const val LAUF = "lauf"
        const val ZU_LAUF = "lauf"
        const val ZU_PAAR = "paar"
    }
}

fun Fortschritt?.text(): String = when (this?.phase) {
    null -> "Wartet auf einen anderen Abgleich"
    Phase.VERBINDEN -> "Verbindet mit dem NAS"
    Phase.PRUEFEN -> if (gesamt == 0) "Prüft die Dateien" else "Vergleicht Inhalte: $fertig von $gesamt"
    Phase.UEBERTRAGEN -> "$fertig übertragen, noch $offen offen (${menge(bytes)} von ${menge(bytesGesamt)})"
}
