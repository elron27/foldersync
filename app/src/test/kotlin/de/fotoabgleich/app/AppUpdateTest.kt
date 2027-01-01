package de.fotoabgleich.app

import de.fotoabgleich.kern.hex
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Paketname und Zertifikat der APK sind hier vorgegeben. Das Lesen echter APKs und der Dialog gehören zum Test am Handy. */
class AppUpdateTest : AppTest() {
    private lateinit var ordner: File
    private lateinit var u: AppUpdate
    private val ich = AppUpdate.Ausweis("de.fotoabgleich.app", 5, setOf("zert"))
    private var apk = ich.copy(versionCode = 6)
    private val inhalt = ByteArray(200_000) { it.toByte() }

    @Before fun vor() {
        ordner = tmp.newFolder("updates"); File(ordner, "app.apk").writeBytes(inhalt); json()
        u = AppUpdate(app) { n -> File(ordner, n).takeIf { it.exists() }?.inputStream() }.apply { liesApk = { apk }; eigener = { ich } }
    }
    private fun json(code: Int = 6, sha: String = MessageDigest.getInstance("SHA-256").digest(inhalt).hex()) = File(ordner, "latest.json").writeText("""{"versionCode":$code,"versionName":"1.5","apk":"app.apk","sha256":"${sha.uppercase()}"}""")
    private fun fehler(tu: () -> Unit) = assertFailsWith<UpdateFehler> { tu() }.message!!

    @Test fun SR_3a848a_AK_f89z_hoehere_Version_wird_angeboten() { val a = u.suche()!!; assertEquals("1.5", a.versionName); assertContentEquals(inhalt, u.hole(a).readBytes()) }
    @Test fun SR_3a848a_AK_gtqg_gleiche_oder_aeltere_Version_wird_nicht_angeboten() { json(5); assertNull(u.suche()); json(4); assertNull(u.suche()) }
    @Test fun SR_3a848a_AK_z5tk_falsche_Pruefsumme_verhindert_die_Installation() { json(sha = "00"); assertTrue("Prüfsumme" in fehler { u.hole(u.suche()!!) }); assertEquals(false, File(app.cacheDir, "update.apk").exists()) }
    @Test fun SR_3a848a_AK_ct5v_andere_App_oder_anderer_Schluessel_verhindert_die_Installation() {
        val a = u.suche()!!
        apk = apk.copy(paket = "x.y"); assertTrue("anderen App" in fehler { u.hole(a) })
        apk = ich.copy(versionCode = 6, zertifikate = setOf("fremd")); assertTrue("Schlüssel" in fehler { u.hole(a) })
        apk = ich.copy(versionCode = 6, zertifikate = emptySet()); assertTrue("Schlüssel" in fehler { u.hole(a) })
    }
    @Test fun SR_3a848a_AK_nz4q_fehlende_oder_kaputte_Dateien_werden_genannt() {
        File(ordner, "app.apk").delete(); assertTrue("app.apk" in fehler { u.suche() })
        File(ordner, "latest.json").writeText("{"); assertTrue("latest.json" in fehler { u.suche() })
        File(ordner, "latest.json").delete(); assertTrue("latest.json" in fehler { u.suche() })
    }
    @Test fun `eine APK, die nicht neuer ist, wird abgelehnt`() { apk = ich; assertTrue("nicht neuer" in fehler { u.hole(u.suche()!!) }) }
}
