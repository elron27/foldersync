package de.fotoabgleich.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import de.fotoabgleich.app.FotoApp
import de.fotoabgleich.app.zahl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Alle Ansichten der App. */
sealed interface Seite {
    data object Start : Seite
    data class Paar(val id: Long) : Seite
    data class Vorschau(val id: Long) : Seite
    data class PaarBearbeiten(val id: Long?) : Seite
    data class FehltAmNas(val id: Long) : Seite
    data class Papierkorb(val id: Long) : Seite
    data class KontoBearbeiten(val id: Long?) : Seite
    data class Protokoll(val paarId: Long?) : Seite
    data class LaufDetail(val id: Long) : Seite
    data object Einstellungen : Seite
    data object Hintergrund : Seite
    data object Lizenzen : Seite
}

/** Der Weg durch die App. Zurück führt immer eine Ansicht zurück, von der ersten aus der App hinaus. */
class Weg {
    private val stapel = mutableStateListOf<Seite>(Seite.Start)
    val hier get() = stapel.last()
    val tiefe get() = stapel.size
    var besuch by mutableIntStateOf(0); private set
    fun zu(s: Seite) { stapel += s }
    fun zurueck() { if (stapel.size > 1) stapel.removeAt(stapel.size - 1) }
    fun ersetze(s: Seite) { stapel[stapel.size - 1] = s }
    fun neu(s: Seite) { while (stapel.size > 1) stapel.removeAt(stapel.size - 1); stapel += s }
    fun zumStart() { while (stapel.size > 1) stapel.removeAt(stapel.size - 1) }
    /** Nach der Rückkehr aus den Android-Einstellungen können Rechte anders sein. */
    fun wiederDa() { besuch++ }
}

@Composable fun Oberflaeche(app: FotoApp, weg: Weg) {
    Thema {
        Surface(Modifier.fillMaxSize()) {
            BackHandler(weg.tiefe > 1) { weg.zurueck() }
            when (val s = weg.hier) {
                Seite.Start -> StartSeite(app, weg)
                is Seite.Paar -> PaarSeite(app, weg, s.id)
                is Seite.Vorschau -> VorschauSeite(app, weg, s.id)
                is Seite.PaarBearbeiten -> PaarBearbeitenSeite(app, weg, s.id)
                is Seite.FehltAmNas -> FehltSeite(app, weg, s.id)
                is Seite.Papierkorb -> PapierkorbSeite(app, weg, s.id)
                is Seite.KontoBearbeiten -> KontoSeite(app, weg, s.id)
                is Seite.Protokoll -> ProtokollSeite(app, weg, s.paarId)
                is Seite.LaufDetail -> LaufSeite(app, weg, s.id)
                Seite.Einstellungen -> EinstellungenSeite(app, weg)
                Seite.Hintergrund -> HintergrundSeite(app, weg)
                Seite.Lizenzen -> LizenzenSeite(app, weg)
            }
        }
    }
}

/** Liest im Hintergrund aus der Datenbank und liest neu, sobald sich dort etwas ändert. */
@Composable fun <T> FotoApp.lade(vararg schluessel: Any?, lies: (FotoApp) -> T): State<T?> {
    val aenderung by ablage.aenderung.collectAsState()
    return produceState<T?>(null, aenderung, *schluessel) { value = withContext(Dispatchers.IO) { lies(this@lade) } }
}

/** Eine Aufgabe im Hintergrund mit Anzeige von "läuft" und Fehlertext. */
class Aktion(private val scope: CoroutineScope) {
    var laeuft by mutableStateOf(false); private set
    var fehler by mutableStateOf<String?>(null)
    fun <T> starte(tu: () -> T, beiFehler: (Exception) -> Boolean = { false }, danach: (T) -> Unit) {
        if (laeuft) return
        laeuft = true; fehler = null
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { tu() }
                laeuft = false; danach(r)
            } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
                laeuft = false
                if (!beiFehler(x)) fehler = x.message ?: x.javaClass.simpleName
            }
        }
    }
}
@Composable fun rememberAktion(): Aktion { val s = rememberCoroutineScope(); return remember { Aktion(s) } }

/** Abstand des Inhalts vom Rand. Flächen mit Zeilen ragen etwas darüber hinaus. */
val RAND = 24.dp
private val FLAECHENRAND = 16.dp
/** Die runden Ecken unten am Farbfeld. */
val FELDFORM = RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp)

/**
 * Eine Seite mit Farbfeld oben, Liste und einem festen Bereich unten. Die Kopfzeile bleibt beim Rollen stehen, [kopf] trägt die Aussage der Seite und rollt mit.
 * Die Farbe des Felds wiederholt nur, was der Text sagt.
 */
@Composable fun Rahmen(
    titel: String, weg: Weg?, aktionen: @Composable () -> Unit = {}, unten: (@Composable () -> Unit)? = null, zurueck: (() -> Unit)? = weg?.let { { it.zurueck() } },
    feld: Feldfarbe = farben.ruhig, kopf: (@Composable ColumnScope.() -> Unit)? = null, inhalt: LazyListScope.() -> Unit,
) {
    Statusleiste(hell = feld === farben.laeuft && !isSystemInDarkTheme())
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))) {
        CompositionLocalProvider(LocalContentColor provides feld.schrift) {
            Row(
                Modifier.fillMaxWidth().clip(if (kopf == null) FELDFORM else RectangleShape).background(feld.grund).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .heightIn(min = 56.dp).padding(start = if (zurueck == null) RAND else 12.dp, end = 12.dp),
                Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
            ) {
                if (zurueck != null) IconButton(zurueck) { Zeichen(Symbol.ZURUECK, "Zurück", 24.dp) }
                Text(titel, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                aktionen()
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (kopf != null) item { Feldkopf(feld, kopf) }
            item { Spacer(Modifier.height(if (kopf == null) 20.dp else 16.dp)) }
            inhalt()
        }
        if (unten != null) Column(Modifier.fillMaxWidth().padding(FLAECHENRAND, 12.dp, FLAECHENRAND, 20.dp), Arrangement.spacedBy(12.dp)) { unten() }
    }
}
@Composable private fun Feldkopf(feld: Feldfarbe, inhalt: @Composable ColumnScope.() -> Unit) = CompositionLocalProvider(LocalContentColor provides feld.schrift) {
    Column(Modifier.fillMaxWidth().clip(FELDFORM).background(feld.grund).padding(RAND, 4.dp, RAND, 24.dp), content = inhalt)
}
/** Die leisere Schrift auf einem Farbfeld. Nur das ruhige hat eine eigene. */
@Composable fun leiseAuf(feld: Feldfarbe) = if (feld === farben.ruhig) farben.leise else feld.schrift

/** Ein Knopf aus Text in der Kopfzeile. */
@Composable fun Kopfknopf(text: String, an: Boolean = true, tippen: () -> Unit) = TextButton(tippen, enabled = an, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current, disabledContentColor = LocalContentColor.current.copy(alpha = 0.5f))) { Text(text, style = MaterialTheme.typography.titleSmall) }

/** Helle Statusleiste heißt dunkle Symbole. */
@Composable fun Statusleiste(hell: Boolean) {
    val fenster = LocalActivity.current?.window ?: return
    SideEffect { WindowCompat.getInsetsController(fenster, fenster.decorView).isAppearanceLightStatusBars = hell }
}

fun LazyListScope.abschnitt(titel: String) = item { Zwischentitel(titel) }
@Composable fun Zwischentitel(titel: String) = Text(titel, Modifier.padding(RAND, 16.dp, RAND, 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)

/** Die große Aussage einer Seite im Farbfeld, darunter eine ruhige Zeile. */
/** Ordnernamen wie Fotos-Wanderung brechen Androids Texte sonst mitten im Wort um statt nach dem Trennzeichen. */
fun umbrechbar(text: String) = text.replace(Regex("(?<=[\\p{L}\\p{N}][-_])(?=[\\p{L}\\p{N}])"), "\u200B")

@Composable fun Aussage(titel: String, text: String? = null, feld: Feldfarbe = farben.ruhig) {
    Text(umbrechbar(titel), Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
    if (!text.isNullOrEmpty()) Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = leiseAuf(feld))
}
@Composable fun Trenner() = HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = farben.linie)

/** Zusammengehörige Zeilen auf einer gemeinsamen Fläche. Die Zeilen entstehen einzeln, damit auch lange Listen flüssig rollen. */
class Gruppe { internal val zeilen = mutableListOf<@Composable () -> Unit>(); fun zeile(inhalt: @Composable () -> Unit) { zeilen += inhalt } }
fun LazyListScope.gruppe(bau: Gruppe.() -> Unit) { val z = Gruppe().apply(bau).zeilen; gruppe(z) { it() } }
fun <T> LazyListScope.gruppe(liste: List<T>, schluessel: ((T) -> Any)? = null, zeile: @Composable (T) -> Unit) {
    itemsIndexed(liste, schluessel?.let { s -> { _, t -> s(t) } }) { i, t -> Flaeche(i == 0, i == liste.lastIndex) { zeile(t) } }
    if (liste.isNotEmpty()) item { Spacer(Modifier.height(12.dp)) }
}
@Composable private fun Flaeche(erste: Boolean, letzte: Boolean, inhalt: @Composable () -> Unit) {
    val oben = if (erste) 14.dp else 0.dp; val unten = if (letzte) 14.dp else 0.dp
    Column(Modifier.padding(horizontal = FLAECHENRAND).fillMaxWidth().clip(RoundedCornerShape(oben, oben, unten, unten)).background(farben.flaeche)) { if (!erste) Trenner(); inhalt() }
}

@Composable fun Absatz(text: String, farbe: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(text, Modifier.padding(RAND, 4.dp), style = MaterialTheme.typography.bodyMedium, color = farbe)
@Composable fun Fehlertext(text: String) = Absatz(text, MaterialTheme.colorScheme.error)

/** Eine Zeile in einer [gruppe]: Titel, Erklärung und rechts ein Wert. Ein Winkel zeigt, dass sie sich antippen lässt. */
@Composable fun Zeile(titel: String, text: String? = null, rechts: String? = null, tippen: (() -> Unit)? = null, farbe: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Row(
    (if (tippen != null) Modifier.clickable(role = Role.Button, onClick = tippen) else Modifier).fillMaxWidth().heightIn(min = 58.dp).padding(16.dp, 9.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(titel, style = MaterialTheme.typography.titleMedium)
        if (!text.isNullOrEmpty()) Text(text, style = MaterialTheme.typography.labelMedium, color = farbe)
    }
    if (rechts != null) Text(rechts, Modifier.widthIn(max = 180.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
    if (tippen != null) Zeichen(Symbol.WEITER, farbe = farben.akzent)
}
/** Eine Zeile, die beim Antippen zeigt, was dahintersteckt. */
@Composable fun Klappzeile(namen: () -> List<String>, zeile: @Composable () -> Unit) {
    var offen by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.clickable(onClickLabel = if (offen) "Namen ausblenden" else "Namen zeigen", role = Role.Button) { offen = !offen }.semantics { stateDescription = if (offen) "Namen sichtbar" else "zugeklappt" }.fillMaxWidth()) {
        zeile()
        if (offen) Text(namen().let { (it.take(NAMEN) + listOfNotNull((it.size - NAMEN).takeIf { n -> n > 0 }?.let { n -> "und ${zahl(n)} weitere" })).joinToString("\n") }, Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
private const val NAMEN = 200
/** Ein Verweis auf eine andere Ansicht. */
@Composable fun Verweis(text: String, symbol: Symbol = Symbol.WEITER, tippen: () -> Unit) =
    Row(Modifier.clickable(role = Role.Button, onClick = tippen).fillMaxWidth().heightIn(min = 52.dp).padding(16.dp, 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = farben.akzent); Zeichen(symbol, farbe = farben.akzent)
    }

/** Ein kurzes Wort auf getöntem Grund, in der Farbe des Ordners. */
@Composable fun Schild(text: String, schrift: Color, grund: Color = farben.schild) = Text(
    text, Modifier.clip(RoundedCornerShape(8.dp)).background(grund).padding(9.dp, 4.dp), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = schrift, textAlign = TextAlign.Center,
)

/** Die Ordner vieler Zeilen und ihre Farben. Ein Ordner behält seine Farbe auf allen Seiten und über jeden Neustart. */
@Composable fun rememberOrdnerfarben(app: FotoApp, ordner: List<Pair<Long, String>>): (Long, String) -> Color {
    val nummern by app.lade(ordner) { it.ablage.farbnummern(ordner) }
    val f = farben
    return { paar, name -> nummern?.get(paar to name)?.let { f.ordner[it % f.ordner.size] } ?: f.akzent }
}

/** Farbe und Name des Ordners links, Strecke in der Mitte, Stand rechts. Bei wenig Platz stehen Strecke und Stand untereinander. */
@Composable fun Streckenzeile(name: String, unter: String?, farbe: Color, modifier: Modifier = Modifier, strecke: @Composable () -> Unit, stand: @Composable () -> Unit) =
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(16.dp, 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Spacer(Modifier.size(8.dp, 36.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
        Column(Modifier.weight(1f)) {
            Text(umbrechbar(name), style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (!unter.isNullOrEmpty()) Text(unter, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (eng) Column(Modifier.widthIn(min = STRECKE, max = 180.dp), Arrangement.spacedBy(4.dp), Alignment.End) { strecke(); stand() }
        else { strecke(); Box(Modifier.width(STAND), Alignment.CenterEnd) { stand() } }
    }
val STAND = 110.dp

@Composable fun Schalter(titel: String, text: String?, an: Boolean, aendere: (Boolean) -> Unit) {
    Row(Modifier.toggleable(an, role = Role.Switch, onValueChange = aendere).fillMaxWidth().heightIn(min = 56.dp).padding(16.dp, 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.titleMedium)
            if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(an, null)
    }
}

/** Eine von mehreren Möglichkeiten in einer [gruppe]. Die gewählte ist getönt und trägt den Punkt. */
@Composable fun Wahl(titel: String, text: String?, an: Boolean, waehle: () -> Unit) =
    Row(
        Modifier.background(if (an) farben.schild else Color.Transparent).selectable(an, role = Role.RadioButton, onClick = waehle).fillMaxWidth().heightIn(min = 60.dp).padding(16.dp, 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        RadioButton(an, null)
        Column { Text(titel, style = MaterialTheme.typography.titleMedium); if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }

@Composable fun Feld(titel: String, wert: String, hilfe: String? = null, art: KeyboardType = KeyboardType.Text, geheim: Boolean = false, fehler: Boolean = false, aendere: (String) -> Unit) = OutlinedTextField(
    wert, aendere, Modifier.fillMaxWidth().padding(RAND, 6.dp), label = { Text(titel) }, supportingText = hilfe?.let { { Text(it) } }, singleLine = true, isError = fehler, shape = RoundedCornerShape(14.dp),
    colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = farben.flaeche, focusedContainerColor = farben.flaeche, errorContainerColor = farben.flaeche),
    visualTransformation = if (geheim) PasswordVisualTransformation() else VisualTransformation.None,
    keyboardOptions = KeyboardOptions(keyboardType = if (geheim) KeyboardType.Password else art, autoCorrectEnabled = false),
)

/** Ein Hinweis, der eine Handlung braucht. Erkennbar am Text, nicht nur an der Farbe. */
@Composable fun Hinweis(text: String, knopf: String, tippen: () -> Unit, weiterer: Pair<String, () -> Unit>? = null, oben: Dp = 0.dp) {
    Surface(Modifier.fillMaxWidth().padding(FLAECHENRAND, oben, FLAECHENRAND, 12.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = tippen), RoundedCornerShape(14.dp), MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer) {
        Column(Modifier.padding(16.dp, 14.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                OutlinedButton(tippen, border = BorderStroke(2.dp, MaterialTheme.colorScheme.onErrorContainer), shape = RoundedCornerShape(14.dp)) { Text(knopf, color = MaterialTheme.colorScheme.onErrorContainer) }
                if (weiterer != null) TextButton(weiterer.second) { Text(weiterer.first, color = MaterialTheme.colorScheme.onErrorContainer) }
            }
        }
    }
}

@Composable fun Knoepfe(inhalt: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(FLAECHENRAND, 6.dp), Arrangement.spacedBy(12.dp)) { inhalt() }
@Composable fun Hauptknopf(text: String, an: Boolean = true, farbe: Feldfarbe = farben.knopf, tippen: () -> Unit) =
    Button(tippen, Modifier.fillMaxWidth().heightIn(min = 56.dp), an, RoundedCornerShape(14.dp), ButtonDefaults.buttonColors(farbe.grund, farbe.schrift)) { Text(text, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
@Composable fun Nebenknopf(text: String, an: Boolean = true, tippen: () -> Unit) =
    OutlinedButton(tippen, Modifier.fillMaxWidth().heightIn(min = 52.dp), an, RoundedCornerShape(14.dp), ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface), border = BorderStroke(2.dp, if (an) MaterialTheme.colorScheme.onSurface else farben.linie)) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }

@Composable fun Frage(titel: String, text: String, ja: String, tu: () -> Unit, schliesse: () -> Unit, mehr: (@Composable ColumnScope.() -> Unit)? = null) = AlertDialog(
    onDismissRequest = schliesse, title = { Text(titel) }, text = { Column { Text(text); mehr?.invoke(this) } },
    confirmButton = { TextButton({ schliesse(); tu() }) { Text(ja) } }, dismissButton = { TextButton(schliesse) { Text("Abbrechen") } },
)
