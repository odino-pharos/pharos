package com.pharosapp.pharos.logic

import kotlin.math.abs
import kotlin.math.sqrt

enum class OrigineMarcia { GPS, ACCELERAZIONE, IGNOTA }

enum class StatoViaggio { IN_CORSO, FINITO, NON_SO }

enum class StatoMoto { FERMO, EVIDENZA_DI_MOTO, MOTO_CONFIDENTE, ARRESTO_PROBABILE }

data class EsitoSottoFinestra(
    val campioniGiro: Int,
    val campioniAcc: Int,
    val durataS: Double,

    val imbardataMedia: Double,
    val imbardataErr: Double,

    val imbardataAmp: Double,

    val omegaPerpMedia: Double,

    val omegaPerpAmp: Double,

    val dThetaRad: Double,

    val rettilineita: Double,

    val aLatMedia: Double,
    val aLatErr: Double,

    val aLongMedia: Double,
    val aLongErr: Double,

    val rollioMedio: Double,

    val beccheggioMedio: Double,
    val origineMarcia: OrigineMarcia,

    val votoCurva: Int,

    val vStimataMs: Double,

    val assettoCompatibile: Boolean,

    val imbardataCompatibile: Boolean,

    val zMotoNetto: Double,

    val sigmaThetaRad: Double,

    val aMediaEst: Double,
    val aMediaNord: Double,

    val snrMoto: Double = Double.NaN,

    val assePcaEst: Double = Double.NaN,
    val assePcaNord: Double = Double.NaN,

    val rapportoPca: Double = Double.NaN,

    val sigmaAsseRad: Double = Double.NaN,

    val campioniAsse: Int = 0,

    val zTachimetroEpisodio: Double = Double.NaN,

    val frazioneAssetto: Double = Double.NaN,

    val dVLongFinestra: Double = Double.NaN,

    val dVPcaFinestra: Double = Double.NaN,

    val dVErrFinestra: Double = Double.NaN,

    val omegaTotMedia: Double = Double.NaN,

    val aLatAmp: Double = Double.NaN,

    val spettroAlto: Double = Double.NaN,
    val ritmoPasso: Double = Double.NaN,
    val accoppiamentoCurva: Double = Double.NaN,

    val imbardataAmpEvento: Double = Double.NaN,
    val omegaPerpAmpEvento: Double = Double.NaN,
    val omegaTotMediaEvento: Double = Double.NaN,

    val imbardataFreqEvento: Double = Double.NaN,
    val omegaPerpFreqEvento: Double = Double.NaN,
    val omegaTotFreqEvento: Double = Double.NaN,

    val periodicitaZ: Double = Double.NaN
) {

    val compatibileVeicolo: Boolean get() = assettoCompatibile && imbardataCompatibile
}

data class Testimone(
    val nome: String,

    val z: Double,
    val disponibile: Boolean,
    val nota: String,

    val peso: Double = 0.0,

    val soloPositivo: Boolean = false
)

enum class EsitoLimiti { POSSIBILE, ESCLUSO, NON_GIUDICABILE }

data class IndiceVeicolo(

    val z: Double,

    val testimoniAttivi: Int,
    val testimoni: List<Testimone>,

    val noto: Boolean,

    val pesoTotale: Double = 0.0,

    val quiete: Boolean = false,

    val stato: StatoMoto = StatoMoto.FERMO,

    val attestazioni: Int = 0,

    val vImplicataMs: Double = Double.NaN,

    val zTachimetro: Double = Double.NaN,

    val episodiTachimetro: Int = 0,
    val episodiDaPedone: Int = 0,

    val rhoAssetto: Double = 0.0
) {

    val diceVeicolo: Boolean get() = noto && stato == StatoMoto.MOTO_CONFIDENTE

    val diceFermo: Boolean get() = quiete

    val vmi: Double get() = 1.0 / (1.0 + Math.exp(-z))
}

class AnalisiVettoriale {

    companion object {

        const val EVIDENZA_MAX = 4.0

        const val SOGLIA_Z = 3.0

        const val PESO_MINIMO = 1.0

        const val SNR_MINIMO = 1.0

        const val CAMPIONI_MINIMI = 20

        const val G_MS2 = 9.81

        const val VALIDITA_MARCIA_MS = 40_000L

        const val HZ_MINIMO = 40.0

        const val SOTTOFINESTRA_MS = 2000L

        val DTHETA_MAX_RAD = Math.toRadians(25.0)

        const val OMEGA_VEICOLO_MAX_RAD_S = 2.0

        const val ROTAZIONE_MINIMA_VEICOLO = 0.010

        const val SIGMA_MINIMI = 3.0

        const val V_MAX_STRADA_MS = 60.0

        const val V_UMANO_MAX_MS = 3.0

        const val ROTAZIONE_MINIMA_VERIFICA_GRADI = 5.0

        const val ANISOTROPIA_RUMORE_MEDIA = 2.6
        const val ANISOTROPIA_RUMORE_SIGMA = 1.44

        const val VOTI_MINIMI = 5

        const val P_MASSIMA = 0.05

        const val VIBRAZIONE_DA_FERMO = 2.5

        const val FRENO_ATTIVA_RIF = 4.0

        const val V_FERMO_MS = 1.0

        const val ATTESA_ARRIVO_GPS_MS = SOTTOFINESTRA_MS * 2
        const val ATTESA_ARRIVO_CIECO_MS = SOTTOFINESTRA_MS * 4
    }

    private var inizioMs = 0L
    private var ultimoMs = 0L

    private var nGiro = 0
    private var sImbardata = 0.0;  private var sImbardata2 = 0.0
    private var sImbardataAmp = 0.0
    private var sOmegaEst = 0.0;   private var sOmegaNord = 0.0
    private var sOmegaPerpAmp = 0.0

    private var sOmegaTotAmp = 0.0

    private var sImbardataAmpEvento = 0.0;  private var nImbardataEvento = 0
    private var sOmegaPerpAmpEvento = 0.0;  private var nOmegaPerpEvento = 0
    private var sOmegaTotAmpEvento = 0.0;   private var nOmegaTotEvento = 0

    private val CAPIENZA_BUFFER_PERIODICITA = 250
    private val bufferYaw = DoubleArray(CAPIENZA_BUFFER_PERIODICITA)

    private val CAPIENZA_BUFFER_FORMA = 512
    private var nBufferYaw = 0

    private val bufferAccH = DoubleArray(CAPIENZA_BUFFER_FORMA)
    private val tempiAccH = LongArray(CAPIENZA_BUFFER_FORMA)
    private var nAccH = 0
    private var ultimaImbardata = Double.NaN
    private val corrCurva = PharosForma.Correlazione()

    private var tPrimoBufferMs = 0L
    private var tUltimoBufferMs = 0L
    private var sRollio = 0.0;     private var sBeccheggio = 0.0

    private var nAcc = 0
    private var sALat = 0.0;  private var sALat2 = 0.0

    private var sALatAmp = 0.0
    private var sALong = 0.0; private var sALong2 = 0.0

    private var episodioAperto = false
    private var nGiroEp = 0
    private var sImbardataEp = 0.0; private var sImbardataEp2 = 0.0
    private var nAccEp = 0
    private var sALatEp = 0.0; private var sALatEp2 = 0.0

    private var sALongEp = 0.0; private var sALongEp2 = 0.0
    private var sSTheta2Ep = 0.0; private var sSAsse2Ep = 0.0; private var nStatEp = 0

    private var segnoOmegaEp = 0

    private var occasioniMoto = 0
    private var eventiMoto = 0
    private var motoSopraPrima = false

    private var eventiMotoIndipendenti = 0

    private var sZTach = 0.0
    private var nTach = 0

    private var attestazioniTach = 0

    private var episodiUmani = 0

    private var sFrazioneAssetto = 0.0; private var nFrazioneAssetto = 0

    private var ultimaVImp = Double.NaN
    private var ultimoZTach = Double.NaN

    private var zTachEpisodio = Double.NaN

    private var statoMotoCorrente = StatoMoto.FERMO

    private var attestazioniAllArresto = -1

    private var sAEst = 0.0; private var sAEst2 = 0.0
    private var sANord = 0.0; private var sANord2 = 0.0

    private var sAEstNord = 0.0
    private var nAccMondo = 0

    private var sUx = 0.0; private var sUy = 0.0; private var sUz = 0.0
    private var sAh = 0.0; private var sAh2 = 0.0; private var nAh = 0

    private var occasioniVibra = 0
    private var eventiVibra = 0

    private var ultimaImbardataOk = false
    private var nU = 0

    private var vEst = 0.0
    private var vNord = 0.0
    private var origine = OrigineMarcia.IGNOTA

    private var versoProvvisorio = false

    private var marciaAncoraMs = 0L

    private var votiTotali = 0
    private var votiConcordi = 0

    private var verificaGpsN = 0
    private var verificaGpsOk = 0
    private var verificaAccN = 0
    private var verificaAccOk = 0

    private var ultimaFinestraCircolare = false

    private var episodi = 0
    private var episodiConcordi = 0

    private var fermoDaMs = 0L
    private var confermeMoto = 0

    @Volatile var rifQuieteAcc: Double = -1.0

    private var saltaProssimoVoto = false

    fun impostaMarcia(est: Double, nord: Double, da: OrigineMarcia) {
        val n = sqrt(est * est + nord * nord)
        if (!n.isFinite() || n <= 0.0 || da == OrigineMarcia.IGNOTA) {
            vEst = 0.0; vNord = 0.0; origine = OrigineMarcia.IGNOTA
            return
        }
        vEst = est / n; vNord = nord / n; origine = da
    }

    fun ancoraMarcia(est: Double, nord: Double, da: OrigineMarcia, ora: Long) {
        impostaMarcia(est, nord, da)
        if (origine != OrigineMarcia.IGNOTA) marciaAncoraMs = ora

        if (da == OrigineMarcia.GPS && origine != OrigineMarcia.IGNOTA)
            versoProvvisorio = false
    }

    private fun aggiornaMarcia(esito: EsitoSottoFinestra, ora: Long) {

        if (origine != OrigineMarcia.IGNOTA) {
            val dTheta = esito.imbardataMedia * esito.durataS
            if (dTheta.isFinite() && dTheta != 0.0) {
                val c = Math.cos(dTheta); val sn = Math.sin(dTheta)
                val e = vEst * c - vNord * sn
                val n = vEst * sn + vNord * c
                vEst = e; vNord = n
            }
        }

        val dritto = esito.imbardataErr.isFinite() && esito.imbardataErr > 0.0 &&
                     Math.abs(esito.imbardataMedia) <= SIGMA_MINIMI * esito.imbardataErr

        val direzioneAffidabile = esito.snrMoto.isFinite() && esito.snrMoto >= SIGMA_MINIMI

        val gpsFresco = origine == OrigineMarcia.GPS &&
                        ora - marciaAncoraMs <= VALIDITA_MARCIA_MS
        if (dritto && direzioneAffidabile && !gpsFresco &&
            esito.aMediaEst.isFinite() && esito.aMediaNord.isFinite()) {
            var candEst = esito.aMediaEst
            var candNord = esito.aMediaNord

            if (origine != OrigineMarcia.IGNOTA) {
                val concorde = candEst * vEst + candNord * vNord
                if (concorde < 0.0) { candEst = -candEst; candNord = -candNord }
            }
            ancoraMarcia(candEst, candNord, OrigineMarcia.ACCELERAZIONE, ora)
            return
        }

        val erroreAngolareMax = Math.asin(1.0 / SIGMA_MINIMI)
        val nCamp = esito.campioniAsse
        val anisotropiaDaRumore =
            if (nCamp >= 2) (ANISOTROPIA_RUMORE_MEDIA +
                             SIGMA_MINIMI * ANISOTROPIA_RUMORE_SIGMA) / sqrt(nCamp.toDouble())
            else Double.POSITIVE_INFINITY
        val assePresente = esito.assePcaEst.isFinite() && esito.assePcaNord.isFinite() &&
                           esito.sigmaAsseRad.isFinite() &&
                           esito.sigmaAsseRad <= erroreAngolareMax &&
                           esito.rapportoPca.isFinite() &&
                           esito.rapportoPca - 1.0 >= anisotropiaDaRumore
        if (dritto && assePresente && !gpsFresco) {
            var aEst = esito.assePcaEst
            var aNord = esito.assePcaNord
            val versoNotoPrima = origine != OrigineMarcia.IGNOTA && !versoProvvisorio

            if (origine != OrigineMarcia.IGNOTA) {
                val concorde = aEst * vEst + aNord * vNord
                if (concorde < 0.0) { aEst = -aEst; aNord = -aNord }
            }
            ancoraMarcia(aEst, aNord, OrigineMarcia.ACCELERAZIONE, ora)

            if (!versoNotoPrima) versoProvvisorio = true
            return
        }

        val inCurva = (origine == OrigineMarcia.IGNOTA || versoProvvisorio) &&
                      esito.imbardataErr.isFinite() && esito.imbardataErr > 0.0 &&
                      Math.abs(esito.imbardataMedia) > SIGMA_MINIMI * esito.imbardataErr &&
                      Math.abs(esito.imbardataMedia) > ROTAZIONE_MINIMA_VEICOLO
        if (inCurva && direzioneAffidabile && !gpsFresco &&
            esito.aMediaEst.isFinite() && esito.aMediaNord.isFinite()) {
            val r = Math.sqrt(esito.aMediaEst * esito.aMediaEst +
                              esito.aMediaNord * esito.aMediaNord)
            val vImplicata = r / Math.abs(esito.imbardataMedia)
            if (vImplicata.isFinite() &&
                vImplicata >= V_FERMO_MS && vImplicata <= V_MAX_STRADA_MS) {
                val candEst: Double; val candNord: Double
                if (esito.imbardataMedia > 0.0) {
                    candEst = esito.aMediaNord; candNord = -esito.aMediaEst
                } else {
                    candEst = -esito.aMediaNord; candNord = esito.aMediaEst
                }
                ancoraMarcia(candEst, candNord, OrigineMarcia.ACCELERAZIONE, ora)

                versoProvvisorio = false
                saltaProssimoVoto = true
                return
            }
        }

        if (origine != OrigineMarcia.IGNOTA && versoProvvisorio &&
            ora - marciaAncoraMs > VALIDITA_MARCIA_MS) versoProvvisorio = false
        if (origine != OrigineMarcia.IGNOTA &&
            ora - marciaAncoraMs > VALIDITA_MARCIA_MS) {
            vEst = 0.0; vNord = 0.0; origine = OrigineMarcia.IGNOTA
        }
    }

    fun marciaNota(): Boolean = origine != OrigineMarcia.IGNOTA

    fun versoArbitrario(): Boolean = versoProvvisorio

    fun episodioInCorso(): Boolean = episodioAperto

    fun eventiMotoContati(): Int = eventiMoto
    fun eventiVibraContati(): Int = eventiVibra
    fun occasioniVibraContate(): Int = occasioniVibra
    fun occasioniMotoContate(): Int = occasioniMoto
    fun episodiChiusiConcordi(): Int = episodiConcordi

    fun episodiTachimetro(): Int = nTach
    fun attestazioniTachimetro(): Int = attestazioniTach
    fun episodiDaPedone(): Int = episodiUmani
    fun ultimaVelocitaImplicata(): Double = ultimaVImp
    fun statoMoto(): StatoMoto = statoMotoCorrente

    fun direzioneNord(): Double = vNord

    private fun periodicitaPasso(campioni: DoubleArray, nValidi: Int, hz: Double): Double =
        RotazioneLenta.rho(campioni, nValidi, hz)

    fun campioneGiroscopio(est: Double, nord: Double, alto: Double, tMs: Long) {
        if (!est.isFinite() || !nord.isFinite() || !alto.isFinite()) return
        segnaTempo(tMs)
        nGiro++
        sImbardata += alto; sImbardata2 += alto * alto
        sImbardataAmp += abs(alto)

        sOmegaEst += est; sOmegaNord += nord
        sOmegaPerpAmp += sqrt(est * est + nord * nord)

        sOmegaTotAmp += sqrt(est * est + nord * nord + alto * alto)

        val yaw = abs(alto)
        val perp = sqrt(est * est + nord * nord)
        val tot3d = sqrt(est * est + nord * nord + alto * alto)
        if (yaw > ROTAZIONE_MINIMA_VEICOLO) {
            sImbardataAmpEvento += yaw; nImbardataEvento++
        }
        if (perp > ROTAZIONE_MINIMA_VEICOLO) {
            sOmegaPerpAmpEvento += perp; nOmegaPerpEvento++
        }
        if (tot3d > ROTAZIONE_MINIMA_VEICOLO) {
            sOmegaTotAmpEvento += tot3d; nOmegaTotEvento++
        }

        ultimaImbardata = alto
        if (nBufferYaw < CAPIENZA_BUFFER_PERIODICITA) {
            if (nBufferYaw == 0) tPrimoBufferMs = tMs
            tUltimoBufferMs = tMs
            bufferYaw[nBufferYaw] = alto; nBufferYaw++
        }
        if (origine != OrigineMarcia.IGNOTA) {

            sRollio += est * vEst + nord * vNord

            sBeccheggio += est * (-vNord) + nord * vEst
        }
    }

    fun campioneAccelerazione(est: Double, nord: Double, tMs: Long) {
        if (!est.isFinite() || !nord.isFinite()) return
        segnaTempo(tMs)

        nAccMondo++
        sAEst += est; sAEst2 += est * est
        sANord += nord; sANord2 += nord * nord
        sAEstNord += est * nord

        if (nAccH < CAPIENZA_BUFFER_FORMA) {
            bufferAccH[nAccH] = sqrt(est * est + nord * nord); tempiAccH[nAccH] = tMs; nAccH++
        }
        if (origine == OrigineMarcia.IGNOTA) return
        val aLong = est * vEst + nord * vNord
        val aLat = est * (-vNord) + nord * vEst
        nAcc++
        sALong += aLong; sALong2 += aLong * aLong
        sALat += aLat;   sALat2 += aLat * aLat

        sALatAmp += abs(aLat)

        corrCurva.aggiungi(aLat, ultimaImbardata)
    }

    fun campioneAssetto(ux: Double, uy: Double, uz: Double) =
        campioneAssetto(ux, uy, uz, Double.NaN)

    fun campioneAssetto(ux: Double, uy: Double, uz: Double, scartoDaG: Double) {
        if (!ux.isFinite() || !uy.isFinite() || !uz.isFinite()) return
        val n = Math.sqrt(ux * ux + uy * uy + uz * uz)
        if (n <= 0.0) return

        sUx += ux / n; sUy += uy / n; sUz += uz / n
        nU++

        if (scartoDaG.isFinite()) {
            val aH = scartoDaG
            sAh += aH; sAh2 += aH * aH; nAh++
        }
    }

    private fun sigmaTheta(): Double {
        if (nU < 2) return Double.NaN
        val r = Math.sqrt(sUx * sUx + sUy * sUy + sUz * sUz) / nU
        val rb = r.coerceIn(0.0, 1.0)
        var varOss = 2.0 * (1.0 - rb)

        if (nAh >= 2) {
            val mAh = sAh / nAh
            val varAh = Math.max(0.0, sAh2 / nAh - mAh * mAh)
            varOss -= varAh / (G_MS2 * G_MS2)
        }
        val st = Math.sqrt(Math.max(0.0, varOss))

        val derivaGiro = ROTAZIONE_MINIMA_VEICOLO * (SOTTOFINESTRA_MS / 1000.0)
        return Math.max(st, derivaGiro)
    }

    private fun segnaTempo(tMs: Long) {
        if (inizioMs == 0L) inizioMs = tMs
        if (tMs > ultimoMs) ultimoMs = tMs
    }

    fun scaduta(tMs: Long): Boolean =
        inizioMs != 0L && (tMs - inizioMs) >= SOTTOFINESTRA_MS

    fun chiudi(tMs: Long): EsitoSottoFinestra? {
        val durataS = (maxOf(ultimoMs, tMs) - inizioMs) / 1000.0

        val abbastanza = nGiro >= 2 || nAccMondo >= CAMPIONI_MINIMI
        val esito = if (abbastanza && durataS > 0.0) calcola(durataS) else null
        azzera()

        if (esito != null) aggiornaMarcia(esito, tMs)
        return esito
    }

    private fun calcola(durataS: Double): EsitoSottoFinestra {
        zTachEpisodio = Double.NaN

        val haGiro = nGiro >= 2
        val n = if (haGiro) nGiro.toDouble() else 1.0
        val imbMedia = if (haGiro) sImbardata / n else Double.NaN
        val imbErr = if (haGiro) erroreDellaMedia(sImbardata, sImbardata2, nGiro) else Double.NaN

        val perpEst = if (haGiro) sOmegaEst / n else 0.0
        val perpNord = if (haGiro) sOmegaNord / n else 0.0
        val perpMedia = if (haGiro) sqrt(perpEst * perpEst + perpNord * perpNord) else Double.NaN
        val perpAmp = if (haGiro) sOmegaPerpAmp / n else Double.NaN

        val dTheta = if (haGiro) perpMedia * durataS else Double.NaN
        val assettoOk = !haGiro || dTheta <= DTHETA_MAX_RAD

        val rettil = if (haGiro && perpAmp > ROTAZIONE_MINIMA_VEICOLO)
            perpMedia / perpAmp else -1.0

        val imbAmp = if (haGiro) sImbardataAmp / n else Double.NaN
        val imbardataOk = !haGiro || imbAmp <= OMEGA_VEICOLO_MAX_RAD_S

        var aLatMedia = Double.NaN; var aLatErr = Double.NaN
        var aLongMedia = Double.NaN; var aLongErr = Double.NaN
        var voto = 0
        var vStim = Double.NaN
        if (haGiro && nAcc >= 2 && origine != OrigineMarcia.IGNOTA) {
            aLatMedia = sALat / nAcc
            aLatErr = erroreDellaMedia(sALat, sALat2, nAcc)
            aLongMedia = sALong / nAcc
            aLongErr = erroreDellaMedia(sALong, sALong2, nAcc)

            val latParla = aLatErr > 0.0 && abs(aLatMedia) > SIGMA_MINIMI * aLatErr
            val imbParla = imbErr > 0.0 && abs(imbMedia) > SIGMA_MINIMI * imbErr &&
                           abs(imbMedia) > ROTAZIONE_MINIMA_VEICOLO

            if (imbParla || (latParla && episodioAperto)) {

                val segnoOra = if (imbParla) (if (imbMedia > 0.0) 1 else -1) else 0
                if (episodioAperto && segnoOmegaEp != 0 && segnoOra != 0 &&
                    segnoOra != segnoOmegaEp) {
                    val (v, vE) = chiudiEpisodio()
                    voto = v; vStim = vE
                }
                if (!episodioAperto) { azzeraEpisodio(); episodioAperto = true }
                if (imbParla) segnoOmegaEp = segnoOra
                nGiroEp += nGiro
                sImbardataEp += sImbardata; sImbardataEp2 += sImbardata2
                nAccEp += nAcc
                sALatEp += sALat; sALatEp2 += sALat2

                sALongEp += sALong; sALongEp2 += sALong2
                val stOra = sigmaTheta()
                val saOra = assePrincipale()[3]
                if (stOra.isFinite()) {
                    sSTheta2Ep += stOra * stOra

                    val sa = if (saOra.isFinite()) saOra else DTHETA_MAX_RAD
                    sSAsse2Ep += sa * sa
                    nStatEp++
                }
            } else if (episodioAperto) {
                val (v, vE) = chiudiEpisodio()
                voto = v; vStim = vE
            }
        } else if (episodioAperto) {

            azzeraEpisodio(); episodioAperto = false
        }

        ultimaFinestraCircolare = saltaProssimoVoto
        if (saltaProssimoVoto) {
            saltaProssimoVoto = false
            if (voto != 0) voto = 0
        }
        ultimaImbardataOk = imbardataOk

        run {
            val snr = snrMotoNetto()
            if (snr.isFinite()) {
                occasioniMoto++
                val sopra = snr >= SIGMA_MINIMI
                if (sopra && !motoSopraPrima) {
                    eventiMoto++

                    if (!episodioAperto) eventiMotoIndipendenti++
                }
                motoSopraPrima = sopra
            } else motoSopraPrima = false
        }

        if (voto != 0) {
            votiTotali++; if (voto > 0) votiConcordi++
            episodi++; if (voto > 0) episodiConcordi++
            correggiVersoProvvisorio()
        }

        val zMoto = zMotoNetto()
        val sTheta = sigmaTheta()
        val pca = assePrincipale()

        val aMedE = if (nAccMondo >= CAMPIONI_MINIMI) sAEst / nAccMondo else Double.NaN
        val aMedN = if (nAccMondo >= CAMPIONI_MINIMI) sANord / nAccMondo else Double.NaN
        val snrTrasl = snrMotoNetto()
        val aMod = if (aMedE.isFinite() && aMedN.isFinite())
                       sqrt(aMedE * aMedE + aMedN * aMedN) else Double.NaN
        val sEffTrasl = if (aMod.isFinite() && snrTrasl.isFinite() && snrTrasl > 0.0)
                            aMod / snrTrasl else Double.NaN
        val dVLong = if (aLongMedia.isFinite() && durataS > 0.0)
                         aLongMedia * durataS else Double.NaN
        val dVPca = if (aMedE.isFinite() && aMedN.isFinite() &&
                        pca[0].isFinite() && pca[1].isFinite() && durataS > 0.0)
                        abs(aMedE * pca[0] + aMedN * pca[1]) * durataS else Double.NaN
        val dVErr = if (sEffTrasl.isFinite() && durataS > 0.0)
                        sEffTrasl * durataS else Double.NaN

        val omegaTotMed = if (haGiro) sOmegaTotAmp / n else Double.NaN
        val aLatAmpMed =
            if (nAcc >= 2 && origine != OrigineMarcia.IGNOTA) sALatAmp / nAcc
            else Double.NaN

        val imbAmpEvento = if (nImbardataEvento > 0) sImbardataAmpEvento / nImbardataEvento else Double.NaN
        val perpAmpEvento = if (nOmegaPerpEvento > 0) sOmegaPerpAmpEvento / nOmegaPerpEvento else Double.NaN
        val totAmpEvento = if (nOmegaTotEvento > 0) sOmegaTotAmpEvento / nOmegaTotEvento else Double.NaN

        val imbFreq = if (haGiro) nImbardataEvento.toDouble() / n else Double.NaN
        val perpFreq = if (haGiro) nOmegaPerpEvento.toDouble() / n else Double.NaN
        val totFreq = if (haGiro) nOmegaTotEvento.toDouble() / n else Double.NaN

        val durataBufferS = (tUltimoBufferMs - tPrimoBufferMs) / 1000.0
        val hzBuffer =
            if (nBufferYaw >= 2 && durataBufferS > 0.0) (nBufferYaw - 1) / durataBufferS
            else 0.0
        val periodZ = periodicitaPasso(bufferYaw, nBufferYaw, hzBuffer)

        val spAlto = PharosForma.spettroAlto(bufferAccH, tempiAccH, nAccH)
        val ritmo = PharosForma.ritmoPasso(bufferAccH, tempiAccH, nAccH)
        val accopp = corrCurva.valore()

        return EsitoSottoFinestra(
            campioniGiro = nGiro, campioniAcc = nAcc, durataS = durataS,
            imbardataMedia = imbMedia, imbardataErr = imbErr,
            imbardataAmp = imbAmp,
            omegaPerpMedia = perpMedia, omegaPerpAmp = perpAmp,
            dThetaRad = dTheta, rettilineita = rettil,
            aLatMedia = aLatMedia, aLatErr = aLatErr,
            aLongMedia = aLongMedia, aLongErr = aLongErr,
            rollioMedio = if (haGiro && origine != OrigineMarcia.IGNOTA) sRollio / n else Double.NaN,
            beccheggioMedio = if (haGiro && origine != OrigineMarcia.IGNOTA) sBeccheggio / n else Double.NaN,
            origineMarcia = origine,
            votoCurva = voto, vStimataMs = vStim,
            assettoCompatibile = assettoOk, imbardataCompatibile = imbardataOk,
            zMotoNetto = zMoto, sigmaThetaRad = sTheta,
            aMediaEst = if (nAccMondo >= CAMPIONI_MINIMI) sAEst / nAccMondo else Double.NaN,
            aMediaNord = if (nAccMondo >= CAMPIONI_MINIMI) sANord / nAccMondo else Double.NaN,
            snrMoto = snrMotoNetto(),
            assePcaEst = pca[0], assePcaNord = pca[1], rapportoPca = pca[2],
            sigmaAsseRad = pca[3], campioniAsse = nAccMondo,
            zTachimetroEpisodio = zTachEpisodio,
            frazioneAssetto = frazioneAssetto(),
            dVLongFinestra = dVLong, dVPcaFinestra = dVPca, dVErrFinestra = dVErr,
            omegaTotMedia = omegaTotMed, aLatAmp = aLatAmpMed,
            imbardataAmpEvento = imbAmpEvento, omegaPerpAmpEvento = perpAmpEvento,
            omegaTotMediaEvento = totAmpEvento,
            imbardataFreqEvento = imbFreq, omegaPerpFreqEvento = perpFreq,
            omegaTotFreqEvento = totFreq, periodicitaZ = periodZ,
            spettroAlto = spAlto, ritmoPasso = ritmo, accoppiamentoCurva = accopp
        )
    }

    private fun erroreDellaMedia(somma: Double, sommaQuadrati: Double, n: Int): Double {
        if (n < 2) return Double.NaN
        val media = somma / n
        val varianza = (sommaQuadrati - n * media * media) / (n - 1)
        if (!varianza.isFinite() || varianza <= 0.0) return 0.0
        return sqrt(varianza / n)
    }

    private fun azzera() {
        inizioMs = 0L; ultimoMs = 0L
        nGiro = 0; sImbardata = 0.0; sImbardata2 = 0.0; sImbardataAmp = 0.0
        sOmegaEst = 0.0; sOmegaNord = 0.0; sOmegaPerpAmp = 0.0
        sOmegaTotAmp = 0.0; sALatAmp = 0.0

        sImbardataAmpEvento = 0.0; nImbardataEvento = 0
        sOmegaPerpAmpEvento = 0.0; nOmegaPerpEvento = 0
        sOmegaTotAmpEvento = 0.0;  nOmegaTotEvento = 0
        nBufferYaw = 0
        nAccH = 0; corrCurva.azzera()
        tPrimoBufferMs = 0L; tUltimoBufferMs = 0L
        sRollio = 0.0; sBeccheggio = 0.0
        nAcc = 0; sALat = 0.0; sALat2 = 0.0; sALong = 0.0; sALong2 = 0.0
        sAEst = 0.0; sAEst2 = 0.0; sANord = 0.0; sANord2 = 0.0
        sAEstNord = 0.0; nAccMondo = 0
        sUx = 0.0; sUy = 0.0; sUz = 0.0; nU = 0
        sAh = 0.0; sAh2 = 0.0; nAh = 0
    }

    fun azzeraTutto() {
        azzera(); votiTotali = 0; votiConcordi = 0

        sZTach = 0.0; nTach = 0; attestazioniTach = 0; episodiUmani = 0
        eventiMotoIndipendenti = 0; attestazioniAllArresto = -1
        sFrazioneAssetto = 0.0; nFrazioneAssetto = 0
        ultimaVImp = Double.NaN; ultimoZTach = Double.NaN
        statoMotoCorrente = StatoMoto.FERMO

        vEst = 0.0; vNord = 0.0; origine = OrigineMarcia.IGNOTA
        marciaAncoraMs = 0L
        episodi = 0; episodiConcordi = 0
        versoProvvisorio = false
        azzeraEpisodio(); episodioAperto = false
        occasioniMoto = 0; eventiMoto = 0; motoSopraPrima = false
        occasioniVibra = 0; eventiVibra = 0
        fermoDaMs = 0L; confermeMoto = 0

        saltaProssimoVoto = false
        verificaGpsN = 0; verificaGpsOk = 0
        verificaAccN = 0; verificaAccOk = 0

        ultimaFinestraCircolare = false
    }

    fun voti(): Int = votiTotali
    fun episodiIndipendenti(): Int = episodi
    fun episodiConcordiCount(): Int = episodiConcordi
    fun votiConcordi(): Int = votiConcordi

    fun verificaGpsVoti(): Int = verificaGpsN
    fun verificaGpsConcordi(): Int = verificaGpsOk

    fun verificaAccVoti(): Int = verificaAccN
    fun verificaAccConcordi(): Int = verificaAccOk

    fun verificaSegnoGps(deltaRottaGradi: Double, aLatMedia: Double,
                         aLatErr: Double, rotazionePossibileRad: Double,
                         origineDiVHat: OrigineMarcia,
                         intervalloDeltaS: Double, durataFinestraS: Double) {

        if (origineDiVHat == OrigineMarcia.IGNOTA) return

        if (ultimaFinestraCircolare) return
        if (!deltaRottaGradi.isFinite() || !aLatMedia.isFinite()) return

        if (!(aLatErr > 0.0) || abs(aLatMedia) <= SIGMA_MINIMI * aLatErr) return
        if (abs(deltaRottaGradi) < ROTAZIONE_MINIMA_VERIFICA_GRADI) return

        if (!rotazionePossibileRad.isFinite()) return
        if (rotazionePossibileRad >= Math.PI / 2.0) return

        if (!intervalloDeltaS.isFinite() || !durataFinestraS.isFinite()) return
        if (intervalloDeltaS < 0.0 || intervalloDeltaS > durataFinestraS) return
        val concorde = (aLatMedia > 0.0) != (deltaRottaGradi > 0.0)
        if (origineDiVHat == OrigineMarcia.GPS) {
            verificaGpsN++; if (concorde) verificaGpsOk++
        } else {
            verificaAccN++; if (concorde) verificaAccOk++
        }
    }

    fun probabilitaCaso(): Double {
        if (votiTotali <= 0) return 1.0
        var somma = 0.0
        for (k in votiConcordi..votiTotali) somma += binomiale(votiTotali, k)
        return somma / Math.pow(2.0, votiTotali.toDouble())
    }

    private fun binomiale(n: Int, k: Int): Double {
        var r = 1.0
        for (i in 1..k) r = r * (n - k + i) / i
        return r
    }

    fun curvaConfermaVeicolo(): Boolean =
        votiTotali >= VOTI_MINIMI && probabilitaCaso() <= P_MASSIMA

    fun valutaViaggio(
        vGpsMs: Double,
        gpsAffidabile: Boolean,
        rapportoVibrazione: Double,
        ultima: EsitoSottoFinestra?,
        ora: Long
    ): StatoViaggio {

        val gpsParla = gpsAffidabile && vGpsMs >= 0.0
        val gpsDiceFermo = gpsParla && vGpsMs < V_FERMO_MS
        val gpsDiceMoto = gpsParla && vGpsMs >= V_FERMO_MS

        val vibrParla = rapportoVibrazione >= 0.0
        val vibrDiceFermo = vibrParla && rapportoVibrazione < VIBRAZIONE_DA_FERMO

        val accContraddiceFermata = ultima != null &&
            ultima.aLongErr.isFinite() && ultima.aLongErr > 0.0 &&
            abs(ultima.aLongMedia) > SIGMA_MINIMI * ultima.aLongErr

        if (gpsDiceMoto) { fermoDaMs = 0L; confermeMoto++; return StatoViaggio.IN_CORSO }

        val vibrazioneAcconsente =
            vibrDiceFermo || (!vibrParla && gpsDiceFermo)
        val tuttiTacciono = (gpsDiceFermo || !gpsParla) &&
                            vibrazioneAcconsente && !accContraddiceFermata
        if (tuttiTacciono) {

            val attesa = if (gpsDiceFermo) ATTESA_ARRIVO_GPS_MS else ATTESA_ARRIVO_CIECO_MS
            confermeMoto = 0
            if (fermoDaMs == 0L) { fermoDaMs = ora; return StatoViaggio.NON_SO }
            return if (ora - fermoDaMs >= attesa) StatoViaggio.FINITO else StatoViaggio.NON_SO
        }

        fermoDaMs = 0L

        return if (vibrParla && !vibrDiceFermo) StatoViaggio.IN_CORSO else StatoViaggio.NON_SO
    }

    fun indiceVeicolo(
        rapportoVibrazione: Double
    ): IndiceVeicolo {
        val t = ArrayList<Testimone>(2)

        if (episodi >= 1) {
            val p = codaBinomiale(episodi, episodiConcordi)
            val zSegno = limita(zDaCoda(p))

            if (zSegno > 0.0) {
                t.add(Testimone("segno", zSegno, true,
                    "$episodiConcordi/$episodi episodi",
                    peso = Math.sqrt(episodi.toDouble()), soloPositivo = true))
            } else {
                t.add(Testimone("segno", 0.0, false,
                    "$episodiConcordi/$episodi episodi: nessuna evidenza di veicolo",
                    peso = 0.0, soloPositivo = true))
            }
        } else t.add(Testimone("segno", 0.0, false, "nessun episodio di curva", peso = 0.0))

        if (nTach >= 1) {
            val zTach = limita(sZTach / Math.sqrt(nTach.toDouble()))
            val nota = "$nTach episodi · %.1f m/s ultima · %d attestazioni · %d da pedone"
                .format(ultimaVImp, attestazioniTach, episodiUmani)
            if (zTach > 0.0) t.add(Testimone("tachimetro", zTach, true, nota,
                peso = Math.sqrt(nTach.toDouble()), soloPositivo = true))
            else t.add(Testimone("tachimetro", 0.0, false,
                "$nota: nessuna evidenza di velocita' da veicolo",
                peso = 0.0, soloPositivo = true))
        } else t.add(Testimone("tachimetro", 0.0, false,
            "nessun episodio con velocita' misurabile", peso = 0.0, soloPositivo = true))

        if (rapportoVibrazione >= 0.0) {
            occasioniVibra++
            if (rapportoVibrazione > VIBRAZIONE_DA_FERMO && ultimaImbardataOk) eventiVibra++
        }

        val p0Moto = Math.exp(-(SIGMA_MINIMI * SIGMA_MINIMI) / 2.0)
        if (eventiMoto >= 1 && occasioniMoto >= 1) {
            val pm = codaBinomialeP(occasioniMoto, eventiMoto, p0Moto)
            val zMoto = limita(zDaCoda(pm))
            if (zMoto > 0.0) t.add(Testimone("motoNetto", zMoto, true,
                "$eventiMoto eventi su $occasioniMoto occasioni (atteso ${"%.1f".format(occasioniMoto * p0Moto)})",
                peso = Math.sqrt(eventiMoto.toDouble()), soloPositivo = true))
            else t.add(Testimone("motoNetto", 0.0, false,
                "$eventiMoto eventi su $occasioniMoto: nel range del caso",
                peso = 0.0, soloPositivo = true))
        } else t.add(Testimone("motoNetto", 0.0, false,
            "nessun evento di moto ($occasioniMoto occasioni)",
            peso = 0.0, soloPositivo = true))

        t.add(Testimone("vibrazione", 0.0, false,
            "$eventiVibra su $occasioniVibra occasioni — MISURA, non ancora voto",
            peso = 0.0, soloPositivo = true))

        val attivi = ArrayList<Testimone>(4)
        for (e in t) if (e.disponibile && e.peso > 0.0) {

            if (e.soloPositivo && e.z < 0.0) continue
            attivi.add(e)
        }
        val fTach = if (nFrazioneAssetto > 0) sFrazioneAssetto / nFrazioneAssetto else 0.0
        val fMoto = frazioneAssettoMoto()
        var num = 0.0; var den = 0.0
        for (i in attivi.indices) {
            val a = attivi[i]
            num += a.peso * a.z
            for (j in attivi.indices) {
                val b = attivi[j]
                val rho = if (i == j) 1.0 else correlazione(a.nome, b.nome, fTach, fMoto)
                den += a.peso * b.peso * rho
            }
        }
        val m = attivi.size
        val pesoTot = if (den > 0.0) Math.sqrt(den) else 0.0
        val z = if (pesoTot > 0.0) num / pesoTot else 0.0

        val quiete = rapportoVibrazione >= 0.0 && rapportoVibrazione <= VIBRAZIONE_DA_FERMO

        val noto = pesoTot >= PESO_MINIMO

        var attestazioni = attestazioniTach
        for (e in attivi) when (e.nome) {
            "tachimetro" -> if (attestazioniTach == 0) attestazioni++

            "motoNetto" -> if (eventiMotoIndipendenti >= 1) attestazioni++
            else -> attestazioni++
        }

        val stato = aggiornaStatoMoto(z, noto, attestazioni, quiete)
        return IndiceVeicolo(z, m, t, noto, pesoTot, quiete,
            stato = stato, attestazioni = attestazioni,
            vImplicataMs = ultimaVImp, zTachimetro = ultimoZTach,
            episodiTachimetro = nTach, episodiDaPedone = episodiUmani,
            rhoAssetto = if (fTach > 0.0 && fMoto > 0.0) Math.sqrt(fTach * fMoto) else 0.0)
    }

    private fun correlazione(a: String, b: String, fTach: Double, fMoto: Double): Double {
        val coppia = setOf(a, b)

        if (coppia == setOf("segno", "tachimetro")) return 1.0
        if (coppia == setOf("tachimetro", "motoNetto") ||
            coppia == setOf("segno", "motoNetto")) {
            val r = Math.sqrt(Math.max(0.0, fTach) * Math.max(0.0, fMoto))
            return r.coerceIn(0.0, 1.0)
        }

        return 0.0
    }

    private fun frazioneAssettoMoto(): Double {
        if (nAccMondo < CAMPIONI_MINIMI) return 0.0
        val n = nAccMondo.toDouble()
        val mEst = sAEst / n; val mNord = sANord / n
        val vEstV = (sAEst2 - n * mEst * mEst) / (n - 1)
        val vNordV = (sANord2 - n * mNord * mNord) / (n - 1)
        val sigmaA = Math.sqrt(Math.max(0.0, (vEstV + vNordV) / 2.0))
        val st = sigmaTheta()
        if (!st.isFinite()) return 0.0
        val sStat = sigmaA / Math.sqrt(n)
        val sAss = G_MS2 * st
        val tot = sStat * sStat + sAss * sAss
        return if (tot > 0.0) (sAss * sAss / tot).coerceIn(0.0, 1.0) else 0.0
    }

    private fun aggiornaStatoMoto(z: Double, noto: Boolean,
                                  attestazioni: Int, quiete: Boolean): StatoMoto {
        val conferma = noto && z >= SOGLIA_Z && attestazioni >= 2
        val qualcosa = attestazioni >= 1 && z > 0.0

        val evidenzaNuova = attestazioni > attestazioniAllArresto

        statoMotoCorrente = when {

            quiete && (statoMotoCorrente == StatoMoto.MOTO_CONFIDENTE ||
                       statoMotoCorrente == StatoMoto.EVIDENZA_DI_MOTO) -> {

                attestazioniAllArresto = attestazioni
                StatoMoto.ARRESTO_PROBABILE
            }
            quiete && statoMotoCorrente == StatoMoto.ARRESTO_PROBABILE ->
                StatoMoto.ARRESTO_PROBABILE
            quiete -> StatoMoto.FERMO

            statoMotoCorrente == StatoMoto.ARRESTO_PROBABILE ->
                if (conferma && evidenzaNuova) StatoMoto.MOTO_CONFIDENTE
                else StatoMoto.ARRESTO_PROBABILE
            conferma -> StatoMoto.MOTO_CONFIDENTE
            qualcosa -> StatoMoto.EVIDENZA_DI_MOTO

            statoMotoCorrente == StatoMoto.MOTO_CONFIDENTE ||
            statoMotoCorrente == StatoMoto.EVIDENZA_DI_MOTO ||
            statoMotoCorrente == StatoMoto.ARRESTO_PROBABILE -> statoMotoCorrente
            else -> StatoMoto.FERMO
        }
        return statoMotoCorrente
    }

    private fun chiudiEpisodio(): kotlin.Pair<Int, Double> {
        var voto = 0; var vStim = Double.NaN
        if (nGiroEp >= 2 && nAccEp >= 2) {
            val imbMediaEp = sImbardataEp / nGiroEp
            val imbErrEp = erroreDellaMedia(sImbardataEp, sImbardataEp2, nGiroEp)
            val aLatMediaEp = sALatEp / nAccEp
            val aLatErrEp = erroreDellaMedia(sALatEp, sALatEp2, nAccEp)
            val latOk = aLatErrEp > 0.0 && abs(aLatMediaEp) > SIGMA_MINIMI * aLatErrEp
            val imbOk = imbErrEp > 0.0 && abs(imbMediaEp) > SIGMA_MINIMI * imbErrEp &&
                        abs(imbMediaEp) > ROTAZIONE_MINIMA_VEICOLO
            if (latOk && imbOk) {
                voto = if ((aLatMediaEp > 0.0) == (imbMediaEp > 0.0)) 1 else -1
                val v = abs(aLatMediaEp) / abs(imbMediaEp)
                vStim = v

                if (v > V_MAX_STRADA_MS) voto = 0
                misuraTachimetro(v, voto, aLatMediaEp, aLatErrEp, imbMediaEp, imbErrEp)
            }
        }
        azzeraEpisodio()
        episodioAperto = false
        return kotlin.Pair(voto, vStim)
    }

    private fun misuraTachimetro(v: Double, voto: Int,
                                 aLat: Double, aLatErr: Double,
                                 omega: Double, omegaErr: Double) {

        if (voto <= 0) return
        if (abs(omega) > OMEGA_VEICOLO_MAX_RAD_S) return
        if (!v.isFinite() || v > V_MAX_STRADA_MS) return
        if (nStatEp < 1) return

        val sTheta = Math.sqrt(sSTheta2Ep / nStatEp)
        val sAsse = Math.sqrt(sSAsse2Ep / nStatEp)
        val sAssetto = G_MS2 * sTheta
        val aLongMedio = if (nAccEp >= 2) abs(sALongEp / nAccEp) else 0.0
        val sDaAsse = if (sAsse.isFinite()) aLongMedio * sAsse else 0.0

        val varStat = aLatErr * aLatErr
        val varAssetto = sAssetto * sAssetto
        val varAsse = sDaAsse * sDaAsse
        val varA = varStat + varAssetto + varAsse
        if (varA <= 0.0) return
        val sigmaA = Math.sqrt(varA)

        val relA = sigmaA / abs(aLat)
        val relW = if (abs(omega) > 0.0) omegaErr / abs(omega) else return
        val sigmaV = v * Math.sqrt(relA * relA + relW * relW)
        if (!sigmaV.isFinite() || sigmaV <= 0.0) return

        val z = limita((v - V_UMANO_MAX_MS) / sigmaV)
        zTachEpisodio = z
        sZTach += z; nTach++
        if (z >= SIGMA_MINIMI) attestazioniTach++
        if (z <= -SIGMA_MINIMI) episodiUmani++
        ultimaVImp = v; ultimoZTach = z

        sFrazioneAssetto += varAssetto / varA; nFrazioneAssetto++
    }

    private fun azzeraEpisodio() {
        nGiroEp = 0; sImbardataEp = 0.0; sImbardataEp2 = 0.0
        nAccEp = 0; sALatEp = 0.0; sALatEp2 = 0.0
        sALongEp = 0.0; sALongEp2 = 0.0
        sSTheta2Ep = 0.0; sSAsse2Ep = 0.0; nStatEp = 0
        segnoOmegaEp = 0
    }

    private fun correggiVersoProvvisorio() {
        if (!versoProvvisorio) return
        if (origine == OrigineMarcia.IGNOTA) return
        val discordi = episodi - episodiConcordi
        if (discordi <= episodiConcordi) return
        val z = zDaCoda(codaBinomiale(episodi, discordi))
        if (!z.isFinite() || z < SIGMA_MINIMI) return
        vEst = -vEst; vNord = -vNord
        versoProvvisorio = false

        episodi = 0; episodiConcordi = 0
    }

    private fun codaBinomialeP(n: Int, k: Int, p: Double): Double {
        if (n <= 0 || k <= 0) return 1.0
        if (k > n) return 1e-12
        val q = 1.0 - p
        if (p <= 0.0 || q <= 0.0) return 1.0

        var logT = 0.0
        for (i in 1..k) logT += Math.log((n - i + 1).toDouble()) - Math.log(i.toDouble())
        logT += k * Math.log(p) + (n - k) * Math.log(q)
        var t = Math.exp(logT)
        var somma = t
        var i = k
        while (i < n) {

            t *= (n - i).toDouble() / (i + 1).toDouble() * (p / q)
            if (!t.isFinite()) break
            somma += t
            if (t < somma * 1e-15) break
            i++
        }
        return somma.coerceIn(1e-12, 1.0 - 1e-12)
    }

    private fun codaBinomiale(n: Int, k: Int): Double {
        if (n <= 0) return 1.0
        var somma = 0.0
        for (i in k..n) somma += coefficiente(n, i)
        return (somma / Math.pow(2.0, n.toDouble())).coerceIn(1e-12, 1.0 - 1e-12)
    }

    private fun coefficiente(n: Int, k: Int): Double {
        var r = 1.0
        for (i in 1..k) r = r * (n - k + i) / i
        return r
    }

    private fun zMotoNetto(): Double {
        if (nAccMondo < CAMPIONI_MINIMI) return Double.NaN
        val n = nAccMondo.toDouble()
        val mEst = sAEst / n; val mNord = sANord / n
        val r = Math.sqrt(mEst * mEst + mNord * mNord)
        val vEstV = (sAEst2 - n * mEst * mEst) / (n - 1)
        val vNordV = (sANord2 - n * mNord * mNord) / (n - 1)
        val sigmaA = Math.sqrt(Math.max(0.0, (vEstV + vNordV) / 2.0))
        val st = sigmaTheta()
        if (!st.isFinite()) return Double.NaN
        val sStat = sigmaA / Math.sqrt(n)
        val sAss = G_MS2 * st
        var sEff = Math.sqrt(sStat * sStat + sAss * sAss)

        if (rifQuieteAcc > 0.0 && sEff < rifQuieteAcc) sEff = rifQuieteAcc
        if (sEff <= 0.0) return Double.NaN

        if (r / sEff < SNR_MINIMO) return Double.NaN
        val p = Math.exp(-(r * r) / (2.0 * sEff * sEff)).coerceIn(1e-12, 1.0 - 1e-12)
        val z = zDaCoda(p)

        return if (z > 0.0) z else Double.NaN
    }

    private fun frazioneAssetto(): Double {
        if (nAccMondo < CAMPIONI_MINIMI) return Double.NaN
        val n = nAccMondo.toDouble()
        val mEst = sAEst / n; val mNord = sANord / n
        val vE = (sAEst2 - n * mEst * mEst) / (n - 1)
        val vN = (sANord2 - n * mNord * mNord) / (n - 1)
        val sigmaA = Math.sqrt(Math.max(0.0, (vE + vN) / 2.0))
        val st = sigmaTheta()
        if (!st.isFinite()) return Double.NaN
        val sStat = sigmaA / Math.sqrt(n)
        val sAss = G_MS2 * st
        val tot = sStat * sStat + sAss * sAss
        return if (tot > 0.0) (sAss * sAss / tot).coerceIn(0.0, 1.0) else Double.NaN
    }

    private fun snrMotoNetto(): Double {
        if (nAccMondo < CAMPIONI_MINIMI) return Double.NaN
        val n = nAccMondo.toDouble()
        val mEst = sAEst / n; val mNord = sANord / n
        val r = Math.sqrt(mEst * mEst + mNord * mNord)
        val vEstV = (sAEst2 - n * mEst * mEst) / (n - 1)
        val vNordV = (sANord2 - n * mNord * mNord) / (n - 1)
        val sigmaA = Math.sqrt(Math.max(0.0, (vEstV + vNordV) / 2.0))
        val st = sigmaTheta()
        if (!st.isFinite()) return Double.NaN
        val sStat = sigmaA / Math.sqrt(n)
        val sAss = G_MS2 * st
        var sEff = Math.sqrt(sStat * sStat + sAss * sAss)

        if (rifQuieteAcc > 0.0 && sEff < rifQuieteAcc) sEff = rifQuieteAcc
        return if (sEff > 0.0) r / sEff else Double.NaN
    }

    private fun assePrincipale(): DoubleArray {
        val nan = doubleArrayOf(Double.NaN, Double.NaN, Double.NaN, Double.NaN)
        if (nAccMondo < CAMPIONI_MINIMI) return nan
        val n = nAccMondo.toDouble()
        val mEst = sAEst / n; val mNord = sANord / n

        val cxx = (sAEst2 - n * mEst * mEst) / (n - 1)
        val cyy = (sANord2 - n * mNord * mNord) / (n - 1)
        val cxy = (sAEstNord - n * mEst * mNord) / (n - 1)
        if (!cxx.isFinite() || !cyy.isFinite() || !cxy.isFinite()) return nan
        if (cxx <= 0.0 && cyy <= 0.0) return nan

        val tr = cxx + cyy
        val disc = sqrt(Math.max(0.0, (cxx - cyy) * (cxx - cyy) + 4.0 * cxy * cxy))
        val l1 = (tr + disc) / 2.0
        val l2 = (tr - disc) / 2.0
        if (!l1.isFinite() || l1 <= 0.0) return nan

        var eEst: Double; var eNord: Double
        if (abs(cxy) > 1e-12) { eEst = l1 - cyy; eNord = cxy }
        else if (cxx >= cyy)  { eEst = 1.0;      eNord = 0.0 }
        else                  { eEst = 0.0;      eNord = 1.0 }
        val norma = sqrt(eEst * eEst + eNord * eNord)
        if (!(norma > 0.0) || !norma.isFinite()) return nan
        eEst /= norma; eNord /= norma
        val rapporto = if (l2 > 0.0) l1 / l2 else Double.POSITIVE_INFINITY

        val d = l1 - l2
        val sigmaAsse = if (d > 0.0) sqrt(l1 * l2 / (n * d * d))
                        else Double.POSITIVE_INFINITY
        return doubleArrayOf(eEst, eNord, rapporto, sigmaAsse)
    }

    private fun zDaCoda(p: Double): Double {

        if (!p.isFinite() || p >= 1.0) return 0.0
        if (p <= 0.0) return EVIDENZA_MAX
        val obiettivo = 1.0 - p
        var lo = -8.0; var hi = 8.0
        repeat(60) {
            val mid = (lo + hi) / 2.0
            if (normaleCumulata(mid) < obiettivo) lo = mid else hi = mid
        }
        return (lo + hi) / 2.0
    }

    private fun normaleCumulata(x: Double): Double =
        0.5 * (1.0 + erf(x / Math.sqrt(2.0)))

    private fun erf(x: Double): Double {
        val segno = if (x < 0) -1.0 else 1.0
        val a = Math.abs(x)
        val t = 1.0 / (1.0 + 0.3275911 * a)
        val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t
                - 0.284496736) * t + 0.254829592) * t * Math.exp(-a * a)
        return segno * y
    }

    fun valutaLimiti(sf: EsitoSottoFinestra?, hz: Double,
                     rapportoVibrazione: Double): Pair<EsitoLimiti, String> {
        if (hz > 0.0 && hz < HZ_MINIMO) return Pair(EsitoLimiti.NON_GIUDICABILE,
            "campionamento %.0f Hz sotto Nyquist".format(hz))
        if (sf == null) return Pair(EsitoLimiti.NON_GIUDICABILE, "nessuna sotto-finestra")

        if (rapportoVibrazione in 0.0..VIBRAZIONE_DA_FERMO)
            return Pair(EsitoLimiti.ESCLUSO,
                "vibrazione al fondo di quiete (%.2f)".format(rapportoVibrazione))

        val sDTheta = sf.imbardataErr * sf.durataS
        if (sDTheta.isFinite() &&
            sf.dThetaRad > DTHETA_MAX_RAD + SIGMA_MINIMI * sDTheta)
            return Pair(EsitoLimiti.ESCLUSO,
                "assetto cambiato di %.0f gradi".format(Math.toDegrees(sf.dThetaRad)))

        if (sf.imbardataErr.isFinite() &&
            sf.imbardataAmp > OMEGA_VEICOLO_MAX_RAD_S + SIGMA_MINIMI * sf.imbardataErr)
            return Pair(EsitoLimiti.ESCLUSO,
                "imbardata %.2f rad/s oltre il tetto".format(sf.imbardataAmp))

        if (sf.vStimataMs.isFinite() && sf.vStimataMs > V_MAX_STRADA_MS)
            return Pair(EsitoLimiti.ESCLUSO,
                "velocita' implicata %.0f m/s".format(sf.vStimataMs))

        return Pair(EsitoLimiti.POSSIBILE, "")
    }

    private fun limita(v: Double): Double =
        if (!v.isFinite()) 0.0 else v.coerceIn(-EVIDENZA_MAX, EVIDENZA_MAX)

    fun fermoDa(ora: Long): Long = if (fermoDaMs == 0L) 0L else ora - fermoDaMs
}

object RotazioneLenta {

    const val FS_ROTAZIONE = 20.0

    fun rho(campioni: DoubleArray, nValidi: Int, hz: Double): Double {
        if (nValidi < 20 || !(hz > 0.0)) return Double.NaN
        val blocco = maxOf(1, Math.round(hz / FS_ROTAZIONE).toInt())
        val m = nValidi / blocco
        if (m < 30) return Double.NaN
        val fe = hz / blocco
        val x = DoubleArray(m) { i -> var s = 0.0; for (j in 0 until blocco) s += campioni[i * blocco + j]; s / blocco }
        val media = x.average()
        for (i in 0 until m) x[i] -= media
        var den = 0.0; for (v in x) den += v * v
        if (den <= 0.0) return Double.NaN
        val lagMin = maxOf(1, Math.ceil(0.4 * fe).toInt())
        val lagMax = minOf(m - 1, Math.floor(0.7 * fe).toInt())
        if (lagMin > lagMax) return Double.NaN
        var picco = 0.0
        for (lag in lagMin..lagMax) {
            var num = 0.0
            for (i in 0 until m - lag) num += x[i] * x[i + lag]
            val c = num / den
            if (c > picco) picco = c
        }
        return picco
    }
}

object DiagnosticaRotta {

    fun srotola(precedente: Double, gradi: Double): Double {
        if (!precedente.isFinite() || !gradi.isFinite()) return Double.NaN
        var d = gradi - precedente
        if (d > 180.0) d -= 360.0
        if (d <= -180.0) d += 360.0
        return d
    }

    fun passoIntegrale(omegaPrec: Double, omega: Double, dtS: Double): Double =
        0.5 * (omegaPrec + omega) * dtS

    fun sigmaCampione(sEst: Double, sNord: Double,
                      sEst2: Double, sNord2: Double, n: Int): Double {
        if (n < 2) return -1.0
        val mEst = sEst / n
        val mNord = sNord / n
        val vEst = (sEst2 / n - mEst * mEst).coerceAtLeast(0.0)
        val vNord = (sNord2 / n - mNord * mNord).coerceAtLeast(0.0)
        return sqrt(vEst + vNord)
    }

    fun rumoreAtteso(sigmaCampione: Double, n: Int): Double {
        if (sigmaCampione <= 0.0 || n < 2) return -1.0
        return 0.8862269 * sigmaCampione / sqrt(n.toDouble())
    }
}
