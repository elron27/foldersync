package de.fotoabgleich.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.fotoabgleich.app.Angebot
import de.fotoabgleich.app.AppUpdate
import de.fotoabgleich.app.FotoApp
import de.fotoabgleich.app.R
import de.fotoabgleich.app.SafOrdner

@Composable fun EinstellungenSeite(app: FotoApp, weg: Weg) {
    val c = LocalContext.current
    val konten by app.lade { it.ablage.konten() }
    val paare by app.lade { it.ablage.paare() }
    val ordner by app.lade { listOf(it.ablage.einstellung(UPDATE_ORDNER)) }
    val aktion = rememberAktion()
    var angebot by remember { mutableStateOf<Angebot?>(null) }
    var hinweis by remember { mutableStateOf<String?>(null) }
    val waehle = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) {
            c.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            angebot = null; hinweis = null
            aktion.starte({ app.ablage.merkeEinstellung(UPDATE_ORDNER, uri.toString()) }) { }
        }
    }
    val version = remember { c.packageManager.getPackageInfo(c.packageName, 0).versionName }
    Rahmen("Einstellungen", weg) {
        if (konten?.isNotEmpty() == true) {
            abschnitt("Ordnerpaare")
            gruppe(paare.orEmpty(), { "paar${it.id}" }) { p -> Zeile(p.titel, "${wegText(p, konten?.firstOrNull { it.id == p.kontoId })}, ${p.zeitplan.text()}", tippen = { weg.zu(Seite.Paar(p.id)) }) }
            item { Knoepfe { Nebenknopf("Ordnerpaar hinzufügen") { weg.zu(Seite.PaarBearbeiten(null)) } } }
        }
        abschnitt("NAS-Konten")
        gruppe(konten.orEmpty(), { it.id }) { k -> Zeile(k.freigabe, "${k.benutzer} auf ${k.adresse}", tippen = { weg.zu(Seite.KontoBearbeiten(k.id)) }) }
        item { Knoepfe { Nebenknopf("Konto hinzufügen") { weg.zu(Seite.KontoBearbeiten(null)) } } }
        abschnitt("Abgleich im Hintergrund")
        gruppe { zeile { Zeile("Akku und App-Start", "Damit automatische Abgleiche bei geschlossener App laufen", tippen = { weg.zu(Seite.Hintergrund) }) } }
        abschnitt("App-Update")
        gruppe {
            zeile { Zeile("Installierte Version", null, version) }
            zeile { Zeile("Ordner mit Updates", ordner?.firstOrNull()?.let { Uri.parse(it).lastPathSegment?.substringAfterLast(':') } ?: "Ordner wählen, in dem die neue App liegt", tippen = { waehle.launch(null) }) }
        }
        ordner?.firstOrNull()?.let { o ->
            val update = AppUpdate(c, SafOrdner(c, Uri.parse(o)))
            item { Updatebereich(aktion, update, angebot, hinweis) { a, h -> angebot = a; hinweis = h } }
        }
        abschnitt("Über die App")
        gruppe { zeile { Zeile("Verwendete Bausteine", "Lizenzen der freien Software in dieser App", tippen = { weg.zu(Seite.Lizenzen) }) } }
    }
}
private const val UPDATE_ORDNER = "update_ordner"

/** Sucht und installiert ein Update. */
@Composable fun Updatebereich(aktion: Aktion, update: AppUpdate, angebot: Angebot?, hinweis: String?, setze: (Angebot?, String?) -> Unit) {
    val c = LocalContext.current
    hinweis?.let { Absatz(it) }
    aktion.fehler?.let { Fehlertext(it) }
    if (aktion.laeuft) LinearProgressIndicator(Modifier.fillMaxWidth().padding(RAND, 16.dp))
    if (angebot != null) Absatz("Version ${angebot.versionName} ist da.", MaterialTheme.colorScheme.onSurface)
    Knoepfe {
        if (angebot != null) Hauptknopf("Installieren", !aktion.laeuft) {
            if (!c.packageManager.canRequestPackageInstalls()) {
                setze(angebot, "Bitte der App zuerst erlauben, Apps zu installieren, und dann noch einmal auf Installieren tippen.")
                c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")))
            } else { setze(angebot, null); aktion.starte({ update.installiere(update.hole(angebot)) }) { } }
        }
        Nebenknopf("Auf Updates prüfen", !aktion.laeuft) { setze(null, null); aktion.starte({ update.suche() }) { setze(it, if (it == null) "Die App ist aktuell." else null) } }
    }
}

@Composable fun LizenzenSeite(app: FotoApp, weg: Weg) {
    val schrift by app.lade { a -> a.resources.openRawResource(R.raw.schibsted_grotesk_ofl).bufferedReader().use { it.readText() } }
    Rahmen("Verwendete Bausteine", weg) {
        item { Absatz("Diese App enthält freie Software und eine freie Schrift:"); Spacer(Modifier.padding(6.dp)) }
        gruppe {
            zeile { Zeile("smbj, mbassador, asn-one", "Zugriff auf das NAS. Apache-Lizenz 2.0 (smbj, asn-one), MIT-Lizenz (mbassador)") }
            zeile { Zeile("Bouncy Castle", "Verschlüsselung. MIT-artige Bouncy-Castle-Lizenz, Copyright The Legion of the Bouncy Castle Inc.") }
            zeile { Zeile("SLF4J", "Protokollschnittstelle. MIT-Lizenz, Copyright QOS.ch") }
            zeile { Zeile("Kotlin, Kotlin Coroutines", "Apache-Lizenz 2.0, Copyright JetBrains s.r.o.") }
            zeile { Zeile("AndroidX und Jetpack Compose", "Apache-Lizenz 2.0, Copyright The Android Open Source Project") }
            zeile { Zeile("Schibsted Grotesk", "Schrift. SIL Open Font License 1.1, Copyright The Schibsted-Grotesk Project Authors") }
        }
        item { Absatz("Die Lizenztexte stehen unter apache.org/licenses/LICENSE-2.0 und opensource.org/license/mit. Die Lizenz der Schrift im Wortlaut:") }
        schrift?.let { item { Text(it, Modifier.padding(RAND, 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
}
