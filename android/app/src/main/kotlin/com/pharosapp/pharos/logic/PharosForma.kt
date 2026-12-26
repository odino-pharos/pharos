package com.pharosapp.pharos.logic

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object PharosForma {

    const val CONFINE_ALTO_HZ = 8.0

    fun spettro(valori: DoubleArray, tempiMs: LongArray, n: Int, fMax: Double): List<Pair<Double, Double>> {
        if (n < 16) return emptyList()
        val durata = (tempiMs[n - 1] - tempiMs[0]) / 1000.0
        if (durata < 0.5) return emptyList()
        var media = 0.0
        for (i in 0 until n) media += valori[i]
        media /= n
        val out = ArrayList<Pair<Double, Double>>()
        var f = 0.5
        while (f <= fMax + 1e-9) {
            var re = 0.0; var im = 0.0
            for (i in 0 until n) {
                val t = (tempiMs[i] - tempiMs[0]) / 1000.0
                val v = valori[i] - media
                val a = 2.0 * PI * f * t
                re += v * cos(a); im += v * sin(a)
            }
            out.add(f to (re * re + im * im) / (n.toDouble() * n))
            f += 0.5
        }
        return out
    }

    fun fs(tempiMs: LongArray, n: Int): Double {
        if (n < 2) return 0.0
        val d = (tempiMs[n - 1] - tempiMs[0]) / 1000.0
        return if (d > 0.0) (n - 1) / d else 0.0
    }

    fun spettroAlto(valori: DoubleArray, tempiMs: LongArray, n: Int): Double {
        val nyq = fs(tempiMs, n) / 2.0
        if (nyq < CONFINE_ALTO_HZ + 2.0) return Double.NaN
        val sp = spettro(valori, tempiMs, n, minOf(45.0, nyq - 0.5))
        if (sp.isEmpty()) return Double.NaN
        val tot = sp.sumOf { it.second }
        if (tot <= 0.0) return Double.NaN
        return sp.filter { it.first >= CONFINE_ALTO_HZ }.sumOf { it.second } / tot
    }

    fun ritmoPasso(valori: DoubleArray, tempiMs: LongArray, n: Int): Double {
        if (fs(tempiMs, n) / 2.0 < 6.5) return Double.NaN
        val sp = spettro(valori, tempiMs, n, 6.0)
        if (sp.isEmpty()) return Double.NaN
        val tot = sp.sumOf { it.second }
        if (tot <= 0.0) return Double.NaN
        val picco = sp.filter { it.first in 1.0..3.0 }.maxOfOrNull { it.second } ?: return Double.NaN
        return picco / tot
    }

    class Correlazione {
        private var n = 0
        private var sx = 0.0; private var sy = 0.0
        private var sxx = 0.0; private var syy = 0.0; private var sxy = 0.0
        fun aggiungi(x: Double, y: Double) {
            if (!x.isFinite() || !y.isFinite()) return
            n++; sx += x; sy += y; sxx += x * x; syy += y * y; sxy += x * y
        }
        fun valore(minimoN: Int = 10): Double {
            if (n < minimoN) return Double.NaN
            val vx = sxx - sx * sx / n
            val vy = syy - sy * sy / n
            if (vx <= 1e-12 || vy <= 1e-12) return Double.NaN
            return ((sxy - sx * sy / n) / sqrt(vx * vy)).coerceIn(-1.0, 1.0)
        }
        fun azzera() { n = 0; sx = 0.0; sy = 0.0; sxx = 0.0; syy = 0.0; sxy = 0.0 }
    }
}
