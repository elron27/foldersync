package de.fotoabgleich.kern

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/** Alles rund um Dateinamen: was die App selbst anlegt, was sie nie anfasst und wie Namen verglichen werden. */
object Namen {
    /** Ordner der App im Zielordner: Markerdatei, Teildateien und aufbewahrte Fassungen. */
    const val ORDNER = ".fotoabgleich"
    const val MARKER = "$ORDNER/ordnerpaar.txt"
    const val TEILE = "$ORDNER/teile"
    const val FASSUNGEN = "$ORDNER/ersetzte-fassungen"
    /** Darin je Abgleich ein Ordner mit dem Zeitpunkt als Namen, darin die gelöschten Dateien unter ihrem alten Pfad. */
    const val PAPIERKORB = "$ORDNER/papierkorb"
    fun imPapierkorb(pfad: String) = pfad.startsWith("$PAPIERKORB/") && pfad.split('/', '\\').none { it == ".." || it == "." || it.isEmpty() }

    private val teil = Regex("[0-9a-f]{40}\\.part")
    fun istTeil(name: String) = teil.matches(name)
    fun teilName(schluessel: String) = MessageDigest.getInstance("SHA-1").digest(schluessel.toByteArray()).hex() + ".part"

    /** Ordner auf dem NAS, die nicht dem Nutzer gehören: von dieser App und von Synology. */
    fun nasOrdnerAuslassen(name: String) = name == ORDNER || name == "@eaDir" || name == "#recycle" || name == "#snapshot"

    /** Papierkorb und Vorschaubilder verschiedener Hersteller, dazu Androids Kennzeichen für Papierkorb und Unfertiges. */
    private val papierkorb = setOf(".thumbnails", ".trash", ".trashed", ".globaltrash", ".gallery2", ".recyclebin", ORDNER)
    fun handyOrdnerAuslassen(name: String) = name.lowercase(Locale.ROOT) in papierkorb || handyDateiAuslassen(name)
    fun handyDateiAuslassen(name: String) = name.startsWith(".trashed-") || name.startsWith(".pending-")
    fun handyPfadAuslassen(pfad: String): Boolean {
        val teile = pfad.split('/')
        // Die Datei ".nomedia" hält nur die Galerie fern. Android schreibt von sich aus hinein, sie käme sonst immer wieder als geändert an die Reihe.
        return teile.last() == ".nomedia" || handyDateiAuslassen(teile.last()) || teile.dropLast(1).any(::handyOrdnerAuslassen)
    }

    /** Das NAS unterscheidet Groß- und Kleinschreibung nicht, und Umlaute gibt es in zwei Schreibweisen. */
    fun schluessel(pfad: String): String = Normalizer.normalize(pfad, Normalizer.Form.NFC).lowercase(Locale.ROOT)

    private const val VERBOTEN = "\"*:<>?|\\"
    private const val ERSATZ = "＂＊：＜＞？｜＼"

    /**
     * Zeichen, die SMB in Namen nicht zulässt, werden durch ihre breiten Gegenstücke ersetzt.
     * Ein Doppelpunkt würde sonst sogar unbemerkt in einen verborgenen Datenstrom einer anderen Datei schreiben.
     */
    fun zielPfad(pfad: String): String = pfad.split('/').joinToString("/") { teil ->
        val s = buildString { for (c in teil) { val i = VERBOTEN.indexOf(c); append(if (i >= 0) ERSATZ[i] else if (c < ' ') '␣' else c) } }
        when (s.lastOrNull()) { '.' -> s.dropLast(1) + "．"; ' ' -> s.dropLast(1) + "␠"; else -> s }
    }

    /** Was vom NAS nicht aufs Handy kommt: Verborgenes, Beiwerk von Computern und halbfertige Dateien anderer Programme. */
    fun nasPfadAuslassen(pfad: String): Boolean {
        val name = pfad.substringAfterLast('/').lowercase(Locale.ROOT)
        return handyPfadAuslassen(pfad) || pfad.split('/').any { it.startsWith(".") || nasOrdnerAuslassen(it) } ||
            name in beiwerk || name.startsWith("~$") || name.substringAfterLast('.', "") in halbfertig
    }
    private val beiwerk = setOf("thumbs.db", "desktop.ini")
    private val halbfertig = setOf("part", "partial", "tmp", "crdownload")

    /** "o/a.jpg" wird mit "NAS" zu "o/a (NAS).jpg". */
    fun mitZusatz(pfad: String, zusatz: String): String {
        val ordner = ordnerVon(pfad); val name = pfad.substringAfterLast('/')
        val punkt = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        return (if (ordner.isEmpty()) "" else "$ordner/") + name.take(punkt) + " ($zusatz)" + name.drop(punkt)
    }

    private val videos = setOf("mp4", "mov", "mkv", "3gp", "webm", "avi", "m4v", "mts", "m2ts", "ts")
    fun istVideo(pfad: String) = pfad.substringAfterLast('.', "").lowercase(Locale.ROOT) in videos
}

fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
fun ordnerVon(pfad: String): String = pfad.substringBeforeLast('/', "")
/** Der Ordner der obersten Ebene, leer für eine Datei ohne Unterordner. */
fun obersterOrdner(pfad: String): String = pfad.substringBefore('/', "")
