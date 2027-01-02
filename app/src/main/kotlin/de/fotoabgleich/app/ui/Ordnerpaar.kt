package de.fotoabgleich.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.fotoabgleich.app.FotoApp
import de.fotoabgleich.app.Konto
import de.fotoabgleich.app.Ordnerpaar
import de.fotoabgleich.app.Plan
import de.fotoabgleich.app.dateien
import de.fotoabgleich.app.datum
import de.fotoabgleich.app.menge
import de.fotoabgleich.app.tagText
import de.fotoabgleich.app.text
import de.fotoabgleich.app.uhrzeit
import de.fotoabgleich.app.zahl
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Konfliktregel
import de.fotoabgleich.kern.Richtung
import de.fotoabgleich.kern.Vorschau
import de.fotoabgleich.kern.Zeitplan
import de.fotoabgleich.kern.obersterOrdner
import java.util.concurrent.atomic.AtomicBoolean

fun Zeitplan?.text() = when (this) { null -> "nur von Hand"; Zeitplan.BeimLaden -> "beim Anstecken"; Zeitplan.Stuendlich -> "stündlich"; is Zeitplan.Taeglich -> "täglich um $uhrzeit Uhr" }
fun Konfliktregel.text() = when (this) { Konfliktregel.BEIDE_BEHALTEN -> "Beide Fassungen behalten"; Konfliktregel.NAS_GEWINNT -> "Die Fassung vom NAS gilt"; Konfliktregel.HANDY_GEWINNT -> "Die Fassung vom Handy gilt" }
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

/** Die Strecke groß im Farbfeld, darunter beide Seiten mit ihrem Namen. */
@Composable private fun GrosseStrecke(feld: Feldfarbe, lage: Streckenlage, anteil: Float, richtung: Richtung, holt: Boolean?, amHandy: String, amNas: String) = Column(Modifier.padding(top = 18.dp).fillMaxWidth()) {
    Strecke(lage, anteil, richtung, holt, Modifier.fillMaxWidth(), 1.5f, feld.schrift, feld.schrift.copy(alpha = 0.35f), feld.schrift)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) { Text("Handy", style = MaterialTheme.typography.titleSmall); if (amHandy.isNotEmpty()) Text(amHandy, style = MaterialTheme.typography.labelSmall) }
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.End) { Text("NAS", style = MaterialTheme.typography.titleSmall); if (amNas.isNotEmpty()) Text(amNas, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End) }
    }
}

@Composable fun PaarSeite(app: FotoApp, weg: Weg, id: Long) {
    val geladen by app.lade(id) { listOf(it.ablage.paar(id)) }
    val paar = geladen?.firstOrNull()
    val konto by app.lade(paar?.kontoId) { a -> paar?.let { a.ablage.konto(it.kontoId) } }
    val laeufe by app.lade(id) { it.ablage.laeufe(id, 5) }
    val fehlt by app.lade(id) { it.ablage.fehlendeAmNas(id) }
    val korb by app.lade(id) { it.ablage.hatPapierkorb(id, it.laeufer.uhr()) }
    val aktiv by app.laeufer.aktiv.collectAsState()
    val laeuft = id in aktiv
    val offen by app.lade(id, weg.besuch, laeuft) { a -> if (laeuft) null else a.ablage.paar(id)?.let(a.laeufer::offen) }
    val start = rememberStart(app)
    var loeschen by remember { mutableStateOf(false) }
    var ersetzen by remember { mutableStateOf(false) }
    val aktion = rememberAktion()
    val p = paar
    if (geladen != null && p == null) { LaunchedEffect(Unit) { weg.zumStart() }; return }
    val ersetzenOffen = laeufe?.firstOrNull()?.bericht?.takeIf { it.ergebnis == Ergebnis.ERSETZEN_OFFEN }?.ersetzenOffen ?: 0
    val letzter = laeufe?.firstOrNull()
    val gestoert = letzter?.takeIf { it.bericht.ergebnis !in setOf(Ergebnis.ERFOLGREICH, Ergebnis.LAEUFT) }
    val f = aktiv[id]
    val abgebrochen = gestoert?.bericht?.ergebnis == Ergebnis.ABGEBROCHEN
    val feld = when { laeuft -> farben.laeuft; gestoert != null && !abgebrochen -> farben.fehler; else -> farben.ruhig }
    Rahmen("Ordnerpaar", weg, { Kopfknopf("Bearbeiten", !laeuft) { weg.zu(Seite.PaarBearbeiten(id)) } }, feld = feld, kopf = p?.let { {
        val aktuell = offen == 0 && p.zuletztVollstaendig != null && gestoert == null && !laeuft
        Aussage(
            when { laeuft -> "${p.titel} wird abgeglichen."; gestoert != null -> "${p.titel} ist nicht fertig."; !p.bestaetigt -> "${p.titel} wartet auf die Vorschau."; (offen ?: 0) > 0 -> "${p.titel} hat Neues."; aktuell -> "${p.titel} ist aktuell."; else -> "${p.titel}." },
            if (laeuft) f.text() else listOfNotNull(
                gestoert?.let { l ->
                    val wann = datum(l.bericht.beginn)
                    if (l.bericht.ergebnis in setOf(Ergebnis.ERSETZEN_OFFEN, Ergebnis.LOESCHEN_OFFEN)) "Der letzte Abgleich ($wann) ${l.bericht.ergebnis.text}."
                    else "Zuletzt ${l.bericht.ergebnis.text} ($wann)" + if (l.bericht.ergebnis == Ergebnis.UNVOLLSTAENDIG || abgebrochen) "." else ": ${l.bericht.text.trimEnd('.')}."
                },
                offen?.takeIf { p.richtung.hoch }?.let { n -> when (n) { 0 -> "Auf dem Handy ist nichts Neues."; 1 -> "1 Datei ist noch nicht auf dem NAS."; else -> "${zahl(n)} Dateien sind noch nicht auf dem NAS." } },
                "Letzter vollständiger Abgleich: " + (p.zuletztVollstaendig?.let { "${tagText(it, System.currentTimeMillis())}, ${uhrzeit(it)}." } ?: "noch keiner."),
            ).joinToString(" "), feld,
        )
        GrosseStrecke(
            feld, when { laeuft -> Streckenlage.UNTERWEGS; gestoert != null -> Streckenlage.GESTOERT; aktuell -> Streckenlage.AKTUELL; else -> Streckenlage.WARTET },
            if (f != null && f.bytesGesamt > 0) f.bytes.toFloat() / f.bytesGesamt else 0f, p.richtung, !p.richtung.hoch || f != null && f.ordner.isNotEmpty() && f.ordner.all { it.offen == 0 }, umbrechbar(handyText(p.handyOrdner)), umbrechbar(nasText(konto, p.nasOrdner)),
        )
        Spacer(Modifier.height(18.dp))
        val farbe = Feldfarbe(feld.schrift, feld.grund)
        if (laeuft) Hauptknopf("Abbrechen", farbe = farbe) { app.laeufer.brichAb(id) }
        else if (!p.bestaetigt) Hauptknopf("Vorschau ansehen", farbe = farbe) { weg.zu(Seite.Vorschau(id)) }
        else Hauptknopf("Jetzt abgleichen", farbe = farbe) { start(listOf(id)) }
    } }) {
        if (p == null) return@Rahmen
        item { Rechtehinweis(app, weg, netz = true, dateien = true) }
        start.hinweis?.let { item { Fehlertext(it) } }
        aktion.fehler?.let { item { Fehlertext(it) } }
        if (ersetzenOffen > 0 && !laeuft) item {
            Hinweis((if (p.richtung.runter) "$ersetzenOffen schon abgeglichene Dateien haben sich geändert." else "$ersetzenOffen Dateien, die schon auf dem NAS liegen, haben sich auf dem Handy geändert.") + " Das sind ungewöhnlich viele. Beim Ersetzen bewahrt die App die bisherigen Fassungen auf.", "Ersetzen erlauben", { ersetzen = true }, "Dateien ansehen" to { laeufe?.firstOrNull()?.let { weg.zu(Seite.LaufDetail(it.id)) } ?: Unit })
        }
        loeschenOffen(app, weg, p, letzter, laeuft, start)
        if (korb == true) gruppe { zeile { Zeile("Papierkorb", "Gelöschtes lässt sich hier 30 Tage lang zurückholen", tippen = { weg.zu(Seite.Papierkorb(id)) }) } }
        fehlt?.takeIf { it.isNotEmpty() && p.richtung.hoch }?.let { f -> gruppe { zeile { Zeile("Auf dem NAS nicht mehr da", if (f.size == 1) "1 Datei. Sie wurde nicht von selbst wieder hochgeladen." else "${f.size} Dateien. Sie wurden nicht von selbst wieder hochgeladen.", tippen = { weg.zu(Seite.FehltAmNas(id)) }) } } }
        abschnitt("Letzte Abgleiche")
        gruppe {
            laeufe.orEmpty().forEach { l -> zeile { LaufZeile(l, false) { weg.zu(Seite.LaufDetail(l.id)) } } }
            zeile { Verweis("Ganzer Verlauf") { weg.zu(Seite.Protokoll(id)) } }
        }
        abschnitt("So ist es eingestellt")
        gruppe {
            zeile { Zeile("Richtung", p.richtung.text) }
            if (p.richtung == Richtung.BEIDE) zeile { Zeile("Auf beiden Seiten geändert", p.konfliktregel.text()) }
            zeile { Zeile("Löschungen", loeschenText(p)) }
            zeile { Zeile("Automatisch", p.zeitplan.text() + (if (p.zeitplan != null && p.nurBeimLaden) ", nur beim Laden" else "") + (if (p.zeitplan != null && p.wlans.isNotEmpty()) ", nur im WLAN ${p.wlans.joinToString(" oder ")}" else "")) }
        }
        item { Knoepfe { Nebenknopf("Ordnerpaar löschen", !laeuft) { loeschen = true } } }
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
    val ordner = remember(v) { v?.let(::vorschauOrdner).orEmpty() }
    var alle by rememberSaveable { mutableStateOf(false) }
    val farbe = rememberOrdnerfarben(app, ordner.map { id to it.name })
    val feld = farben.ruhig
    Rahmen("Vorschau", weg, unten = v?.let { { Hauptknopf("Abgleich starten") { aktion.starte({ app.ablage.bestaetige(id) }) { start(listOf(id)); if (start.hinweis == null) weg.zumStart() } } } }, kopf = {
        val x = v
        Aussage(x?.let { vorschauTitel(it, paar!!.richtung) } ?: "Was wäre zu tun?", "Bis zum Start verändert die App nichts.")
        if (x != null) {
            val r = paar!!.richtung
            fun bekommt(hierhin: Boolean, n: Int, bytes: Long) = when { !hierhin -> ""; n == 0 -> "bekommt nichts Neues"; else -> "bekommt ${zahl(n)}, ${menge(bytes).replace(' ', '\u00a0')}" }
            val holt = when { x.holen.isEmpty() -> !r.hoch; x.uebertragen.isEmpty() -> true; else -> null }
            GrosseStrecke(feld, if (x.uebertragen.isEmpty() && x.holen.isEmpty()) Streckenlage.AKTUELL else Streckenlage.UNTERWEGS, 1f, r, holt, bekommt(r.runter, x.holen.size, x.bytesHolen), bekommt(r.hoch, x.uebertragen.size, x.bytes))
        }
    }) {
        item { Rechtehinweis(app, weg, netz = true, dateien = true) }
        start.hinweis?.let { item { Fehlertext(it) } }
        aktion.fehler?.let { item { Fehlertext(it); Knoepfe { Nebenknopf("Noch einmal versuchen") { lade() } } } }
        if (aktion.laeuft) item { Absatz("Vergleicht Handy und NAS"); LinearProgressIndicator(Modifier.fillMaxWidth().padding(RAND, 16.dp)) }
        val x = v ?: return@Rahmen
        val r = paar!!.richtung
        if (r.runter && x.holen.isNotEmpty() && platz < 0) item { Fehlertext("Auf dem Handy reicht der freie Speicherplatz nicht für alles. Es fehlen ${menge(-platz)}. Die App hört rechtzeitig auf, die übrigen Fotos bleiben auf dem NAS."); Spacer(Modifier.height(12.dp)) }
        gruppe {
            (if (alle || ordner.size <= KURZ + 1) ordner else ordner.take(KURZ)).forEach { o -> zeile { VorschauZeile(o, o.name.ifEmpty { paar!!.titel }, r, farbe(id, o.name)) } }
            if (ordner.size > KURZ + 1) zeile { Verweis(if (alle) "Weniger Ordner zeigen" else "Alle ${ordner.size} Ordner") { alle = !alle } }
        }
        gruppe {
            if (x.uebernehmen.isNotEmpty()) zeile { Klappzeile({ x.uebernehmen }) { Zeile(if (r.runter) "Schon auf beiden Seiten" else "Schon auf dem NAS", "Gleicher Name und gleiche Größe. Die App vergleicht einmalig den Inhalt, das kann dauern.", zahl(x.uebernehmen.size)) } }
            if (x.auslassen.isNotEmpty()) zeile { Klappzeile({ x.auslassen.map { it.pfad } }) { Zeile("Ausgelassen", if (r.runter) "Auf der anderen Seite liegt unter diesem Namen eine andere Datei. Beide bleiben unberührt." else "Auf dem NAS liegt unter diesem Namen eine andere Datei. Sie bleibt unberührt.", zahl(x.auslassen.size)) } }
            if (x.gefiltert > 0) zeile { Zeile("Durch Filter ausgeschlossen", null, zahl(x.gefiltert)) }
        }
    }
}
/** So viele Ordner zeigt die Vorschau, der Rest erst auf Wunsch. */
private const val KURZ = 7
/** Was in einem Ordner zu tun ist, mit Namen ohne den Ordner davor. */
private class Vorschauordner(val name: String, val hoch: List<String>, val runter: List<String>)
private fun vorschauOrdner(x: Vorschau): List<Vorschauordner> {
    val hoch = x.uebertragen.map { it.pfad }.groupBy(::obersterOrdner); val runter = x.holen.map { it.pfad }.groupBy(::obersterOrdner)
    fun namen(o: String, m: Map<String, List<String>>) = m[o].orEmpty().map { it.removePrefix("$o/") }
    return (hoch.keys + runter.keys).map { Vorschauordner(it, namen(it, hoch), namen(it, runter)) }.sortedWith(compareByDescending<Vorschauordner> { it.hoch.size + it.runter.size }.thenBy { it.name.lowercase() })
}
@Composable private fun VorschauZeile(o: Vorschauordner, name: String, r: Richtung, farbe: Color) {
    val beide = o.hoch.isNotEmpty() && o.runter.isNotEmpty(); val holt = o.hoch.isEmpty()
    Klappzeile({ if (beide) listOf("Zum NAS:") + o.hoch + "Zum Handy:" + o.runter else o.hoch + o.runter }) {
        Streckenzeile(name, if (beide) "${zahl(o.hoch.size)} zum NAS, ${zahl(o.runter.size)} zum Handy" else null, farbe, strecke = { Strecke(Streckenlage.UNTERWEGS, 0.5f, r, if (beide) null else holt, farbe = farbe) }) {
            Schild(if (beide) "${zahl(o.hoch.size + o.runter.size)} neu" else if (holt) "${zahl(o.runter.size)} zum Handy" else "${zahl(o.hoch.size)} zum NAS", farbe)
        }
    }
}
private fun vorschauTitel(x: Vorschau, r: Richtung): String {
    val hoch = x.uebertragen.size; val runter = x.holen.size
    return when {
        hoch > 0 && runter > 0 -> "${dateien(hoch)} zum NAS, ${zahl(runter)}\u00a0zum\u00a0Handy."
        hoch > 0 -> "${dateien(hoch)} zum NAS."
        runter > 0 -> "${dateien(runter)} zum Handy."
        else -> when (r) { Richtung.ZUM_NAS -> "Nichts Neues für das NAS."; Richtung.ZUM_HANDY -> "Nichts Neues für das Handy."; Richtung.BEIDE -> "Auf beiden Seiten nichts Neues." }
    }
}
@Composable fun FehltSeite(app: FotoApp, weg: Weg, id: Long) {
    val fehlt by app.lade(id) { it.ablage.fehlendeAmNas(id) }
    val aktion = rememberAktion()
    var alle by remember { mutableStateOf(false) }
    Rahmen("Auf dem NAS nicht mehr da", weg, unten = { Nebenknopf("Alle wieder hochladen", fehlt.orEmpty().any { !it.second }) { alle = true } }) {
        item { Absatz("Diese Dateien hat die App übertragen, auf dem NAS wurden sie danach gelöscht oder verschoben. Antippen lädt eine Datei beim nächsten Abgleich wieder hoch."); Spacer(Modifier.height(12.dp)) }
        gruppe(fehlt.orEmpty(), { it.first }) { (pfad, erneut) -> Zeile(pfad, if (erneut) "Wird beim nächsten Abgleich hochgeladen" else null, tippen = if (erneut) null else ({ aktion.starte({ app.ablage.ladeErneut(id, listOf(pfad)) }) { } })) }
    }
    if (alle) Frage("Alle wieder hochladen?", "Beim nächsten Abgleich kommen ${fehlt?.size ?: 0} Dateien wieder auf das NAS.", "Hochladen", { aktion.starte({ app.ablage.ladeErneut(id, fehlt.orEmpty().map { it.first }) }) { } }, { alle = false })
}

