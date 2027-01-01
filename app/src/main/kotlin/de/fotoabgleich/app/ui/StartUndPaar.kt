package de.fotoabgleich.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.fotoabgleich.app.FotoApp
import de.fotoabgleich.app.Konto
import de.fotoabgleich.app.Lauf
import de.fotoabgleich.app.Ordnerpaar
import de.fotoabgleich.app.Plan
import de.fotoabgleich.app.datum
import de.fotoabgleich.app.dauer
import de.fotoabgleich.app.menge
import de.fotoabgleich.app.text
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fortschritt
import de.fotoabgleich.kern.Phase
import de.fotoabgleich.kern.Vorschau
import de.fotoabgleich.kern.Zeitplan
import java.util.concurrent.atomic.AtomicBoolean

fun Zeitplan?.text() = when (this) { null -> "nur von Hand"; Zeitplan.Stuendlich -> "stündlich"; is Zeitplan.Taeglich -> "täglich um $uhrzeit Uhr" }
fun nasText(k: Konto?, ordner: String) = listOfNotNull(k?.freigabe ?: "?", ordner.ifEmpty { null }).joinToString("/")
fun handyText(pfad: String): String = pfad.removePrefix(android.os.Environment.getExternalStorageDirectory().path).trim('/').ifEmpty { "Interner Speicher" }
fun Lauf.kurz() = bericht.ergebnis.text + when {
    bericht.dateien == 1 -> ", 1 Datei"
    bericht.dateien > 1 -> ", ${bericht.dateien} Dateien"
    else -> ""
}

@Composable fun StartSeite(app: FotoApp, weg: Weg) {
    val paare by app.lade(weg.besuch) { it.ablage.paare() }
    val konten by app.lade { it.ablage.konten() }
    val aktiv by app.laeufer.aktiv.collectAsState()
    val start = rememberStart(app)
    Rahmen("Fotoabgleich", null, {
        TextButton({ weg.zu(Seite.Protokoll(null)) }) { Text("Protokoll") }
        TextButton({ weg.zu(Seite.Einstellungen) }) { Text("Einstellungen") }
    }) {
        val p = paare ?: return@Rahmen
        val k = konten ?: return@Rahmen
        item { Rechtehinweis(app, weg, netz = k.isNotEmpty(), dateien = p.isNotEmpty()) }
        if (p.any { it.zeitplan != null }) item { Zeitplanhinweis(app, weg, p) }
        start.hinweis?.let { item { Fehlertext(it) } }
        if (k.isEmpty()) {
            item { Absatz("Diese App kopiert neue Fotos und Videos vom Handy auf das NAS. Sie löscht nie etwas, weder auf dem Handy noch auf dem NAS."); Knoepfe { Hauptknopf("NAS verbinden") { weg.zu(Seite.KontoBearbeiten(null)) } } }
            return@Rahmen
        }
        if (p.isEmpty()) item { Absatz("Das NAS ist verbunden. Als Nächstes braucht es ein Ordnerpaar: welcher Ordner vom Handy wohin auf dem NAS soll.") }
        if (p.size > 1) item {
            Knoepfe {
                if (aktiv.isEmpty()) Hauptknopf("Alle abgleichen") { start(p.filter { it.bestaetigt }.map { it.id }) }
                else Nebenknopf("Alle abbrechen") { app.laeufer.brichAlleAb() }
            }
            HorizontalDivider()
        }
        items(p, { it.id }) { paar -> PaarZeile(app, weg, paar, k.firstOrNull { it.id == paar.kontoId }, paar.id in aktiv, aktiv[paar.id], start) }
        item { Knoepfe { if (p.isEmpty()) Hauptknopf("Ordnerpaar anlegen") { weg.zu(Seite.PaarBearbeiten(null)) } else Nebenknopf("Ordnerpaar hinzufügen") { weg.zu(Seite.PaarBearbeiten(null)) } } }
    }
}

/** Startet von Hand und sagt, wenn das nicht geht. */
class Starter(private val app: FotoApp) {
    var hinweis by mutableStateOf<String?>(null)
    operator fun invoke(paare: List<Long>) {
        hinweis = if (paare.isEmpty()) "Bitte zuerst bei jedem Ordnerpaar die Vorschau ansehen und bestätigen." else when (Plan.starteVonHand(app, paare)) {
            Plan.Start.LAEUFT_AN -> null
            Plan.Start.KEIN_WLAN -> "Das Handy ist nicht im WLAN. Der Abgleich startet nur dort."
            Plan.Start.ABGELEHNT -> "Android hat den Start abgelehnt. Bitte noch einmal versuchen."
        }
    }
}
@Composable fun rememberStart(app: FotoApp) = remember { Starter(app) }

@Composable private fun PaarZeile(app: FotoApp, weg: Weg, p: Ordnerpaar, k: Konto?, laeuft: Boolean, f: Fortschritt?, start: Starter) {
    Column(Modifier.fillMaxWidth().clickable { weg.zu(Seite.Paar(p.id)) }.padding(vertical = 12.dp)) {
        Text(p.name.ifEmpty { "Interner Speicher" }, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
        Absatz("${handyText(p.handyOrdner)} nach ${nasText(k, p.nasOrdner)}")
        PaarStand(app, weg, p, laeuft, f, start)
    }
    HorizontalDivider()
}

/** Stand der Sicherung, Fortschritt und der passende Knopf. */
@Composable private fun PaarStand(app: FotoApp, weg: Weg, p: Ordnerpaar, laeuft: Boolean, f: Fortschritt?, start: Starter, aufPaarSeite: Boolean = false) {
    val letzter by app.lade(p.id) { it.ablage.letzterLauf(p.id) }
    val offen by app.lade(p.id, weg.besuch, laeuft) { if (laeuft) null else it.laeufer.offen(p) }
    if (laeuft) {
        if (f != null && f.phase == Phase.UEBERTRAGEN && f.bytesGesamt > 0) LinearProgressIndicator({ (f.bytes.toFloat() / f.bytesGesamt).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(16.dp, 8.dp))
        else LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp, 8.dp))
        Absatz(f.text(), MaterialTheme.colorScheme.onSurface)
        Knoepfe { Nebenknopf("Abbrechen") { app.laeufer.brichAb(p.id) } }
        return
    }
    offen?.let { Absatz(when (it) { 0 -> "Alles übertragen"; 1 -> "1 Datei noch nicht übertragen"; else -> "$it Dateien noch nicht übertragen" }, MaterialTheme.colorScheme.onSurface) }
    Absatz("Letzter vollständiger Abgleich: " + (p.zuletztVollstaendig?.let(::datum) ?: "noch keiner"))
    letzter?.takeIf { it.bericht.ergebnis !in setOf(Ergebnis.ERFOLGREICH, Ergebnis.LAEUFT) }?.let { l ->
        Fehlertext("Zuletzt ${l.bericht.ergebnis.text} (${datum(l.bericht.beginn)})" + if (l.bericht.ergebnis == Ergebnis.UNVOLLSTAENDIG) "" else ": ${l.bericht.text}")
    }
    Knoepfe {
        if (!p.bestaetigt) Hauptknopf("Vorschau ansehen") { weg.zu(Seite.Vorschau(p.id)) }
        else if (letzter?.bericht?.ergebnis == Ergebnis.ERSETZEN_OFFEN && !aufPaarSeite) Hauptknopf("Ansehen und entscheiden") { weg.zu(Seite.Paar(p.id)) }
        else Hauptknopf("Abgleichen") { start(listOf(p.id)) }
    }
}

@Composable fun PaarSeite(app: FotoApp, weg: Weg, id: Long) {
    val geladen by app.lade(id) { listOf(it.ablage.paar(id)) }
    val paar = geladen?.firstOrNull()
    val konto by app.lade(paar?.kontoId) { a -> paar?.let { a.ablage.konto(it.kontoId) } }
    val laeufe by app.lade(id) { it.ablage.laeufe(id, 5) }
    val fehlt by app.lade(id) { it.ablage.fehlendeAmNas(id) }
    val aktiv by app.laeufer.aktiv.collectAsState()
    val start = rememberStart(app)
    var loeschen by remember { mutableStateOf(false) }
    var ersetzen by remember { mutableStateOf(false) }
    val aktion = rememberAktion()
    val p = paar
    if (geladen != null && p == null) { LaunchedEffect(Unit) { weg.zumStart() }; return }
    val ersetzenOffen = laeufe?.firstOrNull()?.bericht?.takeIf { it.ergebnis == Ergebnis.ERSETZEN_OFFEN }?.ersetzenOffen ?: 0
    Rahmen(p?.name ?: "", weg, { TextButton({ weg.zu(Seite.PaarBearbeiten(id)) }, enabled = id !in aktiv) { Text("Bearbeiten") } }) {
        if (p == null) return@Rahmen
        item { Rechtehinweis(app, weg, netz = true, dateien = true) }
        start.hinweis?.let { item { Fehlertext(it) } }
        aktion.fehler?.let { item { Fehlertext(it) } }
        if (ersetzenOffen > 0 && id !in aktiv) item {
            Hinweis("$ersetzenOffen Dateien, die schon auf dem NAS liegen, haben sich auf dem Handy geändert. Das sind ungewöhnlich viele. Beim Ersetzen bewahrt die App die bisherigen Fassungen auf dem NAS auf.", "Ersetzen erlauben", { ersetzen = true }, "Dateien ansehen" to { laeufe?.firstOrNull()?.let { weg.zu(Seite.LaufDetail(it.id)) } ?: Unit })
        }
        item { PaarStand(app, weg, p, id in aktiv, aktiv[id], start, aufPaarSeite = true); HorizontalDivider() }
        item { Zeile("Auf dem Handy", handyText(p.handyOrdner)) }
        item { Zeile("Auf dem NAS", nasText(konto, p.nasOrdner)) }
        item { Zeile("Zeitplan", p.zeitplan.text() + (if (p.zeitplan != null && p.nurBeimLaden) ", nur beim Laden" else "") + (if (p.zeitplan != null && p.wlans.isNotEmpty()) ", nur im WLAN ${p.wlans.joinToString(" oder ")}" else "")) }
        fehlt?.takeIf { it.isNotEmpty() }?.let { f -> item { Zeile("Auf dem NAS nicht mehr da", if (f.size == 1) "1 Datei. Sie wurde nicht von selbst wieder hochgeladen." else "${f.size} Dateien. Sie wurden nicht von selbst wieder hochgeladen.", tippen = { weg.zu(Seite.FehltAmNas(id)) }) } }
        abschnitt("Letzte Abgleiche")
        items(laeufe.orEmpty(), { it.id }) { LaufZeile(it, false) { weg.zu(Seite.LaufDetail(it.id)) } }
        item { Knoepfe { Nebenknopf("Ganzes Protokoll") { weg.zu(Seite.Protokoll(id)) }; Nebenknopf("Ordnerpaar löschen", id !in aktiv) { loeschen = true } } }
    }
    if (loeschen) Frage("Ordnerpaar löschen?", "Alle Fotos auf dem Handy und auf dem NAS bleiben unverändert. Die App vergisst nur, dass sie diese beiden Ordner abgleichen soll.", "Löschen", {
        aktion.starte({ app.ablage.loeschePaar(id); Plan.richteEin(app) }) { weg.zumStart() }
    }, { loeschen = false })
    if (ersetzen) Frage("$ersetzenOffen Dateien ersetzen?", "Die neuen Fassungen vom Handy kommen auf das NAS. Die bisherigen Fassungen bleiben dort im Ordner .fotoabgleich/ersetzte-fassungen.", "Ersetzen", {
        aktion.starte({ app.ablage.gedaechtnis(id).freigegebeneErsetzungen = ersetzenOffen }) { start(listOf(id)) }
    }, { ersetzen = false })
}

@Composable fun VorschauSeite(app: FotoApp, weg: Weg, id: Long) {
    val aktion = rememberAktion()
    val start = rememberStart(app)
    var v by remember { mutableStateOf<Vorschau?>(null) }
    val stopp = remember { AtomicBoolean() }
    fun lade() { v = null; aktion.starte({ app.ablage.paar(id)?.let { p -> app.laeufer.vorschau(p, stopp::get) } }) { v = it } }
    LaunchedEffect(id) { lade() }
    DisposableEffect(id) { onDispose { stopp.set(true) } }
    Rahmen("Vorschau", weg, unten = v?.let { { Hauptknopf("Abgleich starten") { aktion.starte({ app.ablage.bestaetige(id) }) { start(listOf(id)); if (start.hinweis == null) weg.zumStart() } } } }) {
        item { Absatz("So würde der erste Abgleich ablaufen. Bis zum Start verändert die App nichts.") }
        item { Rechtehinweis(app, weg, netz = true, dateien = true) }
        start.hinweis?.let { item { Fehlertext(it) } }
        aktion.fehler?.let { item { Fehlertext(it); Knoepfe { Nebenknopf("Noch einmal versuchen") { lade() } } } }
        if (aktion.laeuft) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)); Absatz("Vergleicht Handy und NAS") }
        val x = v ?: return@Rahmen
        item { Zeile("Übertragen", "Neu auf dem Handy", if (x.uebertragen.isEmpty()) "0" else "${x.uebertragen.size} (${menge(x.bytes)})") }
        item { Zeile("Übernehmen", "Liegt schon mit gleichem Namen und gleicher Größe auf dem NAS. Die App vergleicht einmalig den Inhalt, das kann bei vielen Dateien dauern.", "${x.uebernehmen.size}") }
        item { Zeile("Auslassen", "Auf dem NAS liegt unter diesem Namen eine andere Datei. Sie bleibt unberührt.", "${x.auslassen.size}") }
        if (x.gefiltert > 0) item { Zeile("Durch Filter ausgeschlossen", null, "${x.gefiltert}") }
        liste("Ausgelassen", x.auslassen.map { it.pfad })
        liste("Wird übertragen", x.uebertragen.map { it.pfad })
        liste("Wird übernommen", x.uebernehmen)
    }
}
private fun androidx.compose.foundation.lazy.LazyListScope.liste(titel: String, pfade: List<String>) {
    if (pfade.isEmpty()) return
    abschnitt(titel)
    items(pfade.take(200)) { Absatz(it) }
    if (pfade.size > 200) item { Absatz("und ${pfade.size - 200} weitere") }
}

@Composable fun FehltSeite(app: FotoApp, weg: Weg, id: Long) {
    val fehlt by app.lade(id) { it.ablage.fehlendeAmNas(id) }
    val aktion = rememberAktion()
    var alle by remember { mutableStateOf(false) }
    Rahmen("Auf dem NAS nicht mehr da", weg, unten = { Nebenknopf("Alle wieder hochladen", fehlt.orEmpty().any { !it.second }) { alle = true } }) {
        item { Absatz("Diese Dateien hat die App übertragen, auf dem NAS wurden sie danach gelöscht oder verschoben. Antippen lädt eine Datei beim nächsten Abgleich wieder hoch.") }
        items(fehlt.orEmpty(), { it.first }) { (pfad, erneut) -> Zeile(pfad, if (erneut) "Wird beim nächsten Abgleich hochgeladen" else null, tippen = if (erneut) null else ({ aktion.starte({ app.ablage.ladeErneut(id, listOf(pfad)) }) { } })) }
    }
    if (alle) Frage("Alle wieder hochladen?", "Beim nächsten Abgleich kommen ${fehlt?.size ?: 0} Dateien wieder auf das NAS.", "Hochladen", { aktion.starte({ app.ablage.ladeErneut(id, fehlt.orEmpty().map { it.first }) }) { } }, { alle = false })
}

@Composable fun LaufZeile(l: Lauf, mitName: Boolean, tippen: () -> Unit) = Zeile(
    if (mitName) l.name else datum(l.bericht.beginn), (if (mitName) datum(l.bericht.beginn) + ", " else "") + l.anlass.text + ": " + l.kurz(),
    if (l.bericht.ergebnis == Ergebnis.LAEUFT) null else dauer(l.bericht.dauerMs), tippen, if (l.bericht.ergebnis in setOf(Ergebnis.FEHLGESCHLAGEN, Ergebnis.UNVOLLSTAENDIG)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
)
