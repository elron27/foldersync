package de.fotoabgleich.mess.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.media.ExifInterface
import android.net.ConnectivityManager
import android.net.Uri
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import de.fotoabgleich.mess.Abgebrochen
import de.fotoabgleich.mess.Messlauf
import de.fotoabgleich.mess.Umgebung
import de.fotoabgleich.mess.Zugang
import de.fotoabgleich.mess.beschreibe
import java.io.File
import kotlin.concurrent.thread

/** Eine einzige Seite: Zugang eintragen, dann die Schritte von oben nach unten antippen. */
class HauptActivity : Activity() {
    private lateinit var tresor: Tresor
    private lateinit var adresse: EditText
    private lateinit var freigabe: EditText
    private lateinit var ordner: EditText
    private lateinit var benutzer: EditText
    private lateinit var passwort: EditText
    private lateinit var protokoll: TextView
    private lateinit var abbrechen: Button
    private val schritte = ArrayList<Button>()

    @Volatile private var abbruch = false
    @Volatile private var laeuft = false
    @Volatile private var warImHintergrund = false

    private val speicher get() = Environment.getExternalStorageDirectory()
    private val kamera get() = File(speicher, "DCIM/Camera").takeIf { it.isDirectory } ?: File(speicher, "DCIM")

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        tresor = Tresor(this)
        setContentView(aufbauen())
        protokoll.text = "Bitte oben die Zugangsdaten eintragen und die Schritte der Reihe nach antippen.\n"
    }

    private fun aufbauen(): View {
        val dp = resources.displayMetrics.density
        val rand = (16 * dp).toInt()
        val spalte = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(rand, rand, rand, rand) }
        fun feld(titel: String, wert: String, beispiel: String = "", art: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS): EditText {
            val e = EditText(this).apply {
                id = View.generateViewId(); hint = beispiel; setText(wert)
                setSingleLine()
                inputType = art // erst danach, denn setSingleLine hebt das Verdecken des Passworts auf
                isSaveEnabled = false
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            spalte.addView(TextView(this).apply { text = titel; labelFor = e.id })
            spalte.addView(e, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            return e
        }
        fun knopf(titel: String, tun: () -> Unit) = Button(this).apply {
            text = titel; isAllCaps = false; setOnClickListener { tun() }
            spalte.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        spalte.addView(TextView(this).apply { text = "NAS-Messung"; textSize = 24f })
        adresse = feld("Adresse des NAS", tresor.text("adresse"), "192.168.178.20")
        freigabe = feld("Freigegebener Ordner", tresor.text("freigabe"))
        ordner = feld("Unterordner", tresor.text("ordner"), "darf leer bleiben")
        benutzer = feld("Benutzer", tresor.text("benutzer"))
        passwort = feld("Passwort", tresor.passwort(), art = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)

        schritte += knopf("1. Erlaubnisse geben") { erlaubnisse() }
        schritte += knopf("2. Verbindung testen") {
            starte("Verbindungstest") { it.verbindungTesten(); runOnUiThread { merken() } }
        }
        schritte += knopf("3. Testdaten vorbereiten") { starte("Vorbereitung") { it.vorbereiten(kamera) } }
        schritte += knopf("4. Messen") { starte("Messung") { it.messen() } }
        schritte += knopf("5. Aufnahmeort testen") {
            starte("Aufnahmeort") { it.aufnahmeortTesten(kamera) { f -> ExifInterface(f).getLatLong(FloatArray(2)) } }
        }
        abbrechen = knopf("Abbrechen") { abbruch = true; melde("Wird abgebrochen …") }.apply { isEnabled = false }
        protokoll = TextView(this).apply { textSize = 13f; setTextIsSelectable(true); setPadding(0, rand, 0, rand) }
        spalte.addView(protokoll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        schritte += knopf("Testdaten löschen") {
            AlertDialog.Builder(this)
                .setMessage("Alle Testdaten dieser App auf Handy und NAS löschen? Deine Fotos und die Messergebnisse bleiben.")
                .setPositiveButton("Löschen") { _, _ -> starte("Aufräumen") { it.allesAufraeumen() } }
                .setNegativeButton("Zurück", null).show()
        }
        return ScrollView(this).apply {
            addView(spalte)
            setOnApplyWindowInsetsListener { v, i ->
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                v.setPadding(b.left, b.top, b.right, b.bottom)
                WindowInsets.CONSUMED
            }
        }
    }

    // ---------- Erlaubnisse ----------

    private val noetig = buildList {
        add(Manifest.permission.READ_MEDIA_IMAGES); add(Manifest.permission.READ_MEDIA_VIDEO)
        add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        if (Build.VERSION.SDK_INT >= 37) add("android.permission.ACCESS_LOCAL_NETWORK")
    }

    private fun fehlend() = noetig.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    private fun erlaubnisse() {
        val f = fehlend()
        if (f.isNotEmpty()) requestPermissions(f.toTypedArray(), 1) else vollzugriff()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        fehlend().forEach { melde("Erlaubnis fehlt noch: ${it.substringAfterLast('.')}") }
        vollzugriff()
    }

    private fun vollzugriff() {
        if (Environment.isExternalStorageManager()) {
            if (fehlend().isEmpty()) melde("Alle Erlaubnisse sind da.")
            return
        }
        melde("Bitte auf der nächsten Seite den Zugriff auf alle Dateien erlauben und dann zurückgehen.")
        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
    }

    // ---------- Ablauf ----------

    private fun merken() {
        tresor.merke("adresse" to adresse.wert(), "freigabe" to freigabe.wert(), "ordner" to ordner.wert(), "benutzer" to benutzer.wert())
        runCatching { tresor.merkePasswort(passwort.text.toString()) }.onFailure { melde("Passwort nicht gespeichert: ${beschreibe(it)}") }
    }

    private fun EditText.wert() = text.toString().trim()

    private fun starte(name: String, arbeit: (Messlauf) -> Unit) {
        if (laeuft) return
        val f = fehlend()
        if (f.isNotEmpty() || !Environment.isExternalStorageManager()) { melde("Bitte zuerst Schritt 1: Es fehlen Erlaubnisse."); return }
        if (listOf(adresse, freigabe, benutzer).any { it.wert().isEmpty() }) { melde("Adresse, Ordner und Benutzer werden gebraucht."); return }
        val zugang = Zugang(adresse.wert(), 445, freigabe.wert().trim('/', '\\'), benutzer.wert(), passwort.text.toString())
        val lauf = Messlauf(Umgebung(zugang, ordner.wert(), File(speicher, "NAS-Messung"), ::netzinfo, { abbruch }, ::melde))
        abbruch = false; laeuft = true; warImHintergrund = false
        bedienung(false)
        melde("\n$name gestartet. Bitte die App offen und den Bildschirm an lassen.")
        thread(name = "messlauf") {
            val sperre = getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "messung")
            sperre.acquire()
            try {
                arbeit(lauf)
                melde("$name erledigt")
            } catch (_: Abgebrochen) {
                melde("$name abgebrochen")
            } catch (x: Throwable) {
                melde("$name gescheitert: ${erklaere(x)}")
            } finally {
                sperre.release()
                laeuft = false
                runOnUiThread { bedienung(true) }
            }
        }
    }

    private fun bedienung(frei: Boolean) {
        schritte.forEach { it.isEnabled = frei }
        abbrechen.isEnabled = !frei
        if (frei) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun erklaere(x: Throwable): String {
        val t = beschreibe(x)
        val ursache = generateSequence(x) { it.cause }.joinToString(" ") { beschreibe(it) }
        return when {
            "LOGON_FAILURE" in ursache -> "Benutzer oder Passwort stimmt nicht"
            "BAD_NETWORK_NAME" in ursache -> "Den freigegebenen Ordner \"${freigabe.wert()}\" gibt es nicht"
            "ACCESS_DENIED" in ursache -> "Dieses Konto darf dort nicht schreiben ($t)"
            "ConnectException" in ursache || "SocketTimeout" in ursache || "UnknownHost" in ursache || "NoRouteToHost" in ursache ->
                "Das NAS ist unter ${adresse.wert()} nicht erreichbar ($t)"
            else -> t
        }
    }

    private fun melde(text: String) = runOnUiThread { protokoll.append(text + "\n") }

    private fun netzinfo() = wlan() + if (warImHintergrund) ", App war im Hintergrund" else ""

    private fun wlan(): String {
        val cm = getSystemService(ConnectivityManager::class.java)
        val w = cm.getNetworkCapabilities(cm.activeNetwork)?.transportInfo as? WifiInfo ?: return "kein WLAN"
        return "WLAN ${w.frequency} MHz, ${w.rssi} dBm, senden ${w.txLinkSpeedMbps} Mbit/s, empfangen ${w.rxLinkSpeedMbps} Mbit/s"
    }

    /** Im Hintergrund drosselt Android die App, die Zeiten taugen dann nichts mehr. */
    override fun onStop() {
        super.onStop()
        if (laeuft) { warImHintergrund = true; melde("Achtung: Die App war im Hintergrund, bitte die Messung wiederholen.") }
    }

    override fun onDestroy() { abbruch = true; super.onDestroy() }
}
