package de.fotoabgleich.app

import android.database.sqlite.SQLiteDatabase
import de.fotoabgleich.kern.Filter
import de.fotoabgleich.kern.Filterart
import de.fotoabgleich.kern.Konfliktregel
import de.fotoabgleich.kern.OrdnerZiel
import de.fotoabgleich.kern.Richtung
import de.fotoabgleich.kern.Zeitplan
import org.junit.Test
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Die Version 1.1 der App legt ihre Datenbank mit Fassung 1 an. Ein Update darf daran nichts verlieren. */
class FassungEinsTest : AppTest() {
    @Test fun `eine Datenbank von Version 1 behaelt Konto, Ordnerpaar, Gedaechtnis und Verlauf`() {
        for (n in listOf("a.jpg", "b.jpg")) { foto("Kamera", n); java.io.File(nas, "Kamera").mkdirs() }
        fun wert(f: java.io.File) = "${f.length()}, ${f.lastModified()}"
        val datei = app.getDatabasePath("fotoabgleich.db")
        app.ablage.close(); android.database.sqlite.SQLiteDatabase.deleteDatabase(datei); datei.parentFile!!.mkdirs()
        // a.jpg kennt das Gedächtnis schon, b.jpg noch nicht.
        val amNas = java.io.File(nas, "Kamera/a.jpg").apply { writeText("a.jpg"); setLastModified(1_700_000_000_000) }
        java.io.File(nas, "Kamera/.fotoabgleich").mkdirs()
        de.fotoabgleich.kern.Abgleich.richteEin(OrdnerZiel(java.io.File(nas, "Kamera")), "kennung-1")
        SQLiteDatabase.openOrCreateDatabase(datei, null).use { db ->
            legeFassungEinsAn(db); db.version = 1
            db.execSQL("INSERT INTO konto VALUES(4, 'nas.example', 445, 'fotos', 'ich', ?)", arrayOf<Any>(app.tresor.verschluessele("geheim")))
            db.execSQL("INSERT INTO paar(id, kennung, konto_id, handy, nas, filter, videos_pruefen, bestaetigt, zeitplan, nur_laden, wlans, zeitplan_seit, vollstaendig, geprueft, marke, freigegeben, gewarnt) " +
                "VALUES(7, 'kennung-1', 4, ?, 'Kamera', ?, 1, 1, ?, 0, '[]', 5, 1000, 1000, 'm|1', 3, 0)", arrayOf<Any>(handy("Kamera").path, FILTER, PLAN))
            db.execSQL("INSERT INTO stand VALUES(7, 'a.jpg', ${wert(java.io.File(handy("Kamera"), "a.jpg"))}, 'a.jpg', ${wert(amNas)}, '${java.security.MessageDigest.getInstance("SHA-256").digest("a.jpg".toByteArray()).joinToString("") { "%02x".format(it) }}', 0, 0, 0)")
            db.execSQL("INSERT INTO lauf VALUES(9, 7, 'Kamera', 'HAND', 1000, 1, 'ERFOLGREICH', 50, 10, 40, 1, 5, 0, 1, NULL, '', 0, 0)")
            db.execSQL("INSERT INTO meldung VALUES(9, 'a.jpg', 'UEBERTRAGEN', '')")
        }

        val p = app.ablage.paare().single()
        assertEquals(listOf<Any?>(7L, "kennung-1", 4L, "Kamera", Richtung.ZUM_NAS, Konfliktregel.BEIDE_BEHALTEN, true, 1000L), listOf<Any?>(p.id, p.kennung, p.kontoId, p.nasOrdner, p.richtung, p.konfliktregel, p.bestaetigt, p.zuletztVollstaendig))
        assertEquals(Zeitplan.Taeglich(LocalTime.of(2, 0)), p.zeitplan); assertEquals(listOf(Filter(Filterart.ENDUNG, "tmp", true)), p.filter)
        assertEquals("geheim", app.tresor.entschluessele(app.ablage.passwort(4)!!))
        app.ablage.gedaechtnis(7).let { g -> assertEquals("a.jpg", g.staende().single().pfad); assertEquals("m|1", g.marke); assertEquals(3, g.freigegebeneErsetzungen) }
        assertNotNull(app.ablage.lauf(9)).bericht.let { assertEquals(listOf(1, 0, 1), listOf(it.dateien, it.geholt, it.hochgeladen)); assertEquals("a.jpg", it.meldungen.single().pfad) }

        // Der nächste Abgleich macht dort weiter, wo der letzte aufgehört hat.
        vonHand(7); assertEquals(1, letzter(7)!!.dateien); assertEquals(listOf("a.jpg", "b.jpg"), amNas("Kamera"))
        // Und die neue Richtung lässt sich einstellen.
        java.io.File(nas, "Kamera/c.jpg").writeText("c"); app.laeufer.aendere(app.ablage.paar(7)!!.copy(richtung = Richtung.BEIDE)); app.ablage.bestaetige(7)
        jetzt += 1000; vonHand(7); assertEquals(1, letzter(7)!!.geholt); assertEquals("c", java.io.File(handy("Kamera"), "c.jpg").readText())
    }

    private companion object {
        const val FILTER = """[{"art":"ENDUNG","wert":"tmp","aus":true}]"""; const val PLAN = "02:00"
    }

    /** Wörtlich aus Version 1.1. Nicht anpassen, wenn sich die Datenbank ändert. */
    private fun legeFassungEinsAn(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE konto(id INTEGER PRIMARY KEY, adresse TEXT NOT NULL, port INTEGER NOT NULL, freigabe TEXT NOT NULL, benutzer TEXT NOT NULL, passwort BLOB NOT NULL)")
        db.execSQL(
            "CREATE TABLE paar(id INTEGER PRIMARY KEY, kennung TEXT NOT NULL UNIQUE, konto_id INTEGER NOT NULL REFERENCES konto(id) ON DELETE RESTRICT, handy TEXT NOT NULL, nas TEXT NOT NULL, " +
                "richtung TEXT NOT NULL DEFAULT 'zum-nas', filter TEXT NOT NULL, videos_pruefen INTEGER NOT NULL, bestaetigt INTEGER NOT NULL, zeitplan TEXT, nur_laden INTEGER NOT NULL, wlans TEXT NOT NULL, " +
                "zeitplan_seit INTEGER NOT NULL, vollstaendig INTEGER, geprueft INTEGER, marke TEXT, freigegeben INTEGER NOT NULL DEFAULT 0, gewarnt INTEGER NOT NULL DEFAULT 0)"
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
                "ersetzen_offen INTEGER NOT NULL, unterbrochen INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX lauf_beginn ON lauf(paar_id, beginn)")
        db.execSQL("CREATE TABLE meldung(lauf_id INTEGER NOT NULL REFERENCES lauf(id) ON DELETE CASCADE, pfad TEXT NOT NULL, art TEXT NOT NULL, grund TEXT NOT NULL)")
        db.execSQL("CREATE INDEX meldung_lauf ON meldung(lauf_id)")
        db.execSQL("CREATE TABLE einstellung(name TEXT PRIMARY KEY, wert TEXT NOT NULL) WITHOUT ROWID")
    }
}
