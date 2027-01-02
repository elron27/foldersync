package de.fotoabgleich.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import de.fotoabgleich.kern.Abgleich
import de.fotoabgleich.kern.Bericht
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.Filter
import de.fotoabgleich.kern.Filterart
import de.fotoabgleich.kern.Gedaechtnis
import de.fotoabgleich.kern.Konfliktregel
import de.fotoabgleich.kern.Meldung
import de.fotoabgleich.kern.Meldungsart
import de.fotoabgleich.kern.Paar
import de.fotoabgleich.kern.Richtung
import de.fotoabgleich.kern.Stand
import de.fotoabgleich.kern.Teilstand
import de.fotoabgleich.kern.Zeitplan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.util.UUID

data class Konto(val id: Long = 0, val adresse: String = "", val port: Int = 445, val freigabe: String = "", val benutzer: String = "") {
    val name get() = "$freigabe auf $adresse"
}

data class Ordnerpaar(
    val id: Long = 0,
    /** Steht auch in der Markerdatei auf dem NAS. */
    val kennung: String = UUID.randomUUID().toString(),
    val kontoId: Long = 0,
    /** Vollständiger Pfad auf dem Handy. */
    val handyOrdner: String = "",
    /** Pfad innerhalb der Freigabe, leer für die Freigabe selbst. */
    val nasOrdner: String = "",
    val filter: List<Filter> = emptyList(),
    val grosseVideosPruefen: Boolean = true,
    val bestaetigt: Boolean = false,
    val zeitplan: Zeitplan? = null,
    val nurBeimLaden: Boolean = false,
    /** Leer heißt: jedes WLAN ohne Volumenbegrenzung. */
    val wlans: Set<String> = emptySet(),
    /** Seit wann der Zeitplan in dieser Form gilt. */
    val zeitplanSeit: Long = 0,
    /** Ende des letzten Abgleichs, nach dem nichts offen war. */
    val zuletztVollstaendig: Long? = null,
    /** Beginn der letzten Prüfung aller Dateien. */
    val zuletztGeprueft: Long? = null,
    val richtung: Richtung = Richtung.ZUM_NAS,
    /** Gilt nur in beide Richtungen. */
    val konfliktregel: Konfliktregel = Konfliktregel.BEIDE_BEHALTEN,
    /** Löschungen auf die andere Seite übertragen. */
    val loeschen: Boolean = false,
) {
    val name get() = handyOrdner.substringAfterLast('/')
    fun fuerKern() = Paar(kennung, filter, grosseVideosPruefen, bestaetigt, richtung, konfliktregel, loeschen)
}

enum class Anlass(val text: String) { HAND("von Hand"), ZEITPLAN("automatisch") }

/** Ein Eintrag im Sync-Protokoll. [name] bleibt lesbar, auch wenn es das Ordnerpaar nicht mehr gibt. */
data class Lauf(val id: Long, val paarId: Long, val name: String, val anlass: Anlass, val bericht: Bericht, /** Android hat den Lauf beendet, nicht der Nutzer. */ val unterbrochen: Boolean)

/** Eine Datei, die auf dem NAS oder auf dem Handy angekommen ist. [pfad] gilt innerhalb des Ordnerpaars. */
data class Ankunft(val paarId: Long, val paarName: String, val pfad: String, val zumHandy: Boolean = false)

/** Die Datenbank der App. Tabellen mit paar_id verschwinden mit ihrem Ordnerpaar, Dateien bleiben davon unberührt. */
class Ablage(context: Context, name: String? = "fotoabgleich.db") : SQLiteOpenHelper(context, name, null, 3) {
    /** Zählt bei jeder Änderung hoch, die in der Oberfläche zu sehen ist. */
    val aenderung = MutableStateFlow(0)
    private fun geaendert() = aenderung.update { it + 1 }

    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true); db.enableWriteAheadLogging() }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE konto(id INTEGER PRIMARY KEY, adresse TEXT NOT NULL, port INTEGER NOT NULL, freigabe TEXT NOT NULL, benutzer TEXT NOT NULL, passwort BLOB NOT NULL)")
        db.execSQL(
            "CREATE TABLE paar(id INTEGER PRIMARY KEY, kennung TEXT NOT NULL UNIQUE, konto_id INTEGER NOT NULL REFERENCES konto(id) ON DELETE RESTRICT, handy TEXT NOT NULL, nas TEXT NOT NULL, " +
                "richtung TEXT NOT NULL DEFAULT 'zum-nas', filter TEXT NOT NULL, videos_pruefen INTEGER NOT NULL, bestaetigt INTEGER NOT NULL, zeitplan TEXT, nur_laden INTEGER NOT NULL, wlans TEXT NOT NULL, " +
                "zeitplan_seit INTEGER NOT NULL, vollstaendig INTEGER, geprueft INTEGER, marke TEXT, freigegeben INTEGER NOT NULL DEFAULT 0, gewarnt INTEGER NOT NULL DEFAULT 0, $KONFLIKT_SPALTE, ${LOESCHEN_SPALTEN.joinToString()})"
        )
        db.execSQL(
            "CREATE TABLE stand(paar_id INTEGER NOT NULL REFERENCES paar(id) ON DELETE CASCADE, pfad TEXT NOT NULL, handy_groesse INTEGER NOT NULL, handy_zeit INTEGER NOT NULL, nas_pfad TEXT NOT NULL, " +
                "nas_groesse INTEGER NOT NULL, nas_zeit INTEGER NOT NULL, sha TEXT NOT NULL, fehlt INTEGER NOT NULL, erneut INTEGER NOT NULL, handy_weg INTEGER NOT NULL, PRIMARY KEY(paar_id, pfad)) WITHOUT ROWID"
        )
        db.execSQL("CREATE TABLE teil(paar_id INTEGER NOT NULL REFERENCES paar(id) ON DELETE CASCADE, pfad TEXT NOT NULL, groesse INTEGER NOT NULL, zeit INTEGER NOT NULL, bestaetigt INTEGER NOT NULL, PRIMARY KEY(paar_id, pfad)) WITHOUT ROWID")
        db.execSQL("CREATE TABLE ersetzung(paar_id INTEGER NOT NULL REFERENCES paar(id) ON DELETE CASCADE, zeit INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX ersetzung_zeit ON ersetzung(paar_id, zeit)")
        LOESCHUNG.forEach(db::execSQL)
        db.execSQL("CREATE TABLE nachholen(paar_id INTEGER NOT NULL REFERENCES paar(id) ON DELETE CASCADE, pfad TEXT NOT NULL, PRIMARY KEY(paar_id, pfad)) WITHOUT ROWID")
        db.execSQL(
            "CREATE TABLE lauf(id INTEGER PRIMARY KEY, paar_id INTEGER NOT NULL, name TEXT NOT NULL, anlass TEXT NOT NULL, beginn INTEGER NOT NULL, voll INTEGER NOT NULL, ergebnis TEXT NOT NULL, dauer INTEGER NOT NULL, " +
                "pruefen INTEGER NOT NULL, uebertragen INTEGER NOT NULL, dateien INTEGER NOT NULL, bytes INTEGER NOT NULL, uebernommen INTEGER NOT NULL, geprueft INTEGER NOT NULL, fehlerart TEXT, text TEXT NOT NULL, " +
                "ersetzen_offen INTEGER NOT NULL, unterbrochen INTEGER NOT NULL, $GEHOLT_SPALTE, ${GELOESCHT_SPALTEN.joinToString()})"
        )
        db.execSQL("CREATE INDEX lauf_beginn ON lauf(paar_id, beginn)")
        db.execSQL("CREATE TABLE meldung(lauf_id INTEGER NOT NULL REFERENCES lauf(id) ON DELETE CASCADE, pfad TEXT NOT NULL, art TEXT NOT NULL, grund TEXT NOT NULL)")
        db.execSQL("CREATE INDEX meldung_lauf ON meldung(lauf_id)")
        db.execSQL("CREATE TABLE einstellung(name TEXT PRIMARY KEY, wert TEXT NOT NULL) WITHOUT ROWID")
    }
    /** Fassung 1 steckt in den Versionen 1.0 und 1.1 der App. Android ruft das innerhalb einer Transaktion: Es gelingt ganz oder gar nicht. */
    override fun onUpgrade(db: SQLiteDatabase, alt: Int, neu: Int) {
        if (alt < 2) {
            db.execSQL("ALTER TABLE paar ADD COLUMN $KONFLIKT_SPALTE")
            db.execSQL("ALTER TABLE lauf ADD COLUMN $GEHOLT_SPALTE")
        }
        // Fassung 3 kennt Löschungen. Bei vorhandenen Ordnerpaaren bleibt das ausgeschaltet.
        if (alt < 3) {
            LOESCHEN_SPALTEN.forEach { db.execSQL("ALTER TABLE paar ADD COLUMN $it") }
            GELOESCHT_SPALTEN.forEach { db.execSQL("ALTER TABLE lauf ADD COLUMN $it") }
            LOESCHUNG.forEach(db::execSQL)
        }
    }

    private fun <T> frage(sql: String, vararg werte: Any, zeile: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, werte.map { it.toString() }.toTypedArray()).use { c -> ArrayList<T>(c.count).also { while (c.moveToNext()) it += zeile(c) } }
    private fun Cursor.langOderNull(i: Int) = if (isNull(i)) null else getLong(i)
    private fun werte(vararg w: Pair<String, Any?>) = ContentValues(w.size).apply {
        for ((k, v) in w) when (v) {
            null -> putNull(k); is String -> put(k, v); is Long -> put(k, v); is Int -> put(k, v); is ByteArray -> put(k, v)
            is Boolean -> put(k, if (v) 1 else 0); else -> error("Typ von $k")
        }
    }

    // ---- Konten ----

    fun konten() = frage("SELECT id, adresse, port, freigabe, benutzer FROM konto ORDER BY id") { Konto(it.getLong(0), it.getString(1), it.getInt(2), it.getString(3), it.getString(4)) }
    fun konto(id: Long) = konten().firstOrNull { it.id == id }
    fun passwort(kontoId: Long): ByteArray? = frage("SELECT passwort FROM konto WHERE id=?", kontoId) { it.getBlob(0) }.firstOrNull()
    /** Ohne [passwort] bleibt das gespeicherte. */
    fun speichere(k: Konto, passwort: ByteArray?): Long {
        val w = werte("adresse" to k.adresse, "port" to k.port, "freigabe" to k.freigabe, "benutzer" to k.benutzer)
        if (passwort != null) w.put("passwort", passwort)
        val id = if (k.id == 0L) writableDatabase.insertOrThrow("konto", null, w) else k.id.also { writableDatabase.update("konto", w, "id=?", arrayOf("$it")) }
        return id.also { geaendert() }
    }
    /** false, solange ein Ordnerpaar das Konto benutzt. */
    fun loescheKonto(id: Long): Boolean {
        if (paare().any { it.kontoId == id }) return false
        writableDatabase.delete("konto", "id=?", arrayOf("$id")); geaendert()
        return true
    }

    // ---- Ordnerpaare ----

    fun paare() = frage("SELECT id, kennung, konto_id, handy, nas, filter, videos_pruefen, bestaetigt, zeitplan, nur_laden, wlans, zeitplan_seit, vollstaendig, geprueft, richtung, konflikt, loeschen FROM paar ORDER BY id") {
        Ordnerpaar(
            it.getLong(0), it.getString(1), it.getLong(2), it.getString(3), it.getString(4), filterAus(it.getString(5)), it.getInt(6) != 0, it.getInt(7) != 0, zeitplanAus(it.getString(8)),
            it.getInt(9) != 0, JSONArray(it.getString(10)).texte().toSet(), it.getLong(11), it.langOderNull(12), it.langOderNull(13),
            RICHTUNGEN.entries.first { r -> r.value == it.getString(14) }.key, Konfliktregel.valueOf(it.getString(15)), it.getInt(16) != 0,
        )
    }
    fun paar(id: Long) = paare().firstOrNull { it.id == id }

    /**
     * Speichert, was der Nutzer einstellt. Ein geänderter Ordner ist ein neues Ordnerpaar und wird hier abgelehnt.
     * Kommt eine Richtung dazu, muss der Nutzer erst wieder eine Vorschau bestätigen: Auf einmal könnten tausende Dateien unterwegs sein.
     */
    fun speichere(p: Ordnerpaar, jetzt: Long = System.currentTimeMillis()): Long {
        val alt = if (p.id == 0L) null else checkNotNull(paar(p.id))
        val w = werte(
            "filter" to filterText(p.filter), "videos_pruefen" to p.grosseVideosPruefen, "zeitplan" to zeitplanText(p.zeitplan), "nur_laden" to p.nurBeimLaden,
            "wlans" to JSONArray(p.wlans.toList()).toString(), "zeitplan_seit" to if (alt == null || alt.zeitplan != p.zeitplan) jetzt else alt.zeitplanSeit,
            "richtung" to RICHTUNGEN.getValue(p.richtung), "konflikt" to p.konfliktregel.name, "loeschen" to p.loeschen,
        )
        if (alt == null) {
            w.putAll(werte("kennung" to p.kennung, "konto_id" to p.kontoId, "handy" to p.handyOrdner, "nas" to p.nasOrdner, "bestaetigt" to false))
            return writableDatabase.insertOrThrow("paar", null, w).also { geaendert() }
        }
        check(alt.kontoId == p.kontoId && alt.handyOrdner == p.handyOrdner && alt.nasOrdner == p.nasOrdner) { "Ordner eines Ordnerpaars sind fest" }
        // Mit anderen Filtern oder in anderer Richtung stimmt nicht mehr, was ohne vollständige Prüfung als erledigt gilt.
        if (alt.filter != p.filter || alt.richtung != p.richtung) w.putNull("marke")
        // Was bis hier schon gelöscht wurde, war unter den alten Einstellungen gelöscht. Der nächste Abgleich hält das erst fest und löscht noch nichts.
        if (alt.loeschen != p.loeschen || alt.filter != p.filter || alt.richtung != p.richtung) w.put("loeschen_bereit", 0)
        // So lange kann im Papierkorb noch etwas liegen.
        if (alt.loeschen && !p.loeschen) w.put("korb_bis", jetzt + (Abgleich.PAPIERKORB_TAGE + 1) * 24 * 3_600_000L)
        if (brauchtVorschau(alt, p)) w.put("bestaetigt", 0)
        // Eine Erlaubnis zum Ersetzen galt für das, was der Nutzer damals gesehen hat.
        if (alt.richtung != p.richtung || alt.konfliktregel != p.konfliktregel) w.put("freigegeben", 0)
        writableDatabase.transaction { update("paar", w, "id=?", arrayOf("${p.id}")); if (w.containsKey("loeschen_bereit")) delete("loeschfrei", "paar_id=?", arrayOf("${p.id}")) }; geaendert()
        return p.id
    }
    private fun setze(paarId: Long, vararg w: Pair<String, Any?>) { writableDatabase.update("paar", werte(*w), "id=?", arrayOf("$paarId")); geaendert() }
    fun bestaetige(paarId: Long) = setze(paarId, "bestaetigt" to true)
    fun loeschePaar(id: Long) { writableDatabase.delete("paar", "id=?", arrayOf("$id")); geaendert() }
    fun fehlendeAmNas(paarId: Long) = frage("SELECT pfad, erneut FROM stand WHERE paar_id=? AND fehlt=1 AND handy_weg=0 ORDER BY pfad", paarId) { it.getString(0) to (it.getInt(1) != 0) }
    fun ladeErneut(paarId: Long, pfade: Collection<String>) {
        writableDatabase.transaction { pfade.forEach { update("stand", werte("erneut" to true), "paar_id=? AND pfad=?", arrayOf("$paarId", it)) } }
        geaendert()
    }
    /** Offene Löschungen ablehnen: Was jetzt fehlt, gilt dann als vor dem Einschalten gelöscht und bleibt auf der anderen Seite. */
    fun behalteGeloeschtes(paarId: Long) = setze(paarId, "loeschen_bereit" to false)
    /** Offene Löschungen erlauben, aber nur die, die dieser Lauf genannt hat. */
    fun erlaubeLoeschen(l: Lauf) { gedaechtnis(l.paarId).freigegebeneLoeschungen = lauf(l.id)?.bericht?.meldungen.orEmpty().filter { it.art == Meldungsart.LOESCHEN_WARTET }.map { it.pfad }.toSet(); geaendert() }
    /** Ob im Papierkorb dieses Ordnerpaars noch etwas liegen kann. */
    fun hatPapierkorb(paarId: Long, jetzt: Long) = frage("SELECT loeschen, korb_bis FROM paar WHERE id=?", paarId) { it.getInt(0) != 0 || it.getLong(1) > jetzt }.firstOrNull() == true
    fun gewarnt(paarId: Long): Long = frage("SELECT gewarnt FROM paar WHERE id=?", paarId) { it.getLong(0) }.firstOrNull() ?: 0
    fun merkeWarnung(paarId: Long, zeit: Long) = setze(paarId, "gewarnt" to zeit)

    // ---- Sync-Protokoll ----

    fun beginneLauf(p: Ordnerpaar, anlass: Anlass, voll: Boolean, beginn: Long): Long =
        writableDatabase.insertOrThrow("lauf", null, laufWerte(Bericht(beginn, voll, Ergebnis.LAEUFT), false).apply { putAll(werte("paar_id" to p.id, "name" to p.name, "anlass" to anlass.name)) }).also { geaendert() }

    /** Schreibt das Ergebnis und merkt am Ordnerpaar, wann zuletzt alles in Ordnung war. */
    fun beendeLauf(id: Long, paarId: Long, b: Bericht, unterbrochen: Boolean) {
        writableDatabase.transaction {
            update("lauf", laufWerte(b, unterbrochen), "id=?", arrayOf("$id"))
            // Der Bericht ist vollständig und ersetzt, was während des Laufs schon notiert wurde. Fehlendes steht in einer eigenen Liste am Ordnerpaar.
            delete("meldung", "lauf_id=?", arrayOf("$id"))
            schreibe(id, b.meldungen.filter { it.art != Meldungsart.FEHLT_AM_NAS })
            if (b.ergebnis == Ergebnis.ERFOLGREICH) update("paar", werte("vollstaendig" to b.beginn + b.dauerMs, "gewarnt" to 0), "id=?", arrayOf("$paarId"))
            if (b.vollstaendigGeprueft && b.ergebnis != Ergebnis.FEHLGESCHLAGEN && b.ergebnis != Ergebnis.ABGEBROCHEN) update("paar", werte("geprueft" to b.beginn), "id=?", arrayOf("$paarId"))
            delete("lauf", "beginn<? AND id<>?", arrayOf("${b.beginn - PROTOKOLL_MS}", "$id"))
        }
        geaendert()
    }
    private fun SQLiteDatabase.schreibe(laufId: Long, meldungen: List<Meldung>) = compileStatement("INSERT INTO meldung VALUES(?,?,?,?)").use { s ->
        for (m in meldungen) { s.bindLong(1, laufId); s.bindString(2, m.pfad); s.bindString(3, m.art.name); s.bindString(4, m.grund); s.executeInsert() }
    }
    /** Notiert während des Laufs, was schon angekommen ist. */
    fun merkeAngekommen(laufId: Long, neu: List<Meldung>, bytes: Long) = writableDatabase.transaction {
        schreibe(laufId, neu)
        execSQL("UPDATE lauf SET dateien=dateien+?, bytes=bytes+?, geholt=geholt+? WHERE id=?", arrayOf<Any>(neu.count { it.art != Meldungsart.HANDY_VERSCHOBEN }, bytes, neu.count { it.art.zumHandy }, laufId))
    }
    /** Die Dateien, die in diesen Läufen auf dem NAS oder auf dem Handy angekommen sind. */
    fun angekommen(laeufe: Collection<Lauf>): List<Ankunft> = laeufe.flatMap { l ->
        frage("SELECT pfad, art FROM meldung WHERE lauf_id=? AND art IN ('UEBERTRAGEN','ERSETZT','GEHOLT','HANDY_ERSETZT') ORDER BY rowid DESC", l.id) { Ankunft(l.paarId, l.name, it.getString(0), Meldungsart.valueOf(it.getString(1)).zumHandy) }
    }
    private fun laufWerte(b: Bericht, unterbrochen: Boolean) = werte(
        "beginn" to b.beginn, "voll" to b.vollstaendigGeprueft, "ergebnis" to b.ergebnis.name, "dauer" to b.dauerMs, "pruefen" to b.pruefenMs, "uebertragen" to b.uebertragenMs, "dateien" to b.dateien,
        "bytes" to b.bytes, "uebernommen" to b.uebernommen, "geprueft" to b.geprueft, "fehlerart" to b.fehlerart?.name, "text" to b.text, "ersetzen_offen" to b.ersetzenOffen, "unterbrochen" to unterbrochen, "geholt" to b.geholt,
        "geloescht" to b.geloescht, "loeschen_offen" to b.loeschenOffen,
    )

    /** Beim Start des Prozesses kann kein Lauf aktiv sein. Was noch so dasteht, wurde mitsamt der App beendet. */
    fun schliesseVerwaisteLaeufe() {
        val n = writableDatabase.update("lauf", werte("ergebnis" to Ergebnis.ABGEBROCHEN.name, "text" to TEXT_UNTERBROCHEN, "unterbrochen" to true), "ergebnis=?", arrayOf(Ergebnis.LAEUFT.name))
        if (n > 0) geaendert()
    }

    fun laeufe(paarId: Long? = null, hoechstens: Int = 200) = liesLaeufe(if (paarId == null) "" else "WHERE paar_id=$paarId", hoechstens)
    fun letzterLauf(paarId: Long, anlass: Anlass? = null) = liesLaeufe("WHERE paar_id=$paarId" + (anlass?.let { " AND anlass='${it.name}'" } ?: ""), 1).firstOrNull()
    fun lauf(id: Long): Lauf? = liesLaeufe("WHERE id=$id", 1).firstOrNull()?.let { l ->
        l.copy(bericht = l.bericht.copy(meldungen = frage("SELECT pfad, art, grund FROM meldung WHERE lauf_id=? ORDER BY art, pfad", id) { Meldung(it.getString(0), Meldungsart.valueOf(it.getString(1)), it.getString(2)) }))
    }
    fun startsNachZeitplan(paarId: Long, seit: Long) = frage("SELECT beginn FROM lauf WHERE paar_id=? AND anlass='ZEITPLAN' AND beginn>=?", paarId, seit) { it.getLong(0) }
    private fun liesLaeufe(wo: String, hoechstens: Int) = frage(
        "SELECT id, paar_id, name, anlass, beginn, voll, ergebnis, dauer, pruefen, uebertragen, dateien, bytes, uebernommen, geprueft, fehlerart, text, ersetzen_offen, unterbrochen, geholt, geloescht, loeschen_offen, (SELECT COUNT(*) FROM meldung WHERE lauf_id=lauf.id AND art='HANDY_VERSCHOBEN') FROM lauf $wo ORDER BY beginn DESC, id DESC LIMIT $hoechstens"
    ) {
        val b = Bericht(
            it.getLong(4), it.getInt(5) != 0, Ergebnis.valueOf(it.getString(6)), it.getLong(7), it.getLong(8), it.getLong(9), it.getInt(10), it.getLong(11), it.getInt(12), it.getInt(13),
            it.getString(14)?.let(Fehlerart::valueOf), it.getString(15), it.getInt(16), geholt = it.getInt(18), geloescht = it.getInt(19), loeschenOffen = it.getInt(20), verschoben = it.getInt(21),
        )
        Lauf(it.getLong(0), it.getLong(1), it.getString(2), Anlass.valueOf(it.getString(3)), b, it.getInt(17) != 0)
    }

    // ---- Einstellungen ----

    fun einstellung(name: String): String? = frage("SELECT wert FROM einstellung WHERE name=?", name) { it.getString(0) }.firstOrNull()
    /**
     * Die feste Farbnummer je Ordner eines Ordnerpaars. Ein neuer Ordner bekommt die Nummer, die in seinem Ordnerpaar am seltensten vorkommt, bei Gleichstand die insgesamt seltenste.
     * Das meldet keine Änderung, denn es gehört zum Lesen und würde es sonst von vorn beginnen lassen.
     */
    @Synchronized fun farbnummern(ordner: List<Pair<Long, String>>): Map<Pair<Long, String>, Int> {
        val alle = einstellung(ORDNERFARBEN)?.let { s -> org.json.JSONObject(s).let { j -> j.keys().asSequence().associateWith(j::getInt) } }.orEmpty().toMutableMap()
        val vorher = alle.size
        val ergebnis = ordner.associateWith { (paar, name) -> alle.getOrPut("$paar/$name") { (0 until ORDNERFARBEN_ANZAHL).minWith(compareBy({ n -> alle.count { it.value == n && it.key.startsWith("$paar/") } }, { n -> alle.values.count { it == n } })) } }
        if (alle.size > vorher) writableDatabase.replaceOrThrow("einstellung", null, werte("name" to ORDNERFARBEN, "wert" to org.json.JSONObject(alle.toMap()).toString()))
        return ergebnis
    }
    fun merkeEinstellung(name: String, wert: String) { writableDatabase.replaceOrThrow("einstellung", null, werte("name" to name, "wert" to wert)); geaendert() }

    fun gedaechtnis(paarId: Long): Gedaechtnis = PaarGedaechtnis(paarId)

    private inner class PaarGedaechtnis(private val paar: Long) : Gedaechtnis {
        private val einstellung = frage("SELECT filter, richtung, loeschen FROM paar WHERE id=?", paar) { Triple(it.getString(0), it.getString(1), it.getInt(2)) }.firstOrNull() ?: Triple("", "", 0)
        override fun staende() = frage("SELECT pfad, handy_groesse, handy_zeit, nas_pfad, nas_groesse, nas_zeit, sha, fehlt, erneut, handy_weg FROM stand WHERE paar_id=?", paar) {
            Stand(it.getString(0), it.getLong(1), it.getLong(2), it.getString(3), it.getLong(4), it.getLong(5), it.getString(6), it.getInt(7) != 0, it.getInt(8) != 0, it.getInt(9) != 0)
        }
        override fun merke(staende: Collection<Stand>) {
            if (staende.isEmpty()) return
            writableDatabase.transaction {
                compileStatement("INSERT OR REPLACE INTO stand VALUES(?,?,?,?,?,?,?,?,?,?,?)").use { s ->
                    for (x in staende) {
                        s.bindLong(1, paar); s.bindString(2, x.pfad); s.bindLong(3, x.handyGroesse); s.bindLong(4, x.handyZeit); s.bindString(5, x.nasPfad); s.bindLong(6, x.nasGroesse)
                        s.bindLong(7, x.nasZeit); s.bindString(8, x.sha); s.bindLong(9, x.fehltAmNas.zahl); s.bindLong(10, x.erneut.zahl); s.bindLong(11, x.handyWeg.zahl)
                        s.executeInsert()
                    }
                }
            }
        }
        private val Boolean.zahl get() = if (this) 1L else 0L
        override fun teile() = frage("SELECT pfad, groesse, zeit, bestaetigt FROM teil WHERE paar_id=?", paar) { Teilstand(it.getString(0), it.getLong(1), it.getLong(2), it.getLong(3)) }
        override fun merkeTeil(teil: Teilstand) { writableDatabase.replaceOrThrow("teil", null, werte("paar_id" to paar, "pfad" to teil.pfad, "groesse" to teil.groesse, "zeit" to teil.zeit, "bestaetigt" to teil.bestaetigt)) }
        override fun vergissTeil(pfad: String) { writableDatabase.delete("teil", "paar_id=? AND pfad=?", arrayOf("$paar", pfad)) }
        override fun ersetzungenSeit(zeit: Long) = frage("SELECT COUNT(*) FROM ersetzung WHERE paar_id=? AND zeit>=$zeit", paar) { it.getInt(0) }.first()
        override fun merkeErsetzung(zeit: Long) {
            writableDatabase.insertOrThrow("ersetzung", null, werte("paar_id" to paar, "zeit" to zeit))
            writableDatabase.delete("ersetzung", "paar_id=? AND zeit<${zeit - 7 * 24 * 3_600_000L}", arrayOf("$paar"))
        }
        override var freigegebeneErsetzungen: Int
            get() = frage("SELECT freigegeben FROM paar WHERE id=?", paar) { it.getInt(0) }.firstOrNull() ?: 0
            set(n) = setze(paar, "freigegeben" to n)
        override fun vergiss(pfade: Collection<String>) = writableDatabase.transaction { pfade.forEach { delete("stand", "paar_id=? AND pfad=?", arrayOf("$paar", it)) } }
        override fun loeschungenSeit(zeit: Long) = frage("SELECT COUNT(*) FROM loeschung WHERE paar_id=? AND zeit>=$zeit", paar) { it.getInt(0) }.first()
        override fun merkeLoeschung(zeit: Long) {
            writableDatabase.insertOrThrow("loeschung", null, werte("paar_id" to paar, "zeit" to zeit))
            writableDatabase.delete("loeschung", "paar_id=? AND zeit<${zeit - 7 * 24 * 3_600_000L}", arrayOf("$paar"))
        }
        override var freigegebeneLoeschungen: Set<String>
            get() = frage("SELECT pfad FROM loeschfrei WHERE paar_id=?", paar) { it.getString(0) }.toSet()
            set(pfade) = writableDatabase.transaction { delete("loeschfrei", "paar_id=?", arrayOf("$paar")); pfade.forEach { insertOrThrow("loeschfrei", null, werte("paar_id" to paar, "pfad" to it)) } }
        override var loeschenBereit: Boolean
            get() = frage("SELECT loeschen_bereit FROM paar WHERE id=?", paar) { it.getInt(0) != 0 }.firstOrNull() ?: false
            // Wie bei der Marke: Was unter anderen Einstellungen festgehalten wurde, gilt nicht mehr.
            set(b) { writableDatabase.update("paar", werte("loeschen_bereit" to b), "id=? AND filter=? AND richtung=? AND loeschen=${einstellung.third}", arrayOf("$paar", einstellung.first, einstellung.second)) }
        override var marke: String?
            get() = frage("SELECT marke FROM paar WHERE id=?", paar) { it.getString(0) }.firstOrNull()
            // Hat der Nutzer während des Laufs die Filter oder die Richtung geändert, gilt dessen Marke nicht mehr.
            set(m) { writableDatabase.update("paar", werte("marke" to m), "id=? AND filter=? AND richtung=?", arrayOf("$paar", einstellung.first, einstellung.second)) }
        override var nachholen: Set<String>
            get() = frage("SELECT pfad FROM nachholen WHERE paar_id=?", paar) { it.getString(0) }.toSet()
            set(pfade) = writableDatabase.transaction { delete("nachholen", "paar_id=?", arrayOf("$paar")); pfade.forEach { insertOrThrow("nachholen", null, werte("paar_id" to paar, "pfad" to it)) } }
    }

    companion object {
        private const val KONFLIKT_SPALTE = "konflikt TEXT NOT NULL DEFAULT 'BEIDE_BEHALTEN'"
        private const val GEHOLT_SPALTE = "geholt INTEGER NOT NULL DEFAULT 0"
        private val LOESCHEN_SPALTEN = listOf("loeschen INTEGER NOT NULL DEFAULT 0", "loeschen_bereit INTEGER NOT NULL DEFAULT 0", "korb_bis INTEGER NOT NULL DEFAULT 0")
        private val GELOESCHT_SPALTEN = listOf("geloescht INTEGER NOT NULL DEFAULT 0", "loeschen_offen INTEGER NOT NULL DEFAULT 0")
        private val LOESCHUNG = listOf("CREATE TABLE loeschung(paar_id INTEGER NOT NULL REFERENCES paar(id) ON DELETE CASCADE, zeit INTEGER NOT NULL)", "CREATE INDEX loeschung_zeit ON loeschung(paar_id, zeit)",
            "CREATE TABLE loeschfrei(paar_id INTEGER NOT NULL REFERENCES paar(id) ON DELETE CASCADE, pfad TEXT NOT NULL, PRIMARY KEY(paar_id, pfad)) WITHOUT ROWID")
        /** So stehen die Richtungen in der Datenbank. */
        private val RICHTUNGEN = mapOf(Richtung.ZUM_NAS to "zum-nas", Richtung.BEIDE to "beide", Richtung.ZUM_HANDY to "zum-handy")
        /** Ob nach dieser Änderung Dateien auf einem Weg unterwegs wären, den es vorher nicht gab. */
        fun brauchtVorschau(alt: Ordnerpaar, neu: Ordnerpaar) = neu.richtung.hoch && !alt.richtung.hoch || neu.richtung.runter && !alt.richtung.runter
        const val PROTOKOLL_MS = 90 * 24 * 3_600_000L
        const val TEXT_UNTERBROCHEN = "Android hat den Abgleich unterbrochen. Der nächste Abgleich macht dort weiter"

        private fun JSONArray.texte() = List(length()) { getString(it) }
        private fun filterText(f: List<Filter>) = JSONArray(f.map { JSONObject(mapOf("art" to it.art.name, "wert" to it.wert, "aus" to it.ausschliessen)) }).toString()
        private fun filterAus(s: String) = JSONArray(s).let { a -> List(a.length()) { a.getJSONObject(it) } }.map { Filter(Filterart.valueOf(it.getString("art")), it.getString("wert"), it.getBoolean("aus")) }
        private fun zeitplanText(z: Zeitplan?) = when (z) { null -> null; Zeitplan.BeimLaden -> "laden"; Zeitplan.Stuendlich -> "stuendlich"; is Zeitplan.Taeglich -> z.uhrzeit.toString() }
        private fun zeitplanAus(s: String?) = when (s) { null -> null; "laden" -> Zeitplan.BeimLaden; "stuendlich" -> Zeitplan.Stuendlich; else -> Zeitplan.Taeglich(LocalTime.parse(s)) }
    }
}

private const val ORDNERFARBEN = "ordnerfarben"
/** So viele Farben kennt die Oberfläche für Ordner. */
const val ORDNERFARBEN_ANZAHL = 12
