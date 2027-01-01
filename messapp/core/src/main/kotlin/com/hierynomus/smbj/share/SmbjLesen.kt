package com.hierynomus.smbj.share

import com.hierynomus.mssmb2.messages.SMB2ReadResponse
import java.util.concurrent.Future

/**
 * smbj bietet vorauseilendes Lesen nur paketintern an. Diese Brücke macht es nutzbar,
 * damit beim Herunterladen mehrere Blöcke gleichzeitig unterwegs sein können.
 */
fun leseVoraus(datei: File, position: Long, laenge: Int): Future<SMB2ReadResponse> =
    datei.readAsync(position, laenge)
