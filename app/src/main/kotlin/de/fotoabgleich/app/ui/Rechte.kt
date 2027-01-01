package de.fotoabgleich.app.ui

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import de.fotoabgleich.app.FotoApp
import de.fotoabgleich.app.LOKALES_NETZ
import de.fotoabgleich.app.Ordnerpaar
import de.fotoabgleich.app.darf
import de.fotoabgleich.app.darfLokalesNetz
import de.fotoabgleich.app.fehlendesLeserecht
import de.fotoabgleich.kern.Fehlerart
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun Context.paketseite(aktion: String) = startActivity(Intent(aktion, Uri.parse("package:$packageName")))

/** Fragt Rechte ab. Lehnt Android die Abfrage dauerhaft ab, öffnet sich stattdessen die Seite der App in den Einstellungen. */
@Composable fun rememberRechte(danach: (Boolean) -> Unit = {}): (List<String>) -> Unit {
    val c = LocalContext.current
    var gefragt by remember { mutableStateOf(0L) }
    val frage = rememberLauncherForActivityResult(RequestMultiplePermissions()) { r ->
        val alle = r.values.all { it }
        // Eine Antwort in Sekundenbruchteilen kam nicht vom Nutzer.
        if (!alle && System.nanoTime() - gefragt < 300_000_000) c.paketseite(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        danach(alle)
    }
    return { gefragt = System.nanoTime(); frage.launch(it.toTypedArray()) }
}

fun Context.akkuBeschraenkt() = !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
fun istHonor() = Build.MANUFACTURER.equals("honor", true) || Build.MANUFACTURER.equals("huawei", true)

/** Zeigt das wichtigste fehlende Recht und führt direkt zur passenden Einstellung. */
@Composable fun Rechtehinweis(app: FotoApp, weg: Weg, netz: Boolean, dateien: Boolean) {
    val c = LocalContext.current
    val frage = rememberRechte { weg.wiederDa() }
    @Suppress("UNUSED_EXPRESSION") weg.besuch // liest den Zähler, damit der Hinweis nach der Rückkehr verschwindet
    val fehlt = if (dateien) app.fehlendesLeserecht() else null
    when {
        fehlt == Fehlerart.BERECHTIGUNG_DATEIEN -> Hinweis("Die App darf die Fotos noch nicht lesen. Ohne den Zugriff auf alle Dateien startet kein Abgleich.", "Zugriff erlauben", { c.paketseite(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION) })
        fehlt == Fehlerart.BERECHTIGUNG_MEDIEN -> Hinweis("Der Zugriff auf Fotos und Videos fehlt oder gilt nur für ausgewählte. Bitte „Alle zulassen“ wählen, sonst startet kein Abgleich.", "Zugriff erlauben", { frage(listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION)) })
        fehlt == Fehlerart.BERECHTIGUNG_STANDORT -> Hinweis("Ohne das Recht auf Standortdaten würde Android den Aufnahmeort aus den Fotos entfernen. Deshalb startet kein Abgleich.", "Recht erteilen", { frage(listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION)) })
        netz && !app.darfLokalesNetz() -> Hinweis("Die App darf das lokale Netz nicht benutzen und erreicht das NAS deshalb nicht.", "Zugriff erlauben", { frage(listOf(LOKALES_NETZ)) })
        dateien && !app.darf(POST_NOTIFICATIONS) -> Hinweis("Ohne Benachrichtigungen bleibt ein fehlgeschlagener Abgleich unbemerkt.", "Benachrichtigungen erlauben", { frage(listOf(POST_NOTIFICATIONS)) })
    }
}

/** Nennt ausgebliebene Abgleiche und die Ursache, die der Nutzer beheben kann. */
@Composable fun Zeitplanhinweis(app: FotoApp, weg: Weg, paare: List<Ordnerpaar>) {
    val c = LocalContext.current
    @Suppress("UNUSED_EXPRESSION") weg.besuch
    val gesehen by app.lade { it.ablage.einstellung(GESEHEN)?.toLong() ?: 0 }
    val fehlt by app.lade(weg.besuch, paare) { a -> paare.associate { it.name to a.laeufer.ausgeblieben(it) } }
    val neu = fehlt.orEmpty().mapValues { (_, t) -> t.filter { it.toEpochMilli() > (gesehen ?: Long.MAX_VALUE) } }.filterValues { it.isNotEmpty() }
    if (neu.isNotEmpty()) {
        val tag = DateTimeFormatter.ofPattern("d.M.")
        val text = neu.entries.joinToString("\n") { (name, t) -> "$name: " + t.takeLast(31).joinToString(", ") { tag.format(it.atZone(ZoneId.systemDefault())) } }
        Hinweis(
            "An diesen Tagen lief kein Abgleich nach Zeitplan:\n$text\nDas Handy war nicht im passenden WLAN, oder Android hat die App nicht geweckt." + if (istHonor()) " Auf Honor-Handys liegt das oft an der Einstellung App-Start." else "",
            "Einstellungen prüfen", { weg.zu(Seite.Hintergrund) }, "Ausblenden" to { app.ablage.merkeEinstellung(GESEHEN, "${System.currentTimeMillis()}") },
        )
    } else if (c.akkuBeschraenkt()) Hinweis("Android schränkt die App im Hintergrund ein. Abgleiche nach Zeitplan können ausbleiben.", "Einschränkung aufheben", { c.akkuFreigeben() })
}
private const val GESEHEN = "ausgeblieben_gesehen"

fun Context.akkuFreigeben() = paketseite(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)

@Composable fun HintergrundSeite(app: FotoApp, weg: Weg) {
    val c = LocalContext.current
    @Suppress("UNUSED_EXPRESSION") weg.besuch
    val beschraenkt = c.akkuBeschraenkt()
    Rahmen("Abgleich im Hintergrund", weg, unten = { Hauptknopf("Fertig") { weg.zurueck() } }) {
        item { Absatz("Damit der Zeitplan auch bei geschlossener App funktioniert, muss das Handy der App erlauben, im Hintergrund zu laufen.") }
        abschnitt("Akku-Nutzung")
        item { if (beschraenkt) { Fehlertext("Android schränkt die App zurzeit ein."); Knoepfe { Hauptknopf("Einschränkung aufheben") { c.akkuFreigeben() } } } else Absatz("Erledigt: Android schränkt die App nicht ein.") }
        if (istHonor()) {
            abschnitt("App-Start bei Honor")
            item {
                listOf(
                    "1. Die Einstellungen des Handys öffnen und oben nach „App-Start“ suchen.",
                    "2. In der Liste „Fotoabgleich“ suchen und die automatische Verwaltung ausschalten.",
                    "3. Im Fenster „Manuell verwalten“ alle drei Schalter einschalten: automatischer Start, sekundärer Start und Ausführung im Hintergrund.",
                ).forEach { Absatz(it) }
                Absatz("Ob diese Einstellung gesetzt ist, kann die App nicht erkennen.")
                Knoepfe { Nebenknopf("Einstellungen öffnen") { c.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
            }
        }
    }
}

/** Android fragt den Standort in zwei Schritten ab, erst bei Benutzung, dann immer. */
@Composable fun Wlanrecht(weg: Weg) {
    val c = LocalContext.current
    @Suppress("UNUSED_EXPRESSION") weg.besuch
    val frage = rememberRechte { weg.wiederDa() }
    when {
        !c.darf(ACCESS_FINE_LOCATION) -> Hinweis("Den Namen des WLANs verrät Android nur mit dem Standortrecht. Die App benutzt den Standort für nichts anderes.", "Recht erteilen", { frage(listOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)) })
        !c.darf(ACCESS_BACKGROUND_LOCATION) -> Hinweis("Für den Zeitplan braucht die App das Standortrecht auch im Hintergrund. Bitte „Immer zulassen“ wählen.", "Recht erteilen", { frage(listOf(ACCESS_BACKGROUND_LOCATION)) })
    }
}
