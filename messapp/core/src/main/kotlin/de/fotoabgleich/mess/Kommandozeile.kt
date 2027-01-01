package de.fotoabgleich.mess

import java.io.File

/** Derselbe Messlauf am PC gegen einen Testserver. Das Passwort kommt aus der Umgebungsvariable MESS_PASSWORT. */
fun main(args: Array<String>) {
    val (adresse, port, freigabe, benutzer, ordner) = args
    val umfang = Umfang(
        platzhalter = System.getenv("MESS_PLATZHALTER")?.toInt() ?: 20_000,
        fotosMaxMb = System.getenv("MESS_FOTOS_MB")?.toInt() ?: 200,
        videosMaxMb = System.getenv("MESS_VIDEOS_MB")?.toInt() ?: 400,
        limitSekunden = System.getenv("MESS_LIMIT")?.toInt() ?: 45,
        runden = System.getenv("MESS_RUNDEN")?.toInt() ?: 1,
    )
    val u = Umgebung(
        Zugang(adresse, port.toInt(), freigabe, benutzer, System.getenv("MESS_PASSWORT") ?: ""),
        "", File(ordner), melde = ::println,
    )
    Messlauf(u, umfang).run { verbindungTesten(); vorbereiten(null); messen() }
}
