package de.fotoabgleich.smb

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
import com.hierynomus.mssmb2.messages.SMB2Flush
import com.hierynomus.mssmb2.messages.SMB2ReadResponse
import com.hierynomus.mssmb2.messages.SMB2WriteResponse
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import com.hierynomus.smbj.share.leseVoraus
import com.hierynomus.smbj.share.schreibeVoraus
import com.hierynomus.smbj.share.sichereVoraus
import de.fotoabgleich.kern.Abgebrochen
import de.fotoabgleich.kern.Eintrag
import de.fotoabgleich.kern.Fehler
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.Namen
import de.fotoabgleich.kern.Teildatei
import de.fotoabgleich.kern.Verbindungsart
import de.fotoabgleich.kern.Ziel
import de.fotoabgleich.kern.zeitGleich
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.net.UnknownHostException
import java.util.EnumSet
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.SocketFactory

/** Zugangsdaten. Kein data class, damit das Passwort nie über toString in ein Protokoll gerät. */
class Zugang(val adresse: String, val port: Int, val freigabe: String, val benutzer: String, val passwort: String)

private const val MB = 1024 * 1024
private const val WARTEN_S = 30L

/** SMB 2 und SMB 3. [ordner] ist der Zielordner innerhalb der Freigabe, [oeffne] stellt die TCP-Verbindung her. */
class SmbArt(private val zugang: Zugang, private val ordner: String = "", private val oeffne: (String, Int) -> Socket = ::direkt) : Verbindungsart {
    /**
     * Ob das NAS Verschlüsselung verlangt. Angeboten wird sie nur dann: Würde die App sie immer anbieten,
     * könnte das NAS sie auch ungefragt einschalten, und das kostet Tempo.
     */
    @Volatile private var verschluesselt = false

    override fun verbinde(): SmbZiel {
        if (verschluesselt) return SmbZiel(zugang, ordner, oeffne, true)
        return try { SmbZiel(zugang, ordner, oeffne, false) } catch (x: Fehler) {
            if (!x.zugriffVerweigert()) throw x
            try { SmbZiel(zugang, ordner, oeffne, true) } catch (_: Exception) { throw x }.also { verschluesselt = true }
        }
    }
    private fun Fehler.zugriffVerweigert() = generateSequence(this as Throwable) { it.cause }.take(10).any { it is SMBApiException && it.status == NtStatus.STATUS_ACCESS_DENIED }

    companion object {
        fun direkt(adresse: String, port: Int): Socket = Socket().apply { connect(InetSocketAddress(InetAddress.getByName(adresse), port), 8_000) }
    }
}

/** smbj setzt TCP_NODELAY nicht selbst, kleine Anfragen würden sonst warten. */
private class Sockets(private val oeffne: (String, Int) -> Socket) : SocketFactory() {
    /** Ob das Gegenüber überhaupt geantwortet hat. Trennt "nicht erreichbar" von "spricht kein SMB 2". */
    @Volatile var verbunden = false
    override fun createSocket(h: String, p: Int): Socket = oeffne(h, p).also { it.tcpNoDelay = true; verbunden = true }
    override fun createSocket(h: String, p: Int, l: InetAddress?, lp: Int): Socket = createSocket(h, p)
    override fun createSocket(h: InetAddress, p: Int): Socket = createSocket(h.hostAddress!!, p)
    override fun createSocket(h: InetAddress, p: Int, l: InetAddress?, lp: Int): Socket = createSocket(h.hostAddress!!, p)
}

/** Genau eine TCP-Verbindung zum NAS. */
class SmbZiel internal constructor(zugang: Zugang, ordner: String, oeffne: (String, Int) -> Socket, verschluesselt: Boolean) : Ziel {
    private val client: SMBClient
    private val share: DiskShare
    private val basis = ordner.trim('/')
    /** Mehr als der Server je Anfrage annimmt, würde smbj still kürzen. */
    private val block: Int
    val dialekt: String
    override val verfahren get() = dialekt.replaceFirst('_', ' ').replace('_', '.')

    init {
        val sockets = Sockets(oeffne)
        client = SMBClient(
            SmbConfig.builder()
                .withDialects(SMB2Dialect.SMB_3_1_1, SMB2Dialect.SMB_3_0_2, SMB2Dialect.SMB_3_0, SMB2Dialect.SMB_2_1, SMB2Dialect.SMB_2_0_2)
                .withSecurityProvider(SchnelleSicherheit())
                .withSocketFactory(sockets)
                .withBufferSize(MB)
                .withTransactBufferSize(MB)
                .withTimeout(WARTEN_S, TimeUnit.SECONDS)
                .withDirectoryLeasingEnabled(false)
                .withDfsEnabled(false)
                .withEncryptData(verschluesselt)
                .build()
        )
        try {
            val verbindung = try { client.connect(zugang.adresse, zugang.port) } catch (x: Exception) {
                if (!sockets.verbunden) throw Fehler(Fehlerart.NICHT_ERREICHBAR, ursache = x)
                throw if (antwortetAufSmb1(oeffne, zugang)) Fehler(Fehlerart.NUR_SMB1, ursache = x) else x
            }
            dialekt = verbindung.negotiatedProtocol.dialect.name
            block = minOf(MB, verbindung.negotiatedProtocol.maxWriteSize, verbindung.negotiatedProtocol.maxReadSize)
            val sitzung = try { verbindung.authenticate(AuthenticationContext(zugang.benutzer, zugang.passwort.toCharArray(), "")) } catch (x: SMBApiException) {
                throw Fehler(Fehlerart.ANMELDUNG, x.status.name.takeIf { x.status != NtStatus.STATUS_LOGON_FAILURE }, x)
            }
            share = try { sitzung.connectShare(zugang.freigabe) as? DiskShare } catch (x: SMBApiException) {
                throw Fehler(if (x.status == NtStatus.STATUS_ACCESS_DENIED) Fehlerart.KEIN_SCHREIBRECHT else Fehlerart.FREIGABE, zugang.freigabe, x)
            } ?: throw Fehler(Fehlerart.FREIGABE, "${zugang.freigabe} ist kein Dateiordner")
        } catch (x: Throwable) {
            close()
            throw uebersetze(x)
        }
    }

    override fun close() { try { client.close() } catch (_: Exception) { } }

    private fun voll(pfad: String) = (if (basis.isEmpty()) pfad else if (pfad.isEmpty()) basis else "$basis/$pfad").replace('/', '\\')

    override fun ordnerDa(pfad: String) = smb { voll(pfad).isEmpty() || share.folderExists(voll(pfad)) }

    /** Legt [pfad] unterhalb des Zielordners an. Den Zielordner selbst nie, denn sein Fehlen ist ein Warnzeichen. */
    override fun ordnerAnlegen(pfad: String) = smb {
        var bisher = ""
        for (teil in pfad.split('/').filter { it.isNotEmpty() }) {
            bisher = if (bisher.isEmpty()) teil else "$bisher/$teil"
            if (ordnerDa(bisher)) continue
            try { share.mkdir(voll(bisher)) } catch (x: SMBApiException) {
                // Eine andere Verbindung war schneller, oder dort liegt eine Datei.
                if (x.status != NtStatus.STATUS_OBJECT_NAME_COLLISION || !ordnerDa(bisher)) throw x
            }
        }
    }

    private fun direkteEintraege(pfad: String) = share.list(voll(pfad)).filter { it.fileName != "." && it.fileName != ".." && !it.fileAttributes.hat(FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT) }
    private fun Long.hat(a: FileAttributes) = this and a.value != 0L

    override fun liste(stopp: () -> Boolean): List<Eintrag> = smb {
        val ergebnis = ArrayList<Eintrag>()
        fun gehe(ordner: String) {
            if (stopp()) throw Abgebrochen()
            for (i in direkteEintraege(ordner)) {
                val kind = if (ordner.isEmpty()) i.fileName else "$ordner/${i.fileName}"
                if (!i.fileAttributes.hat(FileAttributes.FILE_ATTRIBUTE_DIRECTORY)) ergebnis += Eintrag(kind, i.endOfFile, i.lastWriteTime.toEpochMillis())
                else if (!Namen.nasOrdnerAuslassen(i.fileName)) gehe(kind)
            }
        }
        gehe("")
        ergebnis
    }

    override fun unterordner(pfad: String): List<String> = smb {
        direkteEintraege(pfad).filter { it.fileAttributes.hat(FileAttributes.FILE_ATTRIBUTE_DIRECTORY) && !Namen.nasOrdnerAuslassen(it.fileName) }
            .map { it.fileName }.sortedBy { it.lowercase() }
    }

    override fun dateinamen(ordner: String): List<String> = smb {
        try { direkteEintraege(ordner).filter { !it.fileAttributes.hat(FileAttributes.FILE_ATTRIBUTE_DIRECTORY) }.map { it.fileName } } catch (x: SMBApiException) {
            if (x.status in GIBT_ES_NICHT) emptyList() else throw x
        }
    }

    override fun eintrag(pfad: String): Eintrag? = smb {
        try {
            val i = share.getFileInformation(voll(pfad))
            Eintrag(pfad, i.standardInformation.endOfFile, i.basicInformation.lastWriteTime.toEpochMillis())
        } catch (x: SMBApiException) { if (x.status in GIBT_ES_NICHT) null else throw x }
    }

    override fun freierPlatz(): Long = smb { share.shareInformation.freeSpace }

    /**
     * Die Probedatei verschwindet beim Schließen, auch wenn die Verbindung dabei abreißt.
     */
    override fun pruefeSchreibrecht() = smb {
        val probe = voll(".fotoabgleich-probe-" + System.nanoTime())
        share.openFile(
            probe, EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.DELETE), null, EnumSet.noneOf(SMB2ShareAccess::class.java),
            SMB2CreateDisposition.FILE_CREATE, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE, SMB2CreateOptions.FILE_DELETE_ON_CLOSE)
        ).close()
    }

    override fun lies(pfad: String, stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit) = smb {
        share.openFile(
            voll(pfad), EnumSet.of(AccessMask.GENERIC_READ), null, EnumSet.allOf(SMB2ShareAccess::class.java),
            SMB2CreateDisposition.FILE_OPEN, EnumSet.of(SMB2CreateOptions.FILE_SEQUENTIAL_ONLY, SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
        ).use { f -> liesVoraus(f, f.getFileInformation(FileStandardInformation::class.java).endOfFile, 4, stopp, nimm) }
    }

    override fun entferneTeil(name: String) = smb {
        require(Namen.istTeil(name))
        try { share.rm(voll("${Namen.TEILE}/$name")) } catch (x: SMBApiException) { if (x.status !in GIBT_ES_NICHT) throw x }
    }

    /** Öffnet eine vorhandene Datei zum Umbenennen oder Löschen. Schreibt gerade jemand anderes hinein, lehnt das NAS ab. */
    private fun oeffneZumVerschieben(pfad: String) = share.openFile(
        voll(pfad), EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES), null, EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_DELETE),
        SMB2CreateDisposition.FILE_OPEN, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
    )
    override fun inPapierkorb(datei: Eintrag, ziel: String): Boolean = smb {
        require(Namen.imPapierkorb(ziel))
        val f = try { oeffneZumVerschieben(datei.pfad) } catch (x: SMBApiException) { if (x.status in GIBT_ES_NICHT) return@smb false else throw x }
        f.use {
            val i = it.fileInformation
            if (i.standardInformation.endOfFile != datei.groesse || !zeitGleich(i.basicInformation.lastWriteTime.toEpochMillis(), datei.zeit)) false
            else { it.rename(voll(ziel), false); true }
        }
    }
    override fun papierkorb(): List<Eintrag> = smb {
        val ergebnis = ArrayList<Eintrag>()
        fun gehe(ordner: String) {
            for (i in direkteEintraege(ordner)) {
                val kind = "$ordner/${i.fileName}"
                if (!i.fileAttributes.hat(FileAttributes.FILE_ATTRIBUTE_DIRECTORY)) ergebnis += Eintrag(kind, i.endOfFile, i.lastWriteTime.toEpochMillis())
                else if (!Namen.nasOrdnerAuslassen(i.fileName)) gehe(kind)
            }
        }
        if (ordnerDa(Namen.PAPIERKORB)) gehe(Namen.PAPIERKORB)
        ergebnis
    }
    override fun ausPapierkorb(pfad: String, ziel: String) = smb { require(Namen.imPapierkorb(pfad)); oeffneZumVerschieben(pfad).use { it.rename(voll(ziel), false) } }
    override fun entferneAusPapierkorb(pfad: String) = smb {
        require(Namen.imPapierkorb(pfad))
        try { share.rm(voll(pfad)) } catch (x: SMBApiException) { if (x.status !in GIBT_ES_NICHT) throw x }
    }
    override fun entferneLeerenOrdner(pfad: String): Boolean = smb {
        require(pfad.isNotEmpty())
        // Ob der Ordner leer ist, prüft auch das NAS selbst noch einmal.
        try { if (share.list(voll(pfad)).any { it.fileName != "." && it.fileName != ".." }) false else { share.rmdir(voll(pfad), false); !ordnerDa(pfad) } } catch (x: SMBApiException) { if (x.status in GIBT_ES_NICHT) true else false }
    }

    override fun teildatei(name: String, fortsetzen: Boolean, voraus: Int): Teildatei = smb {
        require(Namen.istTeil(name))
        val datei = share.openFile(
            voll("${Namen.TEILE}/$name"), EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE, AccessMask.DELETE), null,
            // Nach einem Abriss hält das NAS die Datei oft noch minutenlang für die tote Verbindung offen. Das darf die neue nicht aussperren.
            EnumSet.allOf(SMB2ShareAccess::class.java), if (fortsetzen) SMB2CreateDisposition.FILE_OPEN_IF else SMB2CreateDisposition.FILE_OVERWRITE_IF,
            EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
        )
        SmbTeildatei(datei, voraus)
    }

    private inner class SmbTeildatei(private val datei: File, private val voraus: Int) : Teildatei {
        private inner class Unterwegs(val laenge: Int, val bis: Long, val antwort: Future<SMB2WriteResponse>, val bestaetigt: (Long) -> Unit)
        private val unterwegs = ArrayDeque<Unterwegs>()
        override val block get() = this@SmbZiel.block
        override val groesse: Long get() = stand().first

        override fun schreibe(position: Long, puffer: ByteArray, laenge: Int, bestaetigt: (Long) -> Unit) = smb {
            while (unterwegs.size >= voraus) warteAufErsten()
            // smbj kopiert den Puffer schon beim Senden, er darf danach wiederverwendet werden.
            unterwegs += Unterwegs(laenge, position + laenge, schreibeVoraus(datei, position, puffer, laenge), bestaetigt)
        }
        private fun warteAufErsten() {
            val u = unterwegs.removeFirst()
            val antwort = u.antwort.get(WARTEN_S, TimeUnit.SECONDS)
            if (antwort.header.statusCode != NtStatus.STATUS_SUCCESS.value) throw SMBApiException(antwort.header, "Schreiben abgelehnt")
            val n = antwort.bytesWritten
            if (n != u.laenge) throw Fehler(Fehlerart.DATEI, "nur $n von ${u.laenge} Byte geschrieben")
            u.bestaetigt(u.bis)
        }
        /** Die Bitte an das NAS, alles auf die Platte zu schreiben. Bis zur Antwort liest die App die Kopie schon zurück. */
        private var gesichert: Future<SMB2Flush>? = null
        override fun warte() = smb { while (unterwegs.isNotEmpty()) warteAufErsten(); warteAufPlatte(); gesichert = sichereVoraus(datei) }
        private fun warteAufPlatte() {
            val antwort = (gesichert ?: return).get(WARTEN_S, TimeUnit.SECONDS)
            if (antwort.header.statusCode != NtStatus.STATUS_SUCCESS.value) throw SMBApiException(antwort.header, "Sichern abgelehnt")
            gesichert = null
        }
        override fun lies(stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit) = smb { liesVoraus(datei, groesse, voraus, stopp, nimm) }
        override fun setzeZeit(ms: Long) = smb {
            val nicht = FileBasicInformation.DONT_SET
            datei.setFileInformation(FileBasicInformation(nicht, nicht, FileTime.ofEpochMillis(ms), nicht, 0))
        }
        override fun stand() = smb {
            val i = datei.fileInformation
            i.standardInformation.endOfFile to i.basicInformation.lastWriteTime.toEpochMillis()
        }
        // Unter ihrem endgültigen Namen erscheint eine Datei erst, wenn sie sicher auf der Platte liegt.
        override fun fertig(ziel: String, ersetzen: Boolean) = smb { warteAufPlatte(); datei.rename(voll(ziel), ersetzen) }
        override fun verwirf() = smb { datei.deleteOnClose() }
        override fun close() = smb { datei.close() }
    }

    private fun liesVoraus(f: File, groesse: Long, voraus: Int, stopp: () -> Boolean, nimm: (ByteArray, Int) -> Unit) {
        class Block(val pos: Long, val laenge: Int, val antwort: Future<SMB2ReadResponse>)
        val unterwegs = ArrayDeque<Block>()
        var angefordert = 0L
        while (angefordert < groesse || unterwegs.isNotEmpty()) {
            if (stopp()) throw Abgebrochen()
            while (angefordert < groesse && unterwegs.size < voraus) {
                val n = minOf(block.toLong(), groesse - angefordert).toInt()
                unterwegs += Block(angefordert, n, leseVoraus(f, angefordert, n))
                angefordert += n
            }
            val b = unterwegs.removeFirst()
            val antwort = b.antwort.get(WARTEN_S, TimeUnit.SECONDS)
            val status = antwort.header.statusCode
            if (status != NtStatus.STATUS_SUCCESS.value) throw Fehler(Fehlerart.DATEI, "Lesen vom NAS gescheitert, Status 0x${status.toString(16)}")
            var da = antwort.dataLength
            nimm(antwort.data, da)
            // Hat der Server weniger geliefert als verlangt, den Rest des Blocks einzeln nachholen.
            while (da < b.laenge) {
                val rest = ByteArray(b.laenge - da)
                val n = f.read(rest, b.pos + da)
                if (n <= 0) throw Fehler(Fehlerart.DATEI, "die Datei auf dem NAS endet zu früh")
                nimm(rest, n)
                da += n
            }
        }
    }

    private inline fun <T> smb(tu: () -> T): T = try { tu() } catch (x: Exception) { throw uebersetze(x) }

    private companion object {
        val GIBT_ES_NICHT = setOf(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NO_SUCH_FILE)

        fun ursachen(x: Throwable) = generateSequence(x) { it.cause }.take(10)
        /**
         * Ein Server nur mit SMB 1 legt auf, wenn er SMB 2 angeboten bekommt. Das sieht aus wie ein Abriss,
         * deshalb fragt eine zweite Verbindung ausdrücklich nach SMB 1. Angemeldet wird dort nie.
         */
        fun antwortetAufSmb1(oeffne: (String, Int) -> Socket, zugang: Zugang) = try {
            oeffne(zugang.adresse, zugang.port).use { s ->
                s.soTimeout = 5_000
                val sprache = byteArrayOf(2) + "NT LM 0.12".toByteArray() + 0
                val kopf = ByteArray(32).also { byteArrayOf(0xFF.toByte(), 'S'.code.toByte(), 'M'.code.toByte(), 'B'.code.toByte(), 0x72).copyInto(it); it[9] = 0x18; it[10] = 0x01; it[11] = 0x28 }
                val inhalt = kopf + byteArrayOf(0, sprache.size.toByte(), 0) + sprache
                s.getOutputStream().write(byteArrayOf(0, 0, 0, inhalt.size.toByte()) + inhalt)
                val antwort = ByteArray(39); java.io.DataInputStream(s.getInputStream()).readFully(antwort)
                // Kopf wie gesendet, und als gewählte Sprache die erste statt 0xFFFF für "keine davon".
                antwort.copyOfRange(4, 9).contentEquals(kopf.copyOf(5)) && antwort[37].toInt() == 0 && antwort[38].toInt() == 0
            }
        } catch (_: Exception) { false }

        /** Macht aus den Fehlern von smbj und Java die des Kerns. Was der Aufrufer selbst wirft, bleibt, wie es ist. */
        fun uebersetze(x: Throwable): Throwable {
            if (x is Fehler || x is Abgebrochen) return x
            val kern = if (x is ExecutionException) x.cause ?: x else x
            if (kern is Fehler || kern is Abgebrochen) return kern
            val api = ursachen(kern).filterIsInstance<SMBApiException>().firstOrNull()
            if (api != null) return when (api.status) {
                NtStatus.STATUS_OBJECT_NAME_COLLISION, NtStatus.STATUS_FILE_IS_A_DIRECTORY -> Fehler(Fehlerart.NAME_BELEGT, ursache = x)
                NtStatus.STATUS_ACCESS_DENIED -> Fehler(Fehlerart.KEIN_SCHREIBRECHT, ursache = x)
                NtStatus.STATUS_DISK_FULL -> Fehler(Fehlerart.PLATZ, ursache = x)
                NtStatus.STATUS_USER_SESSION_DELETED, NtStatus.STATUS_NETWORK_NAME_DELETED, NtStatus.STATUS_NETWORK_SESSION_EXPIRED,
                NtStatus.STATUS_CONNECTION_DISCONNECTED, NtStatus.STATUS_CONNECTION_RESET, NtStatus.STATUS_FILE_CLOSED -> Fehler(Fehlerart.VERBINDUNG_WEG, ursache = x)
                // Diese beiden kennt smbj nicht beim Namen: Kontingent überschritten und schreibgeschützt.
                else -> if (api.statusCode == 0xC0000044L) Fehler(Fehlerart.PLATZ, ursache = x) else if (api.statusCode == 0xC00000A2L) Fehler(Fehlerart.KEIN_SCHREIBRECHT, ursache = x) else Fehler(Fehlerart.DATEI, "Meldung des NAS: ${api.status.name}", x)
            }
            if (ursachen(kern).any { it is java.io.IOException || it is SocketException || it is TimeoutException || it is UnknownHostException } ||
                kern.javaClass.name.startsWith("com.hierynomus")) return Fehler(Fehlerart.VERBINDUNG_WEG, ursache = x)
            return x
        }
    }
}
