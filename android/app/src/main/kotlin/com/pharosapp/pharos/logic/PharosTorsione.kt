package com.pharosapp.pharos.logic

import kotlin.math.abs
import kotlin.math.sqrt

object PharosTorsione {

    const val OMEGA_EPISODIO = 3.0

    const val OMEGA_INVERSIONE = 2.0

    const val QUIETE_CHIUDE_MS = 700L

    const val EPISODIO_MAX_MS = 8_000L

    const val INVERSIONI_RACCOLTA = 3

    const val INVERSIONI_RICONOSCIMENTO = 6

    const val FINESTRA_RICONOSCIMENTO_MS = 3_000L

    const val OMEGA_GESTO = 16.6

    const val FS_MINIMA_HZ = 20.0

    data class Giro(val tMs: Long, val x: Double, val y: Double, val z: Double)
    data class Acc(val tMs: Long, val x: Double, val y: Double, val z: Double)

    enum class Verdetto { RICONOSCIUTO, CANDIDATO, NON_VALUTABILE }

    data class Episodio(
        val verdetto: Verdetto,
        val inizioMs: Long,
        val durataMs: Long,
        val inversioni: Int,

        val inversioniInFinestra: Int,
        val omegaMax: Double,
        val fsHz: Double,
        val asse: DoubleArray,
        val giro: List<Giro>,
        val acc: List<Acc>
    )

    fun assePrincipale(g: List<Giro>): DoubleArray {
        val m = Array(3) { DoubleArray(3) }
        for (s in g) {
            val v = doubleArrayOf(s.x, s.y, s.z)
            for (i in 0..2) for (j in 0..2) m[i][j] += v[i] * v[j]
        }
        var u = doubleArrayOf(1.0, 1.0, 1.0)
        repeat(50) {
            val w = DoubleArray(3) { i -> m[i][0] * u[0] + m[i][1] * u[1] + m[i][2] * u[2] }
            val n = sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2])
            if (n == 0.0) return doubleArrayOf(0.0, 0.0, 0.0)
            u = doubleArrayOf(w[0] / n, w[1] / n, w[2] / n)
        }
        return u
    }

    fun inversioni(g: List<Giro>, asse: DoubleArray): List<Long> {
        val out = ArrayList<Long>()
        var segno = 0
        for (s in g) {
            val p = s.x * asse[0] + s.y * asse[1] + s.z * asse[2]
            val nuovo = when { p > OMEGA_INVERSIONE -> 1; p < -OMEGA_INVERSIONE -> -1; else -> 0 }
            if (nuovo != 0 && nuovo != segno) {
                if (segno != 0) out.add(s.tMs)
                segno = nuovo
            }
        }
        return out
    }

    fun analizza(g: List<Giro>, a: List<Acc>): Episodio {
        val inizio = g.first().tMs
        val durata = g.last().tMs - inizio
        val fs = if (durata > 0) (g.size - 1) * 1000.0 / durata else 0.0
        val omegaMax = g.maxOf { sqrt(it.x * it.x + it.y * it.y + it.z * it.z) }
        val asse = assePrincipale(g)
        val inv = inversioni(g, asse)
        var maxFin = 0
        var j = 0
        for (i in inv.indices) {
            while (inv[i] - inv[j] > FINESTRA_RICONOSCIMENTO_MS) j++
            maxFin = maxOf(maxFin, i - j + 1)
        }
        val v = when {
            fs < FS_MINIMA_HZ -> Verdetto.NON_VALUTABILE
            maxFin >= INVERSIONI_RICONOSCIMENTO && omegaMax >= OMEGA_GESTO -> Verdetto.RICONOSCIUTO
            else -> Verdetto.CANDIDATO
        }
        return Episodio(v, inizio, durata, inv.size, maxFin, omegaMax, fs, asse, g, a)
    }

    class Osservatore {
        private val giro = ArrayList<Giro>()
        private val acc = ArrayList<Acc>()
        private val accRecente = ArrayDeque<Acc>()
        private var inEpisodio = false
        private var ultimoForteMs = 0L

        fun accelerazione(s: Acc) {
            if (inEpisodio) acc.add(s)
            else {

                accRecente.addLast(s)
                while (accRecente.isNotEmpty() && s.tMs - accRecente.first().tMs > 500L) accRecente.removeFirst()
            }
        }

        fun giroscopio(s: Giro): Episodio? {
            val mod = sqrt(s.x * s.x + s.y * s.y + s.z * s.z)
            if (!inEpisodio) {
                if (mod < OMEGA_EPISODIO) return null
                inEpisodio = true
                giro.clear(); acc.clear(); acc.addAll(accRecente); accRecente.clear()
                ultimoForteMs = s.tMs
            }
            giro.add(s)
            if (mod >= OMEGA_EPISODIO / 2) ultimoForteMs = s.tMs
            val chiudi = s.tMs - ultimoForteMs >= QUIETE_CHIUDE_MS ||
                         s.tMs - giro.first().tMs >= EPISODIO_MAX_MS
            if (!chiudi) return null
            inEpisodio = false
            if (giro.size < 3) return null
            val e = analizza(ArrayList(giro), ArrayList(acc))
            giro.clear(); acc.clear()
            return if (e.inversioni >= INVERSIONI_RACCOLTA) e else null
        }

        fun azzera() { giro.clear(); acc.clear(); accRecente.clear(); inEpisodio = false }
    }
}
