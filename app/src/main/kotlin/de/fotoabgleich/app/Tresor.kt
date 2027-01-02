package de.fotoabgleich.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Verschlüsselt Passwörter. Der Schlüssel liegt im Android Keystore und verlässt das Gerät nie. */
class Tresor(private val schluessel: () -> SecretKey = ::ausKeystore) {
    fun verschluessele(passwort: String): ByteArray {
        val c = Cipher.getInstance(VERFAHREN).apply { init(Cipher.ENCRYPT_MODE, schluessel()) }
        return c.iv + c.doFinal(passwort.toByteArray())
    }

    /** null, wenn der Schlüssel nicht mehr da ist, etwa nach dem Umzug auf ein anderes Handy. */
    fun entschluessele(daten: ByteArray): String? = try {
        val c = Cipher.getInstance(VERFAHREN).apply { init(Cipher.DECRYPT_MODE, schluessel(), GCMParameterSpec(128, daten, 0, IV)) }
        String(c.doFinal(daten, IV, daten.size - IV))
    } catch (_: GeneralSecurityException) { null } catch (_: IllegalArgumentException) { null }

    private companion object {
        const val VERFAHREN = "AES/GCM/NoPadding"
        const val IV = 12
        const val NAME = "nas-passwort"

        @Synchronized fun ausKeystore(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(NAME, null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(
                    KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()
                )
            }.generateKey()
        }
    }
}
