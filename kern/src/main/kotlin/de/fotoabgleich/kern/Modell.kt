package de.fotoabgleich.kern

/** Der zuletzt bestätigte Stand einer Datei, je Seite getrennt. [sha] ist die SHA-256 des Inhalts. */
data class Stand(
    val pfad: String,
    val handyGroesse: Long, val handyZeit: Long,
    val nasPfad: String, val nasGroesse: Long, val nasZeit: Long,
    val sha: String,
    /** Wurde bei der letzten Prüfung auf dem NAS nicht mehr gefunden. */
    val fehltAmNas: Boolean = false,
    /** Der Nutzer will die Datei erneut hochladen. */
    val erneut: Boolean = false,
    /** Wurde auf dem Handy gelöscht. Taucht der Name mit anderem Inhalt wieder auf, ist es eine andere Datei. */
    val handyWeg: Boolean = false,
)

/** Eine angefangene große Übertragung. Bis [bestaetigt] ist alles am Ziel angekommen. */
data class Teilstand(val pfad: String, val groesse: Long, val zeit: Long, val bestaetigt: Long)

/** Dauerhafter Speicher für ein Ordnerpaar. Jeder Aufruf ist sofort dauerhaft und darf aus mehreren Threads kommen. */
interface Gedaechtnis {
    fun staende(): List<Stand>
    fun merke(staende: Collection<Stand>)
    fun teile(): List<Teilstand>
    fun merkeTeil(teil: Teilstand)
    fun vergissTeil(pfad: String)
    fun ersetzungenSeit(zeit: Long): Int
    fun merkeErsetzung(zeit: Long)
    /** Ausdrücklich erlaubte Ersetzungen, die noch nicht verbraucht sind. */
    var freigegebeneErsetzungen: Int
    /** Stand der Quelle beim letzten Lauf, siehe [Quelle.marke]. */
    var marke: String?
    /** Dateien, die der letzte Lauf nicht geschafft hat und die der nächste ohne vollständige Prüfung nachholt. */
    var nachholen: Set<String>
}

data class Paar(
    /** Kennung in der Markerdatei. */
    val kennung: String,
    val filter: List<Filter> = emptyList(),
    /** Große Videos nach dem Übertragen vom NAS zurücklesen. Fotos werden immer geprüft. */
    val grosseVideosPruefen: Boolean = true,
    /** Der Nutzer hat die Vorschau des ersten Abgleichs bestätigt. */
    val bestaetigt: Boolean = true,
)

data class Takt(
    val verbindungen: Int = 4,
    val vorausKlein: Int = 4,
    val vorausGross: Int = 8,
    /** Ab dieser Größe wird einzeln über eine Verbindung übertragen und nach einem Abbruch fortgesetzt. */
    val grossAb: Long = 64L * 1024 * 1024,
    val fortsetzBlock: Long = 16L * 1024 * 1024,
    /** So lange muss eine Datei unverändert sein, bevor sie übertragen wird. */
    val ruhezeitMs: Long = 10_000,
    /** Pausen vor neuen Verbindungsversuchen nach einem Abriss. */
    val wiederverbinden: List<Long> = listOf(1_000, 4_000),
    /** Bei mehr Kandidaten ist eine vollständige Prüfung schneller. */
    val hoechstensEinzeln: Int = 2_000,
)

enum class Meldungsart(/** Verhindert das Ergebnis "erfolgreich". */ val offen: Boolean) {
    UEBERTRAGEN(false), ERSETZT(false),
    UEBERSPRUNGEN(true), FEHLER(true), BELEGT(true),
    /** Auf dem NAS gelöscht oder verschoben. */
    FEHLT_AM_NAS(false),
    AM_NAS_GEAENDERT(false),
}

data class Meldung(val pfad: String, val art: Meldungsart, val grund: String = "")

enum class Ergebnis(val text: String) {
    LAEUFT("läuft"),
    ERFOLGREICH("erfolgreich"),
    UNVOLLSTAENDIG("nicht alle Dateien übertragen"),
    FEHLGESCHLAGEN("fehlgeschlagen"),
    ABGEBROCHEN("abgebrochen"),
    VORSCHAU_OFFEN("wartet auf Bestätigung der Vorschau"),
    ERSETZEN_OFFEN("wartet auf Bestätigung zum Ersetzen"),
}

/** Das Sync-Protokoll eines Laufs. */
data class Bericht(
    val beginn: Long,
    val vollstaendigGeprueft: Boolean,
    val ergebnis: Ergebnis,
    val dauerMs: Long = 0,
    val pruefenMs: Long = 0,
    val uebertragenMs: Long = 0,
    val dateien: Int = 0,
    val bytes: Long = 0,
    /** Beim Prüfen als schon vorhanden erkannt und übernommen. */
    val uebernommen: Int = 0,
    val geprueft: Int = 0,
    val fehlerart: Fehlerart? = null,
    val text: String = "",
    /** Zahl der Ersetzungen, für die eine Bestätigung fehlt. */
    val ersetzenOffen: Int = 0,
    val meldungen: List<Meldung> = emptyList(),
) {
    /** Datenmenge geteilt durch die Dauer des Übertragens samt Prüfung der Kopie. null ohne Übertragung. */
    val mbProSekunde: Double? get() = if (dateien == 0 || bytes == 0L) null else bytes / 1e6 / (maxOf(uebertragenMs, 1) / 1e3)
}

data class Vorschau(
    val uebertragen: List<Eintrag>, val uebernehmen: List<String>, val auslassen: List<Meldung>, val gefiltert: Int,
) {
    val bytes get() = uebertragen.sumOf { it.groesse }
}

enum class Phase { VERBINDEN, PRUEFEN, UEBERTRAGEN }

data class Fortschritt(
    val phase: Phase, val fertig: Int = 0, val gesamt: Int = 0, val bytes: Long = 0, val bytesGesamt: Long = 0, val datei: String = "", val dateiGroesse: Long = 0,
    /** Gemessen über die letzten Sekunden. null, solange es dafür zu früh ist. */
    val bytesProSekunde: Double? = null,
    /** Die Ordner, in denen dieser Lauf etwas überträgt. */
    val ordner: List<Ordnerstand> = emptyList(),
) {
    val offen get() = gesamt - fertig
    val restMs: Long? get() = bytesProSekunde?.takeIf { it > 0 }?.let { ((bytesGesamt - bytes).coerceAtLeast(0) / it * 1000).toLong() }
}

/** Zahlen zu einem Ordner der obersten Ebene eines Ordnerpaars. [name] ist leer für Dateien, die in keinem Unterordner liegen. */
data class Ordnerstand(val name: String, val gesamt: Int, val offen: Int) {
    val fertig get() = gesamt - offen
}

/** Schätzt die aktuelle Geschwindigkeit aus der Zahl der bisher übertragenen Bytes. */
class Tempomesser(private val nano: () -> Long = System::nanoTime) {
    private val proben = ArrayDeque<Pair<Long, Long>>()
    /** Nimmt den neuen Stand auf und gibt Byte pro Sekunde zurück, null in der ersten Sekunde. */
    @Synchronized fun melde(bytes: Long): Double? {
        val jetzt = nano()
        if (proben.isEmpty() || jetzt - proben.last().first >= ABSTAND) proben += jetzt to bytes
        while (proben.size > 2 && jetzt - proben[1].first >= FENSTER) proben.removeFirst()
        val (ab, zuvor) = proben.first()
        return if (jetzt - ab < SEKUNDE) null else (bytes - zuvor).coerceAtLeast(0) / ((jetzt - ab) / 1e9)
    }
    private companion object { const val SEKUNDE = 1_000_000_000L; const val ABSTAND = SEKUNDE / 4; const val FENSTER = 10 * SEKUNDE }
}
