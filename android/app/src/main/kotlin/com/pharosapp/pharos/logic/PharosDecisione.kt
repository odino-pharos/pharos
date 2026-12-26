package com.pharosapp.pharos.logic

import kotlin.math.sqrt

enum class StatoGuida {
    FERMO,

    EVIDENZA_DI_MOTO,

    COMPATIBILE_VEICOLO,

    MOTO_CONFIDENTE,

    ARRESTO_PROBABILE,

    TRAGITTO_FINITO
}

data class Risposta(
    val nome: String,

    val z: Double,

    val p: Double,
    val misurabile: Boolean,
    val nota: String
) {

    val favorevole: Boolean get() = misurabile && z > 1.0
}

data class Decisione(
    val stato: StatoGuida,
    val movimento: Risposta,
    val compatibilita: Risposta,
    val continuita: Risposta,

    val convergenza: Double,

    val corpoContinuo: Boolean,

    val incompatibile: Boolean,
    val quiete: Boolean,

    val quieteVibrazione: Boolean = false,

    val gpsComanda: Boolean = false,

    val episodioAperto: Boolean = false,

    val msDaInizioEpisodio: Long = 0L,

    val dVLongEpisodio: Double = Double.NaN,

    val dVPcaEpisodio: Double = Double.NaN,

    val dVErrEpisodio: Double = Double.NaN,

    val percorsoStimatoM: Double = Double.NaN,

    val rapportoPca: Double = Double.NaN,

    val rettilineita: Double = Double.NaN,

    val motivo: String = ""
) {
    val bloccaSocial: Boolean get() = stato == StatoGuida.MOTO_CONFIDENTE
    val tragittoFinito: Boolean get() = stato == StatoGuida.TRAGITTO_FINITO

    val compatibileNonConfermato: Boolean
        get() = stato == StatoGuida.COMPATIBILE_VEICOLO

    val veicoloAffermatoOra: Boolean
        get() = stato == StatoGuida.MOTO_CONFIDENTE && episodioAperto && !quiete
}

class MotoreDecisione {

    companion object {

        const val SOGLIA_Z = 3.0

        const val SIGMA_MINIMI = 3.0

        const val EVIDENZA_MAX = 4.0

        const val P_MASSIMA = 0.05

        const val VIBRAZIONE_DA_FERMO = 2.5

        const val V_FERMO_MS = 1.0

        const val V_VEICOLO_GPS_MS = 2.5

        const val ARRESTO_PER_FINIRE_MS = 60_000L

        const val ASSE_ARCO_GRADI = 90.0

        val P0_MOTO = Math.exp(-SIGMA_MINIMI * SIGMA_MINIMI / 2.0)
    }

    private var asseCoerenti = 0
    private var asseAttesi = 0.0
    private var asseVar = 0.0
    private var asseCoppie = 0
    private var asseAngPrec = Double.NaN
    private var asseSigPrec = Double.NaN

    private var motoOcc = 0
    private var motoEv = 0
    private var motoSopraPrima = false

    private var segnoEp = 0
    private var segnoConc = 0
    private var tachSomma = 0.0
    private var tachN = 0

    private var episodioAperto = false
    private var episodioInizioMs = 0L

    private var dVLongEp = Double.NaN
    private var dVPcaEp = Double.NaN
    private var dVErrEp2 = 0.0
    private var percorsoEp = 0.0
    private var vPcaCorrente = 0.0

    private var stato = StatoGuida.FERMO

    @Volatile private var statoPubblicato = StatoGuida.FERMO
    private var convergenzaAllArresto = -1.0
    private var arrestoDaMs = 0L

    fun statoCorrente(): StatoGuida = statoPubblicato

    @Synchronized
    fun azzera() {
        azzeraEvidenze()
        stato = StatoGuida.FERMO; statoPubblicato = stato; arrestoDaMs = 0L
    }

    private fun azzeraEvidenze() {
        asseCoerenti = 0; asseAttesi = 0.0; asseVar = 0.0; asseCoppie = 0
        asseAngPrec = Double.NaN; asseSigPrec = Double.NaN
        motoOcc = 0; motoEv = 0; motoSopraPrima = false
        segnoEp = 0; segnoConc = 0; tachSomma = 0.0; tachN = 0
        convergenzaAllArresto = -1.0
        dVLongEp = Double.NaN; dVPcaEp = Double.NaN
        dVErrEp2 = 0.0; percorsoEp = 0.0; vPcaCorrente = 0.0
    }

    private fun accumulaTraslazione(sf: EsitoSottoFinestra) {
        if (sf.dVLongFinestra.isFinite())
            dVLongEp = (if (dVLongEp.isFinite()) dVLongEp else 0.0) + sf.dVLongFinestra
        if (sf.dVPcaFinestra.isFinite()) {
            dVPcaEp = (if (dVPcaEp.isFinite()) dVPcaEp else 0.0) + sf.dVPcaFinestra
            vPcaCorrente = dVPcaEp
        }

        if (sf.dVErrFinestra.isFinite()) dVErrEp2 += sf.dVErrFinestra * sf.dVErrFinestra

        if (sf.durataS.isFinite() && sf.durataS > 0.0)
            percorsoEp += vPcaCorrente * sf.durataS
    }

    @Synchronized
    fun osserva(sf: EsitoSottoFinestra?, rapportoVibrazione: Double,
                vGpsMs: Double, oraMs: Long,
                gpsAffidabile: Boolean = false): Decisione {

        val quieteVibra = rapportoVibrazione in 0.0..VIBRAZIONE_DA_FERMO

        val quieteGps = gpsAffidabile && vGpsMs.isFinite() &&
                        vGpsMs >= 0.0 && vGpsMs < V_FERMO_MS
        val quiete = quieteVibra || quieteGps

        val aRiposo = stato == StatoGuida.FERMO || stato == StatoGuida.TRAGITTO_FINITO
        if (quiete && aRiposo) {
            if (episodioAperto) { episodioAperto = false; azzeraEvidenze() }
        } else if (!quiete && !episodioAperto) {
            episodioAperto = true; episodioInizioMs = oraMs; azzeraEvidenze()
        }

        if (!episodioAperto) {
            asseAngPrec = Double.NaN; asseSigPrec = Double.NaN
            motoSopraPrima = false
        }

        if (sf != null && episodioAperto) accumulaTraslazione(sf)

        if (sf != null) {

            if (!quiete && episodioAperto) accumulaAsse(sf)
            else { asseAngPrec = Double.NaN; asseSigPrec = Double.NaN }
            if (episodioAperto) { accumulaMoto(sf); accumulaDinamica(sf) }
        }

        val continuita = rispostaContinuita()
        val movimento = rispostaMovimento()
        val compatibilita = rispostaCompatibilita()

        val ps = listOf(continuita, movimento, compatibilita)
            .map { if (it.misurabile) it.p else 0.5 }
        val convergenza = fisher(ps)

        val corpoContinuo = continuita.misurabile && continuita.z >= SIGMA_MINIMI

        val zAsse = if (asseCoppie >= 5 && asseVar > 0.0)
                        limita((asseCoerenti - asseAttesi) / sqrt(asseVar)) else 0.0
        val incompatibile = codaInferiore(segnoConc, segnoEp, 0.5) < P_MASSIMA ||
                            zAsse <= -SIGMA_MINIMI

        val favorevoli = listOf(continuita, movimento, compatibilita).count { it.favorevole }
        val baseInerziale = corpoContinuo && !incompatibile &&
                            convergenza >= SOGLIA_Z && favorevoli >= 2
        val confermaInerziale = baseInerziale && compatibilita.favorevole
        val soloCompatibile = baseInerziale && !compatibilita.favorevole

        val gpsUsabile = gpsAffidabile && vGpsMs.isFinite() && vGpsMs >= 0.0
        val gpsDiceVeicolo = gpsUsabile && vGpsMs >= V_VEICOLO_GPS_MS
        val conferma = if (gpsUsabile) gpsDiceVeicolo else confermaInerziale

        val compatibile = !gpsUsabile && soloCompatibile

        aggiornaStato(conferma, compatibile, convergenza, quiete, incompatibile,
                      oraMs, gpsUsabile)

        val motivo = when {
            gpsUsabile && gpsDiceVeicolo -> "GPS comanda: v >= ${V_VEICOLO_GPS_MS}m/s"
            gpsUsabile -> "GPS comanda: non dichiara veicolo"
            quiete -> "quiete misurata"
            incompatibile -> "evidenza CONTRARIA misurata"
            confermaInerziale -> "conferma piena: continuita' + compatibilita'"
            soloCompatibile -> "compatibile ma non confermato: manca la compatibilita' (comp muto o sotto rumore)"
            !corpoContinuo -> "cancello di continuita' chiuso"
            convergenza < SOGLIA_Z -> "convergenza %.2f sotto la soglia %.1f".format(convergenza, SOGLIA_Z)
            favorevoli < 2 -> "una sola voce favorevole"
            else -> "nessuna evidenza sufficiente"
        }

        return Decisione(stato, movimento, compatibilita, continuita,
                         convergenza, corpoContinuo, incompatibile, quiete,
                         quieteVibrazione = quieteVibra, gpsComanda = gpsUsabile,
                         episodioAperto = episodioAperto,
                         msDaInizioEpisodio =
                             if (episodioAperto) oraMs - episodioInizioMs else 0L,
                         dVLongEpisodio = dVLongEp,
                         dVPcaEpisodio = dVPcaEp,
                         dVErrEpisodio = if (dVErrEp2 > 0.0) sqrt(dVErrEp2) else Double.NaN,
                         percorsoStimatoM = if (episodioAperto) percorsoEp else Double.NaN,
                         rapportoPca = sf?.rapportoPca ?: Double.NaN,
                         rettilineita = sf?.rettilineita ?: Double.NaN,
                         motivo = motivo)
    }

    private fun accumulaAsse(sf: EsitoSottoFinestra) {
        val e = sf.assePcaEst; val n = sf.assePcaNord; val s = sf.sigmaAsseRad
        if (!e.isFinite() || !n.isFinite() || !s.isFinite()) {

            asseAngPrec = Double.NaN; asseSigPrec = Double.NaN; return
        }
        val ang = Math.toDegrees(Math.atan2(n, e)).mod(180.0)
        val sig = Math.toDegrees(s)
        if (asseAngPrec.isFinite() && asseSigPrec.isFinite()) {
            val tol = SIGMA_MINIMI * sqrt(sig * sig + asseSigPrec * asseSigPrec)

            if (tol < ASSE_ARCO_GRADI) {
                var d = Math.abs(ang - asseAngPrec).mod(180.0)
                if (d > 90.0) d = 180.0 - d
                val p = tol / ASSE_ARCO_GRADI
                asseCoppie++; asseAttesi += p; asseVar += p * (1.0 - p)
                if (d <= tol) asseCoerenti++
            }
        }
        asseAngPrec = ang; asseSigPrec = sig
    }

    private fun rispostaContinuita(): Risposta {
        if (asseCoppie < 2 || asseVar <= 0.0)
            return Risposta("continuita", 0.0, 1.0, false, "coppie: $asseCoppie")
        val z = limita((asseCoerenti - asseAttesi) / sqrt(asseVar))
        return Risposta("continuita", z, codaDaZ(z), true,
            "%d/%d coerenti (attesi %.1f)".format(asseCoerenti, asseCoppie, asseAttesi))
    }

    private fun accumulaMoto(sf: EsitoSottoFinestra) {
        val snr = sf.snrMoto
        if (!snr.isFinite()) { motoSopraPrima = false; return }
        motoOcc++
        val sopra = snr >= SIGMA_MINIMI
        if (sopra && !motoSopraPrima) motoEv++
        motoSopraPrima = sopra
    }

    private fun rispostaMovimento(): Risposta {
        if (motoOcc < 2) return Risposta("movimento", 0.0, 1.0, false, "occasioni: $motoOcc")
        val n = motoOcc.toDouble(); val sd = sqrt(n * P0_MOTO * (1 - P0_MOTO))
        if (sd <= 0.0) return Risposta("movimento", 0.0, 1.0, false, "occasioni: $motoOcc")
        val z = limita((motoEv - n * P0_MOTO) / sd)
        return Risposta("movimento", z, codaDaZ(z), true,
            "%d/%d occ (attesi %.1f)".format(motoEv, motoOcc, n * P0_MOTO))
    }

    private fun accumulaDinamica(sf: EsitoSottoFinestra) {
        if (sf.votoCurva != 0) { segnoEp++; if (sf.votoCurva > 0) segnoConc++ }
        val zt = sf.zTachimetroEpisodio
        if (zt.isFinite()) { tachSomma += zt; tachN++ }
    }

    private fun rispostaCompatibilita(): Risposta {
        if (segnoEp < 2) return Risposta("compatibilita", 0.0, 1.0, false, "episodi: $segnoEp")
        val n = segnoEp.toDouble()
        var z = limita((segnoConc - n * 0.5) / sqrt(n * 0.25))
        var nota = "$segnoConc/$segnoEp concordi"
        if (tachN >= 1) {
            val zTach = tachSomma / sqrt(tachN.toDouble())
            if (zTach > z) {
                z = limita(zDaCoda((codaDaZ(zTach) * 2.0).coerceAtMost(1.0)))
                nota = "$nota · tachimetro $tachN ep"
            }
        }
        return Risposta("compatibilita", z, codaDaZ(z), true, nota)
    }

    private fun aggiornaStato(conferma: Boolean, compatibile: Boolean,
                              convergenza: Double,
                              quiete: Boolean, incompatibile: Boolean, oraMs: Long,
                              gpsComanda: Boolean) {

        val nuova = convergenza > convergenzaAllArresto
        val prima = stato

        val inMoto = stato == StatoGuida.MOTO_CONFIDENTE ||
                     stato == StatoGuida.COMPATIBILE_VEICOLO ||
                     stato == StatoGuida.EVIDENZA_DI_MOTO

        stato = when {

            incompatibile && inMoto && !gpsComanda -> {
                convergenzaAllArresto = convergenza; arrestoDaMs = oraMs
                StatoGuida.ARRESTO_PROBABILE
            }

            quiete && inMoto -> {
                convergenzaAllArresto = convergenza; arrestoDaMs = oraMs
                StatoGuida.ARRESTO_PROBABILE
            }
            quiete && stato == StatoGuida.ARRESTO_PROBABILE ->
                if (oraMs - arrestoDaMs >= ARRESTO_PER_FINIRE_MS) StatoGuida.TRAGITTO_FINITO
                else StatoGuida.ARRESTO_PROBABILE
            quiete && stato == StatoGuida.TRAGITTO_FINITO -> StatoGuida.TRAGITTO_FINITO
            quiete -> StatoGuida.FERMO
            stato == StatoGuida.ARRESTO_PROBABILE ->
                if (conferma && nuova) StatoGuida.MOTO_CONFIDENTE
                else if (compatibile && nuova) {
                    arrestoDaMs = oraMs; StatoGuida.COMPATIBILE_VEICOLO
                }

                else if (convergenza > 0.0 && nuova && !incompatibile) {
                    arrestoDaMs = oraMs; StatoGuida.EVIDENZA_DI_MOTO
                }
                else if (oraMs - arrestoDaMs >= ARRESTO_PER_FINIRE_MS) StatoGuida.TRAGITTO_FINITO
                else StatoGuida.ARRESTO_PROBABILE
            stato == StatoGuida.TRAGITTO_FINITO ->
                if (conferma && nuova) StatoGuida.MOTO_CONFIDENTE
                else if (compatibile && nuova) StatoGuida.COMPATIBILE_VEICOLO
                else StatoGuida.TRAGITTO_FINITO
            conferma -> StatoGuida.MOTO_CONFIDENTE
            compatibile -> StatoGuida.COMPATIBILE_VEICOLO
            convergenza > 0.0 && !incompatibile -> StatoGuida.EVIDENZA_DI_MOTO

            inMoto -> stato
            else -> StatoGuida.FERMO
        }

        if (stato == StatoGuida.TRAGITTO_FINITO && prima != StatoGuida.TRAGITTO_FINITO) {
            episodioAperto = false; azzeraEvidenze()
        }
        statoPubblicato = stato
    }

    private fun fisher(ps: List<Double>): Double {
        if (ps.isEmpty()) return 0.0
        var x = 0.0
        for (p in ps) x += -2.0 * Math.log(p.coerceIn(1e-300, 1.0))
        val k = 2.0 * ps.size
        val t = Math.cbrt(x / k)
        val m = 1.0 - 2.0 / (9.0 * k)
        val s = sqrt(2.0 / (9.0 * k))
        return if (s > 0.0) (t - m) / s else 0.0
    }

    private fun codaDaZ(z: Double): Double {
        if (!z.isFinite()) return 1.0
        return (0.5 * erfc(z / Math.sqrt(2.0))).coerceIn(1e-300, 1.0)
    }

    private fun zDaCoda(p: Double): Double {
        val q = p.coerceIn(1e-300, 1.0 - 1e-16)
        val t = sqrt(-2.0 * Math.log(if (q < 0.5) q else 1.0 - q))
        val z = t - (2.30753 + 0.27061 * t) / (1.0 + 0.99229 * t + 0.04481 * t * t)
        return if (q < 0.5) z else -z
    }

    private fun codaInferiore(k: Int, n: Int, p0: Double): Double {
        if (n < 5) return 1.0
        val mu = n * p0; val sd = sqrt(n * p0 * (1 - p0))
        if (sd <= 0.0) return 1.0
        return codaDaZ((mu - (k + 0.5)) / sd)
    }

    private fun limita(v: Double): Double =
        if (!v.isFinite()) 0.0 else v.coerceIn(-EVIDENZA_MAX, EVIDENZA_MAX)

    private fun erfc(x: Double): Double {
        val z = Math.abs(x)
        val t = 1.0 / (1.0 + 0.5 * z)
        val y = t * Math.exp(-z * z - 1.26551223 + t * (1.00002368 + t * (0.37409196 +
            t * (0.09678418 + t * (-0.18628806 + t * (0.27886807 + t * (-1.13520398 +
            t * (1.48851587 + t * (-0.82215223 + t * 0.17087277)))))))))
        return if (x >= 0.0) y else 2.0 - y
    }
}
