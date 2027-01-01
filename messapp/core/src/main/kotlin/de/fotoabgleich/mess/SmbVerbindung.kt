package de.fotoabgleich.mess

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msdtyp.FileTime
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.msfscc.fileinformation.FileStandardInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.mssmb2.messages.SMB2ReadResponse
import com.hierynomus.protocol.commons.socket.ProxySocketFactory
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.leseVoraus
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.Socket
import java.security.MessageDigest
import java.util.EnumSet
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/** Zugangsdaten. Kein data class, damit das Passwort nie über toString in ein Protokoll gerät. */
class Zugang(val adresse: String, val port: Int, val freigabe: String, val benutzer: String, val passwort: String)

enum class Signierung(val text: String) {
    BIBLIOTHEK("Signatur in Java"), SCHNELL("Signatur per Hardware"), AUS("ohne Signatur")
}

/** Eine zu messende Einstellung. [block] in Byte, [parallel] = gleichzeitig laufende Blöcke je Verbindung. */
data class Einstellung(
    val name: String,
    val verbindungen: Int = 1,
    val block: Int = MB,
    val parallel: Int = 1,
    val signierung: Signierung = Signierung.SCHNELL,
    val smb3: Boolean = false,
    val pruefen: Boolean = false,
    /** Wird in jeder Runde gemessen, alle anderen nur in der ersten. */
    val jedeRunde: Boolean = false,
)

const val MB = 1024 * 1024

data class Eintrag(val pfad: String, val groesse: Long, val zeit: Long)

class Abgebrochen : IOException("Zeitlimit erreicht oder abgebrochen")
class Abweichung(text: String) : IOException(text)

/** TCP ohne Sammelverzögerung: smbj setzt das nicht selbst, kleine Anfragen würden sonst warten. */
private class SchnelleSockets : SocketFactory() {
    private val basis = ProxySocketFactory()
    private fun Socket.einstellen() = apply { tcpNoDelay = true }
    override fun createSocket(h: String, p: Int): Socket = basis.createSocket(h, p).einstellen()
    override fun createSocket(h: String, p: Int, l: java.net.InetAddress, lp: Int): Socket = basis.createSocket(h, p, l, lp).einstellen()
    override fun createSocket(h: java.net.InetAddress, p: Int): Socket = basis.createSocket(h, p).einstellen()
    override fun createSocket(h: java.net.InetAddress, p: Int, l: java.net.InetAddress, lp: Int): Socket = basis.createSocket(h, p, l, lp).einstellen()
}

/** Genau eine TCP-Verbindung zum NAS. Pfade sind relativ zur Freigabe und mit "/" getrennt. */
class SmbVerbindung(zugang: Zugang, private val e: Einstellung) : Closeable {
    private val client: SMBClient
    private val share: DiskShare
    /** Mehr als der Server je Anfrage annimmt, würde smbj still kürzen. */
    private val block: Int
    val dialekt: String
    val serverVerlangtSignatur: Boolean

    init {
        val config = SmbConfig.builder()
            .withDialects(
                if (e.smb3) listOf(SMB2Dialect.SMB_3_1_1, SMB2Dialect.SMB_3_0_2, SMB2Dialect.SMB_3_0)
                else listOf(SMB2Dialect.SMB_2_1, SMB2Dialect.SMB_2_0_2)
            )
            .withSecurityProvider(if (e.signierung == Signierung.BIBLIOTHEK) BCSecurityProvider() else SchnelleSicherheit())
            .withSigningEnabled(e.signierung != Signierung.AUS)
            .withSocketFactory(SchnelleSockets())
            .withBufferSize(e.block)
            .withTransactBufferSize(MB)
            .withTimeout(30, TimeUnit.SECONDS)
            .withDirectoryLeasingEnabled(false)
            .build()
        client = SMBClient(config)
        try {
            val verbindung = client.connect(zugang.adresse, zugang.port)
            dialekt = verbindung.negotiatedProtocol.dialect.name
            block = minOf(e.block, verbindung.negotiatedProtocol.maxWriteSize, verbindung.negotiatedProtocol.maxReadSize)
            serverVerlangtSignatur = verbindung.connectionContext.isServerRequiresSigning
            val sitzung = verbindung.authenticate(
                AuthenticationContext(zugang.benutzer, zugang.passwort.toCharArray(), "")
            )
            share = sitzung.connectShare(zugang.freigabe) as? DiskShare
                ?: throw IOException("Die Freigabe ist kein Dateiordner")
        } catch (t: Throwable) {
            client.close()
            throw t
        }
    }

    override fun close() {
        runCatching { client.close() }
    }

    private fun String.smb() = replace('/', '\\')

    fun freierPlatz(): Long = share.shareInformation.freeSpace
    fun ordnerDa(pfad: String) = share.folderExists(pfad.smb())
    fun dateiDa(pfad: String) = share.fileExists(pfad.smb())

    fun ordnerAnlegen(pfad: String) {
        var bisher = ""
        for (teil in pfad.split('/')) {
            bisher = if (bisher.isEmpty()) teil else "$bisher/$teil"
            if (ordnerDa(bisher)) continue
            try {
                share.mkdir(bisher.smb())
            } catch (x: SMBApiException) {
                if (x.status != NtStatus.STATUS_OBJECT_NAME_COLLISION) throw x
            }
        }
    }

    /** Alle Dateien unterhalb von [wurzel], Pfade relativ dazu. */
    fun liste(wurzel: String): List<Eintrag> {
        val ergebnis = ArrayList<Eintrag>()
        fun gehe(relativ: String) {
            val voll = if (relativ.isEmpty()) wurzel else "$wurzel/$relativ"
            for (i in share.list(voll.smb())) {
                if (i.fileName == "." || i.fileName == "..") continue
                val kind = if (relativ.isEmpty()) i.fileName else "$relativ/${i.fileName}"
                if (i.fileAttributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L) continue
                if (i.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L) gehe(kind)
                else ergebnis += Eintrag(kind, i.endOfFile, i.lastWriteTime.toEpochMillis())
            }
        }
        gehe("")
        return ergebnis
    }

    fun dateiLoeschen(pfad: String) = share.rm(pfad.smb())
    fun istLeer(pfad: String) = share.list(pfad.smb()).all { it.fileName == "." || it.fileName == ".." }
    fun leerenOrdnerLoeschen(pfad: String) = share.rmdir(pfad.smb(), false)
    fun unterordner(pfad: String): List<String> = share.list(pfad.smb())
        .filter { it.fileName != "." && it.fileName != ".." }
        .filter { it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L }
        .filter { it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value == 0L }
        .map { it.fileName }

    /** Legt eine kleine Datei direkt an, nur für Platzhalter und Markerdatei. */
    fun kleineDatei(pfad: String, inhalt: ByteArray, zeit: Long) {
        oeffneNeu(pfad).use { f ->
            f.write(inhalt, 0L)
            f.setFileInformation(nurAenderungszeit(zeit))
        }
    }

    /**
     * Lädt so hoch, wie es die spätere App täte: vorläufiger Name, Größe prüfen, Datum setzen,
     * erst dann umbenennen, nie überschreiben. Mit [Einstellung.pruefen] wird die Kopie vom NAS
     * zurückgelesen und per SHA-256 verglichen, bevor sie ihren Namen bekommt.
     */
    fun hochladen(quelle: File, ziel: String, stopp: () -> Boolean, fortschritt: (Int) -> Unit): String? {
        val vorlaeufig = ziel.substringBeforeLast('/') + "/." + ziel.substringAfterLast('/') + ".part"
        val md = if (e.pruefen) MessageDigest.getInstance("SHA-256") else null
        val puffer = ByteArray(block)
        val zeit = quelle.lastModified()
        val datei = oeffneNeu(vorlaeufig)
        var fertig = false
        try {
            val unterwegs = ArrayDeque<Pair<Int, Future<Long>>>()
            var pos = 0L
            fun warteAufErsten() {
                val (n, f) = unterwegs.removeFirst()
                val geschrieben = f.get(30, TimeUnit.SECONDS)
                if (geschrieben != n.toLong()) throw Abweichung("Nur $geschrieben von $n Byte geschrieben")
                fortschritt(n)
            }
            quelle.inputStream().use { ein ->
                while (true) {
                    if (stopp()) throw Abgebrochen()
                    val n = ein.readNBytes(puffer, 0, puffer.size)
                    if (n == 0) break
                    md?.update(puffer, 0, n)
                    while (unterwegs.size >= e.parallel) warteAufErsten()
                    // smbj kopiert den Puffer schon beim Senden, er darf danach wiederverwendet werden.
                    unterwegs += n to datei.writeAsync(puffer, pos, 0, n)
                    pos += n
                }
                while (unterwegs.isNotEmpty()) warteAufErsten()
            }
            val amNas = datei.getFileInformation(FileStandardInformation::class.java).endOfFile
            if (amNas != pos || pos != quelle.length()) throw Abweichung("Größe weicht ab: Handy ${quelle.length()}, NAS $amNas")
            val summe = md?.digest()?.hex()
            if (summe != null) {
                val zurueck = MessageDigest.getInstance("SHA-256")
                lese(datei, pos, stopp) { b, n -> zurueck.update(b, 0, n) }
                val kopie = zurueck.digest().hex()
                if (kopie != summe) throw Abweichung("Prüfsumme weicht ab")
            }
            datei.setFileInformation(nurAenderungszeit(zeit))
            datei.rename(ziel.smb(), false)
            fertig = true
            return summe
        } finally {
            if (!fertig) runCatching { datei.deleteOnClose() }
            runCatching { datei.close() }.onFailure { if (fertig) throw it }
        }
    }

    /** Lädt nach [ziel] herunter, ebenfalls über einen vorläufigen Namen. */
    fun herunterladen(quelle: String, zeit: Long, ziel: File, stopp: () -> Boolean, fortschritt: (Int) -> Unit): String? {
        val vorlaeufig = File(ziel.parentFile, "." + ziel.name + ".part")
        val md = if (e.pruefen) MessageDigest.getInstance("SHA-256") else null
        try {
            share.openFile(
                quelle.smb(), EnumSet.of(AccessMask.GENERIC_READ), null, EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ),
                SMB2CreateDisposition.FILE_OPEN, EnumSet.of(SMB2CreateOptions.FILE_SEQUENTIAL_ONLY)
            ).use { f ->
                val groesse = f.getFileInformation(FileStandardInformation::class.java).endOfFile
                FileOutputStream(vorlaeufig).use { aus ->
                    lese(f, groesse, stopp) { b, n -> md?.update(b, 0, n); aus.write(b, 0, n); fortschritt(n) }
                }
                if (vorlaeufig.length() != groesse) throw Abweichung("Größe weicht ab: NAS $groesse, Handy ${vorlaeufig.length()}")
            }
            val summe = md?.digest()?.hex()
            if (summe != null && sha256(vorlaeufig, stopp) != summe) throw Abweichung("Prüfsumme weicht ab")
            if (ziel.exists()) throw IOException("Ziel gibt es schon: ${ziel.name}")
            if (!vorlaeufig.renameTo(ziel)) throw IOException("Umbenennen auf dem Handy gescheitert")
            ziel.setLastModified(zeit)
            return summe
        } finally {
            vorlaeufig.delete()
        }
    }

    private fun lese(f: com.hierynomus.smbj.share.File, groesse: Long, stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit) {
        class Block(val pos: Long, val laenge: Int, val antwort: Future<SMB2ReadResponse>)
        val unterwegs = ArrayDeque<Block>()
        var angefordert = 0L
        while (angefordert < groesse || unterwegs.isNotEmpty()) {
            if (stopp()) throw Abgebrochen()
            while (angefordert < groesse && unterwegs.size < e.parallel) {
                val n = minOf(block.toLong(), groesse - angefordert).toInt()
                unterwegs += Block(angefordert, n, leseVoraus(f, angefordert, n))
                angefordert += n
            }
            val b = unterwegs.removeFirst()
            val antwort = b.antwort.get(30, TimeUnit.SECONDS)
            val status = antwort.header.statusCode
            if (status != NtStatus.STATUS_SUCCESS.value) throw IOException("Lesen vom NAS gescheitert, Status 0x${status.toString(16)}")
            var da = antwort.dataLength
            nimm(antwort.data, da)
            // Hat der Server weniger geliefert als verlangt, den Rest des Blocks einzeln nachholen.
            while (da < b.laenge) {
                val rest = ByteArray(b.laenge - da)
                val n = f.read(rest, b.pos + da)
                if (n <= 0) throw IOException("Datei auf dem NAS endet zu früh")
                nimm(rest, n)
                da += n
            }
        }
    }

    private fun oeffneNeu(pfad: String) = share.openFile(
        pfad.smb(), EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE, AccessMask.DELETE), null,
        EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ), SMB2CreateDisposition.FILE_CREATE,
        EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
    )

    private fun nurAenderungszeit(ms: Long) = FileBasicInformation(
        FileBasicInformation.DONT_SET, FileBasicInformation.DONT_SET, FileTime.ofEpochMillis(ms), FileBasicInformation.DONT_SET, 0
    )
}

fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

fun sha256(datei: File, stopp: () -> Boolean = { false }): String {
    val md = MessageDigest.getInstance("SHA-256")
    val puffer = ByteArray(MB)
    datei.inputStream().use { ein ->
        while (true) {
            if (stopp()) throw Abgebrochen()
            val n = ein.read(puffer)
            if (n < 0) break
            md.update(puffer, 0, n)
        }
    }
    return md.digest().hex()
}
