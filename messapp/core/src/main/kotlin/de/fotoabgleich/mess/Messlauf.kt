package de.fotoabgleich.mess

import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt

/** Was der Messkern von seiner Umgebung braucht. Auf dem Handy liefert das die App, im Test die Kommandozeile. */
class Umgebung(
    val zugang: Zugang,
    /** Vorhandener Ordner auf dem NAS innerhalb der Freigabe, leer = Freigabe selbst. */
    val nasOrdner: String,
    /** Testordner auf dem Handy. Alles, was die App anlegt oder löscht, liegt darin. */
    val handyOrdner: File,
    val netzinfo: () -> String = { "" },
    val abbruch: () -> Boolean = { false },
    val melde: (String) -> Unit,
)

class Umfang(
    val platzhalter: Int = 20_000,
    val fotosMaxMb: Int = 400,
    val videosMaxMb: Int = 1200,
    val limitSekunden: Int = 45,
    val runden: Int = 3,
)

private const val MARKER = ".messapp-testordner"
private val FOTO = setOf("jpg", "jpeg", "heic", "heif", "png", "dng")
private val VIDEO = setOf("mp4", "mov", "mkv", "3gp", "webm")

class Messlauf(private val u: Umgebung, private val umfang: Umfang = Umfang()) {
    private val nas = if (u.nasOrdner.isBlank()) "messapp-test" else u.nasOrdner.trim('/', '\\').replace('\\', '/') + "/messapp-test"
    private val platzhalterHandy = File(u.handyOrdner, "platzhalter")
    private val fotos = File(u.handyOrdner, "fotos")
    private val videos = File(u.handyOrdner, "videos")
    private val herunter = File(u.handyOrdner, "herunter")
    private val ergebnisse = File(u.handyOrdner, "ergebnisse")
    private val einfach = Einstellung("einfach")
    private val viele = Einstellung("viele", verbindungen = 8)

    private fun pruefeAbbruch() { if (u.abbruch()) throw Abgebrochen() }
    private fun f(x: Double, stellen: Int = 1) = String.format(Locale.GERMANY, "%.${stellen}f", x)

    // ---------- Verbindungstest ----------

    fun verbindungTesten() {
        for (e in listOf(einfach, einfach.copy(smb3 = true))) {
            try {
                SmbVerbindung(u.zugang, e).use { v ->
                    u.melde("Verbunden über ${v.dialekt}, Server verlangt Signatur: ${if (v.serverVerlangtSignatur) "ja" else "nein"}, frei: ${v.freierPlatz() / 1_000_000_000} GB")
                    testordnerAnlegen(v)
                }
            } catch (x: Exception) {
                if (!e.smb3) throw x
                u.melde("SMB 3 geht nicht: ${beschreibe(x)}")
            }
        }
        u.melde("Testordner auf dem NAS ist bereit: $nas")
    }

    /** Benutzt nur einen selbst angelegten Ordner. Ein fremder Ordner gleichen Namens wird nie angefasst. */
    private fun testordnerAnlegen(v: SmbVerbindung) {
        if (u.nasOrdner.isNotBlank() && !v.ordnerDa(u.nasOrdner.trim('/', '\\')))
            throw IOException("Den Ordner \"${u.nasOrdner}\" gibt es in der Freigabe nicht")
        if (!v.ordnerDa(nas)) {
            v.ordnerAnlegen(nas)
            v.kleineDatei("$nas/$MARKER", "Testordner der Mess-App".toByteArray(), System.currentTimeMillis())
        } else if (!v.dateiDa("$nas/$MARKER")) {
            throw IOException("Der Ordner $nas existiert, stammt aber nicht von dieser App")
        }
    }

    private fun handyordnerAnlegen() {
        val marker = File(u.handyOrdner, MARKER)
        if (u.handyOrdner.exists() && !marker.exists() && u.handyOrdner.list()?.isNotEmpty() != false)
            throw IOException("Der Ordner ${u.handyOrdner} existiert, stammt aber nicht von dieser App")
        if (!u.handyOrdner.isDirectory && !u.handyOrdner.mkdirs()) throw IOException("${u.handyOrdner} lässt sich nicht anlegen")
        marker.writeText("Testordner der Mess-App")
        File(u.handyOrdner, ".nomedia").createNewFile()
        listOf(platzhalterHandy, fotos, videos, herunter, ergebnisse).forEach { it.mkdirs() }
    }

    // ---------- Vorbereiten ----------

    /** Kopiert neueste Fotos und Videos aus [kamera] (nur lesend) und legt auf beiden Seiten Platzhalter an. */
    fun vorbereiten(kamera: File?) {
        handyordnerAnlegen()
        SmbVerbindung(u.zugang, einfach).use { testordnerAnlegen(it) }
        val bedarf = (umfang.fotosMaxMb + umfang.videosMaxMb) * 2L * MB + 500L * MB
        if (u.handyOrdner.usableSpace < bedarf) throw IOException("Auf dem Handy ist zu wenig Platz, nötig sind ${bedarf / 1_000_000_000 + 1} GB")

        val alle = if (kamera?.isDirectory == true) listeHandy(kamera).sortedByDescending { it.zeit } else emptyList()
        kopiere(kamera, alle, FOTO, fotos, umfang.fotosMaxMb, 200)
        kopiere(kamera, alle, VIDEO, videos, umfang.videosMaxMb, 20)
        fuelleAuf(fotos, "kunstfoto", "jpg", 4, umfang.fotosMaxMb / 2)
        fuelleAuf(videos, "kunstvideo", "mp4", umfang.videosMaxMb / 6, umfang.videosMaxMb * 5 / 6)

        u.melde("Lege ${umfang.platzhalter} kleine Platzhalter auf dem Handy an, das kann ein paar Minuten dauern …")
        var zeitGesetzt = true
        for ((i, e) in platzhalterListe().withIndex()) {
            if (i % 500 == 0) pruefeAbbruch()
            if (i > 0 && i % 5000 == 0) u.melde("  $i fertig")
            val d = File(platzhalterHandy, e.pfad)
            if (d.length() == e.groesse) continue
            d.parentFile!!.mkdirs()
            d.writeBytes(ByteArray(e.groesse.toInt()))
            d.setLastModified(e.zeit)
            if (abs(d.lastModified() - e.zeit) > 2000) zeitGesetzt = false
        }
        if (!zeitGesetzt) u.melde("Hinweis: Dieses Handy lässt das Änderungsdatum von Dateien nicht setzen")

        u.melde("Lege dieselben Platzhalter auf dem NAS an …")
        // Maßgeblich ist, was das Handy wirklich meldet, auch falls sich das Datum nicht setzen ließ.
        val soll = listeHandy(platzhalterHandy).sortedBy { it.pfad.substringAfterLast('/') }
        // Die letzten 11 fehlen auf dem NAS absichtlich: wie in einem typischen Lauf sind 11 Dateien neu.
        val amNas = soll.dropLast(NEUE)
        val vergleich = SmbVerbindung(u.zugang, einfach).use { v ->
            soll.map { it.pfad.substringBeforeLast('/') }.distinct().forEach { v.ordnerAnlegen("$nas/platzhalter/$it") }
            vergleiche(amNas, v.liste("$nas/platzhalter")).also { x ->
                (x.geaendert + x.nurNas).forEach { v.dateiLoeschen("$nas/platzhalter/${it.pfad}") }
            }
        }
        val fehlend = vergleich.neu + vergleich.geaendert
        if (fehlend.isNotEmpty()) {
            val r = messe(u.zugang, viele, fehlend, 1800, u.abbruch) { v, e, _, _ ->
                v.kleineDatei("$nas/platzhalter/${e.pfad}", ByteArray(e.groesse.toInt()), e.zeit)
            }
            pruefeAbbruch()
            if (r.fehler.isNotEmpty()) throw IOException("Platzhalter auf dem NAS: ${r.fehler.first()}")
            u.melde("${r.dateien} Platzhalter in ${r.sekunden.roundToInt()} s angelegt (${(r.dateien / r.sekunden).roundToInt()} je Sekunde)")
        }
        u.melde("Vorbereitung fertig: ${beschreibeOrdner(fotos, "Fotos")}, ${beschreibeOrdner(videos, "Videos")}")
    }

    private fun beschreibeOrdner(o: File, was: String): String {
        val l = listeHandy(o)
        return "${l.size} $was mit ${l.sumOf { it.groesse } / 1_000_000} MB"
    }

    private fun platzhalterListe(): List<Eintrag> = (0 until umfang.platzhalter).map { i ->
        // Die Hälfte liegt in einem großen Ordner wie bei der Kamera, der Rest in Ordnern zu je 500.
        val ordner = if (i % 2 == 0) "Kamera" else "Album-%03d".format(i / 1000)
        Eintrag("$ordner/IMG_%06d.jpg".format(i), 200L + i % 800, 1_700_000_000_000L + i * 61_000L)
    }

    private fun kopiere(wurzel: File?, alle: List<Eintrag>, endungen: Set<String>, ziel: File, maxMb: Int, maxZahl: Int) {
        if (listeHandy(ziel).isNotEmpty() || wurzel == null) return
        var summe = 0L
        var zahl = 0
        for (e in alle) {
            if (e.pfad.substringAfterLast('.', "").lowercase() !in endungen || e.groesse == 0L) continue
            if (e.pfad.split('/').any { it.startsWith(".") }) continue
            if (zahl >= maxZahl) break
            if (summe + e.groesse > maxMb.toLong() * MB) continue
            pruefeAbbruch()
            val kopie = File(ziel, "%03d-%s".format(zahl, e.pfad.substringAfterLast('/')))
            File(wurzel, e.pfad).copyTo(kopie)
            kopie.setLastModified(e.zeit)
            summe += e.groesse
            zahl++
        }
        u.melde("$zahl Dateien nach ${ziel.name} kopiert (${summe / 1_000_000} MB)")
    }

    /** Ergänzt Zufallsdaten, falls auf dem Handy zu wenig passende Dateien liegen. */
    private fun fuelleAuf(ziel: File, name: String, endung: String, mbJeDatei: Int, mindestMb: Int) {
        var da = listeHandy(ziel).sumOf { it.groesse }
        var i = 0
        val zufall = Random(42)
        val block = ByteArray(MB)
        while (da < mindestMb.toLong() * MB) {
            pruefeAbbruch()
            val d = File(ziel, "$name-${i++}.$endung")
            if (d.exists()) continue
            d.outputStream().use { aus -> repeat(maxOf(1, mbJeDatei)) { zufall.nextBytes(block); aus.write(block) } }
            da += d.length()
        }
        if (i > 0) u.melde("$i künstliche Dateien in ${ziel.name} ergänzt")
    }

    // ---------- Messen ----------

    private lateinit var csv: File

    private fun notiere(runde: Int, test: String, e: Einstellung?, r: Ergebnis) {
        val name = e?.name ?: "-"
        val fehler = r.fehler.firstOrNull()?.replace(';', ',')?.replace('\n', ' ') ?: ""
        csv.appendText(
            listOf(runde, test, name, r.dialekt, r.dateien, r.bytes, f(r.sekunden, 2), f(r.mbProSekunde), if (r.zeitlimit) "ja" else "nein", r.fehler.size, fehler, u.netzinfo().replace(';', ','))
                .joinToString(";") + "\n"
        )
        val tempo = if (r.bytes > 0) ", ${f(r.mbProSekunde)} MB/s" else ""
        val zusatz = (if (r.zeitlimit) ", Zeitlimit" else "") + (if (r.fehler.isNotEmpty()) ", FEHLER: ${r.fehler.first()}" else "")
        u.melde("$test · $name: ${r.dateien} Dateien in ${f(r.sekunden)} s$tempo$zusatz")
    }

    fun messen(): File {
        if (!File(u.handyOrdner, MARKER).exists()) throw IOException("Bitte zuerst vorbereiten")
        csv = File(ergebnisse, "messung-${System.currentTimeMillis() / 1000}.csv")
        csv.writeText("runde;test;einstellung;protokoll;dateien;bytes;sekunden;mb_pro_s;zeitlimit;fehler;erster_fehler;netz\n")
        SmbVerbindung(u.zugang, einfach).use { testordnerAnlegen(it); aufraeumenNas(it, listOf("hoch")) }
        handyTempo()
        for (runde in 1..umfang.runden) {
            u.melde("— Runde $runde von ${umfang.runden} · ${u.netzinfo()} —")
            abgleichMessen(runde)
            transferMessen(runde, "Fotos", fotos, FOTO_VARIANTEN.filter { runde == 1 || it.jedeRunde })
            transferMessen(runde, "Videos", videos, VIDEO_VARIANTEN.filter { runde == 1 || it.jedeRunde })
        }
        u.melde("Messung fertig. Ergebnisse: ${csv.name}")
        return csv
    }

    /** Wie schnell das Handy selbst lesen und Prüfsummen rechnen kann, als Obergrenze. */
    private fun handyTempo() {
        val dateien = listeHandy(videos)
        val start = System.nanoTime()
        dateien.forEach { sha256(File(videos, it.pfad), u.abbruch) }
        notiere(0, "Nur Handy: lesen und Prüfsumme", null, Ergebnis(dateien.size, dateien.sumOf { it.groesse }, (System.nanoTime() - start) / 1e9, false, emptyList(), "-"))
    }

    private fun abgleichMessen(runde: Int) {
        pruefeAbbruch()
        fun sek(von: Long) = (System.nanoTime() - von) / 1e9
        val start = System.nanoTime()
        val handy = listeHandy(platzhalterHandy)
        val handyZeit = sek(start)
        val nasStart = System.nanoTime()
        val v = SmbVerbindung(u.zugang, einfach)
        v.use {
            val amNas = it.liste("$nas/platzhalter")
            val nasZeit = sek(nasStart)
            val vergleich = vergleiche(handy, amNas)
            val pruefZeit = sek(start)
            notiere(runde, "20.000 prüfen: Handy auflisten", null, Ergebnis(handy.size, 0, handyZeit, false, emptyList(), "-"))
            notiere(runde, "20.000 prüfen: NAS auflisten", einfach, Ergebnis(amNas.size, 0, nasZeit, false, emptyList(), it.dialekt))
            val abweichung = if (vergleich.neu.size == NEUE && vergleich.geaendert.isEmpty() && vergleich.nurNas.isEmpty()) emptyList()
            else listOf("erwartet $NEUE neue, gefunden ${vergleich.neu.size} neu, ${vergleich.geaendert.size} geändert, ${vergleich.nurNas.size} nur auf dem NAS")
            notiere(runde, "20.000 prüfen: gesamt", einfach, Ergebnis(handy.size, 0, pruefZeit, false, abweichung, it.dialekt))

            val fehler = ArrayList<String>()
            val kopiert = ArrayList<String>()
            for (n in vergleich.neu.take(NEUE)) {
                val ziel = "$nas/platzhalter/${n.pfad}"
                try {
                    it.hochladen(File(platzhalterHandy, n.pfad), ziel, u.abbruch) {}
                    kopiert += ziel
                } catch (x: Exception) { fehler += beschreibe(x) }
            }
            notiere(runde, "Ganzer Lauf: 20.000 prüfen, $NEUE neue übertragen", einfach, Ergebnis(kopiert.size, 0, sek(start), false, fehler, it.dialekt))
            // Ausgangslage für die nächste Runde wiederherstellen.
            kopiert.forEach { p -> it.dateiLoeschen(p) }
        }
    }

    private fun transferMessen(runde: Int, was: String, ordner: File, varianten: List<Einstellung>) {
        val dateien = listeHandy(ordner).sortedByDescending { it.groesse }
        for (e in varianten) {
            pruefeAbbruch()
            val ziel = "$nas/hoch/${was.lowercase()}"
            val lokal = File(herunter, was.lowercase())
            try {
                SmbVerbindung(u.zugang, einfach).use { it.ordnerAnlegen(ziel) }
                val hoch = messe(u.zugang, e, dateien, umfang.limitSekunden, u.abbruch) { v, d, stopp, zaehle ->
                    v.hochladen(File(ordner, d.pfad), "$ziel/${d.pfad}", stopp, zaehle)
                }
                notiere(runde, "$was Handy → NAS", e, hoch)
                pruefeAbbruch()
                val amNas = SmbVerbindung(u.zugang, einfach).use { it.liste(ziel) }.filter { !it.pfad.startsWith(".") }.sortedByDescending { it.groesse }
                if (amNas.isNotEmpty()) {
                    lokal.mkdirs()
                    val runter = messe(u.zugang, e, amNas, umfang.limitSekunden, u.abbruch) { v, d, stopp, zaehle ->
                        v.herunterladen("$ziel/${d.pfad}", d.zeit, File(lokal, d.pfad), stopp, zaehle)
                    }
                    notiere(runde, "$was NAS → Handy", e, runter)
                }
            } catch (x: Abgebrochen) {
                throw x
            } catch (x: Exception) {
                // Eine Einstellung, die der Server ablehnt, soll die übrigen Messungen nicht verhindern.
                notiere(runde, was, e, Ergebnis(0, 0, 0.0, false, listOf(beschreibe(x)), "-"))
            } finally {
                lokal.listFiles()?.forEach { it.delete() }
                runCatching { SmbVerbindung(u.zugang, einfach).use { aufraeumenNas(it, listOf("hoch")) } }
                    .onFailure { u.melde("Aufräumen auf dem NAS gescheitert: ${beschreibe(it)}") }
            }
        }
    }

    // ---------- Aufnahmeort ----------

    /** Lädt ein Original mit Standort hoch. [hatOrt] prüft, ob die App den Ort in der Datei lesen kann. */
    fun aufnahmeortTesten(kamera: File, hatOrt: (File) -> Boolean) {
        handyordnerAnlegen()
        val kandidaten = listeHandy(kamera).filter { it.pfad.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "heic") }
            .sortedByDescending { it.zeit }.take(500)
        val e = kandidaten.firstOrNull { pruefeAbbruch(); hatOrt(File(kamera, it.pfad)) }
            ?: throw IOException("Unter den ${kandidaten.size} neuesten Fotos hat keines einen lesbaren Aufnahmeort")
        val original = File(kamera, e.pfad)
        SmbVerbindung(u.zugang, einfach.copy(pruefen = true)).use { v ->
            testordnerAnlegen(v)
            v.ordnerAnlegen("$nas/ort")
            val ziel = "$nas/ort/${System.currentTimeMillis() / 1000}-${original.name}"
            val summe = v.hochladen(original, ziel, u.abbruch) {}
            val text = "Original: ${original.path}\nKopie: $ziel\nSHA-256 der NAS-Kopie: $summe"
            File(ergebnisse, "aufnahmeort.txt").writeText(text + "\n")
            u.melde("Aufnahmeort lesbar. $text")
        }
    }

    // ---------- Aufräumen ----------

    private fun aufraeumenNas(v: SmbVerbindung, nur: List<String>?) {
        if (!v.ordnerDa(nas)) return
        if (!v.dateiDa("$nas/$MARKER")) throw IOException("$nas stammt nicht von dieser App")
        fun leere(pfad: String) {
            for (d in v.liste(pfad)) v.dateiLoeschen("$pfad/${d.pfad}")
            fun ordner(p: String) { v.unterordner(p).forEach { ordner("$p/$it") }; v.leerenOrdnerLoeschen(p) }
            ordner(pfad)
        }
        (nur ?: listOf("hoch", "ort", "platzhalter")).filter { v.ordnerDa("$nas/$it") }.forEach { leere("$nas/$it") }
    }

    /** Entfernt alles, was die App angelegt hat, außer den Ergebnissen. */
    fun allesAufraeumen() {
        SmbVerbindung(u.zugang, einfach).use { aufraeumenNas(it, null) }
        if (File(u.handyOrdner, MARKER).exists())
            listOf(platzhalterHandy, fotos, videos, herunter).forEach { it.deleteRecursively() }
        u.melde("Testdaten auf Handy und NAS gelöscht, Ergebnisse behalten")
    }

    companion object {
        const val NEUE = 11

        val FOTO_VARIANTEN = listOf(
            Einstellung("1 Verbindung, schlicht, Signatur in Java", signierung = Signierung.BIBLIOTHEK),
            Einstellung("1 Verbindung, schlicht, Signatur per Hardware"),
            Einstellung("1 Verbindung, 4 Blöcke voraus", parallel = 4),
            Einstellung("4 Verbindungen, 4 Blöcke voraus", verbindungen = 4, parallel = 4, jedeRunde = true),
            Einstellung("8 Verbindungen, 4 Blöcke voraus", verbindungen = 8, parallel = 4),
            Einstellung("4 Verbindungen, 4 Blöcke voraus, mit Zurücklesen", verbindungen = 4, parallel = 4, pruefen = true, jedeRunde = true),
            Einstellung("4 Verbindungen, 4 Blöcke voraus, ohne Signatur", verbindungen = 4, parallel = 4, signierung = Signierung.AUS),
            Einstellung("4 Verbindungen, 4 Blöcke voraus, SMB 3", verbindungen = 4, parallel = 4, smb3 = true),
        )
        val VIDEO_VARIANTEN = listOf(
            Einstellung("1 Verbindung, schlicht, Signatur in Java", signierung = Signierung.BIBLIOTHEK),
            Einstellung("1 Verbindung, schlicht, Signatur per Hardware"),
            Einstellung("1 Verbindung, 8 Blöcke voraus", parallel = 8, jedeRunde = true),
            Einstellung("1 Verbindung, 4 Blöcke zu 4 MB", parallel = 4, block = 4 * MB),
            Einstellung("2 Verbindungen, 8 Blöcke voraus", verbindungen = 2, parallel = 8),
            Einstellung("1 Verbindung, 8 Blöcke voraus, mit Zurücklesen", parallel = 8, pruefen = true, jedeRunde = true),
            Einstellung("1 Verbindung, 8 Blöcke voraus, ohne Signatur", parallel = 8, signierung = Signierung.AUS),
            Einstellung("1 Verbindung, 8 Blöcke voraus, SMB 3", parallel = 8, smb3 = true),
        )
    }
}
