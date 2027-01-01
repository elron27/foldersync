package de.fotoabgleich.mess.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Merkt sich die Zugangsdaten. Das Passwort liegt nur verschlüsselt vor, der Schlüssel im Android Keystore. */
class Tresor(context: Context) {
    private val ablage = context.getSharedPreferences("zugang", Context.MODE_PRIVATE)

    fun text(name: String, standard: String = "") = ablage.getString(name, standard) ?: standard
    fun merke(vararg werte: Pair<String, String>) = ablage.edit().apply { werte.forEach { putString(it.first, it.second) } }.apply()

    fun merkePasswort(passwort: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, schluessel()) }
        merke("passwort" to b64(c.iv) + ":" + b64(c.doFinal(passwort.toByteArray())))
    }

    /** Leer, wenn nichts gespeichert oder der Schlüssel nicht mehr da ist. */
    fun passwort(): String = runCatching {
        val (iv, daten) = text("passwort").split(":").map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, schluessel(), GCMParameterSpec(128, iv)) }
        String(c.doFinal(daten))
    }.getOrDefault("")

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    private fun schluessel(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(NAME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
        }.generateKey()
    }

    private companion object { const val NAME = "nas-passwort" }
}
