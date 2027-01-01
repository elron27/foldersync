package de.fotoabgleich.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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

private val HELL = lightColorScheme(
    primary = Color(0xFF0B5D54), onPrimary = Color.White, primaryContainer = Color(0xFFD3E9E5), onPrimaryContainer = Color(0xFF06322D),
    secondary = Color(0xFF3F5552), secondaryContainer = Color(0xFFE1E9E7), onSecondaryContainer = Color(0xFF1B2927),
    background = Color.White, surface = Color.White, onSurface = Color(0xFF161D1C), onSurfaceVariant = Color(0xFF4A5654), surfaceVariant = Color(0xFFEDF1F0),
    surfaceContainer = Color(0xFFF1F4F3), surfaceContainerHigh = Color(0xFFEBEFEE), surfaceContainerHighest = Color(0xFFE4E9E8), outline = Color(0xFF6C7977), outlineVariant = Color(0xFFD3DAD8),
    error = Color(0xFFA5281B), errorContainer = Color(0xFFF9E1DD), onErrorContainer = Color(0xFF4A0F08),
)
private val DUNKEL = darkColorScheme(
    primary = Color(0xFF86CFC4), onPrimary = Color(0xFF00332D), primaryContainer = Color(0xFF164A43), onPrimaryContainer = Color(0xFFCDEBE6),
    secondary = Color(0xFFB4C9C5), secondaryContainer = Color(0xFF2B3836), onSecondaryContainer = Color(0xFFDCE6E4),
    background = Color(0xFF101413), surface = Color(0xFF101413), onSurface = Color(0xFFE3E8E7), onSurfaceVariant = Color(0xFFB2BEBB), surfaceVariant = Color(0xFF222928),
    surfaceContainer = Color(0xFF1A201F), surfaceContainerHigh = Color(0xFF232A29), surfaceContainerHighest = Color(0xFF2D3534), outline = Color(0xFF8A9795), outlineVariant = Color(0xFF38413F),
    error = Color(0xFFF2A79C), errorContainer = Color(0xFF56211A), onErrorContainer = Color(0xFFFADCD7),
)

@Composable fun Oberflaeche(app: FotoApp, weg: Weg) {
    MaterialTheme(if (isSystemInDarkTheme()) DUNKEL else HELL) {
        Surface(Modifier.fillMaxSize()) {
            BackHandler(weg.tiefe > 1) { weg.zurueck() }
            when (val s = weg.hier) {
                Seite.Start -> StartSeite(app, weg)
                is Seite.Paar -> PaarSeite(app, weg, s.id)
                is Seite.Vorschau -> VorschauSeite(app, weg, s.id)
                is Seite.PaarBearbeiten -> PaarBearbeitenSeite(app, weg, s.id)
                is Seite.FehltAmNas -> FehltSeite(app, weg, s.id)
                is Seite.KontoBearbeiten -> KontoSeite(app, weg, s.id)
                is Seite.Protokoll -> ProtokollSeite(app, weg, s.paarId)
                is Seite.LaufDetail -> LaufSeite(app, weg, s.id)
                Seite.Einstellungen -> EinstellungenSeite(app, weg)
                Seite.Hintergrund -> HintergrundSeite(app, weg)
                Seite.Lizenzen -> LizenzenSeite(weg)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Rahmen(titel: String, weg: Weg?, aktionen: @Composable () -> Unit = {}, unten: (@Composable () -> Unit)? = null, inhalt: LazyListScope.() -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(titel, Modifier.semantics { heading() }) }, navigationIcon = { if (weg != null) TextButton({ weg.zurueck() }) { Text("Zurück") } }, actions = { aktionen() }) },
        bottomBar = { if (unten != null) Surface(tonalElevation = 0.dp) { Column { HorizontalDivider(); Box(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp, 12.dp)) { unten() } } } },
    ) { rand ->
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = rand.calculateBottomPadding() + 24.dp, top = rand.calculateTopPadding()), content = inhalt)
    }
}
fun LazyListScope.abschnitt(titel: String) = item {
    Text(titel, Modifier.padding(16.dp, 24.dp, 16.dp, 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable fun Absatz(text: String, farbe: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(text, Modifier.padding(16.dp, 4.dp), style = MaterialTheme.typography.bodyMedium, color = farbe)
@Composable fun Fehlertext(text: String) = Absatz(text, MaterialTheme.colorScheme.error)

/** Eine Zeile in einer Liste: Titel, Erklärung und rechts ein Wert. */
@Composable fun Zeile(titel: String, text: String? = null, rechts: String? = null, tippen: (() -> Unit)? = null, farbe: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Column {
        Row(
            (if (tippen != null) Modifier.clickable(role = Role.Button, onClick = tippen) else Modifier).fillMaxWidth().heightIn(min = 56.dp).padding(16.dp, 10.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(titel, style = MaterialTheme.typography.bodyLarge)
                if (!text.isNullOrEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, color = farbe)
            }
            if (rechts != null) Text(rechts, Modifier.widthIn(max = 200.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable fun Schalter(titel: String, text: String?, an: Boolean, aendere: (Boolean) -> Unit) {
    Row(Modifier.clickable(role = Role.Switch) { aendere(!an) }.fillMaxWidth().heightIn(min = 56.dp).padding(16.dp, 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.bodyLarge)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(an, null)
    }
}

@Composable fun Feld(titel: String, wert: String, hilfe: String? = null, art: KeyboardType = KeyboardType.Text, geheim: Boolean = false, fehler: Boolean = false, aendere: (String) -> Unit) = OutlinedTextField(
    wert, aendere, Modifier.fillMaxWidth().padding(16.dp, 6.dp), label = { Text(titel) }, supportingText = hilfe?.let { { Text(it) } }, singleLine = true, isError = fehler,
    visualTransformation = if (geheim) PasswordVisualTransformation() else VisualTransformation.None,
    keyboardOptions = KeyboardOptions(keyboardType = if (geheim) KeyboardType.Password else art, autoCorrectEnabled = false),
)

/** Ein Hinweis, der eine Handlung braucht. Erkennbar am Text, nicht nur an der Farbe. */
@Composable fun Hinweis(text: String, knopf: String, tippen: () -> Unit, weiterer: Pair<String, () -> Unit>? = null) {
    Surface(Modifier.fillMaxWidth().clickable(onClick = tippen), color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Column(Modifier.padding(16.dp, 12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                OutlinedButton(tippen) { Text(knopf, color = MaterialTheme.colorScheme.onErrorContainer) }
                if (weiterer != null) TextButton(weiterer.second) { Text(weiterer.first, color = MaterialTheme.colorScheme.onErrorContainer) }
            }
        }
    }
    HorizontalDivider()
}

@Composable fun Knoepfe(inhalt: @Composable () -> Unit) = androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(4.dp)) { inhalt() }
@Composable fun Hauptknopf(text: String, an: Boolean = true, tippen: () -> Unit) = Button(tippen, enabled = an) { Text(text) }
@Composable fun Nebenknopf(text: String, an: Boolean = true, tippen: () -> Unit) = OutlinedButton(tippen, enabled = an) { Text(text) }

@Composable fun Frage(titel: String, text: String, ja: String, tu: () -> Unit, schliesse: () -> Unit, mehr: (@Composable ColumnScope.() -> Unit)? = null) = AlertDialog(
    onDismissRequest = schliesse, title = { Text(titel) }, text = { Column { Text(text); mehr?.invoke(this) } },
    confirmButton = { TextButton({ schliesse(); tu() }) { Text(ja) } }, dismissButton = { TextButton(schliesse) { Text("Abbrechen") } },
)
