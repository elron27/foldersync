package de.fotoabgleich.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import de.fotoabgleich.app.Ankunft
import de.fotoabgleich.app.Anlass
import de.fotoabgleich.app.FotoApp
import de.fotoabgleich.app.Lauf
import de.fotoabgleich.app.app
import de.fotoabgleich.app.dateien
import de.fotoabgleich.app.datum
import de.fotoabgleich.app.dauer
import de.fotoabgleich.app.gross
import de.fotoabgleich.app.menge
import de.fotoabgleich.app.tag
import de.fotoabgleich.app.tagText
import de.fotoabgleich.app.tempo
import de.fotoabgleich.app.uhrzeit
import de.fotoabgleich.app.zahl
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Meldungsart
import de.fotoabgleich.kern.obersterOrdner
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val GESTOERT = setOf(Ergebnis.FEHLGESCHLAGEN, Ergebnis.UNVOLLSTAENDIG, Ergebnis.ERSETZEN_OFFEN, Ergebnis.LOESCHEN_OFFEN)

/** Was in einem Ordner angekommen ist. [dateien] enthält den Namen und den Ort auf dem Handy, falls das Ordnerpaar noch besteht. */
private class Ordnerankunft(val paarId: Long, val ordner: String, val name: String, val zumHandy: Boolean, val dateien: List<Pair<String, File?>>)

private fun FotoApp.ordnerankunft(laeufe: List<Lauf>): List<Ordnerankunft> {
    val wurzel = ablage.paare().associate { it.id to File(it.handyOrdner) }
    return ablage.angekommen(laeufe).groupBy { Triple(it.paarId, it.paarName, obersterOrdner(it.pfad)) to it.zumHandy }
        .map { (wo, d) -> val (o, zumHandy) = wo; Ordnerankunft(o.first, o.third, o.third.ifEmpty { o.second.ifEmpty { "Interner Speicher" } }, zumHandy, d.map { a: Ankunft -> a.pfad.removePrefix("${o.third}/") to wurzel[a.paarId]?.resolve(a.pfad) }) }
        .sortedByDescending { it.dateien.size }
}

/** Der Tag, von dem der Verlauf oben erzählt: der letzte, an dem etwas angekommen ist. */
private class Tag(val laeufe: List<Lauf>, val ordner: List<Ordnerankunft>)

/** Mehr, als in 90 Tagen zusammenkommt. Sonst wäre „kein Abgleich ging schief“ nur für die jüngsten wahr. */
private const val ALLE = 20_000

@Composable fun ProtokollSeite(app: FotoApp, weg: Weg, paarId: Long?) {
    val laeufe by app.lade(paarId) { it.ablage.laeufe(paarId, ALLE) }
    val tag by app.lade(paarId) { a ->
        val l = a.ablage.laeufe(paarId, ALLE).filter { it.bericht.dateien > 0 }
        val heute = l.takeWhile { tag(it.bericht.beginn) == tag(l.first().bericht.beginn) }
        listOf(if (heute.isEmpty()) null else Tag(heute, a.ordnerankunft(heute)))
    }
    var nurFehler by rememberSaveable { mutableStateOf(false) }
    val jetzt = System.currentTimeMillis()
    val farbe = rememberOrdnerfarben(app, tag?.first()?.ordner.orEmpty().map { it.paarId to it.ordner })
    Rahmen("Verlauf", weg, kopf = tag?.let { erster -> laeufe?.let { alle -> {
        val t = erster.first()
        if (alle.isEmpty()) Aussage("Noch kein Abgleich.", "Hier steht nach dem ersten Abgleich, welche Fotos angekommen sind.")
        else if (t == null) Aussage("Noch nichts angekommen.", "Zuletzt geprüft: ${tagText(alle.first().bericht.beginn, jetzt)}, ${uhrzeit(alle.first().bericht.beginn)}")
        else {
            val n = t.laeufe.sumOf { it.bericht.dateien }
            val wann = tagText(t.laeufe.first().bericht.beginn, jetzt)
            Aussage(
                "${gross(if (wann[0].isDigit()) "am $wann" else wann)} ${if (n == 1) "ist" else "sind"} ${dateien(n)} angekommen.",
                "${uhrzeit(t.laeufe.first().bericht.beginn)}, ${menge(t.laeufe.sumOf { it.bericht.bytes })}. Jedes Foto wurde nach dem Kopieren geprüft.",
            )
        }
    } } }) {
        val alle = laeufe ?: return@Rahmen
        val t = (tag ?: return@Rahmen).first()
        if (alle.isEmpty()) return@Rahmen
        item {
            FlowRow(Modifier.padding(16.dp, 0.dp, 16.dp, 4.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { Auswahl("Alle Abgleiche", !nurFehler) { nurFehler = false }; Auswahl("Nur Fehler", nurFehler) { nurFehler = true } }
        }
        if (!nurFehler && t != null) { item { Zwischentitel("Angekommen") }; angekommen(t.ordner, farbe) }
        val liste = if (nurFehler) alle.filter { it.bericht.ergebnis in GESTOERT } else alle
        if (!nurFehler) abschnitt("Alle Abgleiche")
        if (liste.isEmpty()) item { Absatz("In den letzten 90 Tagen ging kein Abgleich schief.") }
        if (nurFehler) item { Spacer(Modifier.height(8.dp)) }
        gruppe(liste, { it.id }) { LaufZeile(it, paarId == null) { weg.zu(Seite.LaufDetail(it.id)) } }
        item { Absatz("Einträge bleiben 90 Tage.") }
    }
}

@Composable private fun Auswahl(text: String, an: Boolean, waehle: () -> Unit) = Surface(
    Modifier.selectable(an, role = Role.RadioButton, onClick = waehle), RoundedCornerShape(14.dp), if (an) farben.knopf.grund else farben.flaeche, if (an) farben.knopf.schrift else MaterialTheme.colorScheme.onSurface,
) { Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp), Alignment.Center) { Text(text, style = MaterialTheme.typography.titleSmall) } }

/** Je Ordner die Richtung, die Anzahl und kleine Bilder. Antippen zeigt die Namen. */
private fun LazyListScope.angekommen(ordner: List<Ordnerankunft>, farbeVon: (Long, String) -> Color) = gruppe(ordner) { o ->
    val farbe = farbeVon(o.paarId, o.ordner)
    var offen by remember { mutableStateOf(false) }
    Column(Modifier.clickable(onClickLabel = if (offen) "Namen ausblenden" else "Namen zeigen", role = Role.Button) { offen = !offen }.semantics { stateDescription = if (offen) "Namen sichtbar" else "zugeklappt" }.fillMaxWidth().padding(16.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
        if (eng) Text(o.name, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Spacer(Modifier.size(8.dp, 20.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
            if (!eng) Text(o.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
val stil = MaterialTheme.typography.labelMedium
                Text(if (o.zumHandy) "NAS" else "Handy", style = stil); Zeichen(Symbol.PFEIL, "nach", 18.dp, farbe); Text(if (o.zumHandy) "Handy" else "NAS", style = stil)
            }
            Text(dateien(o.dateien.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val n = if (o.dateien.size > SPALTEN) SPALTEN - 1 else o.dateien.size
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
            val platz = Modifier.weight(1f).aspectRatio(1.06f).clip(RoundedCornerShape(4.dp)).background(farben.schild)
            o.dateien.take(n).forEach { (name, datei) -> Vorschaubild(name, datei, platz) }
            if (o.dateien.size > n) Box(platz, Alignment.Center) { Text("+${zahl(o.dateien.size - n)}", style = MaterialTheme.typography.titleSmall) }
            repeat(SPALTEN - n - if (o.dateien.size > n) 1 else 0) { Spacer(Modifier.weight(1f)) }
        }
        if (offen) Text((o.dateien.take(NAMEN).map { it.first } + listOfNotNull((o.dateien.size - NAMEN).takeIf { it > 0 }?.let { "und ${zahl(it)} weitere" })).joinToString("\n"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
private const val SPALTEN = 5
private const val NAMEN = 200

private val BILDER = Dispatchers.IO.limitedParallelism(3)
/** Zeigt das Foto vom Handy. Gibt es dort keins mehr oder lässt es sich nicht lesen, steht die Endung da. */
@Composable private fun Vorschaubild(name: String, datei: File?, platz: Modifier) {
    val app = LocalContext.current.app
    val kante = with(LocalDensity.current) { 80.dp.roundToPx() }
    val bild by produceState<Bitmap?>(null, datei) {
        value = withContext(BILDER) {
            datei?.let { app.bilder(it, kante) }
        }
    }
    Box(platz, Alignment.Center) {
        bild?.let { Image(it.asImageBitmap(), name.substringAfterLast('/'), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Text(name.substringAfterLast('.', "?").uppercase().take(5), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable fun LaufZeile(l: Lauf, mitName: Boolean, tippen: () -> Unit) {
    val b = l.bericht
    val was = when {
        b.ergebnis == Ergebnis.LAEUFT -> "läuft gerade"
        b.dateien + b.geloescht + b.verschoben > 0 -> listOfNotNull("${zahl(b.hochgeladen)} zum NAS".takeIf { b.hochgeladen > 0 }, "${zahl(b.geholt)} zum Handy".takeIf { b.geholt > 0 }, "${zahl(b.verschoben)} auf dem Handy verschoben".takeIf { b.verschoben > 0 }, "${zahl(b.geloescht)} in den Papierkorb".takeIf { b.geloescht > 0 }).joinToString(", ")
        b.ergebnis == Ergebnis.ERFOLGREICH -> "nichts Neues"
        else -> null
    }
    val ergebnis = b.ergebnis.text.takeIf { b.ergebnis != Ergebnis.ERFOLGREICH && b.ergebnis != Ergebnis.LAEUFT }
    Zeile(
        gross(tagText(b.beginn, System.currentTimeMillis())) + ", " + uhrzeit(b.beginn),
        listOfNotNull(l.name.ifEmpty { "Interner Speicher" }.takeIf { mitName }, was, ergebnis, l.anlass.text.takeIf { l.anlass == Anlass.HAND }).joinToString(", "),
        tippen = tippen, farbe = if (b.ergebnis in GESTOERT) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable fun LaufSeite(app: FotoApp, weg: Weg, id: Long) {
    val geladen by app.lade(id) { a -> a.ablage.lauf(id).let { l -> listOf(l?.let { it to a.ordnerankunft(listOf(it)) }) } }
    val l = geladen?.firstOrNull()?.first
    val farbe = rememberOrdnerfarben(app, geladen?.first()?.second.orEmpty().map { it.paarId to it.ordner })
    val feld = when (l?.bericht?.ergebnis) { Ergebnis.LAEUFT -> farben.laeuft; in GESTOERT -> farben.fehler; else -> farben.ruhig }
    Rahmen(l?.name?.ifEmpty { "Interner Speicher" } ?: "Abgleich", weg, feld = feld, kopf = l?.bericht?.let { b -> {
        Aussage(
            when { b.ergebnis == Ergebnis.LAEUFT -> "Dieser Abgleich läuft."; b.ergebnis == Ergebnis.FEHLGESCHLAGEN -> "Der Abgleich ist fehlgeschlagen."; b.dateien == 1 -> "1 Datei ist angekommen."; b.dateien > 0 -> "${dateien(b.dateien)} sind angekommen."; b.verschoben > 0 -> "${dateien(b.verschoben)} auf dem Handy verschoben."; b.geloescht > 0 -> "${dateien(b.geloescht)} in den Papierkorb verschoben."; b.ergebnis == Ergebnis.ERFOLGREICH -> "Nichts Neues."; else -> "Nichts angekommen." },
            if (b.text != b.ergebnis.text) b.text + "." else null, feld,
        )
    } }) {
        if (geladen != null && l == null) item { Absatz("Diesen Eintrag gibt es nicht mehr.") }
        val b = l?.bericht ?: return@Rahmen
        angekommen(geladen!!.first()!!.second, farbe)
        for ((art, titel) in listOf(
            Meldungsart.FEHLER to "Fehler", Meldungsart.UEBERSPRUNGEN to "Übersprungen", Meldungsart.BELEGT to "Name schon vergeben", Meldungsart.KONFLIKT to "Auf beiden Seiten geändert",
            Meldungsart.HANDY_VERSCHOBEN to "Auf dem Handy verschoben, wie auf dem NAS", Meldungsart.LOESCHEN_WARTET to "Wartet auf deine Zustimmung zum Löschen", Meldungsart.NAS_PAPIERKORB to "Auf dem NAS in den Papierkorb verschoben", Meldungsart.HANDY_PAPIERKORB to "Auf dem Handy in den Papierkorb verschoben", Meldungsart.BEHALTEN to "Auf einer Seite gelöscht, auf der anderen behalten",
            Meldungsart.ERSETZT to "Auf dem NAS ersetzt, bisherige Fassung aufbewahrt", Meldungsart.HANDY_ERSETZT to "Auf dem Handy ersetzt, bisherige Fassung aufbewahrt", Meldungsart.AM_NAS_GEAENDERT to "Auf dem NAS verändert",
        )) {
            val m = b.meldungen.filter { it.art == art }
            if (m.isEmpty()) continue
            abschnitt("$titel (${m.size})")
            gruppe(m.take(1000)) { Zeile(it.pfad, it.grund) }
        }
        abschnitt("Einzelheiten")
        gruppe {
        zeile { Zeile("Ergebnis", null, b.ergebnis.text, farbe = if (b.ergebnis == Ergebnis.FEHLGESCHLAGEN) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
        zeile { Zeile("Beginn", l.anlass.text, datum(b.beginn)) }
        if (b.ergebnis != Ergebnis.LAEUFT) {
            // Hat Android die App beendet, kennt das Protokoll nur, was bis dahin angekommen ist.
            if (!l.unterbrochen || b.dauerMs > 0) zeile { Zeile("Dauer", null, dauer(b.dauerMs)) }
            if (!l.unterbrochen || b.dauerMs > 0) zeile { Zeile("Davon Prüfen", if (b.vollstaendigGeprueft) "alle Dateien auf Handy und NAS" else "nur Änderungen", dauer(b.pruefenMs)) }
            if (b.dateien > 0 && b.uebertragenMs > 0) zeile { Zeile("Davon Übertragen", "samt Kontrolle der Kopien", dauer(b.uebertragenMs)) }
            b.mbProSekunde?.takeIf { b.uebertragenMs > 0 }?.let { t -> zeile { Zeile("Geschwindigkeit", null, tempo(t)) } }
            zeile { Zeile("Übertragen", null, if (b.dateien == 0) "0 Dateien" else "${dateien(b.dateien)}, ${menge(b.bytes)}") }
            if (b.uebernommen > 0) zeile { Zeile("Übernommen", "lagen schon gleich auf beiden Seiten", zahl(b.uebernommen)) }
        }
        }
    }
}
