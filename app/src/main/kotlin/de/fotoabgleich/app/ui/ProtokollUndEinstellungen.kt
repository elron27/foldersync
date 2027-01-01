package de.fotoabgleich.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import de.fotoabgleich.app.SafOrdner
import de.fotoabgleich.app.datum
import de.fotoabgleich.app.dauer
import de.fotoabgleich.app.menge
import de.fotoabgleich.app.tempo
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Meldungsart

@Composable fun ProtokollSeite(app: FotoApp, weg: Weg, paarId: Long?) {
    val laeufe by app.lade(paarId) { it.ablage.laeufe(paarId) }
    Rahmen("Protokoll", weg) {
        if (laeufe?.isEmpty() == true) item { Absatz("Hier steht nach dem ersten Abgleich, was übertragen wurde.") }
        items(laeufe.orEmpty(), { it.id }) { LaufZeile(it, paarId == null) { weg.zu(Seite.LaufDetail(it.id)) } }
        item { Absatz("Einträge bleiben 90 Tage.") }
    }
}

@Composable fun LaufSeite(app: FotoApp, weg: Weg, id: Long) {
    val geladen by app.lade(id) { listOf(it.ablage.lauf(id)) }
    val l = geladen?.firstOrNull()
    Rahmen(l?.name ?: "Abgleich", weg) {
        if (geladen != null && l == null) item { Absatz("Diesen Eintrag gibt es nicht mehr.") }
        val b = l?.bericht ?: return@Rahmen
        item { Zeile("Ergebnis", if (b.text != b.ergebnis.text) b.text else null, b.ergebnis.text, farbe = if (b.ergebnis == Ergebnis.FEHLGESCHLAGEN) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Zeile("Beginn", l.anlass.text, datum(b.beginn)) }
        if (b.ergebnis != Ergebnis.LAEUFT) {
            item { Zeile("Dauer", null, dauer(b.dauerMs)) }
            item { Zeile("Davon Prüfen", if (b.vollstaendigGeprueft) "alle Dateien auf Handy und NAS" else "nur Änderungen", dauer(b.pruefenMs)) }
            if (b.dateien > 0) item { Zeile("Davon Übertragen", "samt Kontrolle der Kopien", dauer(b.uebertragenMs)) }
            b.mbProSekunde?.let { t -> item { Zeile("Geschwindigkeit", null, tempo(t)) } }
            item { Zeile("Übertragen", null, if (b.dateien == 0) "0 Dateien" else "${b.dateien} ${if (b.dateien == 1) "Datei" else "Dateien"}, ${menge(b.bytes)}") }
            if (b.uebernommen > 0) item { Zeile("Übernommen", "lagen schon gleich auf dem NAS", "${b.uebernommen}") }
        }
        for ((art, titel) in listOf(
            Meldungsart.FEHLER to "Fehler", Meldungsart.UEBERSPRUNGEN to "Übersprungen", Meldungsart.BELEGT to "Name auf dem NAS schon vergeben",
            Meldungsart.ERSETZT to "Ersetzt, bisherige Fassung aufbewahrt", Meldungsart.AM_NAS_GEAENDERT to "Auf dem NAS verändert",
        )) {
            val m = b.meldungen.filter { it.art == art }
            if (m.isEmpty()) continue
            abschnitt("$titel (${m.size})")
            items(m.take(1000)) { Zeile(it.pfad, it.grund) }
        }
    }
}

@Composable fun EinstellungenSeite(app: FotoApp, weg: Weg) {
    val c = LocalContext.current
    val konten by app.lade { it.ablage.konten() }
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
        abschnitt("NAS-Konten")
        items(konten.orEmpty(), { it.id }) { k -> Zeile(k.freigabe, "${k.benutzer} auf ${k.adresse}", tippen = { weg.zu(Seite.KontoBearbeiten(k.id)) }) }
        item { Knoepfe { Nebenknopf("Konto hinzufügen") { weg.zu(Seite.KontoBearbeiten(null)) } } }
        abschnitt("Abgleich im Hintergrund")
        item { Zeile("Akku und App-Start", "Damit der Zeitplan bei geschlossener App läuft", tippen = { weg.zu(Seite.Hintergrund) }) }
        abschnitt("App-Update")
        item { Zeile("Installierte Version", null, version) }
        item { Zeile("Ordner mit Updates", ordner?.firstOrNull()?.let { Uri.parse(it).lastPathSegment?.substringAfterLast(':') } ?: "Ordner wählen, in dem die neue App liegt", tippen = { waehle.launch(null) }) }
        ordner?.firstOrNull()?.let { o ->
            val update = AppUpdate(c, SafOrdner(c, Uri.parse(o)))
            item { Updatebereich(aktion, update, angebot, hinweis) { a, h -> angebot = a; hinweis = h } }
        }
        abschnitt("Über die App")
        item { Zeile("Verwendete Bausteine", "Lizenzen der freien Software in dieser App", tippen = { weg.zu(Seite.Lizenzen) }) }
    }
}
private const val UPDATE_ORDNER = "update_ordner"

/** Sucht und installiert ein Update. */
@Composable fun Updatebereich(aktion: Aktion, update: AppUpdate, angebot: Angebot?, hinweis: String?, setze: (Angebot?, String?) -> Unit) {
    val c = LocalContext.current
    hinweis?.let { Absatz(it) }
    aktion.fehler?.let { Fehlertext(it) }
    if (aktion.laeuft) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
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

@Composable fun LizenzenSeite(weg: Weg) = Rahmen("Verwendete Bausteine", weg) {
    item { Absatz("Diese App enthält freie Software:") }
    item { Zeile("smbj, mbassador, asn-one", "Zugriff auf das NAS. Apache-Lizenz 2.0 (smbj, asn-one), MIT-Lizenz (mbassador)") }
    item { Zeile("Bouncy Castle", "Verschlüsselung. MIT-artige Bouncy-Castle-Lizenz, Copyright The Legion of the Bouncy Castle Inc.") }
    item { Zeile("SLF4J", "Protokollschnittstelle. MIT-Lizenz, Copyright QOS.ch") }
    item { Zeile("Kotlin, Kotlin Coroutines", "Apache-Lizenz 2.0, Copyright JetBrains s.r.o.") }
    item { Zeile("AndroidX und Jetpack Compose", "Apache-Lizenz 2.0, Copyright The Android Open Source Project") }
    item { Absatz("Die Lizenztexte stehen unter apache.org/licenses/LICENSE-2.0 und opensource.org/license/mit.") }
}
