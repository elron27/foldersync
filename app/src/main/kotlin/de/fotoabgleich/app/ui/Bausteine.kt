package de.fotoabgleich.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.fotoabgleich.app.FotoApp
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

/** Abstand des Inhalts vom Rand. */
val RAND = 24.dp

/** Eine Seite mit Kopfzeile, Liste und einem festen Bereich unten. */
@Composable fun Rahmen(titel: String, weg: Weg?, aktionen: @Composable () -> Unit = {}, unten: (@Composable () -> Unit)? = null, zurueck: (() -> Unit)? = weg?.let { { it.zurueck() } }, inhalt: LazyListScope.() -> Unit) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = if (zurueck == null) RAND else 12.dp, end = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            if (zurueck != null) IconButton(zurueck) { Zeichen(Symbol.ZURUECK, "Zurück", 24.dp) }
            Text(titel, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            aktionen()
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), content = inhalt)
        if (unten != null) Column(Modifier.fillMaxWidth().padding(RAND, 12.dp, RAND, 24.dp), Arrangement.spacedBy(12.dp)) { unten() }
    }
}
fun LazyListScope.abschnitt(titel: String) = item {
    Text(titel, Modifier.padding(RAND, 28.dp, RAND, 8.dp).semantics { heading() }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Die große Aussage einer Seite, darunter eine ruhige Zeile. */
@Composable fun Aussage(titel: String, text: String? = null) = Column(Modifier.padding(RAND, 8.dp, RAND, 12.dp), Arrangement.spacedBy(10.dp)) {
    Text(titel, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
    if (!text.isNullOrEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable fun Trenner() = HorizontalDivider(Modifier.padding(horizontal = RAND), color = farben.linie)

@Composable fun Absatz(text: String, farbe: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(text, Modifier.padding(RAND, 4.dp), style = MaterialTheme.typography.bodyMedium, color = farbe)
@Composable fun Fehlertext(text: String) = Absatz(text, MaterialTheme.colorScheme.error)

/** Eine Zeile in einer Liste: Titel, Erklärung und rechts ein Wert. Ein Winkel zeigt, dass sie sich antippen lässt. */
@Composable fun Zeile(titel: String, text: String? = null, rechts: String? = null, tippen: (() -> Unit)? = null, farbe: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Column {
        Trenner()
        Row(
            (if (tippen != null) Modifier.clickable(role = Role.Button, onClick = tippen) else Modifier).fillMaxWidth().heightIn(min = 58.dp).padding(RAND, 9.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(titel, style = MaterialTheme.typography.titleMedium)
                if (!text.isNullOrEmpty()) Text(text, style = MaterialTheme.typography.labelMedium, color = farbe)
            }
            if (rechts != null) Text(rechts, Modifier.widthIn(max = 180.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
            if (tippen != null) Zeichen(Symbol.WEITER)
        }
    }
}
/** Ein Verweis auf eine andere Ansicht. */
@Composable fun Verweis(text: String, symbol: Symbol = Symbol.WEITER, tippen: () -> Unit) {
    Trenner()
    Row(Modifier.clickable(role = Role.Button, onClick = tippen).fillMaxWidth().heightIn(min = 48.dp).padding(RAND, 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = farben.akzent); Zeichen(symbol, farbe = farben.akzent)
    }
}

@Composable fun Schalter(titel: String, text: String?, an: Boolean, aendere: (Boolean) -> Unit) {
    Row(Modifier.toggleable(an, role = Role.Switch, onValueChange = aendere).fillMaxWidth().heightIn(min = 56.dp).padding(RAND, 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.titleMedium)
            if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(an, null)
    }
}

/** Eine von mehreren Möglichkeiten. Die gewählte ist gefüllt und trägt den Punkt. */
@Composable fun Wahl(titel: String, text: String?, an: Boolean, waehle: () -> Unit) =
    Row(
        Modifier.padding(horizontal = 10.dp).clip(RoundedCornerShape(8.dp)).background(if (an) farben.akzentFeld else Color.Transparent).selectable(an, role = Role.RadioButton, onClick = waehle)
            .fillMaxWidth().heightIn(min = 56.dp).padding(14.dp, 6.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        RadioButton(an, null)
        Column { Text(titel, style = MaterialTheme.typography.titleMedium); if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }

@Composable fun Feld(titel: String, wert: String, hilfe: String? = null, art: KeyboardType = KeyboardType.Text, geheim: Boolean = false, fehler: Boolean = false, aendere: (String) -> Unit) = OutlinedTextField(
    wert, aendere, Modifier.fillMaxWidth().padding(RAND, 6.dp), label = { Text(titel) }, supportingText = hilfe?.let { { Text(it) } }, singleLine = true, isError = fehler,
    visualTransformation = if (geheim) PasswordVisualTransformation() else VisualTransformation.None,
    keyboardOptions = KeyboardOptions(keyboardType = if (geheim) KeyboardType.Password else art, autoCorrectEnabled = false),
)

/** Ein Hinweis, der eine Handlung braucht. Erkennbar am Text, nicht nur an der Farbe. */
@Composable fun Hinweis(text: String, knopf: String, tippen: () -> Unit, weiterer: Pair<String, () -> Unit>? = null) {
    Surface(Modifier.fillMaxWidth().padding(RAND, 8.dp).clickable(onClick = tippen), RoundedCornerShape(8.dp), MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer) {
        Column(Modifier.padding(16.dp, 14.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                OutlinedButton(tippen, border = BorderStroke(2.dp, MaterialTheme.colorScheme.onErrorContainer), shape = RoundedCornerShape(8.dp)) { Text(knopf, color = MaterialTheme.colorScheme.onErrorContainer) }
                if (weiterer != null) TextButton(weiterer.second) { Text(weiterer.first, color = MaterialTheme.colorScheme.onErrorContainer) }
            }
        }
    }
}

@Composable fun Knoepfe(inhalt: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(RAND, 10.dp), Arrangement.spacedBy(12.dp)) { inhalt() }
@Composable fun Hauptknopf(text: String, an: Boolean = true, farbe: Feldfarbe = farben.gesichert, tippen: () -> Unit) =
    Button(tippen, Modifier.fillMaxWidth().heightIn(min = 56.dp), an, RoundedCornerShape(8.dp), ButtonDefaults.buttonColors(farbe.grund, farbe.schrift)) { Text(text, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
@Composable fun Nebenknopf(text: String, an: Boolean = true, tippen: () -> Unit) =
    OutlinedButton(tippen, Modifier.fillMaxWidth().heightIn(min = 52.dp), an, RoundedCornerShape(8.dp), ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface), border = BorderStroke(2.dp, if (an) MaterialTheme.colorScheme.onSurface else farben.linie)) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }

@Composable fun Frage(titel: String, text: String, ja: String, tu: () -> Unit, schliesse: () -> Unit, mehr: (@Composable ColumnScope.() -> Unit)? = null) = AlertDialog(
    onDismissRequest = schliesse, title = { Text(titel) }, text = { Column { Text(text); mehr?.invoke(this) } },
    confirmButton = { TextButton({ schliesse(); tu() }) { Text(ja) } }, dismissButton = { TextButton(schliesse) { Text("Abbrechen") } },
)
