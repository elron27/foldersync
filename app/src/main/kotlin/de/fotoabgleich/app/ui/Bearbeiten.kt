package de.fotoabgleich.app.ui

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.fotoabgleich.app.Ablage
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
import de.fotoabgleich.kern.Konfliktregel
import de.fotoabgleich.kern.Richtung
import de.fotoabgleich.kern.Zeitplan
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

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
        Nebenknopf("Verbindung testen", vollstaendig && !neuesZiel && !aktion.laeuft) { mitRecht(null) }
        Hauptknopf("Speichern", vollstaendig && !neuesZiel && !aktion.laeuft) { mitRecht { speichere() } }
    }) {
        item { Feld("Adresse des NAS", adresse, "Zum Beispiel 192.168.1.10 oder der Name im Heimnetz", KeyboardType.Uri) { adresse = it } }
        item { Feld("Freigegebener Ordner", freigabe, "Der oberste Ordner, wie er im Dateimanager des NAS heißt") { freigabe = it } }
        item { Feld("Benutzer", benutzer) { benutzer = it } }
        item { Feld("Passwort", passwort, if (neuesZiel) "Für eine andere Adresse bitte das Passwort neu eingeben" else if (alt.id != 0L) "Leer lassen, um das gespeicherte zu behalten" else "Wird verschlüsselt auf dem Handy gespeichert", geheim = true, fehler = neuesZiel) { passwort = it } }
        item { Feld("Port", port, "445, wenn am NAS nichts geändert wurde", KeyboardType.Number, fehler = konto.port !in 1..65535) { port = it } }
        if (aktion.laeuft) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(RAND, 16.dp)) }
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
    PaarFormular(app, weg, g.first ?: Ordnerpaar(kontoId = g.second.firstOrNull()?.id ?: 0, zeitplan = Zeitplan.BeimLaden), g.second)
}

/** Die Unterseiten, zu denen die Wörter im Satz führen. */
private enum class Teil { HANDY, NAS, AUSWAHL, KONFLIKT, LOESCHEN, ZEITPLAN, WLAN }

/** Ein Satz, der beim Umbrechen Wort für Wort läuft. Wörter mit Aktion sind Felder zum Antippen. */
@Composable private fun Satz(teile: List<Pair<String, (() -> Unit)?>>) {
    val stil = MaterialTheme.typography.headlineMedium
    FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(6.dp)) {
        teile.forEachIndexed { i, (text, tippen) ->
            // Ein Satzzeichen nach einem Feld gehört direkt daneben, sonst rutscht es allein in die nächste Zeile.
            val zeichen = teile.getOrNull(i + 1)?.takeIf { it.second == null }?.first?.takeWhile { it in ",." }.orEmpty()
            if (tippen == null) (text.trimStart(',', '.').ifEmpty { return@forEachIndexed } + zeichen).split(' ').filter { it.isNotEmpty() }.forEach { Text(it, Modifier.padding(vertical = 5.dp), style = stil) }
            else {
                val akzent = LocalContentColor.current
                val grund = LocalContentColor.current.copy(alpha = 0.14f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text, Modifier.weight(1f, false).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(grund).drawBehind { drawRect(akzent, Offset(0f, size.height - 3.dp.toPx())) }
                            .clickable(role = Role.Button, onClick = tippen).padding(8.dp, 5.dp, 8.dp, 8.dp),
                        style = stil.copy(fontWeight = FontWeight.ExtraBold),
                    )
                    if (zeichen.isNotEmpty()) Text(zeichen, style = stil)
                }
            }
        }
    }
}

@Composable private fun PaarFormular(app: FotoApp, weg: Weg, geladen: Ordnerpaar, konten: List<Konto>) {
    val alt = remember { geladen }
    val c = LocalContext.current
    var p by remember { mutableStateOf(alt) }
    var nasGewaehlt by remember { mutableStateOf(alt.id != 0L) }
    var zeit by remember { mutableStateOf((alt.zeitplan as? Zeitplan.Taeglich)?.uhrzeit?.toString() ?: "20:00") }
    var wlans by remember { mutableStateOf(alt.wlans.joinToString(", ")) }
    var nurWlans by remember { mutableStateOf(alt.wlans.isNotEmpty()) }
    var teil by remember { mutableStateOf<Teil?>(null) }
    var uebernehmen by remember { mutableStateOf(false) }
    var filterNeu by remember { mutableStateOf(false) }
    val aktion = rememberAktion()
    val neu = alt.id == 0L

    val vorschau = neu || !alt.bestaetigt || Ablage.brauchtVorschau(alt, p)
    val taeglich = p.zeitplan is Zeitplan.Taeglich
    val namen = if (nurWlans) wlans.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet() else emptySet()
    val gut = p.handyOrdner.isNotEmpty() && nasGewaehlt && (!taeglich || uhrzeit(zeit) != null) && (!nurWlans || namen.isNotEmpty())
    fun sichere(nimm: Boolean) {
        val fertig = p.copy(zeitplan = if (taeglich) Zeitplan.Taeglich(uhrzeit(zeit)!!) else p.zeitplan, wlans = namen)
        aktion.starte({
            val id = if (neu) app.laeufer.legeAn(fertig, nimm) else app.laeufer.aendere(fertig)
            Plan.richteEin(app)
            val ersterPlan = (neu || alt.zeitplan == null) && fertig.zeitplan != null
            Triple(id, ersterPlan, app.ablage.einstellung(ANLEITUNG) == null)
        }, { x -> ((x as? Fehler)?.art == Fehlerart.MARKER_FREMD).also { uebernehmen = it } }) { (id, ersterPlan, nieGezeigt) ->
            if (vorschau) weg.ersetze(Seite.Vorschau(id)) else weg.zurueck()
            if (ersterPlan && (c.akkuBeschraenkt() || istHonor() && nieGezeigt)) {
                weg.zu(Seite.Hintergrund)
                aktion.starte({ app.ablage.merkeEinstellung(ANLEITUNG, "ja") }) { }
            }
        }
    }

    val zumSatz = { teil = null }
    if (teil != null) BackHandler { teil = null }
    when (teil) {
        Teil.HANDY -> return HandyOrdnerwahl(app, weg, p.handyOrdner, p.richtung.runter, zumSatz) { p = p.copy(handyOrdner = it); teil = null }
        Teil.NAS -> return NasOrdnerwahl(app, p.kontoId, p.nasOrdner, zumSatz) { p = p.copy(nasOrdner = it); nasGewaehlt = true; teil = null }
        Teil.ZEITPLAN -> return Rahmen("Wann abgleichen?", null, unten = { Hauptknopf("Übernehmen", !taeglich || uhrzeit(zeit) != null, tippen = zumSatz) }, zurueck = zumSatz) {
            gruppe {
                zeile { Wahl("Nur von Hand", "Du startest jeden Abgleich selbst", p.zeitplan == null) { p = p.copy(zeitplan = null) } }
                zeile { Wahl("Beim Laden", "Einmal, sobald das Handy am Ladegerät hängt und im WLAN ist. Von Hand geht es trotzdem jederzeit", p.zeitplan == Zeitplan.BeimLaden) { p = p.copy(zeitplan = Zeitplan.BeimLaden, nurBeimLaden = false) } }
                zeile { Wahl("Täglich", "Die Uhrzeit ist ungefähr, denn Android verschiebt Arbeit im Hintergrund", taeglich) { p = p.copy(zeitplan = Zeitplan.Taeglich(uhrzeit(zeit) ?: LocalTime.of(20, 0))) } }
                zeile { Wahl("Stündlich", null, p.zeitplan == Zeitplan.Stuendlich) { p = p.copy(zeitplan = Zeitplan.Stuendlich) } }
            }
            if (taeglich) item { Feld("Uhrzeit", zeit, "Zum Beispiel 20:00", fehler = uhrzeit(zeit) == null) { zeit = it } }
            if (p.zeitplan is Zeitplan.MitTermin) gruppe { zeile { Schalter("Nur beim Laden", "Sonst läuft der Zeitplan auch im Akkubetrieb", p.nurBeimLaden) { p = p.copy(nurBeimLaden = it) } } }
        }
        Teil.WLAN -> return Rahmen("In welchem WLAN?", null, unten = { Hauptknopf("Übernehmen", !nurWlans || namen.isNotEmpty(), tippen = zumSatz) }, zurueck = zumSatz) {
            item { Absatz("Die App überträgt nie über das Mobilfunknetz. Diese Auswahl gilt für automatische Abgleiche."); Spacer(Modifier.padding(6.dp)) }
            gruppe {
                zeile { Wahl("In jedem WLAN", "Ausgenommen sind WLANs mit Volumenbegrenzung", !nurWlans) { nurWlans = false } }
                zeile { Wahl("Nur in bestimmten WLANs", "Zum Beispiel nur zu Hause", nurWlans) { nurWlans = true } }
            }
            if (nurWlans) item {
                Wlanrecht(weg)
                Feld("Namen der WLANs", wlans, "Mehrere mit Komma trennen", fehler = namen.isEmpty()) { wlans = it }
                @Suppress("UNUSED_EXPRESSION") weg.besuch
                app.laeufer.netz.wlanName()?.takeIf { it !in namen }?.let { n -> Knoepfe { Nebenknopf("Aktuelles WLAN übernehmen: $n") { wlans = (namen + n).joinToString(", ") } } }
            }
        }
        Teil.AUSWAHL -> {
            Rahmen("Was wird übertragen?", null, unten = { Hauptknopf("Übernehmen", tippen = zumSatz) }, zurueck = zumSatz) {
                item { Absatz("Alle Fotos, Videos und anderen Dateien des Ordners samt Unterordnern. Filter schränken das ein."); Spacer(Modifier.padding(6.dp)) }
                gruppe(p.filter) { f -> Zeile(f.text(), "Antippen entfernt den Filter", tippen = { p = p.copy(filter = p.filter - f) }) }
                item { Knoepfe { Nebenknopf("Filter hinzufügen") { filterNeu = true } } }
                if (p.richtung.hoch) { item { Spacer(Modifier.padding(6.dp)) }; gruppe { zeile { Schalter("Große Videos nach dem Übertragen prüfen", "Liest jedes Video ab 64 MB zur Kontrolle vom NAS zurück. Ausgeschaltet geht es etwa doppelt so schnell. Fotos werden immer geprüft.", p.grosseVideosPruefen) { p = p.copy(grosseVideosPruefen = it) } } } }
            }
            if (filterNeu) FilterFrage({ filterNeu = false }) { if (it !in p.filter) p = p.copy(filter = p.filter + it) }
            return
        }
        Teil.KONFLIKT -> return Rahmen("Auf beiden Seiten geändert", null, unten = { Hauptknopf("Übernehmen", tippen = zumSatz) }, zurueck = zumSatz) {
            item { Absatz("Was gilt, wenn ein Foto auf dem Handy und auf dem NAS geändert wurde?"); Spacer(Modifier.padding(6.dp)) }
            gruppe {
                for ((regel, text) in listOf(Konfliktregel.BEIDE_BEHALTEN to "Die zweite bekommt einen Zusatz im Namen", Konfliktregel.NAS_GEWINNT to "Die andere bewahrt die App auf dem Handy auf", Konfliktregel.HANDY_GEWINNT to "Die andere bewahrt die App auf dem NAS auf"))
                    zeile { Wahl(regel.text(), text, p.konfliktregel == regel) { p = p.copy(konfliktregel = regel) } }
            }
        }
        Teil.LOESCHEN -> return Rahmen("Löschungen", null, unten = { Hauptknopf("Übernehmen", tippen = zumSatz) }, zurueck = zumSatz) { loeschenSchalter(p) { p = p.copy(loeschen = it) } }
        null -> Unit
    }

    val unterordner by app.lade(p.handyOrdner, weg.besuch) { a -> p.handyOrdner.takeIf { it.isNotEmpty() }?.let { o -> a.laeufer.ordner(p)?.map { it.name }?.filter { it.isNotEmpty() }?.sortedBy { it.lowercase() } ?: emptyList<String>().takeIf { _ -> File(o).isDirectory } } }
    fun oeffne(t: Teil) = { teil = t }
    val handyWort = (p.handyOrdner.ifEmpty { null }?.let { umbrechbar(p.titel) } ?: "Ordner wählen") to (if (neu) oeffne(Teil.HANDY) else null)
    val nasWort = (if (nasGewaehlt) umbrechbar(p.nasOrdner.substringAfterLast('/').ifEmpty { konten.firstOrNull { it.id == p.kontoId }?.freigabe ?: "?" }) else "NAS-Ordner wählen") to (if (neu) oeffne(Teil.NAS) else null)
    val anfang = when (p.richtung) {
        Richtung.ZUM_NAS -> listOf("Sichere" to null, handyWort, "vom Handy nach" to null, nasWort, "auf dem NAS," to null)
        Richtung.BEIDE -> listOf("Gleiche" to null, handyWort, "auf dem Handy mit" to null, nasWort, "auf dem NAS ab," to null)
        Richtung.ZUM_HANDY -> listOf("Hole" to null, nasWort, "vom NAS nach" to null, handyWort, "auf dem Handy," to null)
    }
    val satz = anfang + listOf<Pair<String, (() -> Unit)?>>(
        (if (taeglich) "täglich um ${uhrzeit(zeit) ?: "?"} Uhr" else p.zeitplan.text()) to oeffne(Teil.ZEITPLAN),
        (if (p.zeitplan != null && p.nurBeimLaden) "beim Laden und" else "und") to null,
        (if (p.zeitplan != null && namen.isNotEmpty()) "nur im WLAN ${namen.joinToString(" oder ")}" else "nur im WLAN") to (if (p.zeitplan != null) oeffne(Teil.WLAN) else null),
        "." to null,
    )
    Rahmen(if (neu) "Neues Ordnerpaar" else "Ordnerpaar bearbeiten", weg, unten = {
        if (aktion.laeuft) LinearProgressIndicator(Modifier.fillMaxWidth())
        Hauptknopf(if (vorschau) "Vorschau ansehen" else "Speichern", gut && !aktion.laeuft) { sichere(false) }
    }, kopf = {
        Satz(satz)
        if (p.handyOrdner.isNotEmpty()) Text(if (nasGewaehlt) wegText(p, konten.firstOrNull { it.id == p.kontoId }) else handyText(p.handyOrdner), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.labelMedium, color = farben.leise)
    }) {
        aktion.fehler?.let { item { Fehlertext(it) } }
        if (neu) item { Rechtehinweis(app, weg, netz = true, dateien = true) }
        if (neu && konten.size > 1) { item { Zwischentitel("Auf welches NAS?") }; gruppe(konten, { "konto${it.id}" }) { k -> Wahl(k.freigabe, "auf ${k.adresse}", p.kontoId == k.id) { if (p.kontoId != k.id) { p = p.copy(kontoId = k.id, nasOrdner = ""); nasGewaehlt = false } } } }
        item { Zwischentitel("Wohin gehen die Fotos?") }
        item { Richtungswahl(p.richtung) { p = p.copy(richtung = it) } }
        gruppe {
            if (p.richtung == Richtung.BEIDE) zeile { Zeile("Auf beiden Seiten geändert", p.konfliktregel.text(), tippen = { teil = Teil.KONFLIKT }) }
            zeile { Zeile("Löschungen", loeschenText(p), tippen = { teil = Teil.LOESCHEN }) }
            val gefunden = unterordner?.let { u -> when (u.size) { 0 -> "zurzeit keine Unterordner"; 1 -> "1 Unterordner gefunden"; else -> "${u.size} Unterordner gefunden" } }
            zeile { Zeile("Auswahl", listOfNotNull(when (p.filter.size) { 0 -> "Alle Dateien"; 1 -> "1 Filter"; else -> "${p.filter.size} Filter" }, gefunden).joinToString(", "), tippen = { teil = Teil.AUSWAHL }) }
        }
        val hinweise = listOfNotNull(
            "Die App löscht nichts, weder hier noch dort.".takeIf { !p.loeschen }, "Was du auf dem Handy löschst, bleibt auf dem NAS und kommt nicht von selbst zurück.".takeIf { !p.loeschen && p.richtung.runter },
            "Für andere Ordner bitte ein neues Ordnerpaar anlegen.".takeIf { !neu },
        )
        if (hinweise.isNotEmpty()) item { Absatz(hinweise.joinToString(" ")) }
    }
    if (uebernehmen) Frage(
        "Ordner übernehmen?", "Dieser Ordner auf dem NAS gehörte schon zu einem Ordnerpaar der App, zum Beispiel vor einer Neuinstallation. Nach dem Übernehmen kann das andere Ordnerpaar ihn nicht mehr benutzen. Die Fotos bleiben unverändert.", "Übernehmen",
        { sichere(true) }, { uebernehmen = false },
    )
}
/** Drei Felder nebeneinander, bei großer Schrift untereinander. Darunter steht, was die gewählte Richtung bewirkt. */
@Composable private fun Richtungswahl(gewaehlt: Richtung, waehle: (Richtung) -> Unit) = Column(Modifier.padding(16.dp, 0.dp, 16.dp, 14.dp)) {
    val unterwegs = @Composable { platz: Modifier ->
        for ((r, name, bild) in listOf(Triple(Richtung.ZUM_NAS, "Zum NAS", Symbol.HIN), Triple(Richtung.BEIDE, "Beide", Symbol.HIN_UND_HER), Triple(Richtung.ZUM_HANDY, "Zum Handy", Symbol.HER))) {
            val an = r == gewaehlt; val farbe = if (an) farben.knopf else Feldfarbe(farben.flaeche, MaterialTheme.colorScheme.onSurface)
            Column(platz.clip(RoundedCornerShape(14.dp)).background(farbe.grund).selectable(an, role = Role.RadioButton) { waehle(r) }.heightIn(min = 92.dp).padding(4.dp, 12.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(bild.bild, null, Modifier.size(40.dp, 24.dp), farbe.schrift); Text(name, style = MaterialTheme.typography.titleSmall, color = farbe.schrift, textAlign = TextAlign.Center)
            }
        }
    }
    if (eng) Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) { unterwegs(Modifier.fillMaxWidth()) } else Row(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) { unterwegs(Modifier.weight(1f)) }
    Text(when (gewaehlt) { Richtung.ZUM_NAS -> "Neue Fotos vom Handy werden gesichert."; Richtung.BEIDE -> "Jede Seite bekommt, was ihr fehlt."; Richtung.ZUM_HANDY -> "Das Handy bekommt eine Kopie." }, Modifier.padding(8.dp, 10.dp, 8.dp, 0.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private const val ANLEITUNG = "anleitung_gezeigt"

private fun Filter.text() = (if (ausschliessen) "Nicht übertragen: " else "Nur übertragen: ") + when (art) {
    Filterart.ENDUNG -> "Dateien mit Endung $wert"; Filterart.NAMENSTEIL -> "Dateien mit „$wert“ im Namen"; Filterart.ORDNER -> "Unterordner $wert"
}

@Composable private fun FilterFrage(schliesse: () -> Unit, nimm: (Filter) -> Unit) {
    var f by remember { mutableStateOf(Filter(Filterart.ENDUNG, "", true)) }
    Frage("Filter hinzufügen", "Ausschließen hat immer Vorrang. Groß- und Kleinschreibung spielt keine Rolle.", "Hinzufügen", { if (f.wert.isNotBlank()) nimm(f.copy(wert = f.wert.trim())) }, schliesse) {
        Row { listOf(true to "Nicht übertragen", false to "Nur übertragen").forEach { (aus, t) -> FilterChip(f.ausschliessen == aus, { f = f.copy(ausschliessen = aus) }, { Text(t) }, Modifier.padding(end = 8.dp)) } }
        FlowRow { listOf(Filterart.ENDUNG to "Endung", Filterart.NAMENSTEIL to "Namensteil", Filterart.ORDNER to "Unterordner").forEach { (a, t) -> FilterChip(f.art == a, { f = f.copy(art = a) }, { Text(t) }, Modifier.padding(end = 8.dp)) } }
        androidx.compose.material3.OutlinedTextField(f.wert, { f = f.copy(wert = it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(when (f.art) { Filterart.ENDUNG -> "Endung, zum Beispiel jpg"; Filterart.NAMENSTEIL -> "Teil des Namens"; Filterart.ORDNER -> "Unterordner, zum Beispiel Screenshots" }) })
    }
}

private fun ordnernameGut(name: String) = name.isNotEmpty() && name.none { it in "\\/:*?\"<>|" } && name.trim('.').isNotEmpty()

/** Auswahl auf dem Handy. Ein Tipp öffnet einen Ordner, der Knopf unten nimmt den geöffneten. */
@Composable private fun HandyOrdnerwahl(app: FotoApp, weg: Weg, anfang: String, mitNeuem: Boolean, zurueck: () -> Unit, nimm: (String) -> Unit) {
    val wurzel = Environment.getExternalStorageDirectory()
    var hier by remember { mutableStateOf(File(anfang).takeIf { anfang.isNotEmpty() && it.isDirectory } ?: wurzel) }
    val ordner by app.lade(hier, weg.besuch) { hier.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }?.sortedBy { it.name.lowercase() } ?: emptyList() }
    var neu by remember { mutableStateOf<String?>(null) }
    val aktion = rememberAktion()
    fun hoch() { if (hier == wurzel) zurueck() else hier = hier.parentFile ?: wurzel }
    BackHandler { hoch() }
    Rahmen("Ordner auf dem Handy", null, { Kopfknopf("Abbrechen", tippen = zurueck) }, { Hauptknopf("Diesen Ordner wählen", hier != wurzel) { nimm(hier.path) } }, ::hoch) {
        item { Absatz(handyText(hier.path), MaterialTheme.colorScheme.onSurface) }
        if (hier != wurzel) item { Zeile("Eine Ebene höher", tippen = { hoch() }) }
        else File(wurzel, "DCIM/Camera").takeIf { it.isDirectory }?.let { k -> item { Zeile("Kamera", handyText(k.path), tippen = { hier = k }) } }
        aktion.fehler?.let { item { Fehlertext(it) } }
        items(ordner.orEmpty(), { it.path }) { o -> Zeile(o.name, tippen = { hier = o }) }
        if (mitNeuem) item { Knoepfe { Nebenknopf("Neuer Ordner") { neu = "" } } }
    }
    neu?.let { n ->
        val name = n.trim()
        Frage("Neuer Ordner", "Wird in ${if (hier == wurzel) "der obersten Ebene" else handyText(hier.path)} angelegt.", "Anlegen", {
            if (ordnernameGut(name)) { val o = File(hier, name); aktion.starte({ if (!o.isDirectory && !o.mkdir()) error("Der Ordner ließ sich nicht anlegen") }) { hier = o } }
            else aktion.fehler = "Dieser Name ist nicht möglich"
        }, { neu = null }) { androidx.compose.material3.OutlinedTextField(n, { neu = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }) }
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
    Rahmen("Ordner auf dem NAS", null, { Kopfknopf("Abbrechen", tippen = zurueck) }, { Hauptknopf("Diesen Ordner wählen", bereit) { nimm(hier) } }, ::hoch) {
        item { Absatz(hier.ifEmpty { "Oberste Ebene der Freigabe" }, MaterialTheme.colorScheme.onSurface) }
        aktion.fehler?.let { item { Fehlertext(it); Knoepfe { Nebenknopf("Noch einmal versuchen") { lade() } } } }
        if (aktion.laeuft) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(RAND, 16.dp)) }
        if (hier.isNotEmpty()) item { Zeile("Eine Ebene höher", tippen = { hoch() }) }
        items(ordner, { it }) { o -> Zeile(o, tippen = { if (!aktion.laeuft) hier = unter(o) }) }
        if (bereit) item { Knoepfe { Nebenknopf("Neuer Ordner") { neu = "" } } }
    }
    neu?.let { n ->
        val name = n.trim()
        Frage("Neuer Ordner", "Wird in ${hier.ifEmpty { "der obersten Ebene" }} angelegt.", "Anlegen", {
            if (ordnernameGut(name)) { val o = unter(name); aktion.starte({ app.laeufer.neuerNasOrdner(kontoId, o) }) { hier = o } }
            else aktion.fehler = "Dieser Name ist nicht möglich"
        }, { neu = null }) { androidx.compose.material3.OutlinedTextField(n, { neu = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }) }
    }
}
