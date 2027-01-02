package de.fotoabgleich.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import de.fotoabgleich.kern.Richtung
import de.fotoabgleich.app.R

/** Ein Farbfeld samt Schrift darauf. */
@Immutable class Feldfarbe(val grund: Color, val schrift: Color)

/**
 * Die Farben, die das Material-Schema nicht kennt. Der Grund ist ruhig, denn Farbe gehört den Ordnern: Jeder hat seine eigene, siehe [ordnerfarbe].
 * Nur zwei Farben haben eine feste Bedeutung, Gelb heißt „läuft“ und Rot „gestört“. Jeder Zustand steht zusätzlich als Text da.
 */
@Immutable class Farben(
    /** Das Farbfeld oben auf jeder Seite und die ruhigere Schrift darauf. */
    val ruhig: Feldfarbe, val leise: Color, val laeuft: Feldfarbe, /** Der Teil des gelben Felds, der schon geschafft ist. */ val geschafft: Color, val fehler: Feldfarbe,
    val akzent: Color, /** Der Grund kurzer Schilder und der gewählten Zeile. */ val schild: Color, val knopf: Feldfarbe,
    /** Die Fläche, auf der zusammengehörige Zeilen liegen. */
    val flaeche: Color, val linie: Color, val streckeAus: Color, val warnung: Color, val ordner: List<Color>,
)
private val HELLE_FARBEN = Farben(
    ruhig = Feldfarbe(Color(0xFF16282E), Color.White), leise = Color(0xFFCBD6D9), laeuft = Feldfarbe(Color(0xFFFFD42E), Color(0xFF1C1700)), geschafft = Color(0xFFF2B90C), fehler = Feldfarbe(Color(0xFFB82A1C), Color.White),
    akzent = Color(0xFF16282E), schild = Color(0xFFE6EAEB), knopf = Feldfarbe(Color(0xFF16282E), Color.White),
    flaeche = Color.White, linie = Color(0xFFDFE3E4), streckeAus = Color(0xFFC9CFD1), warnung = Color(0xFFB82A1C),
    ordner = listOf(0xFF1A6E44, 0xFFB3326B, 0xFF0F6C9C, 0xFF9F4806, 0xFF6B46B8, 0xFF516D0E, 0xFF8F2F96, 0xFF0B6B6B, 0xFF7A5230, 0xFF3B55B5, 0xFF4A6072, 0xFF6F5600).map(::Color),
)
private val DUNKLE_FARBEN = Farben(
    ruhig = Feldfarbe(Color(0xFF203840), Color(0xFFF3F8F9)), leise = Color(0xFFBCCACE), laeuft = Feldfarbe(Color(0xFF4B3B00), Color(0xFFFFF0B8)), geschafft = Color(0xFF6E5700), fehler = Feldfarbe(Color(0xFF64170F), Color(0xFFFFE7E3)),
    akzent = Color(0xFFEEF1F2), schild = Color(0xFF2B3336), knopf = Feldfarbe(Color(0xFFEEF1F2), Color(0xFF16282E)),
    flaeche = Color(0xFF1A1F21), linie = Color(0xFF2D3538), streckeAus = Color(0xFF485256), warnung = Color(0xFFFF9A8C),
    ordner = listOf(0xFF6FD3A0, 0xFFF59ABF, 0xFF7CC8EF, 0xFFF8B26A, 0xFFC3ADF7, 0xFFB9D866, 0xFFE6A0EA, 0xFF6FD6D0, 0xFFD9B591, 0xFFA5B8FB, 0xFFA9BFCF, 0xFFD6C25A).map(::Color),
)
private val LocalFarben = staticCompositionLocalOf { HELLE_FARBEN }
val farben: Farben @Composable get() = LocalFarben.current

private val HELL = lightColorScheme(
    primary = Color(0xFF16282E), onPrimary = Color.White, primaryContainer = Color(0xFFE6EAEB), onPrimaryContainer = Color(0xFF16191B),
    secondary = Color(0xFF555D61), secondaryContainer = Color(0xFFE6EAEB), onSecondaryContainer = Color(0xFF16191B),
    background = Color(0xFFF5F6F6), onBackground = Color(0xFF16191B), surface = Color(0xFFF5F6F6), onSurface = Color(0xFF16191B), onSurfaceVariant = Color(0xFF555D61), surfaceVariant = Color(0xFFE9ECEC),
    surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE0E4E5), outline = Color(0xFF6A7377), outlineVariant = Color(0xFFDFE3E4),
    error = Color(0xFFB82A1C), onError = Color.White, errorContainer = Color(0xFFFBE0DC), onErrorContainer = Color(0xFF5E130B), surfaceTint = Color.Transparent,
)
private val DUNKEL = darkColorScheme(
    primary = Color(0xFFEEF1F2), onPrimary = Color(0xFF16282E), primaryContainer = Color(0xFF2B3336), onPrimaryContainer = Color(0xFFEEF1F2),
    secondary = Color(0xFFA7B0B3), secondaryContainer = Color(0xFF2B3336), onSecondaryContainer = Color(0xFFEEF1F2),
    background = Color(0xFF101314), onBackground = Color(0xFFEEF1F2), surface = Color(0xFF101314), onSurface = Color(0xFFEEF1F2), onSurfaceVariant = Color(0xFFA7B0B3), surfaceVariant = Color(0xFF20272A),
    surfaceContainerLow = Color(0xFF1A1F21), surfaceContainer = Color(0xFF1A1F21), surfaceContainerHigh = Color(0xFF1F2528), surfaceContainerHighest = Color(0xFF2D3538), outline = Color(0xFF808A8E), outlineVariant = Color(0xFF2D3538),
    error = Color(0xFFFF9A8C), onError = Color(0xFF64170F), errorContainer = Color(0xFF45170F), onErrorContainer = Color(0xFFFFE7E3), surfaceTint = Color.Transparent,
)

@OptIn(ExperimentalTextApi::class)
private fun schnitt(staerke: FontWeight) = Font(R.font.schibsted_grotesk, staerke, variationSettings = FontVariation.Settings(FontVariation.weight(staerke.weight)))
private val SCHRIFT = FontFamily(schnitt(FontWeight.Normal), schnitt(FontWeight.Medium), schnitt(FontWeight.Bold), schnitt(FontWeight.ExtraBold))
private fun stil(groesse: Int, hoehe: Double, staerke: FontWeight = FontWeight.Normal, eng: Boolean = false) =
    TextStyle(fontFamily = SCHRIFT, fontSize = groesse.sp, lineHeight = hoehe.em, fontWeight = staerke, letterSpacing = if (eng) (-0.02).em else 0.sp)
private val TEXTE = Typography(
    displayLarge = stil(60, 1.0, FontWeight.ExtraBold, true), displayMedium = stil(40, 1.04, FontWeight.ExtraBold, true), displaySmall = stil(34, 1.08, FontWeight.ExtraBold, true),
    headlineLarge = stil(34, 1.08, FontWeight.ExtraBold, true), headlineMedium = stil(29, 1.2, FontWeight.Medium), headlineSmall = stil(24, 1.2, FontWeight.ExtraBold, true),
    titleLarge = stil(18, 1.3, FontWeight.Bold), titleMedium = stil(17, 1.25, FontWeight.Bold), titleSmall = stil(15, 1.3, FontWeight.Bold),
    bodyLarge = stil(17, 1.4), bodyMedium = stil(16, 1.4), bodySmall = stil(14, 1.3),
    labelLarge = stil(16, 1.25, FontWeight.Bold), labelMedium = stil(15, 1.3), labelSmall = stil(14, 1.3),
)
private val FORMEN = Shapes(RoundedCornerShape(4.dp), RoundedCornerShape(8.dp), RoundedCornerShape(14.dp), RoundedCornerShape(14.dp), RoundedCornerShape(20.dp))

@Composable fun Thema(inhalt: @Composable () -> Unit) {
    val dunkel = isSystemInDarkTheme()
    CompositionLocalProvider(LocalFarben provides if (dunkel) DUNKLE_FARBEN else HELLE_FARBEN) { MaterialTheme(if (dunkel) DUNKEL else HELL, FORMEN, TEXTE, inhalt) }
}

/** Auf schmalen Handys oder bei großer Schrift stehen Dinge untereinander statt nebeneinander. */
val eng: Boolean @Composable get() = LocalDensity.current.let { LocalWindowInfo.current.containerSize.width / it.density / it.fontScale < 375 }

/** Die wenigen Symbole der App, gezeichnet als Linien von 2 dp. */
enum class Symbol(pfad: String, staerke: Float = 2f, breite: Float = 24f) {
    ZURUECK("M15 5l-7 7 7 7"), WEITER("M9 5l7 7-7 7"), PFEIL("M4 12h15M13 6l6 6-6 6", 2.5f),
    HIN("M4 12h32M29 5l7 7-7 7", 3f, 40f), HER("M36 12h-32M11 5l-7 7 7 7", 3f, 40f), HIN_UND_HER("M4 7h32M30 1.5l6 5.5-6 5.5M36 17h-32M10 11.5l-6 5.5 6 5.5", 3f, 40f),
    EINSTELLUNGEN("M4 7h10M18 7h2M4 17h2M10 17h10M14 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M6 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0");

    val bild = ImageVector.Builder(name, breite.dp, 24.dp, breite, 24f).addPath(addPathNodes(pfad), stroke = SolidColor(Color.Black), strokeLineWidth = staerke, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
}
@Composable fun Zeichen(s: Symbol, beschreibung: String? = null, groesse: Dp = 20.dp, farbe: Color = androidx.compose.material3.LocalContentColor.current) = Icon(s.bild, beschreibung, Modifier.size(groesse), farbe)

enum class Streckenlage { WARTET, UNTERWEGS, AKTUELL, GESTOERT }

/**
 * Die Strecke zwischen Handy (links) und NAS (rechts). Die Pfeilspitzen nennen die Richtung, ein gefülltes Ende heißt: dort ist alles angekommen.
 * [holt] sagt in beide Richtungen, welcher Weg gemeint ist, null meint beide. Für Vorlesehilfen steht derselbe Inhalt im Text der Zeile.
 */
@Composable fun Strecke(
    lage: Streckenlage, anteil: Float = 0f, richtung: Richtung = Richtung.ZUM_NAS, holt: Boolean? = !richtung.hoch, modifier: Modifier = Modifier.width(STRECKE), stark: Float = 1f,
    farbe: Color = farben.akzent, aus: Color = farben.streckeAus, warnung: Color = farben.warnung,
) = Canvas(modifier.height(20.dp * stark)) {
    val e = stark.dp.toPx(); val mitte = 10 * e; val w = size.width; val m = w / 2
    val aktuell = lage == Streckenlage.AKTUELL; val gestoert = lage == Streckenlage.GESTOERT; val beide = richtung == Richtung.BEIDE
    val beideWege = beide && (aktuell || holt == null)
    val luecke = (if (beide && !gestoert) 14 else 10) * e
    fun strich(von: Float, bis: Float, f: Color) { if (bis > von) drawLine(f, Offset(von, mitte), Offset(bis, mitte), 4 * e) }
    fun linie(von: Float, bis: Float, f: Color) { strich(von, minOf(bis, m - luecke), f); strich(maxOf(von, m + luecke), bis, f) }
    fun ende(x: Float, f: Color, voll: Boolean) { if (voll) drawCircle(f, 8 * e, Offset(x, mitte)) else drawCircle(f, 6 * e, Offset(x, mitte), style = Stroke(4 * e)) }
    fun spitze(x: Float, nachRechts: Boolean, f: Color) { val (a, b) = if (nachRechts) x to x + 7 * e else x + 7 * e to x; drawPath(Path().apply { moveTo(a, 4 * e); lineTo(b, 10 * e); lineTo(a, 16 * e); close() }, f) }
    val links = 17 * e; val rechts = w - 17 * e
    linie(links, rechts, aus)
    val weit = (rechts - links) * when (lage) { Streckenlage.WARTET -> 0f; Streckenlage.UNTERWEGS -> anteil.coerceIn(0f, 1f); Streckenlage.AKTUELL -> 1f; Streckenlage.GESTOERT -> 0.5f }
    val runter = holt == true
    when { beideWege -> linie(links, rechts, farbe); runter -> linie(rechts - weit, rechts, farbe); else -> linie(links, links + weit, farbe) }
    // Das Ende, an dem die Dateien liegen, trägt seine Farbe. Das andere bekommt sie, wenn dort alles angekommen ist.
    ende(10 * e, if (!runter || aktuell) farbe else aus, aktuell && richtung.runter)
    ende(w - 10 * e, if (runter || aktuell || beideWege) farbe else aus, aktuell && richtung.hoch)
    if (gestoert) {
        drawLine(warnung, Offset(m - 5 * e, 5 * e), Offset(m + 5 * e, 15 * e), 3 * e, StrokeCap.Round); drawLine(warnung, Offset(m + 5 * e, 5 * e), Offset(m - 5 * e, 15 * e), 3 * e, StrokeCap.Round)
    } else if (beide) { spitze(m - 11 * e, false, if (beideWege || runter) farbe else aus); spitze(m + 4 * e, true, if (beideWege || !runter) farbe else aus) }
    else if (richtung.hoch) spitze(m - 3 * e, true, farbe) else spitze(m - 4 * e, false, farbe)
}
/** Breite der Strecke in einer Liste. Sie ist fest, damit die Strecken untereinander stehen. */
val STRECKE = 80.dp

/** Für Sätze und Vorlesehilfen: "vom Handy zum NAS". */
fun Richtung.klein() = text.replaceFirstChar { it.lowercase() }
