package de.fotoabgleich.mess

import com.hierynomus.security.bc.BCSecurityProvider
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class SicherheitTest {
    private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun `AES-CMAC stimmt mit den Beispielen aus RFC 4493 ueberein`() {
        val key = bytes("2b7e151628aed2a6abf7158809cf4f3c")
        val m = bytes("6bc1bee22e409f96e93d7e117393172aae2d8a571e03ac9c9eb76fac45af8e5130c81c46a35ce411e5fbc1191a0a52eff69f2445df4f9b17ad2b417be66c3710")
        val soll = mapOf(
            0 to "bb1d6929e95937287fa37d129b756746", 16 to "070a16b46b4d4144f79bdd9dd04a287c",
            40 to "dfa66747de9ae63030ca32611497c827", 64 to "51f0bebf7e3b9d92fc49741779363cfe",
        )
        for ((n, erwartet) in soll) {
            val mac = SchnelleSicherheit().getMac("AesCmac")
            mac.init(key); mac.update(m, 0, n)
            assertEquals(erwartet, mac.doFinal().hex())
        }
    }

    @Test fun `schnelle Signatur gleicht BouncyCastle bei beliebiger Stueckelung`() {
        val zufall = Random(1)
        for (name in listOf("AesCmac", "HmacSHA256")) repeat(300) {
            val key = ByteArray(16).also(zufall::nextBytes)
            val daten = ByteArray(if (it % 50 == 0) 200_000 else zufall.nextInt(200)).also(zufall::nextBytes)
            val a = SchnelleSicherheit().getMac(name).apply { init(key) }
            val b = BCSecurityProvider().getMac(name).apply { init(key) }
            var pos = 0
            while (pos < daten.size) {
                val n = minOf(daten.size - pos, 1 + zufall.nextInt(if (daten.size > 1000) 100_000 else 40))
                if (n == 1) { a.update(daten[pos]); b.update(daten[pos]) } else { a.update(daten, pos, n); b.update(daten, pos, n) }
                pos += n
            }
            assertEquals(b.doFinal().hex(), a.doFinal().hex(), "$name, ${daten.size} Byte")
        }
    }

    @Test fun `Vergleich erkennt neu, geaendert und gleich`() {
        val handy = listOf(Eintrag("a/Bild.JPG", 5, 10_000), Eintrag("a/neu.jpg", 5, 0), Eintrag("gr.jpg", 6, 0), Eintrag("zeit.jpg", 5, 9_000), Eintrag("\u00fc.jpg", 1, 0))
        val nas = listOf(Eintrag("A/bild.jpg", 5, 12_000), Eintrag("gr.jpg", 5, 0), Eintrag("zeit.jpg", 5, 0), Eintrag("u\u0308.jpg", 1, 0), Eintrag("alt.jpg", 1, 0))
        val v = vergleiche(handy, nas)
        assertEquals(2, v.gleich)
        assertEquals(listOf("a/neu.jpg"), v.neu.map { it.pfad })
        assertEquals(listOf("gr.jpg", "zeit.jpg"), v.geaendert.map { it.pfad })
        assertEquals(listOf("alt.jpg"), v.nurNas.map { it.pfad })
    }
}
