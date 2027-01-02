package de.fotoabgleich.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import de.fotoabgleich.app.FotoApp
import de.fotoabgleich.app.Konto
import de.fotoabgleich.app.Lauf
import de.fotoabgleich.app.Ordnerpaar
import de.fotoabgleich.app.dateien
import de.fotoabgleich.app.geschafft
import de.fotoabgleich.app.gross
import de.fotoabgleich.app.menge
import de.fotoabgleich.app.restzeit
import de.fotoabgleich.app.tagText
import de.fotoabgleich.app.uhrzeit
import de.fotoabgleich.app.zahl
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.Fortschritt
import de.fotoabgleich.kern.Ordnerstand
import de.fotoabgleich.kern.Phase
import de.fotoabgleich.kern.obersterOrdner

/** Was die Startseite aus der Datenbank braucht. */
private class Lage(val paare: List<Ordnerpaar>, val konten: List<Konto>, val letzte: Map<Long, Lauf>,
    /** Je gestörtem Ordnerpaar, das vom NAS holt: die Ordner mit offenen Dateien. Was auf dem NAS wartet, weiß nur der letzte Lauf. */
    val offeneOrdner: Map<Long, Set<String>> = emptyMap(),
) {
    val bereit = paare.filter { it.bestaetigt }
    val gestoert = bereit.mapNotNull { letzte[it.id] }.filter { it.bericht.ergebnis in setOf(Ergebnis.FEHLGESCHLAGEN, Ergebnis.UNVOLLSTAENDIG, Ergebnis.ERSETZEN_OFFEN, Ergebnis.LOESCHEN_OFFEN) }.associateBy { it.paarId }
    /** Die Störung, von der die Startseite spricht: zuerst, was eine Entscheidung braucht. */
    val stoerung = gestoert.values.minByOrNull { listOf(Ergebnis.ERSETZEN_OFFEN, Ergebnis.LOESCHEN_OFFEN, Ergebnis.FEHLGESCHLAGEN, Ergebnis.UNVOLLSTAENDIG).indexOf(it.bericht.ergebnis) }
}

private enum class Art { RUHIG, LAEUFT, FEHLER }
/** Die Aussage im Farbfeld. Die Farbe wiederholt nur, was der Text sagt. */
private class Kopf(val art: Art, val titel: String, val text: String, val knopf: String? = null, val tun: () -> Unit = {})

/** Eine Zeile je Ordner. [holt] heißt: Gemeint sind Dateien, die vom NAS aufs Handy kommen. */
private class Ordnerzeile(val paar: Ordnerpaar, val name: String, val unter: String, val strecke: Streckenlage, val anteil: Float, val rechts: String, val betont: Boolean, val offen: Int, val holt: Boolean = !paar.richtung.hoch)

/** So viele Ordner stehen auf der Startseite, der Rest erst auf Wunsch. */
private const val KURZ = 7

@Composable fun StartSeite(app: FotoApp, weg: Weg) {
    val aktiv by app.laeufer.aktiv.collectAsState()
    val geladen by app.lade(weg.besuch) { a -> a.ablage.paare().let { p -> p.mapNotNull { a.ablage.letzterLauf(it.id) }.associateBy { it.paarId }.let { letzte ->
        Lage(p, a.ablage.konten(), letzte, p.filter { it.richtung.runter }.mapNotNull { letzte[it.id] }.filter { it.bericht.ergebnis in MIT_LISTE }.associate { l -> l.paarId to a.ablage.lauf(l.id)?.bericht?.meldungen.orEmpty().filter { it.art.offen }.map { obersterOrdner(it.pfad) }.toSet() })
    } } }
    // Das Auflisten dauert bei vielen Fotos einen Moment, deshalb steht die Aussage schon vorher da.
    val laeufe = geladen?.letzte?.values?.map { it.id to it.bericht.ergebnis }
    val gelesen by app.lade(weg.besuch, aktiv.keys, laeufe) { a -> laeufe?.let { it to a.ablage.paare().associate { p -> p.id to a.laeufer.ordner(p) } } }
    val start = rememberStart(app)
    var alle by rememberSaveable { mutableStateOf(false) }
    val l = geladen ?: return
    val mangel = rechtemangel(app, weg, netz = l.konten.isNotEmpty(), dateien = l.paare.isNotEmpty())
    val laeuft = aktiv.isNotEmpty()
    // Nach einem Lauf gilt die Zählung von vorher nicht mehr. Bis die neue da ist, nennt die Seite lieber keine Zahl.
    val ordner = gelesen?.takeIf { laeuft || it.first == laeufe }?.second
    val f = aktiv.values.firstOrNull { it != null }
    val offen = ordner?.filterKeys { id -> l.bereit.any { it.id == id } }?.values?.sumOf { o -> o.orEmpty().sumOf { it.offen } }
    val kopf = if (laeuft) laufkopf(f, l.paare.none { it.id in aktiv && it.richtung.runter }) else ruhekopf(weg, l, mangel, offen, ordner?.let { o -> l.bereit.firstOrNull { it.id in o && o[it.id] == null } }, start)
    val zeilen = if (laeuft) laufzeilen(l, aktiv, ordner.orEmpty()) else ordner?.let { ruhezeilen(l, it) }.orEmpty()
    val fehler = kopf.art == Art.FEHLER && zeilen.any { it.strecke == Streckenlage.GESTOERT }
    val sichtbar = when { fehler -> zeilen.filter { it.strecke != Streckenlage.AKTUELL }; else -> zeilen }
    val feld = when (kopf.art) { Art.RUHIG -> farben.gesichert; Art.LAEUFT -> farben.laeuft; Art.FEHLER -> farben.fehler }
    val gelb = farben.geschafft
    val anteil = if (kopf.art == Art.LAEUFT && f != null && f.bytesGesamt > 0) (f.bytes.toFloat() / f.bytesGesamt).coerceIn(0f, 1f) else 0f
    val malen = Modifier.drawBehind { drawRect(feld.grund); if (anteil > 0) drawRect(gelb, size = Size(size.width * anteil, size.height)) }
    Statusleiste(hell = kopf.art == Art.LAEUFT && !isSystemInDarkTheme())

    Column(Modifier.fillMaxSize()) {
        // Der Streifen hinter der Statusleiste bleibt beim Rollen stehen, damit deren Symbole lesbar sind.
        Spacer(Modifier.fillMaxWidth().then(malen).windowInsetsTopHeight(WindowInsets.statusBars))
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            item { Farbfeld(kopf, f, feld, malen) { weg.zu(Seite.Einstellungen) } }
            start.hinweis?.let { item { Spacer(Modifier.padding(4.dp)); Fehlertext(it) } }
            // Blockiert das fehlende Recht, steht es schon im Farbfeld.
            if (mangel != null && (laeuft || !mangel.blockiert || l.paare.isEmpty())) item { Mangelhinweis(mangel) }
            if (!laeuft && l.paare.any { it.zeitplan != null }) item { Zeitplanhinweis(app, weg, l.paare) }
            if (sichtbar.isNotEmpty()) {
                item { Spaltenkopf(when { fehler && sichtbar.size == 1 -> "1 Ordner wartet"; fehler -> "${sichtbar.size} Ordner warten"; else -> "${sichtbar.size} Ordner" }) }
                items(if (alle || sichtbar.size <= KURZ + 1) sichtbar else sichtbar.take(KURZ)) { z -> OrdnerzeileBild(z) { weg.zu(if (z.paar.bestaetigt) Seite.Paar(z.paar.id) else Seite.Vorschau(z.paar.id)) } }
                if (sichtbar.size > KURZ + 1) item { Verweis(if (alle) "Weniger Ordner zeigen" else "Alle ${sichtbar.size} Ordner") { alle = !alle } }
            }
            if (laeuft) item { Unterwegs(f, l, ordner.orEmpty(), zeilen) }
            else if (l.konten.isNotEmpty()) item { Fuss(weg, l, fehler, zeilen) }
        }
        if (laeuft) Column(Modifier.fillMaxWidth().padding(RAND, 12.dp, RAND, 24.dp)) { Nebenknopf("Abbrechen") { app.laeufer.brichAlleAb() } }
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

private fun laufkopf(f: Fortschritt?, nurZumNas: Boolean) = when (f?.phase) {
    null -> Kopf(Art.LAEUFT, "Gleich geht es los.", "Der Abgleich wartet auf einen anderen.")
    Phase.VERBINDEN -> Kopf(Art.LAEUFT, "Verbindet mit dem NAS.", "")
    Phase.PRUEFEN -> Kopf(Art.LAEUFT, "Sucht neue Fotos.", if (f.gesamt == 0) "Die App vergleicht Handy und NAS." else "${zahl(f.fertig)} von ${zahl(f.gesamt)} Dateien sind verglichen.")
    Phase.UEBERTRAGEN -> Kopf(Art.LAEUFT, f.restMs?.let(::restzeit) ?: "Überträgt neue Fotos.", "${zahl(f.fertig)} von ${dateien(f.gesamt)} sind ${if (nurZumNas) "auf dem NAS " else ""}angekommen, ${zahl(f.offen)} ${if (f.offen == 1) "ist" else "sind"} noch offen.")
}

private fun ruhekopf(weg: Weg, l: Lage, mangel: Mangel?, offen: Int?, unlesbar: Ordnerpaar?, start: Starter): Kopf {
    val alles = { start(l.bereit.map { it.id }) }
    // Ordnerpaare, die nur vom NAS holen, sichern nichts.
    val sichert = l.bereit.any { it.richtung.hoch }; val holt = l.bereit.any { it.richtung.runter }
    val warten = if (!sichert) "" else when (offen) { null -> ""; 0 -> "Auf dem Handy ist nichts Neues."; 1 -> "1 Datei ist noch nicht gesichert. Sie liegt weiter auf dem Handy."; else -> "${zahl(offen)} Dateien sind noch nicht gesichert. Sie liegen weiter auf dem Handy." }
    val stoerung = l.stoerung
    return when {
        l.konten.isEmpty() -> Kopf(Art.RUHIG, "Fotos vom Handy auf das NAS.", "Die App kopiert neue Fotos und Videos, auf Wunsch auch vom NAS aufs Handy. Sie löscht nichts, solange du das nicht ausdrücklich einschaltest.", "NAS verbinden") { weg.zu(Seite.KontoBearbeiten(null)) }
        l.paare.isEmpty() -> Kopf(Art.RUHIG, "Das NAS ist verbunden.", "Als Nächstes braucht es ein Ordnerpaar: welcher Ordner auf dem Handy zu welchem auf dem NAS gehört.", "Ordnerpaar anlegen") { weg.zu(Seite.PaarBearbeiten(null)) }
        mangel?.blockiert == true -> Kopf(Art.FEHLER, mangel.titel, mangel.text, mangel.knopf, mangel.behebe)
        unlesbar != null -> Kopf(Art.FEHLER, "Ein Ordner fehlt.", "Die App kann den Ordner ${handyText(unlesbar.handyOrdner)} auf dem Handy nicht lesen. Wurde er gelöscht oder umbenannt?", "Ordnerpaar ansehen") { weg.zu(Seite.Paar(unlesbar.id)) }
        stoerung != null -> stoerung.bericht.let { b ->
            when (b.ergebnis) {
                Ergebnis.LOESCHEN_OFFEN -> Kopf(Art.FEHLER, "Bitte entscheiden.", "${dateien(b.loeschenOffen)} ${if (b.loeschenOffen == 1) "wurde" else "wurden"} auf einer Seite gelöscht. Das ist ungewöhnlich viel. Auf der anderen Seite bleibt alles, bis du zustimmst.", "Ansehen und entscheiden") { weg.zu(Seite.Paar(stoerung.paarId)) }
                Ergebnis.ERSETZEN_OFFEN -> Kopf(Art.FEHLER, "Bitte entscheiden.", if (l.paare.any { it.id == stoerung.paarId && it.richtung.runter }) "Ungewöhnlich viele Dateien haben sich geändert. Die App ersetzt die bisherigen Fassungen erst nach deiner Zustimmung."
                    else "Ungewöhnlich viele Dateien haben sich auf dem Handy geändert. Die App ersetzt sie auf dem NAS erst nach deiner Zustimmung.", "Ansehen und entscheiden") { weg.zu(Seite.Paar(stoerung.paarId)) }
                Ergebnis.UNVOLLSTAENDIG -> Kopf(Art.FEHLER, if (holt) "Nicht alles ist abgeglichen." else "Nicht alles ist gesichert.", "$warten Den Grund nennt der Verlauf.".trim(), "Noch einmal versuchen", alles)
                else -> Kopf(Art.FEHLER, if (b.fehlerart == Fehlerart.NICHT_ERREICHBAR) "Das NAS antwortet nicht." else b.text.substringBefore(". ").substringBefore(" (").trimEnd('.') + ".", warten + if (b.fehlerart == Fehlerart.NICHT_ERREICHBAR) " Ist das NAS eingeschaltet?" else "", "Noch einmal versuchen", alles)
            }
        }
        l.bereit.isEmpty() -> Kopf(Art.RUHIG, "Fast fertig.", "Bitte zuerst die Vorschau ansehen. Danach startet der erste Abgleich.", "Vorschau ansehen") { weg.zu(Seite.Vorschau(l.paare.first().id)) }
        else -> {
            val zeiten = l.bereit.map { it.zuletztVollstaendig }
            val jetzt = System.currentTimeMillis()
            val fertig = if (sichert) "gesichert" else "abgeglichen"
            val titel = when { zeiten.all { it == null } -> "Noch nicht $fertig."; null in zeiten -> "Noch nicht alles $fertig."; else -> zeiten.minOf { it!! }.let { "${gross(fertig)} bis ${tagText(it, jetzt)}, ${uhrzeit(it)}." } }
            val plan = l.bereit.map { it.zeitplan }.distinct()
            val wann = when { plan == listOf(null) -> "Der Abgleich startet nur von Hand."; plan.size == 1 -> "Der Abgleich läuft ${plan.single().text()}."; else -> "" }
            val text = when { offen == null || !sichert -> wann; offen == 0 -> "Auf dem Handy ist nichts Neues. $wann";  else -> "${dateien(offen)} ${if (offen == 1) "wartet" else "warten"}. $wann" }.trim()
            val abgebrochen = l.bereit.any { l.letzte[it.id]?.bericht?.ergebnis == Ergebnis.ABGEBROCHEN }
            Kopf(Art.RUHIG, titel, (if (abgebrochen) "Der letzte Abgleich wurde abgebrochen. " else "") + text, "Jetzt abgleichen", alles)
        }
    }
}

private fun Ordnerpaar.zeilenname(ordner: String) = ordner.ifEmpty { titel }

private fun ruhezeilen(l: Lage, ordner: Map<Long, List<Ordnerstand>?>): List<Ordnerzeile> = l.paare.flatMap { p ->
    val o = ordner[p.id]
    when {
        !p.bestaetigt -> listOf(Ordnerzeile(p, p.titel, o?.let { s -> dateien(s.sumOf { it.gesamt }) } ?: "", Streckenlage.WARTET, 0f, "Vorschau", true, Int.MAX_VALUE))
        o == null -> listOf(Ordnerzeile(p, p.titel, "nicht lesbar", Streckenlage.GESTOERT, 0f, "gestört", true, Int.MAX_VALUE))
        else -> (o + l.offeneOrdner[p.id].orEmpty().filter { n -> o.none { it.name == n } }.map { Ordnerstand(it, 0, 0) }).ifEmpty { listOf(Ordnerstand("", 0, 0)) }.map { s ->
            val name = p.zeilenname(s.name)
            if (s.offen == 0 && s.name in l.offeneOrdner[p.id].orEmpty()) Ordnerzeile(p, name, dateien(s.gesamt), Streckenlage.GESTOERT, 0f, "nicht fertig", true, 1)
            // Das Handy weiß nicht, was auf dem NAS neu ist. Ohne gelungenen Abgleich wäre „aktuell“ nur geraten.
            else if (s.offen == 0 && p.richtung.runter && l.letzte[p.id]?.bericht?.ergebnis.let { it == null || it == Ergebnis.FEHLGESCHLAGEN || it == Ergebnis.ABGEBROCHEN }) Ordnerzeile(p, name, dateien(s.gesamt), Streckenlage.WARTET, 0f, "nicht geprüft", false, 0)
            else if (s.offen == 0) Ordnerzeile(p, p.zeilenname(s.name), dateien(s.gesamt), Streckenlage.AKTUELL, 1f, "aktuell", false, 0)
            else Ordnerzeile(p, p.zeilenname(s.name), dateien(s.gesamt), if (p.id in l.gestoert) Streckenlage.GESTOERT else Streckenlage.UNTERWEGS, 0.5f, "${zahl(s.offen)} zum NAS", true, s.offen)
        }
    }
}.sortiert()
private val MIT_LISTE = setOf(Ergebnis.UNVOLLSTAENDIG, Ergebnis.ERSETZEN_OFFEN, Ergebnis.LOESCHEN_OFFEN)
private fun List<Ordnerzeile>.sortiert() = sortedWith(compareByDescending<Ordnerzeile> { it.offen }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })

private fun laufzeilen(l: Lage, aktiv: Map<Long, Fortschritt?>, ordner: Map<Long, List<Ordnerstand>?>): List<Ordnerzeile> = l.paare.filter { it.id in aktiv }.flatMap { p ->
    val f = aktiv[p.id]
    if (f != null && f.phase == Phase.UEBERTRAGEN) f.ordner.map { s ->
        val (strecke, rechts) = when { s.offen + s.holen == 0 -> Streckenlage.AKTUELL to "fertig"; s.fertig > 0 || s.name == obersterOrdner(f.datei) && f.datei.isNotEmpty() -> Streckenlage.UNTERWEGS to "läuft"; else -> Streckenlage.WARTET to "wartet" }
        Ordnerzeile(p, p.zeilenname(s.name), "${zahl(s.fertig)} von ${dateien(s.gesamt)}", strecke, s.fertig.toFloat() / s.gesamt, rechts, rechts == "läuft", s.gesamt, holt = s.offen == 0 && p.richtung.runter)
    }.sortiert()
    else ordner[p.id].orEmpty().filter { it.offen > 0 }.map { Ordnerzeile(p, p.zeilenname(it.name), dateien(it.offen), Streckenlage.WARTET, 0f, "wartet", false, it.offen) }.sortiert()
}

/** Helle Statusleiste heißt dunkle Symbole. Beim Verlassen der Startseite gilt wieder der Grund der anderen Seiten. */
@Composable private fun Statusleiste(hell: Boolean) {
    val fenster = LocalActivity.current?.window ?: return
    val dunkel = isSystemInDarkTheme()
    DisposableEffect(hell, dunkel) {
        val s = WindowCompat.getInsetsController(fenster, fenster.decorView)
        s.isAppearanceLightStatusBars = hell
        onDispose { s.isAppearanceLightStatusBars = !dunkel }
    }
}

@Composable private fun Farbfeld(k: Kopf, f: Fortschritt?, feld: Feldfarbe, malen: Modifier, einstellungen: () -> Unit) {
    Column(Modifier.fillMaxWidth().then(malen).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).heightIn(min = 320.dp).padding(RAND, 4.dp, RAND, 24.dp), Arrangement.SpaceBetween) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides feld.schrift) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(if (k.art == Art.LAEUFT) "Abgleich läuft" else "Fotoabgleich", style = MaterialTheme.typography.titleMedium)
                // 12 dp nach außen gerückt, damit das Symbol und nicht seine Tippfläche am Rand steht.
                Box(Modifier.width(36.dp)) { IconButton(einstellungen) { Zeichen(Symbol.EINSTELLUNGEN, "Einstellungen", 24.dp) } }
            }
            Column(Modifier.padding(top = 20.dp, bottom = 20.dp), Arrangement.spacedBy(10.dp)) {
                Text(k.titel, Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.displayMedium)
                if (k.text.isNotEmpty()) Text(k.text, style = MaterialTheme.typography.bodyLarge)
            }
            if (k.knopf != null) Hauptknopf(k.knopf, farbe = Feldfarbe(feld.schrift, feld.grund), tippen = k.tun)
            else Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                val tempo = f?.bytesProSekunde
                if (tempo != null) Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(6.dp)) {
                    Text("%.0f".format(tempo / 1e6), Modifier.alignByBaseline(), style = MaterialTheme.typography.displayLarge); Text("MB/s", Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge)
                } else Spacer(Modifier)
                if (f != null && f.bytesGesamt > 0) Text(geschafft(f.bytes, f.bytesGesamt), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.End)
            }
        }
    }
}

/** Breiten der Spalten rechts vom Namen. Sie sind fest, damit die Strecken untereinander stehen. */
private val STRECKE = 104.dp
private val RECHTS = 92.dp

@Composable private fun Spaltenkopf(text: String) = Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = RAND), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.width(STRECKE), Arrangement.SpaceBetween) { Text("Handy", style = MaterialTheme.typography.labelSmall, color = grau, softWrap = false); Text("NAS", style = MaterialTheme.typography.labelSmall, color = grau, softWrap = false) }
    if (!eng) Spacer(Modifier.width(RECHTS))
}

@Composable private fun OrdnerzeileBild(z: Ordnerzeile, tippen: () -> Unit) {
    Trenner()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.clickable(onClick = tippen).clearAndSetSemantics { contentDescription = "${z.name}, ${z.unter}, ${z.paar.richtung.klein()}, ${z.rechts}${if (z.strecke == Streckenlage.GESTOERT) ", gestört" else ""}"; role = Role.Button; onClick { tippen(); true } }
            .fillMaxWidth().heightIn(min = 50.dp).padding(RAND, 5.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(z.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (z.unter.isNotEmpty()) Text(z.unter, style = MaterialTheme.typography.labelSmall, color = grau)
        }
        val rechts = @Composable { Text(z.rechts, Modifier.width(if (eng) STRECKE else RECHTS), style = if (z.betont) MaterialTheme.typography.titleSmall.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize) else MaterialTheme.typography.labelSmall, textAlign = TextAlign.End, color = if (z.strecke == Streckenlage.GESTOERT) farben.warnung else if (z.betont) farben.akzent else grau) }
        val strecke = @Composable { Strecke(z.strecke, z.anteil, z.paar.richtung, z.holt) }
        if (eng) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { strecke(); rechts() } else { strecke(); rechts() }
    }
}

@Composable private fun Unterwegs(f: Fortschritt?, l: Lage, ordner: Map<Long, List<Ordnerstand>?>, zeilen: List<Ordnerzeile>) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val fertig = l.bereit.flatMap { p -> ordner[p.id].orEmpty().filter { it.offen == 0 }.map { p.id to p.zeilenname(it.name) } }.toSet().count { (id, name) -> zeilen.none { it.paar.id == id && it.name == name } }
    if (zeilen.isNotEmpty()) Trenner()
    Column(Modifier.padding(RAND, 12.dp), Arrangement.spacedBy(3.dp)) {
        if (f != null && f.datei.isNotEmpty()) {
            Text("Gerade unterwegs", style = MaterialTheme.typography.labelMedium, color = grau)
            Text(f.datei.substringAfterLast('/') + if (f.dateiGroesse > 0) ", ${menge(f.dateiGroesse)}" else "", style = MaterialTheme.typography.titleMedium)
        }
        if (fertig > 0 && f?.phase == Phase.UEBERTRAGEN) Text(if (fertig == 1) "1 weiterer Ordner ist schon aktuell." else "$fertig weitere Ordner sind schon aktuell.", style = MaterialTheme.typography.labelMedium, color = grau)
    }
}

@Composable private fun Fuss(weg: Weg, l: Lage, fehler: Boolean, zeilen: List<Ordnerzeile>) {
    val stoerung = l.stoerung
    val aktuell = zeilen.count { it.strecke == Streckenlage.AKTUELL }
    if (fehler && aktuell > 0) { Trenner(); Spacer(Modifier.padding(4.dp)); Absatz(if (aktuell == 1) "Ein anderer Ordner ist aktuell." else "Die anderen $aktuell Ordner sind aktuell.", MaterialTheme.colorScheme.onSurface); Spacer(Modifier.padding(4.dp)) }
    if (stoerung != null) {
        if (stoerung.bericht.fehlerart in VERBINDUNG) l.paare.first { it.id == stoerung.paarId }.let { p -> Verweis("Verbindung prüfen") { weg.zu(Seite.KontoBearbeiten(p.kontoId)) } }
        else Verweis("Grund ansehen") { weg.zu(Seite.LaufDetail(stoerung.id)) }
    }
    Verweis(if (l.bereit.any { it.richtung.runter }) "Verlauf: was übertragen wurde" else "Verlauf: was gesichert wurde") { weg.zu(Seite.Protokoll(null)) }
    Trenner()
    if (stoerung != null && l.paare.any { it.id == stoerung.paarId && it.zeitplan != null }) { Spacer(Modifier.padding(4.dp)); Absatz("Die App versucht es nach Zeitplan von selbst erneut.") }
    Spacer(Modifier.padding(12.dp))
}
private val VERBINDUNG = setOf(Fehlerart.NICHT_ERREICHBAR, Fehlerart.VERBINDUNG_WEG, Fehlerart.ANMELDUNG, Fehlerart.FREIGABE, Fehlerart.NUR_SMB1, Fehlerart.PASSWORT_FEHLT)
