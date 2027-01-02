package de.fotoabgleich.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.fotoabgleich.app.FotoApp
import de.fotoabgleich.app.Geloeschtes
import de.fotoabgleich.app.Lauf
import de.fotoabgleich.app.Ordnerpaar
import de.fotoabgleich.app.dateien
import de.fotoabgleich.app.gross
import de.fotoabgleich.app.tagText
import de.fotoabgleich.kern.Abgleich
import de.fotoabgleich.kern.Fehler
import de.fotoabgleich.kern.Richtung

/** Alles in der Oberfläche, was mit dem Übertragen von Löschungen zu tun hat. */

fun loeschenText(p: Ordnerpaar) = if (!p.loeschen) "Werden nicht übertragen" else when (p.richtung) {
    Richtung.ZUM_NAS -> "Auf dem Handy Gelöschtes kommt auf dem NAS in den Papierkorb"
    Richtung.ZUM_HANDY -> "Auf dem NAS Gelöschtes kommt auf dem Handy in den Papierkorb"
    Richtung.BEIDE -> "Auf einer Seite Gelöschtes kommt auf der anderen in den Papierkorb"
}

fun LazyListScope.loeschenSchalter(p: Ordnerpaar, aendere: (Boolean) -> Unit) {
    gruppe { zeile { Schalter("Löschungen übertragen", loeschenText(p.copy(loeschen = true)) + ". Dort ist es nach ${Abgleich.PAPIERKORB_TAGE} Tagen endgültig weg.", p.loeschen, aendere) } }
    if (p.loeschen) item {
        if (p.richtung.hoch) Absatz("Achtung: Löschst du Fotos auf dem Handy, nur um Platz zu schaffen, verschwinden sie auch vom NAS. Dasselbe gilt, wenn du sie aus diesem Ordner herausnimmst.", MaterialTheme.colorScheme.onSurface)
        Absatz("Was bis zum nächsten Abgleich schon gelöscht ist, bleibt auf der anderen Seite. Bei ungewöhnlich vielen Löschungen fragt die App erst nach.")
    } else item { Absatz("Ausgeschaltet löscht die App nichts, weder hier noch dort.") }
}

/** Die Nachfrage, wenn ungewöhnlich viel gelöscht wurde. */
fun LazyListScope.loeschenOffen(app: FotoApp, weg: Weg, p: Ordnerpaar, letzter: Lauf?, laeuft: Boolean, start: Starter) {
    val n = letzter?.bericht?.loeschenOffen ?: 0
    if (n > 0 && p.loeschen && !laeuft) item {
        val aktion = rememberAktion()
        var frage by remember { mutableStateOf(false) }
        val wer = if (n == 1) "1 Datei wurde" else "${dateien(n)} wurden"
        aktion.fehler?.let { Fehlertext(it) }
        Hinweis("$wer auf einer Seite gelöscht. Das sind ungewöhnlich viele, oder ein Ordner wäre danach leer. Auf der anderen Seite ist noch alles da.", "Entscheiden", { frage = true }, "Dateien ansehen" to { weg.zu(Seite.LaufDetail(letzter!!.id)) })
        if (frage) Entscheidung(n, { frage = false }, { aktion.starte({ app.ablage.erlaubeLoeschen(letzter!!) }) { start(listOf(p.id)) } }) { aktion.starte({ app.ablage.behalteGeloeschtes(p.id) }) { start(listOf(p.id)) } }
    }
}
@Composable private fun Entscheidung(n: Int, schliesse: () -> Unit, loesche: () -> Unit, behalte: () -> Unit) = Frage(
    "${dateien(n)} auch auf der anderen Seite löschen?", "Sie kommen dort in den Papierkorb und lassen sich ${Abgleich.PAPIERKORB_TAGE} Tage lang zurückholen. Beim Behalten fragt die App für diese Dateien nicht noch einmal.", "Löschen", loesche, schliesse,
) { androidx.compose.foundation.layout.Spacer(Modifier.padding(6.dp)); Nebenknopf("Behalten") { schliesse(); behalte() } }

@Composable fun PapierkorbSeite(app: FotoApp, weg: Weg, id: Long) {
    var paar by remember { mutableStateOf<Ordnerpaar?>(null) }
    var inhalt by remember { mutableStateOf<List<Geloeschtes>?>(null) }
    var nasFehler by remember { mutableStateOf<String?>(null) }
    var alle by remember { mutableStateOf(false) }
    val laden = rememberAktion()
    val holen = rememberAktion()
    fun lade() = laden.starte({
        val p = app.ablage.paar(id) ?: return@starte null
        val nas = try { app.laeufer.papierkorb(p, false) to null } catch (x: Fehler) { emptyList<Geloeschtes>() to x.message }
        Triple(p, app.laeufer.papierkorb(p, true) + nas.first, nas.second)
    }) { it?.let { (p, i, f) -> paar = p; inhalt = i; nasFehler = f } }
    // Auch nach einem Fehler neu laden: Ein Teil kann schon zurück sein.
    fun hole(was: List<Geloeschtes>) { val p = paar ?: return; holen.starte({ app.laeufer.holeZurueck(p, was) }, { lade(); false }) { lade() } }
    LaunchedEffect(id) { lade() }
    val da = inhalt
    Rahmen("Papierkorb", weg, unten = if (da.isNullOrEmpty()) null else { { Nebenknopf("Alle zurückholen", !holen.laeuft && !laden.laeuft) { alle = true } } }, kopf = {
        Aussage(
            if (da == null) "Was wurde gelöscht?" else if (da.isNotEmpty()) "${dateien(da.size)} im Papierkorb." else if (nasFehler != null) "Auf dem Handy ist er leer." else "Der Papierkorb ist leer.",
            if (da.isNullOrEmpty()) null else "Antippen legt eine Datei an ihren alten Platz zurück." + if (paar?.richtung == Richtung.BEIDE) " Beim nächsten Abgleich kommt sie auch wieder auf die andere Seite." else "",
        )
    }) {
        if (laden.laeuft || holen.laeuft) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(RAND, 16.dp)) }
        (holen.fehler ?: laden.fehler)?.let { item { Fehlertext(it) } }
        nasFehler?.let { item { Fehlertext("Den Papierkorb auf dem NAS kann die App gerade nicht zeigen. $it."); Knoepfe { Nebenknopf("Noch einmal versuchen") { lade() } } } }
        for ((amHandy, titel) in listOf(false to "Auf dem NAS", true to "Auf dem Handy")) {
            val hier = da.orEmpty().filter { it.amHandy == amHandy }
            if (hier.isEmpty()) continue
            abschnitt(titel)
            gruppe(hier, { "$amHandy${it.pfad}" }) { g -> Zeile(g.name, frist(g.am, app.laeufer.uhr()), "Zurückholen", tippen = { hole(listOf(g)) }) }
        }
    }
    if (alle) Frage("Alle zurückholen?", "${dateien(da?.size ?: 0)} ${if (da?.size == 1) "kommt" else "kommen"} an den alten Platz zurück.", "Zurückholen", { hole(da.orEmpty()) }, { alle = false })
}
private fun frist(am: Long, jetzt: Long): String {
    val rest = Abgleich.PAPIERKORB_TAGE - ((jetzt - am) / (24 * 3_600_000L)).toInt()
    return gross(tagText(am, jetzt)) + " gelöscht, " + when { rest <= 0 -> "wird beim nächsten Abgleich endgültig gelöscht"; rest == 1 -> "noch 1 Tag"; else -> "noch $rest Tage" }
}
