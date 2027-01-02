package de.fotoabgleich.app

import android.database.sqlite.SQLiteDatabase
import de.fotoabgleich.kern.Filter
import de.fotoabgleich.kern.Filterart
import de.fotoabgleich.kern.Konfliktregel
import de.fotoabgleich.kern.OrdnerZiel
import de.fotoabgleich.kern.Richtung
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Fassung 2 der Datenbank kennt beide Richtungen, aber noch keine Löschungen. */
class FassungZweiTest : AppTest() {
    @Test fun `eine Datenbank der Fassung 2 behaelt alles und uebertraegt weiter keine Loeschungen`() {
        foto("Kamera", "a.jpg"); java.io.File(nas, "Kamera").mkdirs(); val amNas = java.io.File(nas, "Kamera/weg.jpg").apply { writeText("weg.jpg"); setLastModified(1_700_000_000_000) }
        de.fotoabgleich.kern.Abgleich.richteEin(OrdnerZiel(java.io.File(nas, "Kamera")), "kennung-2")
        val datei = app.getDatabasePath("fotoabgleich.db"); app.ablage.close(); SQLiteDatabase.deleteDatabase(datei); datei.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(datei, null).use { db ->
            legeFassungZweiAn(db); db.version = 2
            db.execSQL("INSERT INTO konto VALUES(4, 'nas.example', 445, 'fotos', 'ich', ?)", arrayOf<Any>(app.tresor.verschluessele("geheim")))
            db.execSQL("INSERT INTO paar VALUES(7, 'kennung-2', 4, ?, 'Kamera', 'beide', ?, 1, 1, NULL, 0, '[]', 5, 1000, 1000, 'm|1', 3, 0, 'NAS_GEWINNT')", arrayOf<Any>(handy("Kamera").path, """[{"art":"ENDUNG","wert":"tmp","aus":true}]"""))
            // weg.jpg war schon abgeglichen und wurde unter der alten Version auf dem Handy gelöscht.
            val sha = java.security.MessageDigest.getInstance("SHA-256").digest("weg.jpg".toByteArray()).joinToString("") { "%02x".format(it) }
            db.execSQL("INSERT INTO stand VALUES(7, 'weg.jpg', 7, ${amNas.lastModified()}, 'weg.jpg', 7, ${amNas.lastModified()}, '$sha', 0, 0, 0)")
            db.execSQL("INSERT INTO lauf VALUES(9, 7, 'Kamera', 'HAND', 1000, 1, 'ERFOLGREICH', 50, 10, 40, 3, 5, 0, 1, NULL, '', 0, 0, 2)")
        }
        val p = app.ablage.paare().single()
        assertEquals(listOf<Any?>(7L, Richtung.BEIDE, Konfliktregel.NAS_GEWINNT, true, false), listOf<Any?>(p.id, p.richtung, p.konfliktregel, p.bestaetigt, p.loeschen)); assertEquals(listOf(Filter(Filterart.ENDUNG, "tmp", true)), p.filter)
        app.ablage.gedaechtnis(7).let { g -> assertEquals("weg.jpg", g.staende().single().pfad); assertEquals("m|1", g.marke); assertEquals(3, g.freigegebeneErsetzungen); assertEquals(false, g.loeschenBereit) }
        assertNotNull(app.ablage.lauf(9)).bericht.let { assertEquals(listOf(3, 2, 0, 0), listOf(it.dateien, it.geholt, it.geloescht, it.loeschenOffen)) }

        vonHand(7); assertEquals(listOf("a.jpg", "weg.jpg"), amNas("Kamera"))
        // Auch nach dem Einschalten bleibt, was vorher gelöscht war. Was danach gelöscht wird, folgt.
        app.laeufer.aendere(app.ablage.paar(7)!!.copy(loeschen = true)); repeat(2) { jetzt += 1000; vonHand(7) }; assertEquals(listOf("a.jpg", "weg.jpg"), amNas("Kamera"))
        foto("Kamera", "b.jpg"); jetzt += 1000; vonHand(7); java.io.File(handy("Kamera"), "b.jpg").delete(); jetzt += 1000; vonHand(7)
        assertEquals(listOf("a.jpg", "weg.jpg"), amNas("Kamera")); assertEquals(1, letzter(7)!!.geloescht)
    }

    /** Wörtlich aus Fassung 2. Nicht anpassen, wenn sich die Datenbank ändert. */
    private fun legeFassungZweiAn(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE konto(id INTEGER PRIMARY KEY, adresse TEXT NOT NULL, port INTEGER NOT NULL, freigabe TEXT NOT NULL, benutzer TEXT NOT NULL, passwort BLOB NOT NULL)")
        db.execSQL(
            "CREATE TABLE paar(id INTEGER PRIMARY KEY, kennung TEXT NOT NULL UNIQUE, konto_id INTEGER NOT NULL REFERENCES konto(id) ON DELETE RESTRICT, handy TEXT NOT NULL, nas TEXT NOT NULL, " +
                "richtung TEXT NOT NULL DEFAULT 'zum-nas', filter TEXT NOT NULL, videos_pruefen INTEGER NOT NULL, bestaetigt INTEGER NOT NULL, zeitplan TEXT, nur_laden INTEGER NOT NULL, wlans TEXT NOT NULL, " +
                "zeitplan_seit INTEGER NOT NULL, vollstaendig INTEGER, geprueft INTEGER, marke TEXT, freigegeben INTEGER NOT NULL DEFAULT 0, gewarnt INTEGER NOT NULL DEFAULT 0, konflikt TEXT NOT NULL DEFAULT 'BEIDE_BEHALTEN')"
        )
        db.execSQL(
            "CREATE TABLE stand(paar_id INTEGER NOT NULL REFERENCES paar(id) ON DELETE CASCADE, pfad TEXT NOT NULL, handy_groesse INTEGER NOT NULL, handy_zeit INTEGER NOT NULL, nas_pfad TEXT NOT NULL, " +
                "nas_groesse INTEGER NOT NULL, nas_zeit INTEGER NOT NULL, sha TEXT NOT NULL, fehlt INTEGER NOT NULL, erneut INTEGER NOT NULL, handy_weg INTEGER NOT NULL, PRIMARY KEY(paar_id, pfad)) WITHOUT ROWID"
        )
        db.execSQL("CREATE TABLE teil(paar_id INTEGER NOT NULL REFERENCES paar(id) ON DELETE CASCADE, pfad TEXT NOT NULL, groesse INTEGER NOT NULL, zeit INTEGER NOT NULL, bestaetigt INTEGER NOT NULL, PRIMARY KEY(paar_id, pfad)) WITHOUT ROWID")
        db.execSQL("CREATE TABLE ersetzung(paar_id INTEGER NOT NULL REFERENCES paar(id) ON DELETE CASCADE, zeit INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX ersetzung_zeit ON ersetzung(paar_id, zeit)")
        db.execSQL("CREATE TABLE nachholen(paar_id INTEGER NOT NULL REFERENCES paar(id) ON DELETE CASCADE, pfad TEXT NOT NULL, PRIMARY KEY(paar_id, pfad)) WITHOUT ROWID")
        db.execSQL(
            "CREATE TABLE lauf(id INTEGER PRIMARY KEY, paar_id INTEGER NOT NULL, name TEXT NOT NULL, anlass TEXT NOT NULL, beginn INTEGER NOT NULL, voll INTEGER NOT NULL, ergebnis TEXT NOT NULL, dauer INTEGER NOT NULL, " +
                "pruefen INTEGER NOT NULL, uebertragen INTEGER NOT NULL, dateien INTEGER NOT NULL, bytes INTEGER NOT NULL, uebernommen INTEGER NOT NULL, geprueft INTEGER NOT NULL, fehlerart TEXT, text TEXT NOT NULL, " +
                "ersetzen_offen INTEGER NOT NULL, unterbrochen INTEGER NOT NULL, geholt INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL("CREATE INDEX lauf_beginn ON lauf(paar_id, beginn)")
        db.execSQL("CREATE TABLE meldung(lauf_id INTEGER NOT NULL REFERENCES lauf(id) ON DELETE CASCADE, pfad TEXT NOT NULL, art TEXT NOT NULL, grund TEXT NOT NULL)")
        db.execSQL("CREATE INDEX meldung_lauf ON meldung(lauf_id)")
        db.execSQL("CREATE TABLE einstellung(name TEXT PRIMARY KEY, wert TEXT NOT NULL) WITHOUT ROWID")
    }
}
