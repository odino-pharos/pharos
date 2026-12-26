package com.pharosapp.pharos.logic

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class RilevatoreCammino {

    companion object {

        const val FS = 50.0

        const val N = 395
        const val F0_MIN = 0.8
        const val F0_MAX = 3.4

        const val FINESTRE = 3

        const val LARGHEZZA_SFONDO = 15

        const val SOGLIA_TERNA = 31.3

        const val SOGLIA_UNA = 20.4
        const val SOGLIA_DUE = 27.3

        @Volatile @JvmStatic var sobbalzoMaxAuto: Double = Double.NaN

        const val A_MIN_M = 0.002

        const val F_PASSO_MIN = 1.3

        const val VELOCITA_CAMMINO_MAX_MS = 2.0

        const val DURATA_S = N / FS

        val BUCO_MAX_MS: Long = (1000.0 / (2.0 * 2 * F0_MAX)).toLong()

        private val K_MAX: Int = ((2 * F0_MAX) / (FS / N)).toInt() + 2 + LARGHEZZA_SFONDO / 2 + 2
        private val FINESTRA = DoubleArray(N) { 0.5 - 0.5 * cos(2.0 * PI * it / (N - 1)) }

        class Spettro(val rapporti: DoubleArray, val potenza: DoubleArray)

        data class Stat(val minimo: Double, val f0Hz: Double, val fPassoHz: Double,
                        val ampiezza: Double, val somma: Double)

        fun fPasso(f0: Double): Double = if (f0 >= F_PASSO_MIN) f0 else 2.0 * f0

        fun ampiezzaMinima(fPasso: Double): Double { val w = 2.0 * PI * fPasso; return A_MIN_M * w * w }

        fun spettro(a: Array<DoubleArray>): Spettro {
            val r = DoubleArray(K_MAX + 1); val pot = DoubleArray(K_MAX + 1)
            for (asse in 0 until 3) {
                var m = 0.0
                for (n in 0 until N) m += a[n][asse]
                m /= N
                val x = DoubleArray(N) { (a[it][asse] - m) * FINESTRA[it] }
                val p = DoubleArray(K_MAX + 1)
                for (k in 0..K_MAX) {
                    var re = 0.0; var im = 0.0
                    val w = 2.0 * PI * k / N
                    for (n in 0 until N) { val ang = w * n; re += x[n] * cos(ang); im -= x[n] * sin(ang) }
                    p[k] = re * re + im * im
                }
                for (k in 0..K_MAX) {
                    val s = sfondo(p, k)
                    r[k] += if (s > 0.0) p[k] / s else 0.0
                    pot[k] += p[k]
                }
            }
            return Spettro(r, pot)
        }

        fun statistica(finestre: List<Array<DoubleArray>>): Stat = combina(finestre.map { spettro(it) })

        fun combina(sp: List<Spettro>): Stat {
            if (sp.isEmpty()) return Stat(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN)
            val r = DoubleArray(K_MAX + 1); val p = DoubleArray(K_MAX + 1)
            for (s in sp) for (k in 0..K_MAX) { r[k] += s.rapporti[k]; p[k] += s.potenza[k] }
            val df = FS / N
            var best = -1.0; var f0 = Double.NaN; var amp = Double.NaN; var somma = -1.0
            for (k in 1 until K_MAX) {
                val f = k * df
                if (f < F0_MIN || f > F0_MAX) continue
                val j = 2 * k
                if (j + 1 > K_MAX) break
                val s1 = max(r[k - 1], max(r[k], r[k + 1]))
                val s2 = max(r[j - 1], max(r[j], r[j + 1]))
                if (s1 + s2 > somma) somma = s1 + s2
                val m = min(s1, s2)
                if (m > best) {
                    best = m; f0 = f
                    val kp = if (f >= F_PASSO_MIN) k else j
                    val pk = max(p[kp - 1], max(p[kp], p[kp + 1])) / sp.size
                    amp = 4.0 * sqrt(pk) / N
                }
            }
            return Stat(best, f0, if (f0.isFinite()) fPasso(f0) else Double.NaN, amp, somma)
        }

        private val LAG_MIN = kotlin.math.ceil(2.0 / F0_MAX * FS).toInt()
        private val LAG_MAX = kotlin.math.floor(2.0 / F0_MIN * FS).toInt()

        private const val Z_PICCO = 4.0

        private const val Z_DUBBIO = 2.0

        private const val TOLL_META = 0.15

        class MisuraPasso(val passoHz: Double, val nonSo: String?, val picco: Double)

        fun misuraPasso(finestre: List<Array<DoubleArray>>): MisuraPasso {
            val n = finestre.sumOf { it.size }

            val lagTetto = kotlin.math.ceil(2 * LAG_MAX * (1 + TOLL_META)).toInt() + 2
            if (n <= 2 * lagTetto) return MisuraPasso(Double.NaN, "troppo corto", Double.NaN)
            val x = Array(3) { DoubleArray(n) }
            var i = 0
            for (f in finestre) for (riga in f) { for (a in 0 until 3) x[a][i] = riga[a]; i++ }
            var energia = 0.0
            for (a in 0 until 3) {
                val m = x[a].average()
                for (k in 0 until n) { x[a][k] -= m; energia += x[a][k] * x[a][k] }
            }
            if (!(energia > 0.0) || !energia.isFinite()) return MisuraPasso(Double.NaN, "segnale nullo", Double.NaN)
            val r = DoubleArray(lagTetto + 1)
            for (lag in 1..lagTetto) {
                var s = 0.0
                for (a in 0 until 3) { val v = x[a]; for (k in 0 until n - lag) s += v[k] * v[k + lag] }
                r[lag] = s / energia
            }
            val sigma = 1.0 / sqrt(n.toDouble())
            val soglia = Z_PICCO * sigma
            val dubbio = Z_DUBBIO * sigma
            fun picco(k: Int) = k >= 2 && k < lagTetto && r[k] > r[k - 1] && r[k] >= r[k + 1] && r[k] > soglia

            fun corretto(k: Int) = r[k] * n / (n - k).toDouble()

            fun piccoAttorno(centro: Double): Double {
                val da = max(2, kotlin.math.floor(centro * (1 - TOLL_META)).toInt())
                val fino = min(lagTetto - 1, kotlin.math.ceil(centro * (1 + TOLL_META)).toInt())
                var m = Double.NaN
                for (k in da..fino) if (picco(k) && !(corretto(k) <= m)) m = corretto(k)
                return m
            }
            var best = -1
            for (k in LAG_MIN..LAG_MAX) if (picco(k) && (best < 0 || r[k] > r[best])) best = k
            if (best < 0) {
                var mx = Double.NEGATIVE_INFINITY
                for (k in LAG_MIN..LAG_MAX) if (r[k] > mx) mx = r[k]
                return MisuraPasso(Double.NaN, "nessun periodo (picco ${"%.3f".format(mx)} sotto ${"%.3f".format(soglia)})", mx)
            }
            val a = r[best - 1]; val b = r[best]; val c = r[best + 1]
            val den = a - 2 * b + c
            val d = if (den < 0.0) (0.5 * (a - c) / den).coerceIn(-0.5, 0.5) else 0.0
            val lag = best + d
            val bc = corretto(best)
            val meta = piccoAttorno(lag / 2.0)
            if (meta.isFinite() && meta >= bc - dubbio)
                return MisuraPasso(Double.NaN, "dubbio falcata o passo (meta' ${"%.2f".format(meta)} contro ${"%.2f".format(bc)})", b)
            if (!meta.isFinite()) {
                val doppio = piccoAttorno(lag * 2.0)
                if (doppio.isFinite() && doppio >= bc - dubbio)
                    return MisuraPasso(Double.NaN, "dubbio passo simmetrico (doppio ${"%.2f".format(doppio)} contro ${"%.2f".format(bc)})", b)
            }
            val passo = 2.0 * FS / lag
            if (!(passo >= F0_MIN && passo <= F0_MAX)) return MisuraPasso(Double.NaN, "fuori dai limiti fisici", b)
            return MisuraPasso(passo, null, b)
        }

        private fun sfondo(p: DoubleArray, i: Int): Double {
            val h = LARGHEZZA_SFONDO / 2
            val a = max(1, i - h); val b = min(p.size, i + h + 1)
            if (b <= a) return 0.0
            val v = p.copyOfRange(a, b); v.sort()
            val n = v.size
            val med = if (n % 2 == 1) v[n / 2] else 0.5 * (v[n / 2 - 1] + v[n / 2])
            return med / ln(2.0)
        }
    }

    enum class Verdetto { CAMMINO, NO, NON_SO }

    data class Esito(val tFineMs: Long, val terna: Double, val f0Hz: Double, val fPassoHz: Double,
                     val ampiezza: Double, val ampiezzaMin: Double, val verdetto: Verdetto,
                     val passiNuovi: Double,

                     val finestreAccreditate: Int = 0,

                     val passoMisuratoHz: Double = Double.NaN,

                     val passoContatoHz: Double = Double.NaN,
                     val passoNonSo: String? = null,

                     val passiVecchi: Double = 0.0,

                     val finestreDecisione: Int = 0,

                     val sobbalzoUna: Double = Double.NaN,

                     val finestreRecuperate: Int = 0) {

        val finestreSenzaMisura: Int
            get() = if (finestreAccreditate > 0 && !passoContatoHz.isFinite()) finestreAccreditate else 0

        val esclusoDalCorpo: Boolean
            get() = verdetto == Verdetto.NO && terna > SOGLIA_TERNA && ampiezza < ampiezzaMin
    }

    private val buf = Array(N) { DoubleArray(3) }
    private var nBuf = 0
    private var tGrigliaMs = Double.NaN
    private var tPrec = -1L
    private val xPrec = DoubleArray(3)
    private val precedenti = ArrayList<Spettro>()
    private val grezzi = ArrayList<Array<DoubleArray>>()
    private var finePrecMs = -1L
    private var ultimoVerdetto = Verdetto.NON_SO

    private var passoDelCammino = Double.NaN

    private var finestreInAttesa = 0

    private var fineAccreditataMs = -1L

    @Volatile var ultimoEsito: Esito? = null
        private set

    @Volatile var ultimoCamminoMs = -1L
        private set

    @Synchronized
    fun aggiungi(tMs: Long, x: Double, y: Double, z: Double): Esito? {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
        if (tPrec < 0L || tMs - tPrec > BUCO_MAX_MS || tMs < tPrec) {

            precedenti.clear(); grezzi.clear(); finePrecMs = -1L
            nBuf = 0; tGrigliaMs = tMs.toDouble()
            tPrec = tMs; xPrec[0] = x; xPrec[1] = y; xPrec[2] = z
            return null
        }
        var esito: Esito? = null
        val passo = 1000.0 / FS
        while (tGrigliaMs <= tMs) {
            val u = if (tMs == tPrec) 1.0 else (tGrigliaMs - tPrec) / (tMs - tPrec)
            buf[nBuf][0] = xPrec[0] + u * (x - xPrec[0])
            buf[nBuf][1] = xPrec[1] + u * (y - xPrec[1])
            buf[nBuf][2] = xPrec[2] + u * (z - xPrec[2])
            nBuf++
            tGrigliaMs += passo
            if (nBuf == N) { esito = chiudi(tGrigliaMs.toLong()); nBuf = 0 }
        }
        tPrec = tMs; xPrec[0] = x; xPrec[1] = y; xPrec[2] = z
        return esito
    }

    private fun chiudi(tFineMs: Long): Esito {
        val sp = spettro(buf)
        val contigua = finePrecMs >= 0L &&
            (tFineMs - finePrecMs) in 0L..(N * 1000.0 / FS + 2 * 1000.0 / FS).toLong()
        if (!contigua) { precedenti.clear(); grezzi.clear() }
        grezzi.add(Array(N) { buf[it].copyOf() }); while (grezzi.size > FINESTRE) grezzi.removeAt(0)
        val serie = precedenti + sp
        val st3 = if (serie.size >= FINESTRE) combina(serie) else null

        val st1 = combina(listOf(sp))
        val st2 = if (serie.size >= 2) combina(serie.subList(serie.size - 2, serie.size)) else null
        precedenti.add(sp); while (precedenti.size > FINESTRE - 1) precedenti.removeAt(0)
        finePrecMs = tFineMs

        fun rapporto(s: Stat): Double {
            if (!s.fPassoHz.isFinite() || !s.ampiezza.isFinite()) return Double.NaN
            val m = ampiezzaMinima(s.fPassoHz)
            return if (m > 0.0) s.ampiezza / m else Double.NaN
        }
        val leggeTre = st3 != null && st3.minimo.isFinite() && st3.minimo > SOGLIA_TERNA && st3.ampiezza >= ampiezzaMinima(st3.fPassoHz)

        val rAuto = sobbalzoMaxAuto
        val sobbalzoMinimo = if (rAuto.isFinite()) maxOf(1.0, rAuto) else Double.NaN
        fun anticipata(s: Stat?, soglia: Double): Boolean =
            s != null && sobbalzoMinimo.isFinite() && s.minimo.isFinite() && s.minimo > soglia && rapporto(s) > sobbalzoMinimo
        val leggeUna = !leggeTre && anticipata(st1, SOGLIA_UNA)
        val leggeDue = !leggeTre && !leggeUna && anticipata(st2, SOGLIA_DUE)
        val v = when {
            leggeTre || leggeDue || leggeUna -> Verdetto.CAMMINO
            st3 == null || !st3.minimo.isFinite() -> Verdetto.NON_SO
            else -> Verdetto.NO
        }

        val fDec = when { leggeTre -> FINESTRE; leggeUna -> 1; leggeDue -> 2; else -> 0 }
        val st: Stat? = when { leggeUna -> st1; leggeDue -> st2; else -> st3 }

        if (!contigua || ultimoVerdetto == Verdetto.NO) { passoDelCammino = Double.NaN; finestreInAttesa = 0 }

        if (!contigua) fineAccreditataMs = -1L
        val durMs = (DURATA_S * 1000).toLong()
        val nFin = if (v != Verdetto.CAMMINO) 0
            else if (ultimoVerdetto == Verdetto.CAMMINO) 1

            else if (fineAccreditataMs > 0L) minOf(fDec, ((tFineMs - fineAccreditataMs + durMs / 2) / durMs).toInt()).coerceAtLeast(1)
            else fDec
        var misura: MisuraPasso? = null

        if (nFin > 0 && grezzi.isNotEmpty())
            misura = try { misuraPasso(grezzi.subList(grezzi.size - minOf(FINESTRE, grezzi.size), grezzi.size)) }
                     catch (t: Throwable) { MisuraPasso(Double.NaN, "errore ${t.javaClass.simpleName}", Double.NaN) }
        else if (nFin > 0) misura = MisuraPasso(Double.NaN, "finestre grezze mancanti", Double.NaN)
        val passoMis = misura?.passoHz ?: Double.NaN
        if (passoMis.isFinite()) passoDelCammino = passoMis
        val passoConto = if (nFin > 0) passoDelCammino else Double.NaN

        var recuperate = 0
        val passi = if (nFin > 0 && passoConto.isFinite()) {
            recuperate = finestreInAttesa; finestreInAttesa = 0
            passoConto * DURATA_S * (nFin + recuperate)
        } else { if (nFin > 0) finestreInAttesa += nFin; 0.0 }
        if (nFin > 0) fineAccreditataMs = tFineMs
        val passiVecchi = if (nFin > 0 && st != null) st.fPassoHz * DURATA_S * nFin else 0.0
        ultimoVerdetto = v
        if (v == Verdetto.CAMMINO) ultimoCamminoMs = tFineMs
        val e = Esito(tFineMs, st?.minimo ?: Double.NaN, st?.f0Hz ?: Double.NaN, st?.fPassoHz ?: Double.NaN,
            st?.ampiezza ?: Double.NaN, st?.fPassoHz?.let { ampiezzaMinima(it) } ?: Double.NaN, v, passi,
            nFin, passoMis, passoConto, misura?.nonSo, passiVecchi, if (v == Verdetto.CAMMINO) fDec else 0, rapporto(st1), recuperate)
        ultimoEsito = e
        return e
    }

    @Synchronized
    fun ultimeFinestre(): List<Array<DoubleArray>> = grezzi.map { f -> Array(N) { f[it].copyOf() } }

    fun camminoDimostrato(oraMs: Long, dopoMs: Long, entroMs: Long): Boolean {
        val c = ultimoCamminoMs
        return c >= 0L && c > dopoMs && oraMs - c in 0L..entroMs
    }

    @Synchronized
    fun azzera() {
        nBuf = 0; tPrec = -1L; tGrigliaMs = Double.NaN
        precedenti.clear(); grezzi.clear(); finePrecMs = -1L; ultimoVerdetto = Verdetto.NON_SO
        passoDelCammino = Double.NaN; finestreInAttesa = 0; fineAccreditataMs = -1L
    }
}
