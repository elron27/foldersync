package de.fotoabgleich.app.ui

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.fotoabgleich.app.FotoApp
import de.fotoabgleich.app.Konto
import de.fotoabgleich.app.LOKALES_NETZ
import de.fotoabgleich.app.Ordnerpaar
import de.fotoabgleich.app.Plan
import de.fotoabgleich.app.darfLokalesNetz
import de.fotoabgleich.kern.Fehler
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.Filter
import de.fotoabgleich.kern.Filterart
import de.fotoabgleich.kern.Zeitplan
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

@Composable private fun Wahl(titel: String, text: String?, an: Boolean, waehle: () -> Unit) =
    Row(Modifier.selectable(an, role = Role.RadioButton, onClick = waehle).fillMaxWidth().heightIn(min = 48.dp).padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(an, null)
        androidx.compose.foundation.layout.Column(Modifier.padding(start = 12.dp)) {
            Text(titel, style = MaterialTheme.typography.bodyLarge)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

@Composable fun KontoSeite(app: FotoApp, weg: Weg, id: Long?) {
    val alt by app.lade(id) { listOf(id?.let(it.ablage::konto)) }
    if (alt == null) return
    KontoFormular(app, weg, alt!!.first() ?: Konto())
}

@Composable private fun KontoFormular(app: FotoApp, weg: Weg, alt: Konto) {
    var adresse by remember { mutableStateOf(alt.adresse) }
    var port by remember { mutableStateOf("${alt.port}") }
    var freigabe by remember { mutableStateOf(alt.freigabe) }
    var benutzer by remember { mutableStateOf(alt.benutzer) }
    var passwort by remember { mutableStateOf("") }
    var ergebnis by remember { mutableStateOf<String?>(null) }
    var loeschen by remember { mutableStateOf(false) }
    val aktion = rememberAktion()
    val konto = Konto(alt.id, adresse.trim(), port.toIntOrNull() ?: 0, freigabe.trim().trim('/', '\\'), benutzer.trim())
    val vollstaendig = konto.adresse.isNotEmpty() && konto.port in 1..65535 && konto.freigabe.isNotEmpty() && konto.benutzer.isNotEmpty() && (alt.id != 0L || passwort.isNotEmpty())
    // Das gespeicherte Passwort geht nur an die Adresse, für die es gespeichert wurde.
    val neuesZiel = alt.id != 0L && (konto.adresse != alt.adresse || konto.port != alt.port) && passwort.isEmpty()
    fun teste(danach: (() -> Unit)?) {
        ergebnis = null
        aktion.starte({ app.laeufer.teste(konto, passwort.ifEmpty { null }) }) { ergebnis = "Die Verbindung funktioniert ($it), Schreibrecht ist vorhanden."; danach?.invoke() }
    }
    // Das Netzrecht muss vor der ersten Verbindung da sein, sonst läuft sie nur in eine Zeitüberschreitung.
    var nachher by remember { mutableStateOf<(() -> Unit)?>(null) }
    val frage = rememberRechte { weg.wiederDa(); teste(nachher) }
    fun mitRecht(danach: (() -> Unit)?) { if (app.darfLokalesNetz()) teste(danach) else { nachher = danach; frage(listOf(LOKALES_NETZ)) } }
    fun speichere() = aktion.starte({ app.ablage.speichere(konto, passwort.ifEmpty { null }?.let(app.tresor::verschluessele)) }) { weg.zurueck() }

    Rahmen(if (alt.id == 0L) "NAS verbinden" else "NAS-Konto", weg, unten = {
        Row { Nebenknopf("Verbindung testen", vollstaendig && !neuesZiel && !aktion.laeuft) { mitRecht(null) }; Text("  "); Hauptknopf("Speichern", vollstaendig && !neuesZiel && !aktion.laeuft) { mitRecht { speichere() } } }
    }) {
        item { Feld("Adresse des NAS", adresse, "Zum Beispiel 192.168.1.10 oder der Name im Heimnetz", KeyboardType.Uri) { adresse = it } }
        item { Feld("Freigegebener Ordner", freigabe, "Der oberste Ordner, wie er im Dateimanager des NAS heißt") { freigabe = it } }
        item { Feld("Benutzer", benutzer) { benutzer = it } }
        item { Feld("Passwort", passwort, if (neuesZiel) "Für eine andere Adresse bitte das Passwort neu eingeben" else if (alt.id != 0L) "Leer lassen, um das gespeicherte zu behalten" else "Wird verschlüsselt auf dem Handy gespeichert", geheim = true, fehler = neuesZiel) { passwort = it } }
        item { Feld("Port", port, "445, wenn am NAS nichts geändert wurde", KeyboardType.Number, fehler = konto.port !in 1..65535) { port = it } }
        if (aktion.laeuft) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        ergebnis?.let { item { Absatz(it, MaterialTheme.colorScheme.primary) } }
        aktion.fehler?.let { item { Fehlertext(it) } }
        if (aktion.fehler != null && vollstaendig && !neuesZiel) item { Knoepfe { Nebenknopf("Trotzdem speichern") { speichere() } } }
        if (alt.id != 0L) item { Knoepfe { Nebenknopf("Konto löschen") { loeschen = true } } }
    }
    if (loeschen) Frage("Konto löschen?", "Die App vergisst Adresse, Benutzer und Passwort. Auf dem NAS ändert sich nichts.", "Löschen", {
        aktion.starte({ if (!app.ablage.loescheKonto(alt.id)) error("Das Konto wird noch von einem Ordnerpaar benutzt.") }) { weg.zurueck() }
    }, { loeschen = false })
}

private val UHR = DateTimeFormatter.ofPattern("H:mm")
private fun uhrzeit(s: String): LocalTime? = try { LocalTime.parse(s.trim(), UHR) } catch (_: DateTimeParseException) { null }

@Composable fun PaarBearbeitenSeite(app: FotoApp, weg: Weg, id: Long?) {
    val geladen by app.lade(id) { a -> Triple(id?.let(a.ablage::paar), a.ablage.konten(), a.ablage.paare()) }
    val g = geladen ?: return
    PaarFormular(app, weg, g.first ?: Ordnerpaar(kontoId = g.second.firstOrNull()?.id ?: 0), g.second)
}

private enum class Waehlen { HANDY, NAS }

@Composable private fun PaarFormular(app: FotoApp, weg: Weg, geladen: Ordnerpaar, konten: List<Konto>) {
    val alt = remember { geladen }
    val c = LocalContext.current
    var p by remember { mutableStateOf(alt) }
    var nasGewaehlt by remember { mutableStateOf(alt.id != 0L) }
    var zeit by remember { mutableStateOf((alt.zeitplan as? Zeitplan.Taeglich)?.uhrzeit?.toString() ?: "20:00") }
    var wlans by remember { mutableStateOf(alt.wlans.joinToString(", ")) }
    var nurWlans by remember { mutableStateOf(alt.wlans.isNotEmpty()) }
    var waehlen by remember { mutableStateOf<Waehlen?>(null) }
    var uebernehmen by remember { mutableStateOf(false) }
    var filterNeu by remember { mutableStateOf(false) }
    val aktion = rememberAktion()
    val neu = alt.id == 0L

    when (waehlen) {
        Waehlen.HANDY -> return HandyOrdnerwahl(app, weg, p.handyOrdner, { waehlen = null }) { p = p.copy(handyOrdner = it); waehlen = null }
        Waehlen.NAS -> return NasOrdnerwahl(app, p.kontoId, p.nasOrdner, { waehlen = null }) { p = p.copy(nasOrdner = it); nasGewaehlt = true; waehlen = null }
        null -> Unit
    }

    val taeglich = p.zeitplan is Zeitplan.Taeglich
    val namen = if (nurWlans) wlans.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet() else emptySet()
    val gut = p.handyOrdner.isNotEmpty() && nasGewaehlt && (!taeglich || uhrzeit(zeit) != null) && (!nurWlans || namen.isNotEmpty())
    fun sichere(nimm: Boolean) {
        val fertig = p.copy(zeitplan = if (taeglich) Zeitplan.Taeglich(uhrzeit(zeit)!!) else p.zeitplan, wlans = namen)
        aktion.starte({
            val id = if (neu) app.laeufer.legeAn(fertig, nimm) else app.ablage.speichere(fertig)
            Plan.richteEin(app)
            val ersterPlan = alt.zeitplan == null && fertig.zeitplan != null
            Triple(id, ersterPlan, app.ablage.einstellung(ANLEITUNG) == null)
        }, { x -> ((x as? Fehler)?.art == Fehlerart.MARKER_FREMD).also { uebernehmen = it } }) { (id, ersterPlan, nieGezeigt) ->
            if (neu) weg.ersetze(Seite.Vorschau(id)) else weg.zurueck()
            if (ersterPlan && (c.akkuBeschraenkt() || istHonor() && nieGezeigt)) {
                weg.zu(Seite.Hintergrund)
                aktion.starte({ app.ablage.merkeEinstellung(ANLEITUNG, "ja") }) { }
            }
        }
    }

    Rahmen(if (neu) "Ordnerpaar anlegen" else "Ordnerpaar bearbeiten", weg, unten = { Hauptknopf(if (neu) "Weiter zur Vorschau" else "Speichern", gut && !aktion.laeuft) { sichere(false) } }) {
        aktion.fehler?.let { item { Fehlertext(it) } }
        if (aktion.laeuft) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        abschnitt("Ordner samt Unterordnern")
        if (neu) {
            item { Rechtehinweis(app, weg, netz = true, dateien = true) }
            if (konten.size > 1) items(konten, { "konto${it.id}" }) { k -> Wahl(k.freigabe, "auf ${k.adresse}", p.kontoId == k.id) { if (p.kontoId != k.id) { p = p.copy(kontoId = k.id, nasOrdner = ""); nasGewaehlt = false } } }
            item { Zeile("Vom Handy", p.handyOrdner.ifEmpty { null }?.let(::handyText) ?: "Ordner wählen", tippen = { waehlen = Waehlen.HANDY }) }
            item { Zeile("Auf das NAS", if (nasGewaehlt) nasText(konten.firstOrNull { it.id == p.kontoId }, p.nasOrdner) else "Ordner wählen", tippen = { waehlen = Waehlen.NAS }) }
        } else {
            item { Zeile("Vom Handy", handyText(p.handyOrdner)) }
            item { Zeile("Auf das NAS", nasText(konten.firstOrNull { it.id == p.kontoId }, p.nasOrdner)) }
            item { Absatz("Für andere Ordner bitte ein neues Ordnerpaar anlegen.") }
        }
        abschnitt("Zeitplan")
        item { Wahl("Nur von Hand", null, p.zeitplan == null) { p = p.copy(zeitplan = null) } }
        item { Wahl("Stündlich", null, p.zeitplan == Zeitplan.Stuendlich) { p = p.copy(zeitplan = Zeitplan.Stuendlich) } }
        item { Wahl("Täglich", "Die Uhrzeit ist ungefähr, denn Android verschiebt Arbeit im Hintergrund.", taeglich) { p = p.copy(zeitplan = Zeitplan.Taeglich(uhrzeit(zeit) ?: LocalTime.of(20, 0))) } }
        if (taeglich) item { Feld("Uhrzeit", zeit, "Zum Beispiel 20:00", fehler = uhrzeit(zeit) == null) { zeit = it } }
        if (p.zeitplan != null) {
            item { Schalter("Nur beim Laden", "Gilt nur für den Zeitplan", p.nurBeimLaden) { p = p.copy(nurBeimLaden = it) } }
            item { Schalter("Nur in bestimmten WLANs", "Sonst in jedem WLAN ohne Volumenbegrenzung", nurWlans) { nurWlans = it } }
            if (nurWlans) item {
                Wlanrecht(weg)
                Feld("Namen der WLANs", wlans, "Mehrere mit Komma trennen", fehler = namen.isEmpty()) { wlans = it }
                @Suppress("UNUSED_EXPRESSION") weg.besuch
                app.laeufer.netz.wlanName()?.takeIf { it !in namen }?.let { n -> Knoepfe { Nebenknopf("Aktuelles WLAN übernehmen: $n") { wlans = (namen + n).joinToString(", ") } } }
            }
        }
        abschnitt("Was übertragen wird")
        item { Schalter("Große Videos nach dem Übertragen prüfen", "Liest jedes Video ab 64 MB zur Kontrolle zurück. Ausgeschaltet geht es etwa doppelt so schnell. Fotos werden immer geprüft.", p.grosseVideosPruefen) { p = p.copy(grosseVideosPruefen = it) } }
        items(p.filter) { f -> Zeile(f.text(), "Antippen entfernt den Filter", tippen = { p = p.copy(filter = p.filter - f) }) }
        item { Knoepfe { Nebenknopf("Filter hinzufügen") { filterNeu = true } } }
    }
    if (uebernehmen) Frage(
        "Ordner übernehmen?", "Dieser Ordner auf dem NAS gehörte schon zu einem Ordnerpaar der App, zum Beispiel vor einer Neuinstallation. Nach dem Übernehmen kann das andere Ordnerpaar ihn nicht mehr benutzen. Die Fotos bleiben unverändert.", "Übernehmen",
        { sichere(true) }, { uebernehmen = false },
    )
    if (filterNeu) FilterFrage({ filterNeu = false }) { if (it !in p.filter) p = p.copy(filter = p.filter + it) }
}
private const val ANLEITUNG = "anleitung_gezeigt"

private fun Filter.text() = (if (ausschliessen) "Nicht übertragen: " else "Nur übertragen: ") + when (art) {
    Filterart.ENDUNG -> "Dateien mit Endung $wert"; Filterart.NAMENSTEIL -> "Dateien mit „$wert“ im Namen"; Filterart.ORDNER -> "Unterordner $wert"
}

@Composable private fun FilterFrage(schliesse: () -> Unit, nimm: (Filter) -> Unit) {
    var f by remember { mutableStateOf(Filter(Filterart.ENDUNG, "", true)) }
    Frage("Filter hinzufügen", "Ausschließen hat immer Vorrang. Groß- und Kleinschreibung spielt keine Rolle.", "Hinzufügen", { if (f.wert.isNotBlank()) nimm(f.copy(wert = f.wert.trim())) }, schliesse) {
        Row { listOf(true to "Nicht übertragen", false to "Nur übertragen").forEach { (aus, t) -> FilterChip(f.ausschliessen == aus, { f = f.copy(ausschliessen = aus) }, { Text(t) }, Modifier.padding(end = 8.dp)) } }
        androidx.compose.foundation.layout.FlowRow { listOf(Filterart.ENDUNG to "Endung", Filterart.NAMENSTEIL to "Namensteil", Filterart.ORDNER to "Unterordner").forEach { (a, t) -> FilterChip(f.art == a, { f = f.copy(art = a) }, { Text(t) }, Modifier.padding(end = 8.dp)) } }
        androidx.compose.material3.OutlinedTextField(f.wert, { f = f.copy(wert = it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(when (f.art) { Filterart.ENDUNG -> "Endung, zum Beispiel jpg"; Filterart.NAMENSTEIL -> "Teil des Namens"; Filterart.ORDNER -> "Unterordner, zum Beispiel Screenshots" }) })
    }
}

/** Auswahl auf dem Handy. Ein Tipp öffnet einen Ordner, der Knopf unten nimmt den geöffneten. */
@Composable private fun HandyOrdnerwahl(app: FotoApp, weg: Weg, anfang: String, zurueck: () -> Unit, nimm: (String) -> Unit) {
    val wurzel = Environment.getExternalStorageDirectory()
    var hier by remember { mutableStateOf(File(anfang).takeIf { anfang.isNotEmpty() && it.isDirectory } ?: wurzel) }
    val ordner by app.lade(hier, weg.besuch) { hier.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }?.sortedBy { it.name.lowercase() } ?: emptyList() }
    fun hoch() { if (hier == wurzel) zurueck() else hier = hier.parentFile ?: wurzel }
    BackHandler { hoch() }
    Rahmen("Ordner auf dem Handy", null, { TextButton(zurueck) { Text("Abbrechen") } }, { Hauptknopf("Diesen Ordner wählen", hier != wurzel) { nimm(hier.path) } }) {
        item { Absatz(handyText(hier.path), MaterialTheme.colorScheme.onSurface) }
        if (hier != wurzel) item { Zeile("Eine Ebene höher", tippen = { hoch() }) }
        else File(wurzel, "DCIM/Camera").takeIf { it.isDirectory }?.let { k -> item { Zeile("Kamera", handyText(k.path), tippen = { hier = k }) } }
        items(ordner.orEmpty(), { it.path }) { o -> Zeile(o.name, tippen = { hier = o }) }
    }
}

@Composable private fun NasOrdnerwahl(app: FotoApp, kontoId: Long, anfang: String, zurueck: () -> Unit, nimm: (String) -> Unit) {
    var hier by remember { mutableStateOf(anfang) }
    var ordner by remember { mutableStateOf<List<String>>(emptyList()) }
    var bereit by remember { mutableStateOf(false) }
    var neu by remember { mutableStateOf<String?>(null) }
    val aktion = rememberAktion()
    fun lade() { bereit = false; ordner = emptyList(); val o = hier; aktion.starte({ app.laeufer.nasOrdner(kontoId, o) }) { if (o == hier) { ordner = it; bereit = true } } }
    LaunchedEffect(hier) { lade() }
    fun hoch() { if (hier.isEmpty()) zurueck() else if (!aktion.laeuft) hier = hier.substringBeforeLast('/', "") }
    fun unter(n: String) = if (hier.isEmpty()) n else "$hier/$n"
    BackHandler { hoch() }
    Rahmen("Ordner auf dem NAS", null, { TextButton(zurueck) { Text("Abbrechen") } }, { Hauptknopf("Diesen Ordner wählen", bereit) { nimm(hier) } }) {
        item { Absatz(hier.ifEmpty { "Oberste Ebene der Freigabe" }, MaterialTheme.colorScheme.onSurface) }
        aktion.fehler?.let { item { Fehlertext(it); Knoepfe { Nebenknopf("Noch einmal versuchen") { lade() } } } }
        if (aktion.laeuft) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        if (hier.isNotEmpty()) item { Zeile("Eine Ebene höher", tippen = { hoch() }) }
        items(ordner, { it }) { o -> Zeile(o, tippen = { if (!aktion.laeuft) hier = unter(o) }) }
        if (bereit) item { Knoepfe { Nebenknopf("Neuer Ordner") { neu = "" } } }
    }
    neu?.let { n ->
        val name = n.trim()
        Frage("Neuer Ordner", "Wird in ${hier.ifEmpty { "der obersten Ebene" }} angelegt.", "Anlegen", {
            if (name.isNotEmpty() && name.none { it in "\\/:*?\"<>|" } && name.trim('.').isNotEmpty()) { val o = unter(name); aktion.starte({ app.laeufer.neuerNasOrdner(kontoId, o) }) { hier = o } }
            else aktion.fehler = "Dieser Name ist nicht möglich"
        }, { neu = null }) { androidx.compose.material3.OutlinedTextField(n, { neu = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }) }
    }
}
