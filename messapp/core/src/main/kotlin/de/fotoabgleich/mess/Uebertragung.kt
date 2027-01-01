package de.fotoabgleich.mess

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class Ergebnis(
    val dateien: Int, val bytes: Long, val sekunden: Double, val zeitlimit: Boolean,
    val fehler: List<String>, val dialekt: String,
) {
    val mbProSekunde get() = if (sekunden > 0) bytes / 1e6 / sekunden else 0.0
}

/**
 * Verteilt [auftraege] auf die Verbindungen der Einstellung und misst die Zeit ohne den Verbindungsaufbau.
 * Nach [limitSekunden] werden offene Übertragungen verworfen. Gezählt wird, was bis dahin ankam, mit
 * [Einstellung.pruefen] nur, was auch fertig geprüft ist. Bricht der Nutzer ab, gibt es kein Ergebnis.
 */
fun <T> messe(
    zugang: Zugang, e: Einstellung, auftraege: List<T>, limitSekunden: Int, abbruch: () -> Boolean,
    arbeit: (SmbVerbindung, T, stopp: () -> Boolean, fortschritt: (Int) -> Unit) -> Unit,
): Ergebnis {
    val verbindungen = ArrayList<SmbVerbindung>()
    try {
        repeat(minOf(e.verbindungen, maxOf(1, auftraege.size))) { verbindungen += SmbVerbindung(zugang, e) }
        val offen = ConcurrentLinkedQueue(auftraege)
        val bytes = AtomicLong()
        val dateien = AtomicInteger()
        val fehler = ConcurrentLinkedQueue<String>()
        val limitErreicht = AtomicBoolean()
        val geprueft = AtomicLong()
        val letzteFertig = AtomicLong()
        val start = System.nanoTime()
        val stopp = {
            if (System.nanoTime() - start > limitSekunden * 1_000_000_000L) limitErreicht.set(true)
            limitErreicht.get() || abbruch()
        }
        verbindungen.map { v ->
            thread(name = "uebertragung") {
                while (!stopp()) {
                    val a = offen.poll() ?: break
                    var dieseDatei = 0L
                    try {
                        arbeit(v, a, stopp) { bytes.addAndGet(it.toLong()); dieseDatei += it }
                        geprueft.addAndGet(dieseDatei)
                        letzteFertig.accumulateAndGet(System.nanoTime() - start, ::maxOf)
                        dateien.incrementAndGet()
                    } catch (_: Abgebrochen) {
                        break
                    } catch (x: Throwable) {
                        fehler += beschreibe(x)
                        if (fehler.size >= 5) break
                    }
                }
            }
        }.forEach { it.join() }
        if (abbruch()) throw Abgebrochen()
        val sekunden = (System.nanoTime() - start) / 1e9
        // Ohne Arbeit in der Warteschlange und ohne Abbruch zählt das Limit nicht als Grund.
        val unvollstaendig = dateien.get() + fehler.size < auftraege.size
        val limit = limitErreicht.get() && unvollstaendig
        if (limit && e.pruefen && dateien.get() > 0)
            return Ergebnis(dateien.get(), geprueft.get(), letzteFertig.get() / 1e9, true, fehler.toList(), verbindungen[0].dialekt)
        return Ergebnis(dateien.get(), if (e.pruefen) geprueft.get() else bytes.get(), sekunden, limit, fehler.toList(), verbindungen[0].dialekt)
    } finally {
        verbindungen.forEach { it.close() }
    }
}

fun beschreibe(x: Throwable): String {
    val grund = if (x is ExecutionException && x.cause != null) x.cause!! else x
    return grund.javaClass.simpleName + ": " + (grund.message ?: "ohne Text")
}
