package com.hierynomus.smbj.share

import com.hierynomus.mssmb2.messages.SMB2Flush
import com.hierynomus.mssmb2.messages.SMB2ReadResponse
import com.hierynomus.mssmb2.messages.SMB2WriteResponse
import com.hierynomus.smbj.io.ArrayByteChunkProvider
import java.util.concurrent.Future

/**
 * smbj bietet vorauseilendes Lesen nur paketintern an. Diese Brücke macht es nutzbar,
 * damit beim Herunterladen mehrere Blöcke gleichzeitig unterwegs sein können.
 */
fun leseVoraus(datei: File, position: Long, laenge: Int): Future<SMB2ReadResponse> =
    datei.readAsync(position, laenge)

/**
 * Das öffentliche writeAsync verschluckt den Grund, wenn der Server ablehnt (etwa "voll").
 * Hier kommt die Antwort samt Status an. [laenge] darf höchstens ein Block sein.
 */
fun schreibeVoraus(datei: File, position: Long, puffer: ByteArray, laenge: Int): Future<SMB2WriteResponse> {
    val stueck = ArrayByteChunkProvider(puffer, 0, laenge, position)
    return datei.share.writeAsync(datei.fileId, stueck).also { check(!stueck.isAvailable) { "Block zu groß" } }
}

/** Bittet den Server, die Datei auf die Platte zu schreiben, ohne auf die Antwort zu warten. */
fun sichereVoraus(datei: File): Future<SMB2Flush> = datei.share.treeConnect.let { b ->
    b.session.send(SMB2Flush(b.negotiatedProtocol.dialect, datei.fileId, b.session.sessionId, b.treeId))
}
