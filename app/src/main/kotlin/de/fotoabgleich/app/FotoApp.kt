package de.fotoabgleich.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import java.io.File

/** Hält die Teile zusammen, die es in der App genau einmal gibt. */
class FotoApp : Application() {
    lateinit var ablage: Ablage private set
    lateinit var tresor: Tresor
    lateinit var laeufer: Laeufer private set
    lateinit var strom: Strom private set
    lateinit var meldungen: Meldungen private set
    internal var bilder: (File, Int) -> Bitmap? = ::vorschaubild

    override fun onCreate() {
        super.onCreate()
        ablage = Ablage(this)
        tresor = Tresor()
        meldungen = Meldungen(this)
        laeufer = Laeufer(this)
        strom = Strom(this)
        ablage.schliesseVerwaisteLaeufe()
        strom.hoereZu()
        Plan.richteEin(this)
    }
}

val Context.app get() = applicationContext as FotoApp
