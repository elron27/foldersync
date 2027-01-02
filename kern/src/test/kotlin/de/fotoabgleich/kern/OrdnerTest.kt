package de.fotoabgleich.kern

import java.io.File
import java.nio.file.Files

/** Alle Zusagen des Abgleichs gegen die zweite Verbindungsart. Dieselben Fälle laufen im Modul smb gegen Samba. */
class OrdnerTest : AbgleichVertrag() {
    override val nas: File = Files.createTempDirectory("nas").toFile().apply { deleteOnExit() }
    override fun art() = Verbindungsart { OrdnerZiel(nas) }
}

class OrdnerRichtungenTest : RichtungenVertrag() {
    override val nas: File = Files.createTempDirectory("nas").toFile().apply { deleteOnExit() }
    override fun art() = Verbindungsart { OrdnerZiel(nas) }
}

class OrdnerLoeschenTest : LoeschenVertrag() {
    override val nas: File = Files.createTempDirectory("nas").toFile().apply { deleteOnExit() }
    override fun art() = Verbindungsart { OrdnerZiel(nas) }
}

class OrdnerUmzugTest : UmzugVertrag() {
    override val nas: File = Files.createTempDirectory("nas").toFile().apply { deleteOnExit() }
    override fun art() = Verbindungsart { OrdnerZiel(nas) }
}
