package de.fotoabgleich.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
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

/** Die Farben, die das Material-Schema nicht kennt. Jeder Zustand steht zusätzlich als Text da. */
@Immutable class Farben(
    val gesichert: Feldfarbe, val laeuft: Feldfarbe, /** Der Teil des gelben Felds, der schon geschafft ist. */ val geschafft: Color, val fehler: Feldfarbe,
    val akzent: Color, val akzentFeld: Color, val linie: Color, val streckeAus: Color, val warnung: Color,
)
private val HELLE_FARBEN = Farben(
    gesichert = Feldfarbe(Color(0xFF0D4A57), Color.White), laeuft = Feldfarbe(Color(0xFFFFD42E), Color(0xFF1C1700)), geschafft = Color(0xFFF2B90C), fehler = Feldfarbe(Color(0xFFB82A1C), Color.White),
    akzent = Color(0xFF0D4A57), akzentFeld = Color(0xFFDCECEF), linie = Color(0xFFD9DEDF), streckeAus = Color(0xFFC3CCCD), warnung = Color(0xFFB82A1C),
)
private val DUNKLE_FARBEN = Farben(
    gesichert = Feldfarbe(Color(0xFF0B3640), Color(0xFFE9F6F8)), laeuft = Feldfarbe(Color(0xFF4B3B00), Color(0xFFFFF0B8)), geschafft = Color(0xFF6E5700), fehler = Feldfarbe(Color(0xFF64170F), Color(0xFFFFE7E3)),
    akzent = Color(0xFF8FD0DE), akzentFeld = Color(0xFF173F49), linie = Color(0xFF2C3537), streckeAus = Color(0xFF45545A), warnung = Color(0xFFFF9A8C),
)
private val LocalFarben = staticCompositionLocalOf { HELLE_FARBEN }
val farben: Farben @Composable get() = LocalFarben.current

private val HELL = lightColorScheme(
    primary = Color(0xFF0D4A57), onPrimary = Color.White, primaryContainer = Color(0xFFDCECEF), onPrimaryContainer = Color(0xFF14181A),
    secondary = Color(0xFF566065), secondaryContainer = Color(0xFFDCECEF), onSecondaryContainer = Color(0xFF14181A),
    background = Color.White, onBackground = Color(0xFF14181A), surface = Color.White, onSurface = Color(0xFF14181A), onSurfaceVariant = Color(0xFF566065), surfaceVariant = Color(0xFFEEF1F2),
    surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFF4F6F6), surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE6EAEB), outline = Color(0xFF6C777B), outlineVariant = Color(0xFFD9DEDF),
    error = Color(0xFFB82A1C), onError = Color.White, errorContainer = Color(0xFFFBE6E3), onErrorContainer = Color(0xFF5E130B), surfaceTint = Color.Transparent,
)
private val DUNKEL = darkColorScheme(
    primary = Color(0xFF8FD0DE), onPrimary = Color(0xFF0B3640), primaryContainer = Color(0xFF173F49), onPrimaryContainer = Color(0xFFEEF2F2),
    secondary = Color(0xFFA3AFB2), secondaryContainer = Color(0xFF173F49), onSecondaryContainer = Color(0xFFEEF2F2),
    background = Color(0xFF101415), onBackground = Color(0xFFEEF2F2), surface = Color(0xFF101415), onSurface = Color(0xFFEEF2F2), onSurfaceVariant = Color(0xFFA3AFB2), surfaceVariant = Color(0xFF20282A),
    surfaceContainerLow = Color(0xFF161B1D), surfaceContainer = Color(0xFF1A2022), surfaceContainerHigh = Color(0xFF1E2527), surfaceContainerHighest = Color(0xFF2C3537), outline = Color(0xFF7F8D91), outlineVariant = Color(0xFF2C3537),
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
private val FORMEN = Shapes(RoundedCornerShape(4.dp), RoundedCornerShape(8.dp), RoundedCornerShape(8.dp), RoundedCornerShape(12.dp), RoundedCornerShape(12.dp))

@Composable fun Thema(inhalt: @Composable () -> Unit) {
    val dunkel = isSystemInDarkTheme()
    CompositionLocalProvider(LocalFarben provides if (dunkel) DUNKLE_FARBEN else HELLE_FARBEN) { MaterialTheme(if (dunkel) DUNKEL else HELL, FORMEN, TEXTE, inhalt) }
}

/** Auf schmalen Handys oder bei großer Schrift stehen Dinge untereinander statt nebeneinander. */
val eng: Boolean @Composable get() = LocalDensity.current.let { LocalWindowInfo.current.containerSize.width / it.density / it.fontScale < 375 }

/** Die wenigen Symbole der App, gezeichnet als Linien von 2 dp. */
enum class Symbol(pfad: String, staerke: Float = 2f) {
    ZURUECK("M15 5l-7 7 7 7"), WEITER("M9 5l7 7-7 7"), PFEIL("M4 12h15M13 6l6 6-6 6", 2.5f),
    EINSTELLUNGEN("M4 7h10M18 7h2M4 17h2M10 17h10M14 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M6 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0");

    val bild = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(pfad), stroke = SolidColor(Color.Black), strokeLineWidth = staerke, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
}
@Composable fun Zeichen(s: Symbol, beschreibung: String? = null, groesse: Dp = 20.dp, farbe: Color = androidx.compose.material3.LocalContentColor.current) = Icon(s.bild, beschreibung, Modifier.size(groesse), farbe)

enum class Streckenlage { WARTET, UNTERWEGS, AKTUELL, GESTOERT }

/**
 * Die Strecke zwischen Handy (links) und NAS (rechts). Die Pfeilspitzen nennen die Richtung, ein gefülltes Ende heißt: dort ist alles angekommen.
 * In beide Richtungen sagt [holt], welcher Weg gerade gemeint ist. Für Vorlesehilfen steht derselbe Inhalt im Text der Zeile.
 */
@Composable fun Strecke(lage: Streckenlage, anteil: Float = 0f, richtung: Richtung = Richtung.ZUM_NAS, holt: Boolean = !richtung.hoch) {
    val f = farben
    val grund = MaterialTheme.colorScheme.surface
    Canvas(Modifier.size(104.dp, 20.dp)) {
        val e = 1.dp.toPx()
        val mitte = 10 * e
        val aktuell = lage == Streckenlage.AKTUELL
        val beide = richtung == Richtung.BEIDE
        fun linie(von: Float, bis: Float, farbe: Color) { if (bis > von) drawLine(farbe, Offset(von * e, mitte), Offset(bis * e, mitte), 4 * e) }
        fun ende(x: Float, farbe: Color, voll: Boolean) { drawCircle(if (voll) farbe else grund, 8 * e, Offset(x * e, mitte)); drawCircle(farbe, 6 * e, Offset(x * e, mitte), style = Stroke(4 * e)) }
        fun spitze(x: Float, nachRechts: Boolean) { val (a, b) = if (nachRechts) x to x + 7 else x + 7 to x; drawPath(Path().apply { moveTo(a * e, 4 * e); lineTo(b * e, 10 * e); lineTo(a * e, 16 * e); close() }, f.akzent) }
        linie(10f, 94f, f.streckeAus)
        val weit = 84f * when (lage) { Streckenlage.WARTET -> 0f; Streckenlage.UNTERWEGS -> anteil.coerceIn(0f, 1f); Streckenlage.AKTUELL -> 1f; Streckenlage.GESTOERT -> 0.5f }
        if (holt) linie(94f - weit, 94f, f.akzent) else linie(10f, 10f + weit, f.akzent)
        // Das Ende, an dem die Dateien liegen, trägt die Farbe. Das andere bekommt sie, wenn dort alles angekommen ist.
        ende(10f, if (!holt || aktuell) f.akzent else f.streckeAus, aktuell && richtung.runter)
        ende(94f, if (holt || aktuell) f.akzent else f.streckeAus, aktuell && richtung.hoch)
        if (lage == Streckenlage.GESTOERT) {
            drawRect(grund, Offset(42 * e, 0f), androidx.compose.ui.geometry.Size(20 * e, 20 * e))
            drawLine(f.warnung, Offset(47 * e, 5 * e), Offset(57 * e, 15 * e), 3 * e, StrokeCap.Round); drawLine(f.warnung, Offset(57 * e, 5 * e), Offset(47 * e, 15 * e), 3 * e, StrokeCap.Round)
        } else if (beide) {
            drawRect(grund, Offset(35 * e, 0f), androidx.compose.ui.geometry.Size(34 * e, 20 * e))
            spitze(40f, false); spitze(57f, true)
        } else {
            drawRect(grund, Offset(44 * e, 0f), androidx.compose.ui.geometry.Size(16 * e, 20 * e))
            if (richtung.hoch) spitze(49f, true) else spitze(48f, false)
        }
    }
}

/** Für Sätze und Vorlesehilfen: "vom Handy zum NAS". */
fun Richtung.klein() = text.replaceFirstChar { it.lowercase() }
