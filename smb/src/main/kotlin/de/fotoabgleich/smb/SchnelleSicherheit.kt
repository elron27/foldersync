package de.fotoabgleich.smb

import com.hierynomus.security.AEADBlockCipher
import com.hierynomus.security.Mac
import com.hierynomus.security.SecurityException
import com.hierynomus.security.SecurityProvider
import com.hierynomus.security.bc.BCSecurityProvider
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * smbj signiert jedes Paket, auch wenn der Server das nicht verlangt, und rechnet dabei mit
 * BouncyCastle in reinem Java. Diese Variante nimmt für die Signatur die Kryptografie der
 * Plattform, die auf dem Handy die Hardware-Befehle des Prozessors nutzt.
 */
class SchnelleSicherheit(private val bc: SecurityProvider = BCSecurityProvider()) : SecurityProvider by bc {
    override fun getMac(name: String): Mac = when (name.uppercase()) {
        "HMACSHA256" -> PlattformMac("HmacSHA256")
        "AESCMAC" -> AesCmac()
        else -> bc.getMac(name)
    }

    /** Nur für ein NAS, das Verschlüsselung verlangt. CCM kennt die Plattform nicht, das rechnet BouncyCastle. */
    override fun getAEADBlockCipher(name: String): AEADBlockCipher =
        if (name == "AES/GCM/NoPadding") PlattformGcm() else bc.getAEADBlockCipher(name)
}

private class PlattformGcm : AEADBlockCipher {
    private val gcm = Cipher.getInstance("AES/GCM/NoPadding")
    override fun init(art: com.hierynomus.security.Cipher.CryptMode, schluessel: ByteArray, parameter: GCMParameterSpec) =
        umhuellt { gcm.init(if (art == com.hierynomus.security.Cipher.CryptMode.ENCRYPT) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(schluessel, "AES"), parameter) }
    override fun updateAAD(aad: ByteArray, offset: Int, length: Int) = umhuellt { gcm.updateAAD(aad, offset, length) }
    override fun update(ein: ByteArray, offset: Int, length: Int): ByteArray? = umhuellt { gcm.update(ein, offset, length) }
    override fun doFinal(ein: ByteArray, offset: Int, length: Int): ByteArray = umhuellt { gcm.doFinal(ein, offset, length) }
    override fun reset() = Unit
    private inline fun <T> umhuellt(tu: () -> T): T = try { tu() } catch (x: GeneralSecurityException) { throw SecurityException(x) }
}

private class PlattformMac(name: String) : Mac {
    private val mac = javax.crypto.Mac.getInstance(name)
    private val algorithmus = name
    override fun init(key: ByteArray) = mac.init(SecretKeySpec(key, algorithmus))
    override fun update(b: Byte) = mac.update(b)
    override fun update(array: ByteArray) = mac.update(array)
    override fun update(array: ByteArray, offset: Int, length: Int) = mac.update(array, offset, length)
    override fun doFinal(): ByteArray = mac.doFinal()
    override fun reset() = mac.reset()
}

/** AES-CMAC nach RFC 4493, aufgebaut auf dem AES-CBC der Plattform. */
internal class AesCmac : Mac {
    private val cbc = Cipher.getInstance("AES/CBC/NoPadding")
    private lateinit var schluessel: SecretKeySpec
    private lateinit var k1: ByteArray
    private lateinit var k2: ByteArray
    private val rest = ByteArray(16)   // der letzte Block muss bis doFinal zurückgehalten werden
    private var restLaenge = 0
    private val ausgabe = ByteArray(64 * 1024)

    override fun init(key: ByteArray) {
        schluessel = SecretKeySpec(key, "AES")
        reset()
        val l = cbc.doFinal(ByteArray(16))
        k1 = verdoppeln(l)
        k2 = verdoppeln(k1)
        reset()
    }

    override fun reset() {
        cbc.init(Cipher.ENCRYPT_MODE, schluessel, IvParameterSpec(ByteArray(16)))
        restLaenge = 0
    }

    override fun update(b: Byte) = update(byteArrayOf(b), 0, 1)
    override fun update(array: ByteArray) = update(array, 0, array.size)

    override fun update(array: ByteArray, offset: Int, length: Int) {
        var pos = offset
        var uebrig = length
        while (uebrig > 0) {
            if (restLaenge == 16) { verarbeite(rest, 0, 16); restLaenge = 0 }
            if (restLaenge == 0 && uebrig > 16) {
                // Ganze Blöcke direkt verarbeiten, mindestens ein Byte bleibt zurück.
                val n = minOf((uebrig - 1) / 16 * 16, ausgabe.size)
                verarbeite(array, pos, n)
                pos += n; uebrig -= n
            } else {
                val n = minOf(16 - restLaenge, uebrig)
                System.arraycopy(array, pos, rest, restLaenge, n)
                restLaenge += n; pos += n; uebrig -= n
            }
        }
    }

    private fun verarbeite(daten: ByteArray, offset: Int, laenge: Int) {
        cbc.update(daten, offset, laenge, ausgabe, 0)
    }

    override fun doFinal(): ByteArray {
        val block = ByteArray(16)
        System.arraycopy(rest, 0, block, 0, restLaenge)
        val k = if (restLaenge == 16) k1 else { block[restLaenge] = 0x80.toByte(); k2 }
        for (i in 0 until 16) block[i] = (block[i].toInt() xor k[i].toInt()).toByte()
        val ergebnis = cbc.doFinal(block)
        reset()
        return ergebnis
    }

    private fun verdoppeln(ein: ByteArray): ByteArray {
        val aus = ByteArray(16)
        var uebertrag = 0
        for (i in 15 downTo 0) {
            val v = (ein[i].toInt() and 0xff) shl 1 or uebertrag
            aus[i] = v.toByte()
            uebertrag = v shr 8 and 1
        }
        if (ein[0].toInt() and 0x80 != 0) aus[15] = (aus[15].toInt() xor 0x87).toByte()
        return aus
    }
}
