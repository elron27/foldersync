package de.fotoabgleich.kern

import java.io.Closeable
import java.io.IOException
import java.io.InputStream

/** Eine Datei mit Pfad relativ zum Ordner des Ordnerpaars, getrennt mit "/". [zeit] in Millisekunden seit 1970 (UTC). */
data class Eintrag(val pfad: String, val groesse: Long, val zeit: Long)

/** Was eine Auflistung auf dem Handy ergibt. [fehler] nennt, was nicht lesbar war, [unfertig] wird nicht übertragen. */
class Auflistung(val dateien: List<Eintrag>, val unfertig: Set<String> = emptySet(), val fehler: List<Meldung> = emptyList())

/** Änderungen seit einer Marke. [pfade] sind Kandidaten, kein Beweis für eine Änderung. */
class Aenderungen(val pfade: Set<String>)

/**
 * Die Seite, von der gelesen wird. In Stufe 1 ist das immer das Handy. Die Schnittstelle kann
 * absichtlich nichts verändern: So kann der Abgleich auf dem Handy keine Datei beschädigen.
 */
interface Quelle {
    /** Nennt den Grund, warum nicht vollständig und original gelesen werden kann, sonst null. */
    fun hindernis(): Fehler?
    fun liste(stopp: () -> Boolean): Auflistung
    /** null nur, wenn es die Datei sicher nicht gibt oder sie unfertig ist oder im Papierkorb liegt. */
    fun eintrag(pfad: String): Eintrag?
    fun oeffne(pfad: String): InputStream
    /** Ein Stand, ab dem [geaendertSeit] suchen kann. null, wenn die Quelle das nicht kann. */
    fun marke(): String? = null
    /** null, wenn sich die Änderungen nicht zuverlässig bestimmen lassen. Dann ist eine vollständige Prüfung nötig. */
    fun geaendertSeit(marke: String): Aenderungen? = null
}

/** Eine Verbindungsart, zum Beispiel SMB. Jeder Aufruf baut eine eigene Verbindung auf. */
fun interface Verbindungsart {
    fun verbinde(): Ziel
}

/**
 * Eine Verbindung zum Zielordner eines Ordnerpaars. Alle Pfade sind relativ zu diesem Ordner.
 * Fehler kommen als [Fehler], damit der Abgleich "gibt es nicht" nie mit "nicht lesbar" verwechselt.
 * Löschen kann die Schnittstelle nur Teildateien der App.
 */
interface Ziel : Closeable {
    /** Alle Dateien samt Unterordnern, ohne Ordner der App und des NAS. Scheitert ganz oder gar nicht. */
    fun liste(stopp: () -> Boolean): List<Eintrag>
    fun eintrag(pfad: String): Eintrag?
    fun ordnerDa(pfad: String): Boolean
    fun ordnerAnlegen(pfad: String)
    /** Namen der direkten Dateien in [ordner], leer, wenn es ihn nicht gibt. */
    fun dateinamen(ordner: String): List<String>
    fun freierPlatz(): Long
    fun lies(pfad: String, stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit)
    /**
     * Öffnet eine Teildatei der App zum Schreiben. Mit [fortsetzen] bleibt der vorhandene Inhalt, sonst beginnt sie leer.
     * [voraus] ist die Zahl der Blöcke, die gleichzeitig unterwegs sein dürfen.
     */
    fun teildatei(name: String, fortsetzen: Boolean, voraus: Int): Teildatei
    fun entferneTeil(name: String)

    // Für das Einrichten:
    /** Namen der direkten Unterordner für die Ordnerauswahl, ohne Ordner der App und des NAS. */
    fun unterordner(pfad: String): List<String>
    /** Wirft [Fehlerart.KEIN_SCHREIBRECHT], wenn sich hier keine Datei anlegen lässt. Lässt nichts zurück. */
    fun pruefeSchreibrecht()
    /** Womit die Verbindung läuft, zum Beispiel "SMB 3.1.1". */
    val verfahren: String
}

interface Teildatei : Closeable {
    val groesse: Long
    /** Empfohlene Größe der Stücke für [schreibe]. */
    val block: Int
    /** Schreibt ab [position]. [bestaetigt] erfährt, bis wohin lückenlos alles angekommen ist. */
    fun schreibe(position: Long, puffer: ByteArray, laenge: Int, bestaetigt: (Long) -> Unit)
    /** Wartet, bis alles angekommen ist und einen Stromausfall am Ziel übersteht. */
    fun warte()
    fun lies(stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit)
    fun setzeZeit(ms: Long)
    /** Größe und Zeit so, wie das Ziel sie meldet. */
    fun stand(): Pair<Long, Long>
    /** Gibt der Datei ihren endgültigen Namen. Ohne [ersetzen] scheitert das, wenn es den Namen schon gibt. */
    fun fertig(ziel: String, ersetzen: Boolean)
    /** Entfernt die Teildatei. */
    fun verwirf()
}

enum class Fehlerart(val text: String, /** Beendet den ganzen Lauf, nicht nur eine Datei. */ val laufweit: Boolean = true) {
    NICHT_ERREICHBAR("Das NAS ist nicht erreichbar"),
    VERBINDUNG_WEG("Die Verbindung zum NAS ist abgerissen"),
    ANMELDUNG("Benutzername oder Passwort ist falsch"),
    FREIGABE("Die Freigabe gibt es auf dem NAS nicht"),
    KEIN_SCHREIBRECHT("Auf dem NAS fehlt das Schreibrecht"),
    NUR_SMB1("Der Server bietet kein SMB 2 oder SMB 3 an. SMB 1 wird nicht unterstützt"),
    BERECHTIGUNG_NETZ("Die Berechtigung für das lokale Netz fehlt"),
    BERECHTIGUNG_DATEIEN("Die Berechtigung zum Lesen aller Dateien fehlt"),
    BERECHTIGUNG_MEDIEN("Der Zugriff auf alle Fotos und Videos fehlt"),
    BERECHTIGUNG_STANDORT("Die Berechtigung für Standortdaten in Fotos fehlt"),
    HANDY_ORDNER("Der Ordner auf dem Handy ist nicht lesbar"),
    ZIELORDNER("Den Ordner auf dem NAS gibt es nicht"),
    MARKER_FEHLT("Im Zielordner fehlt die Markerdatei der App. Es wurde nichts verändert"),
    MARKER_FREMD("Der Zielordner gehört zu einem anderen Ordnerpaar. Es wurde nichts verändert"),
    PLATZ("Auf dem NAS ist nicht genug Speicherplatz frei"),
    PASSWORT_FEHLT("Das gespeicherte Passwort ist nicht mehr lesbar. Bitte neu eingeben"),
    NAME_BELEGT("Den Namen gibt es am Ziel schon", false),
    DATEI("Die Datei konnte nicht übertragen werden", false),
    INTERN("Unerwarteter Fehler"),
}

class Fehler(val art: Fehlerart, zusatz: String? = null, ursache: Throwable? = null) :
    IOException(if (zusatz.isNullOrBlank()) art.text else "${art.text} ($zusatz)", ursache)

class Abgebrochen : IOException("Abgebrochen")
