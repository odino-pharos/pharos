package com.pharosapp.pharos.motore30

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

object Informazione {
    fun ess(valori: DoubleArray): Double {
        var n = 0
        for (v in valori) if (v.isFinite()) n++
        if (n == 0) return 0.0
        if (n == 1) return 1.0
        val x = DoubleArray(n)
        var j = 0
        for (v in valori) if (v.isFinite()) { x[j] = v; j++ }
        var somma = 0.0
        for (v in x) somma += v
        val m = somma / n
        val c = DoubleArray(n) { x[it] - m }
        var g0 = 0.0
        for (v in c) g0 += v * v
        g0 /= n
        if (!(g0 > 0.0)) return 1.0
        fun gamma(k: Int): Double {
            var s = 0.0
            for (t in 0 until n - k) s += c[t] * c[t + k]
            return s / n
        }
        var sommaG = 0.0
        var precedente = Double.POSITIVE_INFINITY
        var mm = 0
        while (2 * mm + 1 < n) {
            var g = gamma(2 * mm) + gamma(2 * mm + 1)
            if (!(g > 0.0)) break
            if (g > precedente) g = precedente
            sommaG += g
            precedente = g
            mm++
        }
        val sigma2a = -g0 + 2.0 * sommaG
        if (!(sigma2a > 0.0)) return n.toDouble()
        val e = n * g0 / sigma2a
        if (!e.isFinite()) return n.toDouble()
        return e.coerceIn(1.0, n.toDouble())
    }
}

data class RiassuntoSerie(val n: Int, val media: Double, val varianza: Double, val ess: Double) {
    companion object {

        fun da(valori: DoubleArray): RiassuntoSerie? {
            var n = 0; var s = 0.0
            for (v in valori) if (v.isFinite()) { n++; s += v }
            if (n < 2) return null
            val m = s / n
            var q = 0.0
            for (v in valori) if (v.isFinite()) q += (v - m) * (v - m)
            return RiassuntoSerie(n, m, q / (n - 1), Informazione.ess(valori))
        }
    }
}

class Replica(
    nInfo: Double = 0.0,
    var sw: Double = 0.0, var sw2: Double = 0.0,
    var swx: Double = 0.0, var swx2: Double = 0.0,
    var k: Int = 0,
    var sv: Double = 0.0, var snu: Double = 0.0
) {
    var nInfoStimata: Double = nInfo
        private set

    private val pavimento2 = Leggi.RISOLUZIONE_MINIMA * Leggi.RISOLUZIONE_MINIMA

    fun incorpora(altra: Replica) {
        sw += altra.sw; sw2 += altra.sw2; swx += altra.swx; swx2 += altra.swx2
        k += altra.k; sv += altra.sv; snu += altra.snu
        nInfoStimata += altra.nInfoStimata
    }

    fun aggiungiPeriodo(r: RiassuntoSerie?): Boolean {
        if (r == null || r.n < 2) return false
        if (!r.media.isFinite() || !r.varianza.isFinite() || !r.ess.isFinite()) return false
        val s2 = max(r.varianza, pavimento2)
        val e = r.ess.coerceIn(1.0, r.n.toDouble())
        val w = e / s2
        sw += w; sw2 += w * w; swx += w * r.media; swx2 += w * r.media * r.media
        k += 1
        sv += (r.n - 1) * s2; snu += (r.n - 1).toDouble()
        nInfoStimata += e
        return true
    }

    fun oblia(dtMs: Double) {
        if (dtMs > 0.0) nInfoStimata *= exp(-dtMs / Leggi.T_MODELLO_MS)
    }

    fun sigmaEntro(): Double? =
        if (snu > 0.0) max(sqrt(sv / snu), Leggi.RISOLUZIONE_MINIMA) else null

    fun mediaFra(): Double? = if (sw > 0.0) swx / sw else null

    fun tau2(): Double? {
        if (k < 2 || !(sw > 0.0)) return null
        val q = swx2 - swx * swx / sw
        val c = sw - sw2 / sw
        if (!(c > 0.0) || !q.isFinite()) return null
        val t = (q - (k - 1)) / c
        return if (t.isFinite()) max(0.0, t) else null
    }

    fun copia(): Replica = Replica(nInfoStimata, sw, sw2, swx, swx2, k, sv, snu)
}

object Separazione {

    fun dPrimoPredittivo(v: Replica, n: Replica): Double? {
        val mv = v.mediaFra() ?: return null
        val mn = n.mediaFra() ?: return null
        val sv = v.sigmaEntro() ?: return null
        val sn = n.sigmaEntro() ?: return null
        val tv = v.tau2() ?: return null
        val tn = n.tau2() ?: return null
        val den = sqrt((sv * sv + tv + sn * sn + tn) / 2.0)
        val d = abs(mn - mv) / den
        return if (d.isFinite()) d else null
    }
}

enum class Compatibilita { DENTRO, FUORI, NON_GIUDICABILE }

data class QuotaContesto(val contesto: Int, val dentro: Int, val fuori: Int, val nInfoV: Double) {
    val giudicabile: Boolean get() = dentro + fuori > 0

    val quotaFuori: Double get() = if (giudicabile) fuori.toDouble() / (dentro + fuori) else 1.0

    val contiene: Boolean get() = giudicabile && quotaFuori <= Leggi.FRAZIONE
}

enum class EsitoBlocco { ATTESA, SCIOLTO, RITORNO, NASCITA, SCARTATO }

data class DecisioneBlocco(val esito: EsitoBlocco, val contesto: Int?, val motivazione: String)

object RegolaBlocco {

    fun evidenzaSufficiente(essBlocco: Double): Boolean = essBlocco.isFinite() && essBlocco >= Leggi.N_ZERO

    fun decidi(attivo: QuotaContesto, altri: List<QuotaContesto>, essBlocco: Double, finePeriodo: Boolean): DecisioneBlocco {
        if (attivo.contiene)
            return DecisioneBlocco(EsitoBlocco.SCIOLTO, attivo.contesto,
                "l'attivo ${attivo.contesto} contiene il blocco (fuori ${fmt(attivo.quotaFuori)} ≤ ${Leggi.FRAZIONE})")
        if (!evidenzaSufficiente(essBlocco))
            return if (finePeriodo)
                DecisioneBlocco(EsitoBlocco.SCARTATO, null, "fine periodo senza evidenza sufficiente (ESS ${fmt(essBlocco)} < ${Leggi.N_ZERO})")
            else
                DecisioneBlocco(EsitoBlocco.ATTESA, null, "ESS ${fmt(essBlocco)} < ${Leggi.N_ZERO}")
        val candidati = altri.filter { it.contesto != attivo.contesto && it.contiene }
        if (candidati.isNotEmpty()) {
            val scelto = candidati.sortedWith(
                compareBy<QuotaContesto> { it.quotaFuori }
                    .thenByDescending { it.nInfoV }
                    .thenBy { it.contesto }).first()
            return DecisioneBlocco(EsitoBlocco.RITORNO, scelto.contesto,
                "il contesto ${scelto.contesto} contiene il blocco (fuori ${fmt(scelto.quotaFuori)}), ESS ${fmt(essBlocco)}")
        }
        return DecisioneBlocco(EsitoBlocco.NASCITA, null,
            "nessun contesto contiene il blocco, ESS ${fmt(essBlocco)} ≥ ${Leggi.N_ZERO}")
    }

    private fun fmt(v: Double) = String.format(java.util.Locale.US, "%.3f", v)
}

object VerificaGps {

    fun smentita(parlato: Int, contraddizioni: Int): Boolean? {
        if (parlato <= 0) return null
        val c = contraddizioni.coerceIn(0, parlato)
        return c > Leggi.FRAZIONE * parlato
    }
}

class EsitiRecenti(iniziali: List<Boolean> = emptyList()) {
    private val capienza = Leggi.N_ZERO.toInt()
    private val coda = ArrayDeque<Boolean>()
    init { iniziali.takeLast(capienza).forEach { coda.addLast(it) } }

    fun aggiungi(smentita: Boolean) {
        coda.addLast(smentita)
        while (coda.size > capienza) coda.removeFirst()
    }
    val quanti: Int get() = coda.size
    val smentite: Int get() = coda.count { it }

    fun eccessive(): Boolean = coda.size >= capienza && smentite.toDouble() / coda.size > Leggi.FRAZIONE
    fun elenco(): List<Boolean> = coda.toList()
}
