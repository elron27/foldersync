package de.fotoabgleich.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.fotoabgleich.app.FotoApp
import de.fotoabgleich.app.Konto
import de.fotoabgleich.app.Ordnerpaar
import de.fotoabgleich.app.Plan
import de.fotoabgleich.app.dateien
import de.fotoabgleich.app.datum
import de.fotoabgleich.app.menge
import de.fotoabgleich.app.text
import de.fotoabgleich.app.zahl
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fortschritt
import de.fotoabgleich.kern.Konfliktregel
import de.fotoabgleich.kern.Phase
import de.fotoabgleich.kern.Richtung
import de.fotoabgleich.kern.Vorschau
import de.fotoabgleich.kern.Zeitplan
import java.util.concurrent.atomic.AtomicBoolean

fun Zeitplan?.text() = when (this) { null -> "nur von Hand"; Zeitplan.Stuendlich -> "stündlich"; is Zeitplan.Taeglich -> "täglich um $uhrzeit Uhr" }
fun nasText(k: Konto?, ordner: String) = listOfNotNull(k?.freigabe ?: "?", ordner.ifEmpty { null }).joinToString("/")
fun handyText(pfad: String): String = pfad.removePrefix(android.os.Environment.getExternalStorageDirectory().path).trim('/').ifEmpty { "Interner Speicher" }
/** Die beiden Ordner in der Reihenfolge, in der die Dateien gehen. */
fun wegText(p: Ordnerpaar, k: Konto?): String { val h = handyText(p.handyOrdner); val n = nasText(k, p.nasOrdner); return when (p.richtung) { Richtung.ZUM_NAS -> "$h nach $n"; Richtung.BEIDE -> "$h und $n"; Richtung.ZUM_HANDY -> "$n nach $h" } }
val Ordnerpaar.titel get() = name.ifEmpty { "Interner Speicher" }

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

/** Name, Richtung und Stand eines Ordnerpaars, darunter der passende Knopf. */
@Composable private fun PaarStand(app: FotoApp, weg: Weg, p: Ordnerpaar, konto: Konto?, laeuft: Boolean, f: Fortschritt?, start: Starter) {
    val letzter by app.lade(p.id) { it.ablage.letzterLauf(p.id) }
    val offen by app.lade(p.id, weg.besuch, laeuft) { if (laeuft) null else it.laeufer.offen(p) }
    val gestoert = letzter?.takeIf { it.bericht.ergebnis !in setOf(Ergebnis.ERFOLGREICH, Ergebnis.LAEUFT) }
    Aussage(p.titel)
    Row(Modifier.fillMaxWidth().padding(RAND, 4.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("Handy", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(handyText(p.handyOrdner), style = MaterialTheme.typography.titleSmall) }
        Strecke(
            when { laeuft -> Streckenlage.UNTERWEGS; gestoert != null -> Streckenlage.GESTOERT; offen == 0 && p.zuletztVollstaendig != null -> Streckenlage.AKTUELL; else -> Streckenlage.WARTET },
            if (f != null && f.bytesGesamt > 0) f.bytes.toFloat() / f.bytesGesamt else 0f,
            p.richtung, !p.richtung.hoch || f != null && f.ordner.isNotEmpty() && f.ordner.all { it.offen == 0 },
        )
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) { Text("NAS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(nasText(konto, p.nasOrdner), style = MaterialTheme.typography.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.End) }
    }
    if (laeuft) {
        Absatz(f.text(), MaterialTheme.colorScheme.onSurface)
        Knoepfe { Nebenknopf("Abbrechen") { app.laeufer.brichAb(p.id) } }
        return
    }
    if (p.richtung.hoch) offen?.let { Absatz(when (it) { 0 -> "Auf dem Handy ist nichts Neues."; 1 -> "1 Datei ist noch nicht auf dem NAS."; else -> "${zahl(it)} Dateien sind noch nicht auf dem NAS." }, MaterialTheme.colorScheme.onSurface) }
    Absatz("Letzter vollständiger Abgleich: " + (p.zuletztVollstaendig?.let(::datum) ?: "noch keiner"))
    gestoert?.let { l -> Fehlertext("Zuletzt ${l.bericht.ergebnis.text} (${datum(l.bericht.beginn)})" + if (l.bericht.ergebnis == Ergebnis.UNVOLLSTAENDIG) "" else ": ${l.bericht.text}") }
    Knoepfe { if (!p.bestaetigt) Hauptknopf("Vorschau ansehen") { weg.zu(Seite.Vorschau(p.id)) } else Hauptknopf("Jetzt abgleichen") { start(listOf(p.id)) } }
}

@Composable fun PaarSeite(app: FotoApp, weg: Weg, id: Long) {
    val geladen by app.lade(id) { listOf(it.ablage.paar(id)) }
    val paar = geladen?.firstOrNull()
    val konto by app.lade(paar?.kontoId) { a -> paar?.let { a.ablage.konto(it.kontoId) } }
    val laeufe by app.lade(id) { it.ablage.laeufe(id, 5) }
    val fehlt by app.lade(id) { it.ablage.fehlendeAmNas(id) }
    val korb by app.lade(id) { it.ablage.hatPapierkorb(id, it.laeufer.uhr()) }
    val aktiv by app.laeufer.aktiv.collectAsState()
    val start = rememberStart(app)
    var loeschen by remember { mutableStateOf(false) }
    var ersetzen by remember { mutableStateOf(false) }
    val aktion = rememberAktion()
    val p = paar
    if (geladen != null && p == null) { LaunchedEffect(Unit) { weg.zumStart() }; return }
    val ersetzenOffen = laeufe?.firstOrNull()?.bericht?.takeIf { it.ergebnis == Ergebnis.ERSETZEN_OFFEN }?.ersetzenOffen ?: 0
    Rahmen("Ordnerpaar", weg, { TextButton({ weg.zu(Seite.PaarBearbeiten(id)) }, enabled = id !in aktiv) { Text("Bearbeiten") } }) {
        if (p == null) return@Rahmen
        item { Rechtehinweis(app, weg, netz = true, dateien = true) }
        start.hinweis?.let { item { Fehlertext(it) } }
        aktion.fehler?.let { item { Fehlertext(it) } }
        if (ersetzenOffen > 0 && id !in aktiv) item {
            Hinweis((if (p.richtung.runter) "$ersetzenOffen schon abgeglichene Dateien haben sich geändert." else "$ersetzenOffen Dateien, die schon auf dem NAS liegen, haben sich auf dem Handy geändert.") + " Das sind ungewöhnlich viele. Beim Ersetzen bewahrt die App die bisherigen Fassungen auf.", "Ersetzen erlauben", { ersetzen = true }, "Dateien ansehen" to { laeufe?.firstOrNull()?.let { weg.zu(Seite.LaufDetail(it.id)) } ?: Unit })
        }
        loeschenOffen(app, weg, p, laeufe?.firstOrNull(), id in aktiv, start)
        item { PaarStand(app, weg, p, konto, id in aktiv, aktiv[id], start) }
        item { Zeile("Richtung", p.richtung.text) }
        if (p.richtung == Richtung.BEIDE) item { Zeile("Auf beiden Seiten geändert", when (p.konfliktregel) { Konfliktregel.BEIDE_BEHALTEN -> "Beide Fassungen behalten"; Konfliktregel.NAS_GEWINNT -> "Die Fassung vom NAS gilt"; Konfliktregel.HANDY_GEWINNT -> "Die Fassung vom Handy gilt" }) }
        item { Zeile("Zeitplan", p.zeitplan.text() + (if (p.zeitplan != null && p.nurBeimLaden) ", nur beim Laden" else "") + (if (p.zeitplan != null && p.wlans.isNotEmpty()) ", nur im WLAN ${p.wlans.joinToString(" oder ")}" else "")) }
        item { Zeile("Löschungen", loeschenText(p)) }
        if (korb == true) item { Zeile("Papierkorb", "Gelöschtes bleibt hier 30 Tage", tippen = { weg.zu(Seite.Papierkorb(id)) }) }
        fehlt?.takeIf { it.isNotEmpty() && p.richtung.hoch }?.let { f -> item { Zeile("Auf dem NAS nicht mehr da", if (f.size == 1) "1 Datei. Sie wurde nicht von selbst wieder hochgeladen." else "${f.size} Dateien. Sie wurden nicht von selbst wieder hochgeladen.", tippen = { weg.zu(Seite.FehltAmNas(id)) }) } }
        abschnitt("Letzte Abgleiche")
        items(laeufe.orEmpty(), { it.id }) { LaufZeile(it, false) { weg.zu(Seite.LaufDetail(it.id)) } }
        item { Knoepfe { Nebenknopf("Ganzer Verlauf") { weg.zu(Seite.Protokoll(id)) }; Nebenknopf("Ordnerpaar löschen", id !in aktiv) { loeschen = true } } }
    }
    if (loeschen) Frage("Ordnerpaar löschen?", "Alle Fotos auf dem Handy und auf dem NAS bleiben unverändert. Die App vergisst nur, dass sie diese beiden Ordner abgleichen soll.", "Löschen", {
        aktion.starte({ app.ablage.loeschePaar(id); Plan.richteEin(app) }) { weg.zumStart() }
    }, { loeschen = false })
    if (ersetzen) Frage("$ersetzenOffen Dateien ersetzen?", (if (paar?.richtung?.runter == true) "Die neuen Fassungen ersetzen die bisherigen. Die bisherigen bleiben auf derselben Seite" else "Die neuen Fassungen vom Handy kommen auf das NAS. Die bisherigen Fassungen bleiben dort") + " im Ordner .fotoabgleich/ersetzte-fassungen.", "Ersetzen", {
        aktion.starte({ app.ablage.gedaechtnis(id).freigegebeneErsetzungen = ersetzenOffen }) { start(listOf(id)) }
    }, { ersetzen = false })
}

@Composable fun VorschauSeite(app: FotoApp, weg: Weg, id: Long) {
    val aktion = rememberAktion()
    val start = rememberStart(app)
    var v by remember { mutableStateOf<Vorschau?>(null) }
    val stopp = remember { AtomicBoolean() }
    var paar by remember { mutableStateOf<Ordnerpaar?>(null) }
    var platz by remember { mutableStateOf(0L) }
    fun lade() { v = null; aktion.starte({ app.ablage.paar(id)?.let { p -> app.laeufer.vorschau(p, stopp::get).let { x -> Triple(p, x, app.laeufer.platzNach(p, x.bytesHolen)) } } }) { it?.let { (p, x, frei) -> paar = p; platz = frei; v = x } } }
    LaunchedEffect(id) { lade() }
    DisposableEffect(id) { onDispose { stopp.set(true) } }
    Rahmen("Vorschau", weg, unten = v?.let { { Hauptknopf("Abgleich starten") { aktion.starte({ app.ablage.bestaetige(id) }) { start(listOf(id)); if (start.hinweis == null) weg.zumStart() } } } }) {
        item { Aussage(v?.let { x -> vorschauTitel(x, paar!!.richtung) } ?: "Was wäre zu tun?", "So würde der nächste Abgleich ablaufen. Bis zum Start verändert die App nichts.") }
        item { Rechtehinweis(app, weg, netz = true, dateien = true) }
        start.hinweis?.let { item { Fehlertext(it) } }
        aktion.fehler?.let { item { Fehlertext(it); Knoepfe { Nebenknopf("Noch einmal versuchen") { lade() } } } }
        if (aktion.laeuft) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(RAND, 16.dp)); Absatz("Vergleicht Handy und NAS") }
        val x = v ?: return@Rahmen
        val r = paar!!.richtung
        if (r.runter && x.holen.isNotEmpty() && platz < 0) item { Fehlertext("Auf dem Handy reicht der freie Speicherplatz nicht für alles. Es fehlen ${menge(-platz)}. Die App hört rechtzeitig auf, die übrigen Fotos bleiben auf dem NAS.") }
        if (r.hoch) item { Zeile(if (r.runter) "Zum NAS" else "Übertragen", "Neu auf dem Handy", if (x.uebertragen.isEmpty()) "0" else "${x.uebertragen.size} (${menge(x.bytes)})") }
        if (r.runter) item { Zeile("Zum Handy", "Neu auf dem NAS", if (x.holen.isEmpty()) "0" else "${x.holen.size} (${menge(x.bytesHolen)})") }
        item { Zeile("Übernehmen", "Liegt schon mit gleichem Namen und gleicher Größe auf ${if (r.runter) "beiden Seiten" else "dem NAS"}. Die App vergleicht einmalig den Inhalt, das kann bei vielen Dateien dauern.", "${x.uebernehmen.size}") }
        item { Zeile("Auslassen", if (r.runter) "Unter diesem Namen liegt auf der anderen Seite eine andere Datei. Beide bleiben unberührt." else "Auf dem NAS liegt unter diesem Namen eine andere Datei. Sie bleibt unberührt.", "${x.auslassen.size}") }
        if (x.gefiltert > 0) item { Zeile("Durch Filter ausgeschlossen", null, "${x.gefiltert}") }
        liste("Ausgelassen", x.auslassen.map { it.pfad })
        liste(if (r.runter) "Kommt auf das NAS" else "Wird übertragen", x.uebertragen.map { it.pfad })
        liste("Kommt auf das Handy", x.holen.map { it.pfad })
        liste("Wird übernommen", x.uebernehmen)
    }
}
private fun vorschauTitel(x: Vorschau, r: Richtung): String {
    val hoch = x.uebertragen.size; val runter = x.holen.size
    return when {
        hoch > 0 && runter > 0 -> "${dateien(hoch)} zum NAS, ${zahl(runter)} zum Handy."
        hoch > 0 -> "${dateien(hoch)} zum NAS."
        runter > 0 -> "${dateien(runter)} zum Handy."
        else -> when (r) { Richtung.ZUM_NAS -> "Nichts Neues für das NAS."; Richtung.ZUM_HANDY -> "Nichts Neues für das Handy."; Richtung.BEIDE -> "Auf beiden Seiten nichts Neues." }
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

