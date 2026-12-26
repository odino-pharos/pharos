package com.pharosapp.pharos.motore30

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.math.tanh

enum class Fase { A, B, C }

enum class Famiglia { R, A, LAT, T, V }

enum class Stato { RIPOSO, EPISODIO, VEICOLO, NON_VEICOLO }

enum class Motivo {
    RIPOSO_SILENZIO,
    APERTURA_EPISODIO,
    EVIDENZA_VEICOLO,
    EVIDENZA_NON_VEICOLO,
    EVIDENZA_INSUFFICIENTE,
    FUORI_DOMINIO,
    VINCOLO_ROTAZIONE,
    VINCOLO_ASSETTO,
    FAMIGLIE_INSUFFICIENTI
}

data class Campione(

    val tMs: Long,

    val rapportoVibrazione: Double,

    val imbAmp: Double,

    val wPerpAmp: Double,

    val wTot: Double,

    val latMed: Double,

    val imbardataSostenuta: Double,

    val dTheta: Double,

    val periodicita: Double = 0.0,

    val stabilitaVibrazione: Double = Double.NaN,

    val spettroAlto: Double = Double.NaN,

    val ritmoPasso: Double = Double.NaN,

    val accoppiamentoCurva: Double = Double.NaN,

    val continuita: Double = 0.0,

    val osservate: Map<String, Double> = emptyMap()
)

data class ModelloFamiglia(
    val muV: Double, val sigmaV: Double, val nV: Double,
    val muN: Double, val sigmaN: Double, val nN: Double,

    val validata: Boolean
) {

    val sigmaPredV: Double = maxOf(sigmaV, Leggi.RISOLUZIONE_MINIMA) * sqrt(1.0 + 1.0 / maxOf(nV, 1.0))
    val sigmaPredN: Double = maxOf(sigmaN, Leggi.RISOLUZIONE_MINIMA) * sqrt(1.0 + 1.0 / maxOf(nN, 1.0))
}

class Modello(fam: Map<Famiglia, ModelloFamiglia>) {

    val fam: Map<Famiglia, ModelloFamiglia> =
        Famiglia.values().filter { fam.containsKey(it) }
            .associateWithTo(LinkedHashMap()) { fam.getValue(it) }

    val validate: List<Famiglia> = this.fam.entries.filter { it.value.validata }.map { it.key }
}

data class Verdetto(
    val stato: Stato,
    val lambda: Double,

    val separazione: Double,

    val distanza: Double,

    val eta: Double,

    val contributi: Map<Famiglia, Double>,
    val motivo: Motivo,
    val famiglieAttive: Int
)

object Leggi {

    const val OMEGA_VEICOLO_MAX_RAD_S = 2.0

    const val QUIETE_STRUMENTALE = 2.5

    val DTHETA_MAX_RAD = 25.0 * PI / 180.0

    const val COSTO_C = 100.0

    const val COSTO_C_INV = 10.0

    val THETA_PIU = ln(COSTO_C)

    val THETA_MENO = ln(COSTO_C_INV)

    const val K_FAMIGLIE = 2

    const val MARGINE_L = 0.20

    val LIM_FAMIGLIA = THETA_PIU * (1.0 + MARGINE_L) / K_FAMIGLIE

    val DELTA_H = THETA_PIU - THETA_MENO

    const val N_ZERO = 25.0

    const val RISOLUZIONE_MINIMA = 0.02

    const val FRAZIONE = 0.20

    val D_PRIMO_ZERO = sqrt(2.0 * THETA_PIU / K_FAMIGLIE)

    const val T_MODELLO_MS = 7_776_000_000.0

    const val TAU_MS = 60_000.0

    private val CHI2_099 = doubleArrayOf(0.0, 6.635, 9.210, 11.345, 13.277, 15.086)

    fun dMax2(k: Int): Double =
        if (k in 1 until CHI2_099.size) CHI2_099[k] else Double.MAX_VALUE

    const val TAU_ETA_MS = TAU_MS

    val ETA_MAX = N_ZERO

    val ETA_INGRESSO = K_FAMIGLIE.toDouble()

    val ETA_REGIME = ETA_MAX * (1.0 - FRAZIONE)

}

class MotorePharos30(private val modello: Modello) {

    companion object {

        val FASE = Fase.A

        fun autoritaConcessa(): Boolean = (FASE == Fase.C)
    }

    var stato: Stato = Stato.RIPOSO
        private set

    private val acc = LinkedHashMap<Famiglia, Double>()

    private var eta: Double = 0.0

    private var tPrecMs: Long? = null

    private val attive: List<Famiglia> = modello.validate

    private fun voce(f: Famiglia, c: Campione): Double = when (f) {
        Famiglia.R -> (c.imbAmp + c.wPerpAmp) / 2.0
        Famiglia.A -> c.wTot

        Famiglia.LAT -> Scala.log10(c.latMed, Scala.EPS_LAT)

        Famiglia.T -> c.periodicita
        Famiglia.V -> c.stabilitaVibrazione
    }

    private fun logRapporto(m: ModelloFamiglia, x: Double): Double {
        val zV = (x - m.muV) / m.sigmaPredV
        val zN = (x - m.muN) / m.sigmaPredN
        return (-0.5 * zV * zV - ln(m.sigmaPredV)) - (-0.5 * zN * zN - ln(m.sigmaPredN))
    }

    private fun distanza(c: Campione): Double {
        if (attive.isEmpty()) return 0.0
        var d2V = 0.0
        var d2N = 0.0
        for (f in attive) {
            val m = modello.fam.getValue(f)
            val x = voce(f, c)
            if (!x.isFinite()) continue
            val zV = (x - m.muV) / m.sigmaPredV
            val zN = (x - m.muN) / m.sigmaPredN
            d2V += zV * zV
            d2N += zN * zN
        }
        return sqrt(minOf(d2V, d2N))
    }

    private fun nonMute(c: Campione): Int = attive.count { voce(it, c).isFinite() }

    private fun vincoloFisicoAssoluto(c: Campione): Motivo? {
        if (abs(c.imbardataSostenuta) > Leggi.OMEGA_VEICOLO_MAX_RAD_S)
            return Motivo.VINCOLO_ROTAZIONE
        if (abs(c.dTheta) > Leggi.DTHETA_MAX_RAD)
            return Motivo.VINCOLO_ASSETTO
        return null
    }

    private fun azzeraEvidenza() {
        acc.clear()
        eta = 0.0
    }

    private fun aggiornaEta(nuovaEvidenza: Double, dtMs: Double, quiete: Boolean) {
        val fattoreOblio = exp(-dtMs / Leggi.TAU_ETA_MS)

        val contributo =
            if (quiete) -1.0 else tanh(nuovaEvidenza / Leggi.LIM_FAMIGLIA)
        eta = (eta * fattoreOblio + contributo)
            .coerceIn(-Leggi.ETA_MAX, Leggi.ETA_MAX)
    }

    fun passo(c: Campione): Verdetto {
        require(c.rapportoVibrazione >= 0.0) {
            "§1: rapportoVibrazione e' un ingresso obbligatorio e misurabile"
        }

        val dt = (c.tMs - (tPrecMs ?: c.tMs)).toDouble()
        tPrecMs = c.tMs

        val vincoloA = vincoloFisicoAssoluto(c)

        val inRiposo = stato == Stato.RIPOSO

        val quiete = c.rapportoVibrazione < Leggi.QUIETE_STRUMENTALE
        val fattoreOblioLambda = exp(-dt / Leggi.TAU_MS)
        var lambda = 0.0
        var nuovaEvidenza = 0.0
        val contributi = LinkedHashMap<Famiglia, Double>()
        for (f in attive) {
            val m = modello.fam.getValue(f)
            val precedente = acc[f] ?: 0.0
            val x = voce(f, c)
            val grezzo =
                if (x.isFinite()) logRapporto(m, x).coerceIn(-Leggi.LIM_FAMIGLIA, Leggi.LIM_FAMIGLIA)
                else 0.0
            nuovaEvidenza += grezzo
            if (inRiposo) continue

            val nuovo = precedente * fattoreOblioLambda + grezzo
            acc[f] = nuovo
            val clampato = nuovo.coerceIn(-Leggi.LIM_FAMIGLIA, Leggi.LIM_FAMIGLIA)
            lambda += clampato
            if (x.isFinite()) contributi[f] = clampato
        }

        if (inRiposo) {

            return if (nuovaEvidenza > 0.0 && !quiete) {

                eta = 0.0
                transizione(Stato.EPISODIO, 0.0, 0.0, 0.0, Motivo.APERTURA_EPISODIO)
            } else {
                Verdetto(Stato.RIPOSO, 0.0, 0.0, 0.0, 0.0, emptyMap(),
                    Motivo.RIPOSO_SILENZIO, attive.size)
            }
        }

        val d = distanza(c)
        val gradi = nonMute(c)
        val dMax = sqrt(Leggi.dMax2(gradi))
        val fuoriDominio = gradi > 0 && d > dMax
        val famiglieSufficienti = attive.size >= Leggi.K_FAMIGLIE
        val s = abs(lambda)

        aggiornaEta(nuovaEvidenza, dt, quiete)

        return when (stato) {

            Stato.EPISODIO -> when {

                vincoloA != null -> transizione(Stato.NON_VEICOLO, lambda, s, d, vincoloA, contributi, true)
                fuoriDominio -> transizione(Stato.EPISODIO, lambda, s, d, Motivo.FUORI_DOMINIO, contributi)

                famiglieSufficienti && lambda > Leggi.THETA_PIU && eta >= Leggi.ETA_INGRESSO ->
                    transizione(Stato.VEICOLO, lambda, s, d, Motivo.EVIDENZA_VEICOLO, contributi)
                lambda < -Leggi.THETA_MENO && eta <= -Leggi.ETA_INGRESSO ->
                    transizione(Stato.NON_VEICOLO, lambda, s, d, Motivo.EVIDENZA_NON_VEICOLO, contributi)
                else -> transizione(
                    Stato.EPISODIO, lambda, s, d,
                    if (famiglieSufficienti) Motivo.EVIDENZA_INSUFFICIENTE
                    else Motivo.FAMIGLIE_INSUFFICIENTI,
                    contributi
                )
            }

            Stato.VEICOLO -> when {
                vincoloA != null -> transizione(Stato.NON_VEICOLO, lambda, s, d, vincoloA, contributi, true)
                fuoriDominio -> transizione(Stato.EPISODIO, lambda, s, d, Motivo.FUORI_DOMINIO, contributi)

                eta < 0.0 ->
                    transizione(Stato.EPISODIO, lambda, s, d, Motivo.EVIDENZA_INSUFFICIENTE, contributi)
                else -> transizione(Stato.VEICOLO, lambda, s, d, Motivo.EVIDENZA_VEICOLO, contributi)
            }

            Stato.NON_VEICOLO -> when {
                vincoloA != null -> transizione(Stato.NON_VEICOLO, lambda, s, d, vincoloA, contributi, true)
                fuoriDominio -> transizione(Stato.EPISODIO, lambda, s, d, Motivo.FUORI_DOMINIO, contributi)
                eta > 0.0 ->
                    transizione(Stato.EPISODIO, lambda, s, d, Motivo.EVIDENZA_INSUFFICIENTE, contributi)

                eta <= -Leggi.ETA_REGIME ->
                    transizione(Stato.RIPOSO, lambda, s, d, Motivo.RIPOSO_SILENZIO, contributi)
                else -> transizione(Stato.NON_VEICOLO, lambda, s, d, Motivo.EVIDENZA_NON_VEICOLO, contributi)
            }

            Stato.RIPOSO -> Verdetto(Stato.RIPOSO, 0.0, 0.0, 0.0, eta, emptyMap(),
                Motivo.RIPOSO_SILENZIO, attive.size)
        }
    }

    private fun transizione(s: Stato, lambda: Double, sep: Double, d: Double, m: Motivo,
                            contributi: Map<Famiglia, Double> = emptyMap(),
                            leggeFisica: Boolean = false): Verdetto {
        stato = s

        if (s == Stato.RIPOSO) azzeraEvidenza()
        else if (leggeFisica) eta = 0.0
        return Verdetto(s, lambda, sep, d, eta, contributi, m, attive.size)
    }

    fun famiglieValidate(): Int = attive.size

    fun famiglieMute(c: Campione): Int = attive.size - nonMute(c)
}
