package de.fotoabgleich.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import de.fotoabgleich.app.ui.Oberflaeche
import de.fotoabgleich.app.ui.Seite
import de.fotoabgleich.app.ui.Weg

class HauptActivity : ComponentActivity() {
    private val weg = Weg()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        enableEdgeToEdge()
        if (s == null) folge(intent)
        setContent { Oberflaeche(app, weg) }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); folge(intent) }

    /** Aus einer Benachrichtigung geht es direkt zum Protokoll oder zum Ordnerpaar. */
    private fun folge(i: Intent) {
        i.getLongExtra(Meldungen.ZU_LAUF, 0).takeIf { it > 0 }?.let { weg.neu(Seite.LaufDetail(it)) }
        i.getLongExtra(Meldungen.ZU_PAAR, 0).takeIf { it > 0 }?.let { weg.neu(Seite.Paar(it)) }
    }
    override fun onStart() { super.onStart(); app.meldungen.appSichtbar = true; weg.wiederDa() }
    override fun onStop() { app.meldungen.appSichtbar = false; super.onStop() }
}
