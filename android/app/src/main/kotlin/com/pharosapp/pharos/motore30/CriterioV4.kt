package com.pharosapp.pharos.motore30

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

data class RigaUnita(val n: Double, val m: Double, val s2: Double, val e: Double) {
    val v: Double get() = s2 / e
}

object StatChi2 {
    private val LANCZOS = doubleArrayOf(
        0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313,
        -176.61502916214059, 12.507343278686905, -0.13857109526572012,
        9.9843695780195716e-6, 1.5056327351493116e-7)

    fun lnGamma(x: Double): Double {
        if (x < 0.5) return ln(Math.PI / Math.sin(Math.PI * x)) - lnGamma(1.0 - x)
        val xx = x - 1.0
        var a = LANCZOS[0]
        val t = xx + 7.5
        for (i in 1 until 9) a += LANCZOS[i] / (xx + i)
        return 0.5 * ln(2.0 * Math.PI) + (xx + 0.5) * ln(t) - t + ln(a)
    }

    fun gammaP(a: Double, x: Double): Double {
        if (!(x > 0.0)) return 0.0
        if (!x.isFinite()) return 1.0
        val lpre = -x + a * ln(x) - lnGamma(a)
        if (x < a + 1.0) {
            var ap = a; var del = 1.0 / a; var sum = del
            for (i in 1..100_000) {
                ap += 1.0; del *= x / ap; sum += del
                if (abs(del) < abs(sum) * 1e-17) break
            }
            return (sum * exp(lpre)).coerceIn(0.0, 1.0)
        }
        val tiny = 1e-300
        var b = x + 1.0 - a; var c = 1.0 / tiny; var d = 1.0 / b; var h = d
        for (i in 1..100_000) {
            val an = -i * (i - a)
            b += 2.0
            d = an * d + b; if (abs(d) < tiny) d = tiny
            c = b + an / c; if (abs(c) < tiny) c = tiny
            d = 1.0 / d
            val del = d * c
            h *= del
            if (abs(del - 1.0) < 1e-17) break
        }
        return (1.0 - exp(lpre) * h).coerceIn(0.0, 1.0)
    }

    fun cdf(x: Double, nu: Double, lam: Double = 0.0): Double {
        if (!(x > 0.0)) return 0.0
        if (!(lam > 0.0)) return gammaP(nu / 2.0, x / 2.0)
        val mezzo = lam / 2.0
        val j0 = floor(mezzo).toInt().coerceAtLeast(0)
        fun lpeso(j: Int) = -mezzo + j * ln(mezzo) - lnGamma(j + 1.0)
        var s = 0.0
        var j = j0
        while (j <= j0 + 100_000) {
            val w = exp(lpeso(j))
            s += w * gammaP(nu / 2.0 + j, x / 2.0)
            if (j > j0 && w < 1e-18) break
            j++
        }
        j = j0 - 1
        while (j >= 0) {
            val w = exp(lpeso(j))
            s += w * gammaP(nu / 2.0 + j, x / 2.0)
            if (w < 1e-18) break
            j--
        }
        return s.coerceIn(0.0, 1.0)
    }

    fun quantile(p: Double, nu: Double, lam: Double = 0.0): Double {
        var lo = 0.0
        var hi = nu + lam + 10.0 * sqrt(2.0 * (nu + 2.0 * lam)) + 10.0
        var guardia = 0
        while (cdf(hi, nu, lam) < p && guardia < 200) { hi *= 2.0; guardia++ }
        for (i in 0 until 200) {
            val mid = 0.5 * (lo + hi)
            if (cdf(mid, nu, lam) < p) lo = mid else hi = mid
            if (hi - lo <= 1e-15 * hi) break
        }
        return 0.5 * (lo + hi)
    }
}

object CriterioV4 {

    const val Z_99 = 2.5758293035489004

    const val ALFA_ALTO = 0.01

    const val ALFA_BASSO = 0.99

    const val DIP_MAX = 3.0

    const val KEQ_MIN = 0.20

    const val SPEARMAN_MAX = 0.78

    private val MC = MathContext(80)

    class Precalcolo(rr: List<RigaUnita>) {
        private val nTot: BigDecimal

        private val pS = Array(5) { arrayOfNulls<BigDecimal>(6) }

        private val gS = Array(4) { arrayOfNulls<BigDecimal>(6) }
        init {
            var nt = BigDecimal.ZERO
            for (u in rr) nt = nt.add(BigDecimal(u.n), MC)
            nTot = nt
            for (p in 1..4) for (r in 0..p) {
                var s = BigDecimal.ZERO
                for (u in rr) s = s.add(BigDecimal(u.n).pow(p, MC).multiply(BigDecimal(u.v).pow(r, MC), MC), MC)
                pS[p][r] = s
            }
            for (j in 0..3) for (r in 0..j + 1) {
                var s = BigDecimal.ZERO
                for (u in rr) s = s.add(BigDecimal(u.n).pow(j + 2, MC).multiply(BigDecimal(u.v).pow(r, MC), MC), MC)
                gS[j][r] = s
            }
        }
        private fun binom(n: Int, k: Int): Long {
            var r = 1L
            for (i in 1..k) r = r * (n - k + i) / i
            return r
        }

        private fun espandi(s: Array<BigDecimal?>, grado: Int, t: BigDecimal): BigDecimal {
            var tot = BigDecimal.ZERO
            for (r in 0..grado) {
                val termine = BigDecimal(binom(grado, r)).multiply(t.pow(grado - r, MC), MC).multiply(s[r]!!, MC)
                tot = tot.add(termine, MC)
            }
            return tot
        }
        fun momenti(t2: Double): DoubleArray {
            val t = BigDecimal(t2)
            val a = Array(5) { BigDecimal.ZERO }
            for (p in 1..4) a[p] = espandi(pS[p], p, t)
            val g = Array(4) { j -> espandi(gS[j], j + 1, t).divide(nTot, MC) }
            val c1 = a[1].subtract(g[0], MC)
            val c2 = a[2].subtract(g[1].multiply(BigDecimal(2), MC), MC).add(g[0].pow(2, MC), MC)
            val c3 = a[3].subtract(g[2].multiply(BigDecimal(3), MC), MC)
                .add(g[0].multiply(g[1], MC).multiply(BigDecimal(3), MC), MC).subtract(g[0].pow(3, MC), MC)
            val c4 = a[4].subtract(g[3].multiply(BigDecimal(4), MC), MC)
                .add(g[0].multiply(g[2], MC).multiply(BigDecimal(4), MC), MC)
                .add(g[1].pow(2, MC).multiply(BigDecimal(2), MC), MC)
                .subtract(g[0].pow(2, MC).multiply(g[1], MC).multiply(BigDecimal(4), MC), MC)
                .add(g[0].pow(4, MC), MC)
            return doubleArrayOf(c1.toDouble(), c2.toDouble(), c3.toDouble(), c4.toDouble())
        }
    }

    fun quantileDueMomenti(pc: Precalcolo, t2: Double, alfa: Double): Double {
        val c = pc.momenti(t2)
        return c[1] / c[0] * StatChi2.quantile(alfa, c[0] * c[0] / c[1])
    }

    fun quantileQuattroMomenti(pc: Precalcolo, t2: Double, alfa: Double): Double {
        val c = pc.momenti(t2)
        val c1 = c[0]; val c2 = c[1]; val c3 = c[2]; val c4 = c[3]
        val s1 = c3 / Math.pow(c2, 1.5)
        val s2 = c4 / (c2 * c2)
        val a: Double; val dl: Double; val l: Double
        if (s1 * s1 > s2) {
            a = (s1 + sqrt(s1 * s1 - s2)) / s2
            dl = max(0.0, s1 * a * a * a - a * a)
            l = a * a - 2.0 * dl
        } else {
            a = 1.0 / s1; dl = 0.0; l = 1.0 / (s1 * s1)
        }
        val x = StatChi2.quantile(alfa, l, dl)
        return (x - (l + dl)) / (sqrt(2.0) * a) * sqrt(2.0 * c2) + c1
    }

    fun qOsservato(rr: List<RigaUnita>): Double {
        var nn = 0.0; var s = 0.0
        for (u in rr) { nn += u.n; s += u.n * u.m }
        val mu = s / nn
        var q = 0.0
        for (u in rr) q += u.n * (u.m - mu) * (u.m - mu)
        return q
    }

    data class Limite(val t2: Double, val zeroSupera: Boolean)

    private fun radice(pc: Precalcolo, qOss: Double, quantile: (Double) -> Double): Limite {
        if (quantile(0.0) > qOss) return Limite(0.0, true)
        var hi = 1e-3
        var guardia = 0
        while (quantile(hi) < qOss && guardia < 200) { hi *= 4.0; guardia++ }
        var lo = 0.0
        for (i in 0 until 200) {
            val mid = 0.5 * (lo + hi)
            if (quantile(mid) < qOss) lo = mid else hi = mid
            if (hi - lo <= 1e-15 * hi) break
        }
        return Limite(0.5 * (lo + hi), false)
    }

    fun tauAlto(rr: List<RigaUnita>): Limite {
        val pc = Precalcolo(rr); val q = qOsservato(rr)
        return radice(pc, q) { t -> quantileDueMomenti(pc, t, ALFA_ALTO) }
    }

    fun tauBasso(rr: List<RigaUnita>): Limite {
        val pc = Precalcolo(rr); val q = qOsservato(rr)
        return radice(pc, q) { t -> quantileQuattroMomenti(pc, t, ALFA_BASSO) }
    }

    fun spearman(x: DoubleArray, y: DoubleArray): Double {
        val k = x.size
        if (k < 3) return Double.NaN
        fun ranghi(z: DoubleArray): DoubleArray {
            val idx = z.indices.sortedBy { z[it] }
            val r = DoubleArray(k)
            var i = 0
            while (i < k) {
                var j = i
                while (j + 1 < k && z[idx[j + 1]] == z[idx[i]]) j++
                val medio = (i + j) / 2.0 + 1.0
                for (q in i..j) r[idx[q]] = medio
                i = j + 1
            }
            return r
        }
        val rx = ranghi(x); val ry = ranghi(y)
        val mx = rx.average(); val my = ry.average()
        var sxy = 0.0; var sxx = 0.0; var syy = 0.0
        for (i in 0 until k) { sxy += (rx[i] - mx) * (ry[i] - my); sxx += (rx[i] - mx) * (rx[i] - mx); syy += (ry[i] - my) * (ry[i] - my) }
        return if (sxx > 0.0 && syy > 0.0) sxy / sqrt(sxx * syy) else Double.NaN
    }

    data class Classe(
        val k: Int, val nTot: Double, val centro: Double, val sigma2Entro: Double,
        val tau2Alto: Double, val tau2Basso: Double, val troppoOmogenei: Boolean,
        val kInd: Double, val fattoreDip: Double, val keqSuK: Double, val spearman: Double,
        val varCentro: Double
    ) {
        val sigma2PredAlto: Double get() = sigma2Entro + tau2Alto
        val numerosa: Boolean get() = varCentro.isFinite() && sqrt(varCentro) <= sqrt(sigma2PredAlto) / 5.0
        val nelDominio: Boolean get() = k >= 3 && !troppoOmogenei && fattoreDip <= DIP_MAX && keqSuK >= KEQ_MIN &&
            spearman.isFinite() && abs(spearman) <= SPEARMAN_MAX
    }

    fun classe(rr: List<RigaUnita>): Classe? {
        val k = rr.size
        if (k < 2) return null
        var nn = 0.0; var sn = 0.0; var sn2 = 0.0; var sw = 0.0; var dof = 0.0
        for (u in rr) { nn += u.n; sn += u.n * u.m; sn2 += u.n * u.n; sw += (u.n - 1.0) * u.s2; dof += (u.n - 1.0) }
        val centro = sn / nn
        val s2e = if (dof > 0.0) sw / dof else Double.NaN
        val alto = tauAlto(rr); val basso = tauBasso(rr)
        val kInd = Informazione.ess(DoubleArray(k) { rr[it].m })
        val f = max(1.0, k / kInd)
        var bv = 0.0
        for (u in rr) bv += u.n * u.n * u.v
        val varCentro = bv / (nn * nn) + alto.t2 * sn2 / (nn * nn) * f
        val rs = spearman(DoubleArray(k) { rr[it].n }, DoubleArray(k) { rr[it].m })
        return Classe(k, nn, centro, s2e, alto.t2, basso.t2, alto.zeroSupera, kInd, f, (nn * nn / sn2) / k, rs, varCentro)
    }

    enum class Stato { INIZIALE, VALIDATA, NON_SEPARA }

    data class Esito(
        val v: Classe?, val n: Classe?, val dBasso: Double, val dAlto: Double,
        val numerose: Boolean, val nelDominio: Boolean, val stato: Stato, val nonSo: Boolean
    )

    fun valuta(righeV: List<RigaUnita>, righeN: List<RigaUnita>, precedente: Stato): Esito {
        val cv = classe(righeV); val cn = classe(righeN)
        if (cv == null || cn == null) return Esito(cv, cn, Double.NaN, Double.NaN, false, false, precedente, true)
        val dm = abs(cn.centro - cv.centro)
        val u = Z_99 * sqrt(cv.varCentro + cn.varCentro)
        val denAlto = sqrt((cv.sigma2Entro + cv.tau2Alto + cn.sigma2Entro + cn.tau2Alto) / 2.0)
        val denBasso = sqrt((cv.sigma2Entro + cv.tau2Basso + cn.sigma2Entro + cn.tau2Basso) / 2.0)
        val dB = (dm - u) / denAlto
        val dA = (dm + u) / denBasso
        val numerose = cv.numerosa && cn.numerosa
        val dominio = cv.nelDominio && cn.nelDominio && dB.isFinite() && dA.isFinite()
        if (!dominio) return Esito(cv, cn, dB, dA, numerose, false, precedente, true)
        val st = when {
            numerose && dB >= Leggi.D_PRIMO_ZERO -> Stato.VALIDATA
            dA < Leggi.D_PRIMO_ZERO -> Stato.NON_SEPARA
            else -> precedente
        }
        val nonSo = !(numerose && dB >= Leggi.D_PRIMO_ZERO) && !(dA < Leggi.D_PRIMO_ZERO)
        return Esito(cv, cn, dB, dA, numerose, true, st, nonSo)
    }
}
