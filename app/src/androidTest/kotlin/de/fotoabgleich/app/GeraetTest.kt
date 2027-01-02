package de.fotoabgleich.app

import android.app.job.JobScheduler
import android.content.ContentValues
import android.media.ExifInterface
import android.os.Environment
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.fotoabgleich.kern.Ergebnis
import de.fotoabgleich.kern.Fehler
import de.fotoabgleich.kern.Fehlerart
import de.fotoabgleich.kern.Namen
import de.fotoabgleich.kern.Richtung
import de.fotoabgleich.kern.Zeitplan
import de.fotoabgleich.kern.hex
import de.fotoabgleich.smb.SmbArt
import de.fotoabgleich.smb.Zugang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.security.MessageDigest

/**
 * Läuft auf einem echten Android im Emulator gegen Samba auf dem Rechner daneben, gestartet von tools/emulator.sh.
 * Die Tests bauen aufeinander auf und laufen in der Reihenfolge ihrer Nummer. Alle Fotos sind erzeugt.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class GeraetTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.app
    private val argumente = InstrumentationRegistry.getArguments()
    private val konto = Konto(0, "10.0.2.2", argumente.getString("port")?.toInt() ?: 4460, "test", "messtest")
    private val passwort = "nur-fuer-tests"
    private val ordner = File(Environment.getExternalStorageDirectory(), "DCIM/Abgleichtest")
    private val nasOrdner = "emulator-" + android.os.Build.VERSION.SDK_INT

    private fun shell(befehl: String) = inst.uiAutomation.executeShellCommand(befehl).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().decodeToString() }
    private fun foto(name: String, mitOrt: Boolean = false): File {
        val f = File(ordner, name).apply { parentFile!!.mkdirs() }
        val b = android.graphics.Bitmap.createBitmap(640, 480, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(name.hashCode() or (255 shl 24)) }
        f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        if (mitOrt) ExifInterface(f.path).run {
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "52/1,30/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "13/1,24/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E"); saveAttributes()
        }
        return f
    }
    private fun amNas(pfad: String): String? = SmbArt(Zugang(konto.adresse, konto.port, konto.freigabe, konto.benutzer, passwort), nasOrdner).verbinde().use { z ->
        if (z.eintrag(pfad) == null) return null
        val md = MessageDigest.getInstance("SHA-256"); z.lies(pfad, { false }) { b, n -> md.update(b, 0, n) }; md.digest().hex()
    }
    /** So sieht die Datei, wer sie per USB holt: ohne den Filter für Aufnahmeorte. */
    private fun perUsb(f: File) = shell("sha256sum ${f.path}").substringBefore(' ')
    /** Was der Medienindex über die Testdateien sagt, für die Fehlermeldung. */
    private fun index(): String = app.contentResolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.IS_PENDING, MediaStore.MediaColumns.IS_TRASHED),
        android.os.Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE) }, null)!!.use { c -> buildString { while (c.moveToNext()) if (ordner.name in c.getString(0)) append("${c.getString(0).substringAfterLast('/')} pending=${c.getInt(1)} trashed=${c.getInt(2)}; ") } }
    private fun paar() = app.ablage.paare().single()
    private fun warteAufLauf(anzahl: Int, anlass: Anlass): Lauf {
        val ende = System.nanoTime() + 90_000_000_000
        while (System.nanoTime() < ende) {
            val l = app.ablage.laeufe().filter { it.anlass == anlass && it.bericht.ergebnis != Ergebnis.LAEUFT }
            if (l.size >= anzahl) return app.ablage.lauf(l.first().id)!!
            Thread.sleep(200)
        }
        error("kein Abgleich: " + shell("dumpsys jobscheduler ${app.packageName}").take(6000))
    }
    private fun erfolgreich(l: Lauf) = assertEquals("${l.bericht}", Ergebnis.ERFOLGREICH, l.bericht.ergebnis)

    @Test fun t1_fehlendes_Netzrecht_wird_genannt() {
        assumeTrue(android.os.Build.VERSION.SDK_INT >= 37 && argumente.getString("netzrecht") == "nein")
        try { app.laeufer.teste(konto, passwort); error("ohne Recht verbunden") } catch (x: Fehler) { assertEquals(Fehlerart.BERECHTIGUNG_NETZ, x.art) }
    }

    @Test fun t2_Verbindungstest_und_Keystore() {
        rechte()
        assertEquals("SMB 3.1.1", app.laeufer.teste(konto, passwort))
        val id = app.ablage.speichere(konto, app.tresor.verschluessele(passwort))
        assertEquals(passwort, app.tresor.entschluessele(app.ablage.passwort(id)!!))
    }

    @Test fun t3_Start_von_Hand_ueber_den_Auftragsdienst_samt_Aufnahmeort() {
        val mit = foto("mit-ort.jpg", mitOrt = true); val tief = foto("a/b/tief.jpg"); foto("ü '%.jpg")
        assertTrue(FloatArray(2).let { ExifInterface(mit.path).getLatLong(it) })
        app.laeufer.neuerNasOrdner(app.ablage.konten().single().id, nasOrdner)
        val id = app.laeufer.legeAn(Ordnerpaar(kontoId = app.ablage.konten().single().id, handyOrdner = ordner.path, nasOrdner = nasOrdner), uebernehmen = true)
        // Android führt direkt geschriebene Dateien im Index erst als unfertig. Sie müssen trotzdem dabei sein.
        val v = app.laeufer.vorschau(paar()) { false }
        assertEquals("auslassen=${v.auslassen} uebernehmen=${v.uebernehmen} gefiltert=${v.gefiltert} Index: ${index()}", 3, v.uebertragen.size)
        app.ablage.bestaetige(id)
        // Android nimmt solche Aufträge nur an, solange die App zu sehen ist.
        shell("am start -W -n ${app.packageName}/.HauptActivity"); Thread.sleep(1000)
        assertEquals(Plan.Start.LAEUFT_AN, Plan.starteVonHand(app, listOf(id)))
        val l = warteAufLauf(1, Anlass.HAND); erfolgreich(l)
        assertEquals(3, l.bericht.dateien); assertEquals(perUsb(mit), amNas("mit-ort.jpg")); assertEquals(perUsb(tief), amNas("a/b/tief.jpg")); assertNotNull(amNas("ü '%.jpg"))
        // Der Verlauf zeigt genau diese Dateien, mit kleinen Bildern vom Handy.
        assertEquals(setOf("mit-ort.jpg", "a/b/tief.jpg", "ü '%.jpg"), app.ablage.angekommen(listOf(l)).map { it.pfad }.toSet())
        vorschaubild(mit, 200)!!.let { assertTrue("${it.width}x${it.height}", it.width in 100..400) }; assertNull(vorschaubild(File(ordner, "fehlt.jpg"), 200))
    }

    @Test fun t4_Zeitplan_findet_neue_Fotos_ueber_den_Medienindex() {
        val neu = foto("neu.jpg")
        val unfertig = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "unfertig.jpg"); put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Abgleichtest"); put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg"); put(MediaStore.MediaColumns.IS_PENDING, 1) })!!
        app.contentResolver.openOutputStream(unfertig)!!.use { it.write(ByteArray(1000)) }
        // Der Termin der vollen Stunde soll schon verstrichen sein.
        app.ablage.speichere(paar().copy(zeitplan = Zeitplan.Stuendlich), System.currentTimeMillis() - 2 * 3_600_000)
        Plan.richteEin(app)
        assertNotNull(app.getSystemService(JobScheduler::class.java).getPendingJob(Plan.TAKT))
        Thread.sleep(11_000) // Frische Dateien haben eine Ruhezeit von 10 Sekunden.
        shell("cmd jobscheduler run -f ${app.packageName} ${Plan.TAKT}")
        val l = warteAufLauf(1, Anlass.ZEITPLAN); erfolgreich(l)
        assertEquals("hat alles geprüft statt nur Neues", false, l.bericht.vollstaendigGeprueft)
        assertEquals(1, l.bericht.dateien); assertEquals(perUsb(neu), amNas("neu.jpg")); assertNull(amNas("unfertig.jpg"))
        assertEquals(0, app.laeufer.offen(paar()))
        // Ist die Aufnahme fertig, kommt sie mit.
        app.contentResolver.update(unfertig, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        assertEquals(1, app.laeufer.offen(paar()))
        app.laeufer.laufeAlle(listOf(paar().id), Anlass.HAND, app.laeufer.netz.wlan()) { false }
        val m = app.ablage.letzterLauf(paar().id)!!; erfolgreich(m); assertEquals(1, m.bericht.dateien); assertNotNull(amNas("unfertig.jpg")); assertEquals(0, app.laeufer.offen(paar()))
    }

    @Test fun t5_SR_eecc89_AK_ngj2_Foto_und_Video_vom_NAS_stehen_sofort_in_der_Galerie() {
        val vorlage = foto("vorlage.jpg"); val jpg = vorlage.readBytes(); vorlage.delete(); val mp4 = ByteArray(200_000) { it.toByte() }
        SmbArt(Zugang(konto.adresse, konto.port, konto.freigabe, konto.benutzer, passwort), nasOrdner).verbinde().use { z ->
            z.ordnerAnlegen("VomPC")
            for ((name, daten) in listOf("foto.jpg" to jpg, "film.mp4" to mp4)) z.teildatei(Namen.teilName(name), false, 1).use { it.schreibe(0, daten, daten.size) {}; it.warte(); it.setzeZeit(1_700_000_000_000); it.fertig("VomPC/$name", false) }
        }
        app.laeufer.aendere(paar().copy(richtung = Richtung.BEIDE)); app.ablage.bestaetige(paar().id); Thread.sleep(11_000)
        app.laeufer.laufeAlle(listOf(paar().id), Anlass.HAND, app.laeufer.netz.wlan()) { false }
        val l = app.ablage.lauf(app.ablage.letzterLauf(paar().id)!!.id)!!; erfolgreich(l); assertEquals("${l.bericht}", 2, l.bericht.geholt); assertEquals(0, l.bericht.hochgeladen)
        assertEquals(amNas("VomPC/foto.jpg"), perUsb(File(ordner, "VomPC/foto.jpg"))); assertEquals(amNas("VomPC/film.mp4"), perUsb(File(ordner, "VomPC/film.mp4")))
        // Galerien lesen diese beiden Listen. Unfertige Einträge zeigt Android anderen Apps nicht.
        fun inGalerie(wo: android.net.Uri, name: String) = app.contentResolver.query(wo, arrayOf(MediaStore.MediaColumns.IS_PENDING), "${MediaStore.MediaColumns.DATA}=?", arrayOf(File(ordner, "VomPC/$name").path), null)!!.use { it.moveToFirst() && it.getInt(0) == 0 }
        val ende = System.nanoTime() + 20_000_000_000
        for ((wo, name) in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "foto.jpg", MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "film.mp4")) { while (!inGalerie(wo, name)) { assertTrue("$name fehlt. Index: ${index()}", System.nanoTime() < ende); Thread.sleep(200) } }
    }

    @Test fun t6_SR_36c78f_AK_t9gs_auf_dem_NAS_verschobenes_Foto_steht_auch_in_der_Galerie_am_neuen_Platz() {
        val vorher = amNas("VomPC/foto.jpg")
        SmbArt(Zugang(konto.adresse, konto.port, konto.freigabe, konto.benutzer, passwort), nasOrdner).verbinde().use { z ->
            val korb = Namen.PAPIERKORB + "/2027-01-01_00-00-00_0000"; z.ordnerAnlegen(korb); z.ordnerAnlegen("Umgezogen")
            assertTrue(z.inPapierkorb(z.eintrag("VomPC/foto.jpg")!!, "$korb/foto.jpg")); z.ausPapierkorb("$korb/foto.jpg", "Umgezogen/foto.jpg")
        }
        app.laeufer.laufeAlle(listOf(paar().id), Anlass.HAND, app.laeufer.netz.wlan()) { false }
        val l = app.ablage.lauf(app.ablage.letzterLauf(paar().id)!!.id)!!; erfolgreich(l); assertEquals("${l.bericht}", listOf(1, 0), listOf(l.bericht.verschoben, l.bericht.dateien))
        assertEquals(vorher, perUsb(File(ordner, "Umgezogen/foto.jpg"))); assertTrue(!File(ordner, "VomPC/foto.jpg").exists())
        fun inGalerie(pfad: String) = app.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns.IS_PENDING), "${MediaStore.MediaColumns.DATA}=?", arrayOf(File(ordner, pfad).path), null)!!.use { it.moveToFirst() && it.getInt(0) == 0 }
        val ende = System.nanoTime() + 20_000_000_000
        while (!inGalerie("Umgezogen/foto.jpg") || inGalerie("VomPC/foto.jpg")) { assertTrue("Index: ${index()}", System.nanoTime() < ende); Thread.sleep(200) }
    }

    /** Das Ladegerät ist hier nur vorgetäuscht, und der Test weckt die App selbst. Wann Android das tut, zeigt erst das Handy. */
    @Test fun t7_SR_3c70f8_AK_qm41_Anstecken_startet_den_Abgleich_einmal() {
        fun laeufe() = app.ablage.laeufe().count { it.anlass == Anlass.ZEITPLAN }
        fun wecke(auftrag: Int) { shell("cmd jobscheduler run -f ${app.packageName} $auftrag"); Thread.sleep(3000) }
        try {
            shell("cmd battery unplug"); Thread.sleep(1000)
            app.laeufer.aendere(paar().copy(zeitplan = Zeitplan.BeimLaden)); Plan.richteEin(app); val vorher = laeufe()
            val neu = foto("angesteckt.jpg"); Thread.sleep(11_000)
            wecke(Plan.TAKT); assertEquals("ohne Ladegerät", vorher, laeufe())
            shell("cmd battery set ac 1"); shell("cmd battery set status 2"); Thread.sleep(1000)
            wecke(Plan.LADEN); val l = warteAufLauf(vorher + 1, Anlass.ZEITPLAN); erfolgreich(l); assertEquals(perUsb(neu), amNas("angesteckt.jpg"))
            wecke(Plan.LADEN); wecke(Plan.TAKT); assertEquals("am selben Ladegerät", vorher + 1, laeufe())
        } finally { shell("cmd battery reset") }
    }

    /** Läuft nach einem Update über die vorhandene App, siehe tools/emulator.sh. */
    @Test fun t9_SR_737244_AK_sr15_nach_dem_Update_ist_alles_noch_da() {
        assumeTrue(argumente.getString("nachUpdate") == "ja")
        assertEquals(konto.copy(id = app.ablage.konten().single().id), app.ablage.konten().single())
        assertEquals("kein Release-Build", 0, app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)
        assertEquals(999L, app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode)
        app.laeufer.laufeAlle(listOf(paar().id), Anlass.HAND, app.laeufer.netz.wlan()) { false }
        val l = app.ablage.letzterLauf(paar().id)!!; erfolgreich(l); assertEquals(0, l.bericht.dateien); assertEquals(0, l.bericht.uebernommen)
    }

    private fun rechte() {
        for (r in listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "ACCESS_MEDIA_LOCATION", "POST_NOTIFICATIONS") + if (android.os.Build.VERSION.SDK_INT >= 37) listOf("ACCESS_LOCAL_NETWORK") else emptyList())
            inst.uiAutomation.grantRuntimePermission(app.packageName, "android.permission.$r")
        shell("appops set --uid ${app.packageName} MANAGE_EXTERNAL_STORAGE allow"); Thread.sleep(500)
        assertNull(app.fehlendesLeserecht()); assertTrue(app.darfLokalesNetz())
    }
}
