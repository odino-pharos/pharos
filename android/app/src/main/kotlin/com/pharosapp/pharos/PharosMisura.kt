package com.pharosapp.pharos

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import com.pharosapp.pharos.logic.AnalisiVettoriale
import com.pharosapp.pharos.motore30.ConfermaSpostamento
import com.pharosapp.pharos.motore30.PharosFaseA
import java.io.File
import com.pharosapp.pharos.logic.DiagnosticaRotta
import com.pharosapp.pharos.logic.EsitoSottoFinestra
import com.pharosapp.pharos.logic.IndiceVeicolo
import com.pharosapp.pharos.logic.EsitoLimiti
import com.pharosapp.pharos.logic.OrigineMarcia
import com.pharosapp.pharos.logic.StatoViaggio
import com.pharosapp.pharos.logic.MotoreDecisione
import com.pharosapp.pharos.logic.Decisione
import com.pharosapp.pharos.logic.StatoGuida
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt

object PharosMisura : SensorEventListener {

    private const val CAMPIONI_FINESTRA = 60

    private const val RIGA_OGNI_MS = 20_000L

    private const val MAX_CURVE_PER_RIGA = 20

    private var sensorMgr: SensorManager? = null
    private var attiva = false

    @Volatile private var accPrincipaleTipo = Sensor.TYPE_LINEAR_ACCELERATION

    private var appCtx: Context? = null

    private const val PREF_QUIETE = "pharos.rifQuiete"

    private var quieteSalvata = -1.0

    private const val PREF_AM_QUIETE = "pharos.aMediaQuiete"

    private const val MARGINE_QUIETE_MOTO = 2.5
    private const val PREF_AM_MOTO   = "pharos.aMediaMoto"

    @Volatile var rifAMediaQuiete = -1.0
        private set

    @Volatile var rifAMediaMoto = -1.0
        private set
    private var amQuieteSalvata = -1.0
    private var amMotoSalvata = -1.0

    @Volatile var guidaCertaGps = false

    private val richiedenti = HashSet<String>()

    private val moduli = ArrayList<Double>(CAMPIONI_FINESTRA)
    private var primoCampioneMs = 0L
    private var ultimoCampioneMs = 0L
    private var nCampioni = 0
    private var ultimaRigaMs = 0L

    private var grezzoPrimoMs = 0L
    private var grezzoUltimoMs = 0L
    private var grezzoN = 0
    private var grezzoSDt = 0.0; private var grezzoSDt2 = 0.0
    private var grezzoSMod = 0.0; private var grezzoSMod2 = 0.0

    @Volatile private var grezzoScartoG = Double.NaN
    @Volatile private var grezzoScartoMs = 0L

    private var aVert = 0.0
    private var aOriz = 0.0
    private var omega = 0.0
    private var omegaPicco = 0.0
    private var rotMatrice: FloatArray? = null
    private var orientamentoNoto = false

    private var orientamentoMs = 0L

    private val ORIENTAMENTO_MAX_ETA_MS = 1_000L
    private fun scadiOrientamento(t: Long) {

        val maxEta = ORIENTAMENTO_MAX_ETA_MS + (if (sensoriSveglia) minOf(latenzaMs, LATENZA_SVEGLIA_US / 1000L) else 0L)
        if (orientamentoNoto && t - orientamentoMs > maxEta) orientamentoNoto = false
    }

    private var sommaSeno = 0.0
    private var sommaCoseno = 0.0
    private var nDirezioni = 0
    private var ultimaDirezione = Double.NaN

    @Volatile private var rottaGpsInterna = -1.0

    var rottaGpsGradi: Double
        get() = rottaGpsInterna
        set(valore) { rottaGpsInterna = valore; annotaRottaGps(valore) }

    @Volatile var gpsBuonoPerAncora = false

    @Volatile private var passiAttivi = false
    private val tempiPassi = ArrayDeque<Long>()
    @Volatile private var ultimaOsservaMs = -1L

    private const val OMEGA_VEICOLO_MAX_RAD_S = 2.0

    private const val ROTAZIONE_MINIMA_VEICOLO = 0.010

    const val GIUDIZIO_NON_GIUDICABILE = -1
    const val GIUDIZIO_NO = 0
    const val GIUDIZIO_SI = 1

    @Volatile var giudizioVeicolo = GIUDIZIO_NON_GIUDICABILE
        private set

    val veicoloPossibile: Boolean get() = giudizioVeicolo == GIUDIZIO_SI

    const val MOTO_IGNOTO = -1
    const val MOTO_FERMO = 0
    const val MOTO_MOVIMENTO = 1

    @Volatile var vmi = -1.0
        private set

    @Volatile var statoMoto = MOTO_IGNOTO
        private set

    @Volatile var statoMotoDaMs = 0L
        private set

    private var vmiConteggio = 0
    private var vmiVuole = MOTO_IGNOTO
    private var quieteMaiImparataDetto = false

    private const val VMI_MOVIMENTO = 1.0

    private const val VMI_FERMO = 0.5

    private fun chiudiFirmaTrasporto(fermoVerificato: Boolean, finestraUtile: Boolean) {
        aMedia = if (nVettore > 0 && orientamentoNoto)
            sqrt((sommaEst / nVettore) * (sommaEst / nVettore) +
                 (sommaNord / nVettore) * (sommaNord / nVettore))
        else -1.0

        val nV = nVettore
        diagSigmaCampione = DiagnosticaRotta.sigmaCampione(
            sommaEst, sommaNord, sommaEst2, sommaNord2, nV)
        diagRumoreAtteso = DiagnosticaRotta.rumoreAtteso(diagSigmaCampione, nV)
        diagCampioniFirma = nV
        sommaEst = 0.0; sommaNord = 0.0; nVettore = 0
        sommaEst2 = 0.0; sommaNord2 = 0.0
        if (aMedia < 0.0) return

        if (!finestraUtile) return

        if (fermoVerificato) {
            val candidato = if (rifAMediaQuiete < 0.0) aMedia
                             else rifAMediaQuiete * 0.9 + aMedia * 0.1

            val tetto = if (rifAMediaMoto > 0.0) rifAMediaMoto / MARGINE_QUIETE_MOTO
                        else Double.MAX_VALUE

            val scende = rifAMediaQuiete > 0.0 && candidato < rifAMediaQuiete
            if (candidato <= tetto || scende) {
                rifAMediaQuiete = candidato
                salvaFirma()
            }

        }

        if (guidaCertaGps) {
            rifAMediaMoto = if (rifAMediaMoto < 0.0) aMedia
                            else rifAMediaMoto * 0.98 + aMedia * 0.02
            salvaFirma()
        }
    }

    val confineTrasporto: Double
        get() = if (rifAMediaQuiete > 0.0 && rifAMediaMoto > rifAMediaQuiete)
                    sqrt(rifAMediaQuiete * rifAMediaMoto) else -1.0

    private val vettori = AnalisiVettoriale()

    val cammino = com.pharosapp.pharos.logic.RilevatoreCammino()
    @Volatile private var camminoScritto = false

    @Volatile var indiceCorrente: IndiceVeicolo? = null
        private set

    private val motore = MotoreDecisione()
    @Volatile var decisioneCorrente: Decisione? = null

    private var primaEvidenzaMotoMs = 0L

    fun confermaSpostamento() {
        istanteSpostamentoMs = SystemClock.elapsedRealtime()
    }

    private fun spostamentoPertinente(ora: Long): Boolean =
        ConfermaSpostamento.pertinente(
            ora, istanteSpostamentoMs, AnalisiVettoriale.SOTTOFINESTRA_MS)

    private fun gpsUsabileOra(): Boolean {
        if (!gpsBuonoPerAncora) return false
        if (!(velocitaGpsMs >= 0.0)) return false
        if (istanteVGpsMs <= 0L) return false
        return SystemClock.elapsedRealtime() - istanteVGpsMs <= ETA_MASSIMA_SOTTOFINESTRA_MS
    }

    @Volatile var esitoLimiti = EsitoLimiti.NON_GIUDICABILE
        private set

    @Volatile var ultimaDecisioneMs = 0L
        private set
    @Volatile var motivoLimiti = ""
        private set

    @Volatile var ultimaSottoFinestra: EsitoSottoFinestra? = null
        private set

    @Volatile var istanteSottoFinestraMs = 0L
        private set

    private val ETA_MASSIMA_SOTTOFINESTRA_MS =
        AnalisiVettoriale.SOTTOFINESTRA_MS * 3

    @Volatile private var rottaVerificaInizioGradi = -1.0

    @Volatile private var rottaVerificaInizioMs = -1L

    private fun sottoFinestraFresca(): EsitoSottoFinestra? {
        val sf = ultimaSottoFinestra ?: return null
        if (istanteSottoFinestraMs <= 0L) return null
        val eta = SystemClock.elapsedRealtime() - istanteSottoFinestraMs
        return if (eta <= ETA_MASSIMA_SOTTOFINESTRA_MS) sf else null
    }

    @Volatile var sottoFinestreIncompatibili = 0
        private set

    @Volatile var sfChiuse = 0
        private set
    @Volatile var sfConsegnate = 0
        private set

    private fun chiudiSottoFinestraSeScaduta(ora: Long) {

        val gpsInMoto = velocitaGpsMs >= AnalisiVettoriale.V_FERMO_MS

        val rotazioneDaFix = if (thetaAllUltimaRotta.isFinite())
            abs(thetaGiroRad - thetaAllUltimaRotta) else Double.POSITIVE_INFINITY
        val rottaAncoraValida = rotazioneDaFix <= ROTAZIONE_MASSIMA_DA_ANCORA_RAD
        val rotta = if (gpsBuonoPerAncora && gpsInMoto && rottaAncoraValida)
            rottaGpsGradi else -1.0
        if (rotta >= 0.0) {
            val r = Math.toRadians(rotta)
            vettori.ancoraMarcia(Math.sin(r), Math.cos(r), OrigineMarcia.GPS, ora)
        }
        if (!vettori.scaduta(ora)) return
        val esito = vettori.chiudi(ora)

        val rottaOra = if (gpsBuonoPerAncora && gpsInMoto) rottaGpsGradi else -1.0
        val rottaInizio = rottaVerificaInizioGradi
        val fixOraMs = if (rottaOra >= 0.0) rottaPrecedenteMs else -1L
        val fixInizioMs = rottaVerificaInizioMs
        rottaVerificaInizioGradi = rottaOra
        rottaVerificaInizioMs = fixOraMs
        if (esito == null) return
        sfChiuse++
        ultimaSottoFinestra = esito

        val livOra = livello()
        rapportoSottoFinestra =
            if (rifQuiete > 0.0 && livOra >= 0.0) livOra / rifQuiete else -1.0

        val durataOss = if (ultimaOsservaMs in 1L until ora) ora - ultimaOsservaMs else -1L
        val passiFin = if (!passiAttivi || durataOss <= 0L) -1 else synchronized(tempiPassi) {
            tempiPassi.count { it > ultimaOsservaMs && it <= ora }
        }
        ultimaOsservaMs = ora
        val wifiTestimone = try { PharosAmbiente.testimoniaNonVeicolo() } catch (_: Throwable) { false }

        try {
            if (durataOss > 0L && gpsUsabileOra() && spostamentoPertinente(ora) && velocitaGpsMs.isFinite())
                PharosAmbiente.percorso(velocitaGpsMs * durataOss / 1000.0)
        } catch (_: Throwable) { }
        try {
            PharosFaseA.osserva(
                tMs = ora,
                rapportoVibrazione = rapportoSottoFinestra,

                imbardataAmp = esito.imbardataFreqEvento,
                omegaPerpAmp = esito.omegaPerpFreqEvento,
                omegaTotMedia = esito.omegaTotFreqEvento,
                aLatAmp = esito.aLatAmp,
                dThetaRad = esito.dThetaRad,
                gpsPresente = istanteVGpsMs > 0L,
                gpsAffidabile = gpsUsabileOra(),
                velocitaGpsMs = velocitaGpsMs,
                spostamentoCoerente = spostamentoPertinente(ora),

                imbardataAmpMedia = esito.imbardataAmp,

                periodicitaZ = esito.periodicitaZ,

                aLongMedia = esito.aLongMedia,

                spettroAlto = esito.spettroAlto,
                ritmoPasso = esito.ritmoPasso,
                accoppiamentoCurva = esito.accoppiamentoCurva,

                wifiNonVeicolo = wifiTestimone && !DriveService.tragittoAperto,
                passi = if (DriveService.tragittoAperto) -1 else passiFin,
                durataFinestraMs = durataOss,
                cammino = cammino.ultimoEsito?.terna ?: Double.NaN,

                camminoLegge = cammino.camminoDimostrato(ora, 0L, 10_000L) && !DriveService.tragittoAperto &&
                    !(gpsUsabileOra() && velocitaGpsMs > com.pharosapp.pharos.logic.RilevatoreCammino.VELOCITA_CAMMINO_MAX_MS),
                pedalata = cammino.camminoDimostrato(ora, 0L, 60_000L) && gpsUsabileOra() &&
                    velocitaGpsMs > com.pharosapp.pharos.logic.RilevatoreCammino.VELOCITA_CAMMINO_MAX_MS,

                tragittoAperto = DriveService.tragittoAperto
            )
        } catch (t: Throwable) {

        }

        val intervalloDeltaS = if (fixInizioMs >= 0L && fixOraMs >= 0L)
            (fixOraMs - fixInizioMs) / 1000.0 else Double.NaN
        if (rottaInizio >= 0.0 && rottaOra >= 0.0) {
            val delta = DiagnosticaRotta.srotola(rottaInizio, rottaOra)

            val rotazionePossibile = esito.imbardataAmp * esito.durataS
            vettori.verificaSegnoGps(delta, esito.aLatMedia, esito.aLatErr,
                                     rotazionePossibile, esito.origineMarcia,
                                     intervalloDeltaS, esito.durataS)
        }

        istanteSottoFinestraMs = SystemClock.elapsedRealtime()
        sottoFinestreIncompatibili =
            if (esito.compatibileVeicolo) 0 else sottoFinestreIncompatibili + 1

        val rapportoOra = if (rifQuiete > 0.0 && livelloUltimaFinestra >= 0.0)
            livelloUltimaFinestra / rifQuiete else -1.0
        decisioneCorrente = motore.osserva(esito, rapportoOra, velocitaGpsMs,
                                           istanteSottoFinestraMs, gpsUsabileOra())
        sfConsegnate++
        aggiornaCronometroMotore(istanteSottoFinestraMs)

        if (primaEvidenzaMotoMs <= 0L &&
            (decisioneCorrente?.stato != StatoGuida.FERMO || decisioneCorrente?.gpsComanda == true))
            primaEvidenzaMotoMs = istanteSottoFinestraMs
    }

    fun battito() {
        val rapporto = if (rifQuiete > 0.0 && livelloUltimaFinestra >= 0.0)
            livelloUltimaFinestra / rifQuiete else -1.0
        val oraB = SystemClock.elapsedRealtime()
        decisioneCorrente = motore.osserva(null, rapporto, velocitaGpsMs,
                                           oraB, gpsUsabileOra())
        aggiornaCronometroMotore(oraB)
    }

    fun statoViaggio(gpsAffidabile: Boolean): StatoViaggio {
        val rapporto = if (rifQuiete > 0.0 && livelloUltimaFinestra >= 0.0)
            livelloUltimaFinestra / rifQuiete else -1.0

        val ora = SystemClock.elapsedRealtime()

        if (gpsAffidabile) return vettori.valutaViaggio(
            velocitaGpsMs, gpsAffidabile, rapporto, sottoFinestraFresca(), ora)
        return when (motore.statoCorrente()) {
            StatoGuida.TRAGITTO_FINITO -> StatoViaggio.FINITO

            StatoGuida.MOTO_CONFIDENTE, StatoGuida.COMPATIBILE_VEICOLO,
            StatoGuida.EVIDENZA_DI_MOTO -> StatoViaggio.IN_CORSO
            else -> StatoViaggio.NON_SO
        }
    }

    val vettoriConfermanoVeicolo: Boolean get() = vettori.curvaConfermaVeicolo()

    val verificaGpsVoti: Int get() = vettori.verificaGpsVoti()
    val verificaGpsConcordi: Int get() = vettori.verificaGpsConcordi()
    val verificaAccVoti: Int get() = vettori.verificaAccVoti()
    val verificaAccConcordi: Int get() = vettori.verificaAccConcordi()

    val probabilitaCasoVettori: Double get() = vettori.probabilitaCaso()

    private fun aggiornaVmi(livello: Double, hz: Double, ora: Long) {

        val cieca =
            hz < HZ_MINIMO_GIUDIZIO ||
            !orientamentoNoto ||
            rifQuiete < 0.0 ||
            livello < 0.0 ||
            abs(omegaPicco) > OMEGA_VEICOLO_MAX_RAD_S
        if (cieca) {

            if (rifQuiete < 0.0 && !quieteMaiImparataDetto) {
                quieteMaiImparataDetto = true
                PharosLog.write(PharosLog.T_SPEED,
                    "VMI: non giudico ancora — il telefono non ha mai visto la " +
                    "propria quiete. Serve un momento di immobilita' vera per " +
                    "imparare il riferimento (Regola 9).")
            }
            vmi = -1.0

            return
        }
        val rapporto = livello / maxOf(rifQuiete, 1e-9)
        vmi = ((rapporto - 1.0) / (FRENO_ATTIVA - 1.0)).coerceIn(0.0, 1.0)

        val confine = confineTrasporto
        val trasporto = if (confine > 0.0 && aMedia >= 0.0) aMedia >= confine else null

        vettori.rifQuieteAcc = rifAMediaQuiete
        val sf = sottoFinestraFresca()

        val limiti = vettori.valutaLimiti(sf, hz, rapporto)
        esitoLimiti = limiti.first
        motivoLimiti = limiti.second
        val indice = vettori.indiceVeicolo(rapporto)
        indiceCorrente = indice
        vmi = indice.vmi

        val decisione = decisioneCorrente

        val vuole = when {

            decisione?.gpsComanda == true && decisione.bloccaSocial ->
                { ultimaDecisioneMs = SystemClock.elapsedRealtime(); MOTO_MOVIMENTO }
            decisione?.quieteVibrazione == true -> { ultimaDecisioneMs = SystemClock.elapsedRealtime(); MOTO_FERMO }
            esitoLimiti == EsitoLimiti.ESCLUSO -> statoMoto
            esitoLimiti == EsitoLimiti.NON_GIUDICABILE -> statoMoto

            decisione?.bloccaSocial == true -> { ultimaDecisioneMs = SystemClock.elapsedRealtime(); MOTO_MOVIMENTO }

            else                                       -> statoMoto
        }
        if (vuole == statoMoto || vuole == MOTO_IGNOTO) { vmiConteggio = 0; return }
        if (vuole != vmiVuole) { vmiVuole = vuole; vmiConteggio = 0 }
        vmiConteggio++
        if (vmiConteggio < FRENO_FINESTRE) return
        vmiConteggio = 0
        val prima = statoMoto
        statoMoto = vuole
        statoMotoDaMs = ora

        if (vuole == MOTO_MOVIMENTO) {
            val d = decisioneCorrente
            val attesa = if (primaEvidenzaMotoMs > 0L) ora - primaEvidenzaMotoMs else -1L
            PharosLog.write(PharosLog.T_SPEED,
                "A-03 PARTENZA: da prima evidenza a MOVIMENTO = " +
                (if (attesa >= 0L) "${attesa / 1000}s" else "n/d") +
                " · gps=${if (d?.gpsComanda == true) "comanda" else "assente"}" +
                " · indice=${nd(d?.convergenza ?: Double.NaN)}")
            primaEvidenzaMotoMs = 0L
        }
        PharosLog.write(PharosLog.T_SPEED,
            "VMI: ${nomeStato(prima)} → ${nomeStato(vuole)} " +
            "(vmi=${f(vmi)} rapporto=${f(rapporto)} quiete=${f(rifQuiete)} " +
            "aMedia=${f(aMedia)} confine=${f(confine)} " +
            "trasporto=${trasporto?.let { if (it) "si" else "no" } ?: "n/d"} " +
            "wZ=${f(abs(omegaPicco))}rad/s hz=${"%.0f".format(hz)})")
    }

    val veicoloCerto: Boolean
        get() = statoMoto == MOTO_MOVIMENTO && confineTrasporto > 0.0

    fun nomeStato(s: Int): String = when (s) {
        MOTO_FERMO -> "FERMO"
        MOTO_MOVIMENTO -> "MOVIMENTO"
        else -> "ignoto"
    }

    fun daQuantoInStato(stato: Int, ora: Long): Long =
        if (statoMoto != stato || statoMotoDaMs == 0L) -1L else ora - statoMotoDaMs

    val statoGuidaCorrente: StatoGuida?
        get() = decisioneCorrente?.stato

    val motoreDiceVeicolo: Boolean
        get() = decisioneCorrente?.bloccaSocial == true

    fun motoreAffermaViaggio(ora: Long): Boolean {
        val d = decisioneCorrente ?: return false
        if (istanteSottoFinestraMs <= 0L) return false
        if (ora - istanteSottoFinestraMs > ETA_MASSIMA_SOTTOFINESTRA_MS) return false
        return d.veicoloAffermatoOra
    }

    fun daQuantoMotoreDiceVeicolo(ora: Long): Long =
        if (!motoreDiceVeicolo || motoreVeicoloDaMs == 0L) -1L else ora - motoreVeicoloDaMs

    @Volatile private var motoreVeicoloDaMs = 0L

    private fun aggiornaCronometroMotore(ora: Long) {
        if (motoreDiceVeicolo) { if (motoreVeicoloDaMs == 0L) motoreVeicoloDaMs = ora }
        else motoreVeicoloDaMs = 0L
    }

    private const val PRESA_ENTRA_RAD_S = 0.100
    private const val PRESA_ESCE_RAD_S  = 0.040
    private var inMano = false
    private var preseTragitto = 0
    private var finestreInMano = 0

    val preseInManoTragitto: Int get() = preseTragitto

    val finestreInManoTragitto: Int get() = finestreInMano

    fun azzeraPreseInMano() { preseTragitto = 0; finestreInMano = 0; inMano = false }

    private fun aggiornaPreseInMano() {

        if (!inMano && omegaTotPicco > PRESA_ENTRA_RAD_S) {
            inMano = true; preseTragitto++
        } else if (inMano && omegaTotPicco < PRESA_ESCE_RAD_S) {
            inMano = false
        }
        if (inMano) finestreInMano++
    }

    private const val SCRIVI_DIREZIONE = false

    private val SCRIVI_BANDE = !PharosVersione.PLAY

    private var contaBande = 0

    private var omegaTotPicco = 0.0

    private const val ROTAZIONE_CORPO_RAD_S = 2.0
    private const val ROTAZIONE_CORPO_DURATA_MS = 200L
    private var corpoDalMs = -1L

    @Volatile var ultimaRotazioneCorpoMs = -1L

    private var sommaEst = 0.0
    private var sommaNord = 0.0

    private var sommaEst2 = 0.0
    private var sommaNord2 = 0.0
    private var nVettore = 0

    @Volatile var aMedia = -1.0
        private set

    private var sommaOmegaZ = 0.0
    private var sommaOmegaTot = 0.0
    private var nOmega = 0

    private var nGiroFinestra = 0

    private var integraleLong = 0.0

    private var integraleLat = 0.0

    private var tempoIntegrato = 0.0

    private var vGpsInizio = -1.0

    private var ultimoTsNs = 0L

    @Volatile var aLongMs2 = Double.NaN
        private set
    private var aLongMedia = 0.0
    private var aLongPronta = false

    private val campioni = ArrayList<Double>(512)
    private val tempi = ArrayList<Long>(512)

    private val curveOmega = ArrayList<Double>()
    private val curveALat = ArrayList<Double>()
    private val curveVCalcolata = ArrayList<Double>()
    private val curveVGps = ArrayList<Double>()

    @Volatile private var velocitaGpsInterna = -1.0

    @Volatile private var istanteVGpsMs = 0L

    @Volatile private var istanteSpostamentoMs = 0L

    var velocitaGpsMs: Double
        get() = velocitaGpsInterna
        set(valore) {
            velocitaGpsInterna = valore

            if (valore >= 0.0 && valore.isFinite()) istanteVGpsMs = SystemClock.elapsedRealtime()
            if (valore >= 0.0 && valore.isFinite()) {
                if (diagVGpsMin < 0.0 || valore < diagVGpsMin) diagVGpsMin = valore
                diagVGpsSomma += valore; diagVGpsCampioni++
            }
        }

    @Synchronized
    fun nuovoTragitto() {
        vettori.azzeraTutto()
        motore.azzera()
        primaEvidenzaMotoMs = 0L

        esitoLimiti = EsitoLimiti.NON_GIUDICABILE
        motivoLimiti = ""
        ultimaSottoFinestra = null
        istanteSottoFinestraMs = 0L
        sottoFinestreIncompatibili = 0
        sfChiuse = 0; sfConsegnate = 0
        motoreVeicoloDaMs = 0L
        rottaVerificaInizioGradi = -1.0
        rottaVerificaInizioMs = -1L

        ultimaDecisioneMs = 0L
    }

    @Synchronized
    fun avvia(ctx: Context, chi: String) {
        richiedenti.add(chi)

        if (attiva) { if (chi == "Guardiano") sensorMgr?.let { registraMoto(it, true) }; return }
        try {
            val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
            sensorMgr = sm
            val acc = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
                ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val gyr = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

            val rot = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            if (acc == null) return
            accPrincipaleTipo = acc.type

            registraMoto(sm, richiedenti.contains("Guardiano"))

            attiva = true
            appCtx = ctx.applicationContext ?: ctx

            cammino.azzera(); camminoScritto = false
            if (acc.type != Sensor.TYPE_LINEAR_ACCELERATION)
                PharosLog.write(PharosLog.T_SPEED,
                    "CAMMINO: non misurabile su questo telefono (manca l'accelerazione lineare) — " +
                    "la fine del tragitto la decide il tetto dei 15 minuti")

            PharosAmbiente.avvia(ctx)
            passiAttivi = false; synchronized(tempiPassi) { tempiPassi.clear() }; ultimaOsservaMs = -1L
            val permessoPassi = Build.VERSION.SDK_INT < 29 ||
                ctx.checkSelfPermission("android.permission.ACTIVITY_RECOGNITION") ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            val passiSens = if (permessoPassi) sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) else null
            if (passiSens != null) passiAttivi = sm.registerListener(this, passiSens, SensorManager.SENSOR_DELAY_NORMAL)

            val contaSens = if (permessoPassi) sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) else null
            if (contaSens != null) try { sm.registerListener(this, contaSens, SensorManager.SENSOR_DELAY_NORMAL) } catch (_: Throwable) { }
            PharosLog.write(PharosLog.T_SPEED, "PASSI: " + when {
                passiAttivi -> "rilevatore attivo (solo misura ed etichetta di apprendimento)"
                !permessoPassi -> "non contati — manca il permesso Attivita' fisica (facoltativo)"
                else -> "non contati — il telefono non ha il rilevatore"
            })

            try {
                PharosFaseA.init(File((appCtx ?: ctx).filesDir, "faseA"))
            } catch (t: Throwable) {

            }
            azzera()
            caricaQuiete()
            caricaFirma()
            PharosLog.write(PharosLog.T_SPEED,
                "MISURA avviata da $chi — accelerometro=${acc.name}" +
                " giroscopio=${gyr?.name ?: "ASSENTE"}" +
                " orientamento=${rot?.name ?: "ASSENTE"}")
            inventarioSensori(sm)
        } catch (_: Exception) { }
    }

    private var inventarioFatto = false
    private fun inventarioSensori(sm: SensorManager) {
        if (inventarioFatto) return
        inventarioFatto = true
        try {
            val sigMotion = sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
            val stepDet   = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            val accUncal  = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER_UNCALIBRATED)
            PharosLog.write(PharosLog.T_SPEED,
                "INVENTARIO SENSORI · movimentoSignificativo=" +
                (sigMotion?.let { "SI (${it.name}, ${it.power}mA)" } ?: "NO") +
                " · passi=" + (stepDet?.let { "SI (${it.power}mA)" } ?: "NO") +
                " · accNonCalibrato=" + (accUncal?.let { "SI" } ?: "NO"))

            val a = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
                ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val g = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            PharosLog.write(PharosLog.T_SPEED,
                "INVENTARIO CONSUMI · accelerometro=" +
                (a?.let { "${it.power}mA maxHz=${"%.0f".format(if (it.minDelay > 0) 1e6 / it.minDelay else 0.0)}" } ?: "n/d") +
                " · giroscopio=" +
                (g?.let { "${it.power}mA maxHz=${"%.0f".format(if (it.minDelay > 0) 1e6 / it.minDelay else 0.0)}" } ?: "n/d"))
        } catch (_: Throwable) { }
    }

    @Synchronized
    fun ferma(chi: String) {

        try {
            if (chi == "Guardiano") PharosFaseA.fineGuardiano(SystemClock.elapsedRealtime())
            PharosFaseA.salvaOra("stop della misura ($chi)")
        } catch (t: Throwable) {
            PharosLog.write(PharosLog.T_ERR, "FASE A: errore alla chiusura (${t.javaClass.simpleName})")
        }
        if (chi == "Guardiano") torsione.azzera()

        if (chi == "Guardiano") {
            guidaCertaGps = false

            gpsBuonoPerAncora = false
        }
        richiedenti.remove(chi)

        if (chi == "Guardiano" && attiva && richiedenti.isNotEmpty()) sensorMgr?.let { registraMoto(it, false) }
        if (richiedenti.isNotEmpty() || !attiva) return
        try { sensorMgr?.unregisterListener(this) } catch (_: Exception) { }
        registrati.clear()
        attiva = false
        PharosLog.write(PharosLog.T_SPEED, "MISURA fermata (nessuno la sta piu' usando)")
    }

    private const val LATENZA_SVEGLIA_US = 2_000_000

    private const val LATENZA_STANDBY_MAX_US = LATENZA_SVEGLIA_US
    private const val LATENZA_STANDBY_MIN_US = 1_000_000
    private const val PERIODO_GAME_US = 20_000
    private val registrati = ArrayList<Sensor>()
    @Volatile var sensoriSveglia = false
        private set

    @Volatile private var latenzaMs = 0L

    private fun scegli(sm: SensorManager, tipo: Int, sveglia: Boolean): Sensor? {
        val normale = sm.getDefaultSensor(tipo)
        if (!sveglia) return normale
        val w = try { sm.getDefaultSensor(tipo, true) } catch (_: Throwable) { null }
        return if (w != null && w.isWakeUpSensor && w.fifoMaxEventCount > 0) w else normale
    }

    @Synchronized
    private fun registraMoto(sm: SensorManager, sveglia: Boolean) {
        try {
            for (x in registrati) try { sm.unregisterListener(this, x) } catch (_: Throwable) { }
            registrati.clear()
            val tipoAcc = accPrincipaleTipo
            val acc = scegli(sm, tipoAcc, true) ?: return
            val gyr = scegli(sm, Sensor.TYPE_GYROSCOPE, true)
            val rot = scegli(sm, Sensor.TYPE_GAME_ROTATION_VECTOR, true) ?: scegli(sm, Sensor.TYPE_ROTATION_VECTOR, true)

            val grezzo = if (tipoAcc == Sensor.TYPE_LINEAR_ACCELERATION) scegli(sm, Sensor.TYPE_ACCELEROMETER, true) else null
            var nSveglia = 0
            val scelti = listOfNotNull(acc, gyr, rot, grezzo)

            val latStandby: Int = run {
                val eventiS = 1_000_000.0 / PERIODO_GAME_US * scelti.size
                val mem = scelti.filter { it.isWakeUpSensor }.map { if (it.fifoReservedEventCount > 0) it.fifoReservedEventCount else it.fifoMaxEventCount }
                    .minOrNull() ?: 0
                (0.8 * mem / eventiS * 1_000_000).toInt().coerceIn(LATENZA_STANDBY_MIN_US, LATENZA_STANDBY_MAX_US)
            }
            for (x in scelti) {
                val lat = if (!x.isWakeUpSensor) 0 else if (sveglia) LATENZA_SVEGLIA_US else latStandby
                if (x.isWakeUpSensor) nSveglia++
                val ok = try { sm.registerListener(this, x, PERIODO_GAME_US, lat) } catch (_: Throwable) { false }
                if (ok) registrati.add(x)
            }
            sensoriSveglia = nSveglia > 0
            latenzaMs = if (nSveglia == 0) 0L else (if (sveglia) LATENZA_SVEGLIA_US else latStandby) / 1000L
            PharosLog.write(PharosLog.T_SPEED, "SENSORI MOTO: " + (if (sveglia) "tragitto aperto" else if (nSveglia > 0) "stand-by (latenza ${latStandby / 1000} ms)" else "stand-by") +
                " · " + listOfNotNull(acc, gyr, rot, grezzo).joinToString(" · ") {
                    "${it.stringType.substringAfterLast('.')}=${if (it.isWakeUpSensor) "wake-up" else "normale"}(memoria ${it.fifoMaxEventCount})" +
                        (if (it in registrati) "" else " NON REGISTRATO")
                } + (gyr?.let { " · fondo scala giroscopio ${"%.1f".format(it.maximumRange)} rad/s" +

                        (if (it.maximumRange < 16.6f) " (SOTTO i 16,6 rad/s del gesto: gesto d'emergenza NON riconoscibile)" else "") }
                        ?: " · giroscopio ASSENTE: gesto d'emergenza NON disponibile"))

            if (acc !in registrati) PharosRuntime.errore("misura.accelerazioneNonRegistrata",
                RuntimeException("registerListener=false per ${acc.stringType}"))
        } catch (t: Throwable) { PharosRuntime.errore("misura.registraMoto", t) }
    }

    private fun azzera() {

        vettori.azzeraTutto()
        motore.azzera()
        primaEvidenzaMotoMs = 0L

        esitoLimiti = EsitoLimiti.NON_GIUDICABILE
        motivoLimiti = ""
        ultimaSottoFinestra = null
        istanteSottoFinestraMs = 0L
        sottoFinestreIncompatibili = 0
        sfChiuse = 0; sfConsegnate = 0
        motoreVeicoloDaMs = 0L
        rottaVerificaInizioGradi = -1.0
        rottaVerificaInizioMs = -1L
        moduli.clear(); nCampioni = 0
        primoCampioneMs = 0L; ultimoCampioneMs = 0L; ultimaRigaMs = 0L
        curveOmega.clear(); curveALat.clear(); curveVCalcolata.clear(); curveVGps.clear()
        omegaPicco = 0.0
        ultimoTsNs = 0L
        aLongMs2 = Double.NaN; aLongMedia = 0.0; aLongPronta = false
        omegaTotPicco = 0.0; sommaOmegaZ = 0.0; sommaOmegaTot = 0.0; nOmega = 0; nGiroFinestra = 0
        integraleLong = 0.0; integraleLat = 0.0; tempoIntegrato = 0.0
        vGpsInizio = -1.0

        azzeraDiagnostica()
        frenoAttivo = false; frenoConteggio = 0; contaBande = 0

        grezzoPrimoMs = 0L; grezzoUltimoMs = 0L; grezzoN = 0
        grezzoSDt = 0.0; grezzoSDt2 = 0.0; grezzoSMod = 0.0; grezzoSMod2 = 0.0
        grezzoScartoG = Double.NaN; grezzoScartoMs = 0L

        vmi = -1.0; statoMoto = MOTO_IGNOTO; statoMotoDaMs = 0L
        vmiConteggio = 0; vmiVuole = MOTO_IGNOTO; quieteMaiImparataDetto = false

        sommaEst = 0.0; sommaNord = 0.0; nVettore = 0; aMedia = -1.0
        guidaCertaGps = false
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    private val torsione = com.pharosapp.pharos.logic.PharosTorsione.Osservatore()
    private val esecutoreGesti = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun osservaTorsioneGiroscopio(e: SensorEvent, t: Long) {
        if (!richiedenti.contains("Guardiano")) return
        try {
            val ep = torsione.giroscopio(com.pharosapp.pharos.logic.PharosTorsione.Giro(
                t, e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())) ?: return
            val ctx = appCtx ?: return
            val v = if (velocitaGpsMs.isFinite()) velocitaGpsMs * 3.6 else Double.NaN
            esecutoreGesti.execute { try { PharosGesti.registra(ctx, ep, v) } catch (_: Throwable) {} }
        } catch (_: Throwable) {   }
    }

    private fun osservaTorsioneAccelerazione(e: SensorEvent, t: Long) {
        if (!richiedenti.contains("Guardiano")) return
        try {
            torsione.accelerazione(com.pharosapp.pharos.logic.PharosTorsione.Acc(
                t, e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble()))
        } catch (_: Throwable) { }
    }

    override fun onSensorChanged(e: SensorEvent?) {
        if (e == null || !attiva) return

        val t = if (e.timestamp > 0L) e.timestamp / 1_000_000L else SystemClock.elapsedRealtime()

        for (x in e.values) if (!x.isFinite()) {
            campioniScartati++
            if (campioniScartati == 1L || campioniScartati % 10_000L == 0L)
                PharosLog.write(PharosLog.T_SPEED, "SENSORE: campione non numerico scartato (${e.sensor?.name ?: "?"}, totale $campioniScartati)")
            return
        }
        when (e.sensor?.type) {

            Sensor.TYPE_STEP_COUNTER -> {
                val c = appCtx
                if (c != null && e.values.isNotEmpty()) PharosCammino.contatore(c, e.values[0].toLong())
            }
            Sensor.TYPE_STEP_DETECTOR -> {
                synchronized(tempiPassi) {
                    tempiPassi.addLast(t)
                    while (tempiPassi.size > 256) tempiPassi.removeFirst()
                }
            }

            Sensor.TYPE_ACCELEROMETER -> {
                val ax = e.values.getOrNull(0)?.toDouble()
                val ay = e.values.getOrNull(1)?.toDouble()
                val az = e.values.getOrNull(2)?.toDouble()
                if (ax != null && ay != null && az != null &&
                    ax.isFinite() && ay.isFinite() && az.isFinite()) {
                    if (grezzoPrimoMs == 0L) grezzoPrimoMs = t
                    if (grezzoUltimoMs > 0L) {
                        val dt = (t - grezzoUltimoMs) / 1000.0
                        if (dt > 0.0) { grezzoSDt += dt; grezzoSDt2 += dt * dt }
                    }
                    grezzoUltimoMs = t; grezzoN++
                    val mod = Math.sqrt(ax * ax + ay * ay + az * az)
                    grezzoSMod += mod; grezzoSMod2 += mod * mod

                    val g2 = 9.81 * 9.81
                    grezzoScartoG = if (mod * mod > g2) Math.sqrt(mod * mod - g2) else 0.0
                    grezzoScartoMs = t
                }

                if (accPrincipaleTipo == Sensor.TYPE_ACCELEROMETER) ramoAccelerazione(e, t)
            }
            Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                val m = FloatArray(9)
                try {
                    SensorManager.getRotationMatrixFromVector(m, e.values)
                    rotMatrice = m; orientamentoNoto = true; orientamentoMs = t
                } catch (_: Exception) { }
            }
            Sensor.TYPE_GYROSCOPE -> {
                scadiOrientamento(t)

                omega = proiettaSuVerticale(e.values[0], e.values[1], e.values[2])
                if (abs(omega) > abs(omegaPicco)) omegaPicco = omega

                val ox = e.values[0].toDouble(); val oy = e.values[1].toDouble()
                val oz = e.values[2].toDouble()
                val tot = sqrt(ox * ox + oy * oy + oz * oz)
                if (tot > omegaTotPicco) omegaTotPicco = tot
                nGiroFinestra++

                val oraEl = t
                if (tot > ROTAZIONE_CORPO_RAD_S) {
                    if (corpoDalMs < 0L) corpoDalMs = oraEl
                    else if (oraEl - corpoDalMs >= ROTAZIONE_CORPO_DURATA_MS) ultimaRotazioneCorpoMs = oraEl
                } else corpoDalMs = -1L
                osservaTorsioneGiroscopio(e, t)

                if (orientamentoNoto) {

                    integraImbardata(omega,
                        if (e.timestamp > 0L) e.timestamp else t * 1_000_000L)
                    sommaOmegaZ += abs(omega); sommaOmegaTot += tot; nOmega++

                    val m = rotMatrice!!
                    val oEst  = (m[0] * e.values[0] + m[1] * e.values[1] + m[2] * e.values[2]).toDouble()
                    val oNord = (m[3] * e.values[0] + m[4] * e.values[1] + m[5] * e.values[2]).toDouble()
                    vettori.campioneGiroscopio(oEst, oNord, omega, t)

                    vettori.campioneAssetto(m[6].toDouble(), m[7].toDouble(), m[8].toDouble(), scartoGrezzoFresco(t))
                    chiudiSottoFinestraSeScaduta(t)
                }
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> ramoAccelerazione(e, t)
        }
    }

    private fun ramoAccelerazione(e: SensorEvent, t: Long) {
        scadiOrientamento(t)
        accumulaAccelerazione(e, t)

        if (e.sensor?.type == Sensor.TYPE_LINEAR_ACCELERATION && e.values.size >= 3)
            osservaCammino(t, e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())
        osservaTorsioneAccelerazione(e, t)

        val m2 = rotMatrice
        if (orientamentoNoto && m2 != null) {
            vettori.campioneAssetto(m2[6].toDouble(), m2[7].toDouble(), m2[8].toDouble(), scartoGrezzoFresco(t))
            chiudiSottoFinestraSeScaduta(t)
        }
    }

    private fun osservaCammino(t: Long, x: Double, y: Double, z: Double) {
        val es = try { cammino.aggiungi(t, x, y, z) } catch (_: Throwable) { null } ?: return
        val L = com.pharosapp.pharos.logic.RilevatoreCammino
        val si = es.verdetto == com.pharosapp.pharos.logic.RilevatoreCammino.Verdetto.CAMMINO
        if (si && !camminoScritto) {
            camminoScritto = true
            PharosLog.write(PharosLog.T_SPEED,

                "CAMMINO DIMOSTRATO: passo e armonica su ${es.finestreDecisione} finestr${if (es.finestreDecisione == 1) "a" else "e"} " +
                "(${"%.0f".format(es.finestreDecisione * L.DURATA_S)} s) = ${"%.1f".format(es.terna)} " +
                "(soglia ${when (es.finestreDecisione) { 1 -> L.SOGLIA_UNA; 2 -> L.SOGLIA_DUE; else -> L.SOGLIA_TERNA }}" +
                "${if (es.finestreDecisione < L.FINESTRE) ", sobbalzo oltre ${"%.2f".format(L.sobbalzoMaxAuto)}× il minimo, il massimo della tua auto" else ""}) · passo misurato ${if (es.passoMisuratoHz.isFinite()) "%.2f".format(es.passoMisuratoHz) + "/s" else "non so"} " +
                "(regola vecchia ${"%.2f".format(es.fPassoHz)}) · " +
                "ampiezza ${"%.2f".format(es.ampiezza)} m/s² (minimo del corpo ${"%.2f".format(es.ampiezzaMin)})")
        } else if (!si && camminoScritto && es.verdetto == com.pharosapp.pharos.logic.RilevatoreCammino.Verdetto.NO) {
            camminoScritto = false
            PharosLog.write(PharosLog.T_SPEED, "CAMMINO finito (statistica ${"%.1f".format(es.terna)})")
        }
        val ctx = appCtx ?: return
        val inTragitto = DriveService.tragittoAperto
        val vGps = if (gpsUsabileOra() && velocitaGpsMs.isFinite()) velocitaGpsMs else Double.NaN

        val passiAndroid = if (!passiAttivi) -1 else synchronized(tempiPassi) {
            val da = es.tFineMs - (L.DURATA_S * 1000 * es.finestreAccreditate.coerceAtLeast(1)).toLong()
            tempiPassi.count { it > da && it <= es.tFineMs }
        }
        try { PharosCammino.finestra(ctx, es, passiAndroid, inTragitto, vGps) } catch (_: Throwable) { }
        try {

            val sosta = inTragitto && !(vGps > L.VELOCITA_CAMMINO_MAX_MS)
            val motivo = when {
                es.esclusoDalCorpo -> "escluso dalla legge del corpo"
                sosta && es.ampiezza.isFinite() && es.ampiezzaMin.isFinite() && es.ampiezza >= es.ampiezzaMin ->
                    "sosta a tragitto aperto, movimento da corpo"
                inTragitto && es.terna.isFinite() && es.terna > L.SOGLIA_TERNA / 2 -> "tragitto aperto, statistica sopra meta' soglia"
                else -> null
            }
            if (motivo != null) PharosCammino.grezzo(ctx, motivo, es, cammino.ultimeFinestre(), vGps, sosta)
        } catch (_: Throwable) { }
    }

    private fun scartoGrezzoFresco(t: Long): Double {
        if (!grezzoScartoG.isFinite() || grezzoN < 2) return Double.NaN
        val dtMedioMs = (grezzoSDt / (grezzoN - 1)) * 1000.0
        if (dtMedioMs <= 0.0) return Double.NaN
        val eta = t - grezzoScartoMs
        return if (eta in 0..(3.0 * dtMedioMs).toLong()) grezzoScartoG else Double.NaN
    }

    private fun proiettaSuVerticale(x: Float, y: Float, z: Float): Double {
        if (!orientamentoNoto) return 0.0
        val m = rotMatrice ?: return 0.0

        return (m[6] * x + m[7] * y + m[8] * z).toDouble()
    }

    private fun accumulaAccelerazione(e: SensorEvent, t: Long) {
        scadiOrientamento(t)
        val x = e.values[0]; val y = e.values[1]; val z = e.values[2]
        val modulo = sqrt((x * x + y * y + z * z).toDouble())

        if (orientamentoNoto) {
            aVert = proiettaSuVerticale(x, y, z)
            val q = modulo * modulo - aVert * aVert
            aOriz = if (q > 0) sqrt(q) else 0.0
        } else {
            aVert = 0.0; aOriz = modulo
        }

        if (orientamentoNoto) {
            val m = rotMatrice!!
            val est = (m[0] * x + m[1] * y + m[2] * z).toDouble()
            val nord = (m[3] * x + m[4] * y + m[5] * z).toDouble()

            integraLongitudinale(est, nord, e.timestamp)

            sommaEst += est; sommaNord += nord; nVettore++
            sommaEst2 += est * est; sommaNord2 += nord * nord

            vettori.campioneAccelerazione(est, nord, t)
            if (aOriz > 0.05) {
                val ang = Math.atan2(est, nord)

                sommaSeno += Math.sin(2 * ang); sommaCoseno += Math.cos(2 * ang)
                nDirezioni++
                ultimaDirezione = Math.toDegrees(ang)
            }
        }
        campioni.add(modulo); tempi.add(t)
        if (campioni.size > 512) { campioni.removeAt(0); tempi.removeAt(0) }

        if (primoCampioneMs == 0L) { primoCampioneMs = t; ultimaRigaMs = t }
        ultimoCampioneMs = t
        nCampioni++
        moduli.add(modulo)
        if (moduli.size > CAMPIONI_FINESTRA) moduli.removeAt(0)

        if (SCRIVI_CURVE && orientamentoNoto && abs(omega) > 0.10 && abs(omega) < 3.0) {
            val v = aOriz / abs(omega)
            if (v in 0.0..120.0 && curveOmega.size < MAX_CURVE_PER_RIGA) {
                curveOmega.add(abs(omega))
                curveALat.add(aOriz)
                curveVCalcolata.add(v)
                curveVGps.add(velocitaGpsMs)
            }
        }

        if (t - ultimaRigaMs >= RIGA_OGNI_MS) { scriviRiga(t); ultimaRigaMs = t }
    }

    private fun integraLongitudinale(est: Double, nord: Double, tsNs: Long) {
        val dtS = if (tsNs > 0L && ultimoTsNs > 0L)
            (tsNs - ultimoTsNs) / 1_000_000_000.0 else -1.0
        if (tsNs > 0L) ultimoTsNs = tsNs
        if (dtS <= 0.0 || dtS > 1.0) return

        val rotta = rottaGpsGradi
        if (rotta < 0.0) { aLongMs2 = Double.NaN; aLongPronta = false; return }

        val r = Math.toRadians(rotta)
        val avantiEst = Math.sin(r); val avantiNord = Math.cos(r)

        val aLong = est * avantiEst + nord * avantiNord

        val aLat = -est * avantiNord + nord * avantiEst

        integraleLong += aLong * dtS
        integraleLat  += abs(aLat) * dtS
        tempoIntegrato += dtS

        val alfa = 1.0 - exp(-dtS / 1.0)
        if (!aLongPronta) { aLongMedia = aLong; aLongPronta = true }
        else aLongMedia += alfa * (aLong - aLongMedia)
        aLongMs2 = aLongMedia
    }

    private const val SCRIVI_DIAG_ROTTA = true

    private const val SCRIVI_CURVE = false

    private const val DT_MAX_INTEGRAZIONE_S = 1.0

    private const val GAP_ROTTA_SICURO_S = 5.0

    @Volatile private var thetaGiroRad = 0.0
    @Volatile private var secondiIntegratiGiro = 0.0
    @Volatile private var secondiPersiGiro = 0.0
    @Volatile private var buchiGiro = 0
    @Volatile private var campioniGiroIntegrati = 0
    private var ultimoGiroNs = 0L
    private var omegaPrecedente = 0.0

    @Volatile private var derivaGiroRadS = Double.NaN

    @Volatile private var finestreDeriva = 0

    @Volatile private var rottaCumGradi = 0.0
    @Volatile private var rottaPrecedente = -1.0
    @Volatile private var rottaPrecedenteMs = 0L

    @Volatile private var thetaAllUltimaRotta = Double.NaN

    private const val ROTAZIONE_MASSIMA_DA_ANCORA_RAD = Math.PI / 4.0
    @Volatile private var nFixConRotta = 0
    @Volatile private var saltiRotta = 0
    @Volatile private var gapMassimoS = 0.0

    @Volatile private var thetaAllOrigineRotta = Double.NaN

    @Volatile private var diagVGpsMin = -1.0
    @Volatile private var diagVGpsSomma = 0.0
    @Volatile private var diagVGpsCampioni = 0

    @Volatile private var diagSigmaCampione = -1.0
    @Volatile private var diagRumoreAtteso = -1.0
    @Volatile private var diagCampioniFirma = 0

    private var snapTheta = 0.0
    private var snapSecInt = 0.0
    private var snapSecPersi = 0.0
    private var snapCampioni = 0
    private var snapRottaCum = 0.0
    private var snapFix = 0
    private var snapBuchi = 0
    private var snapSalti = 0

    private fun azzeraDiagnostica() {
        thetaGiroRad = 0.0; secondiIntegratiGiro = 0.0; secondiPersiGiro = 0.0
        buchiGiro = 0; campioniGiroIntegrati = 0
        ultimoGiroNs = 0L; omegaPrecedente = 0.0
        rottaCumGradi = 0.0; rottaPrecedente = -1.0; rottaPrecedenteMs = 0L
        nFixConRotta = 0; saltiRotta = 0; gapMassimoS = 0.0
        thetaAllOrigineRotta = Double.NaN
        diagVGpsMin = -1.0; diagVGpsSomma = 0.0; diagVGpsCampioni = 0
        diagSigmaCampione = -1.0; diagRumoreAtteso = -1.0; diagCampioniFirma = 0
        snapTheta = 0.0; snapSecInt = 0.0; snapSecPersi = 0.0
        snapCampioni = 0; snapRottaCum = 0.0; snapFix = 0
        snapBuchi = 0; snapSalti = 0

        if (SCRIVI_DIAG_ROTTA) PharosLog.write(PharosLog.T_SPEED,
            "MISURA DIAG azzerata: da qui theta e rotta ripartono da zero " +
            "(la deriva imparata resta: ${nd5(derivaGiroRadS)}rad/s su $finestreDeriva finestre)")
    }

    private fun integraImbardata(w: Double, tsNs: Long) {
        if (!w.isFinite() || tsNs <= 0L) return
        val precedenteNs = ultimoGiroNs
        ultimoGiroNs = tsNs
        if (precedenteNs <= 0L) { omegaPrecedente = w; return }
        val dtS = (tsNs - precedenteNs) / 1_000_000_000.0
        if (dtS <= 0.0) { omegaPrecedente = w; return }
        if (dtS > DT_MAX_INTEGRAZIONE_S) {
            secondiPersiGiro += dtS; buchiGiro++
            omegaPrecedente = w
            return
        }
        thetaGiroRad += DiagnosticaRotta.passoIntegrale(omegaPrecedente, w, dtS)
        secondiIntegratiGiro += dtS
        campioniGiroIntegrati++
        omegaPrecedente = w
    }

    @Synchronized
    private fun annotaRottaGps(gradi: Double) {
        if (!gradi.isFinite() || gradi < 0.0) return
        val ora = SystemClock.elapsedRealtime()
        val precedente = rottaPrecedente
        if (precedente < 0.0) {

            rottaCumGradi = 0.0
            thetaAllOrigineRotta = thetaGiroRad
        } else {
            val d = DiagnosticaRotta.srotola(precedente, gradi)
            if (!d.isFinite()) return
            rottaCumGradi += d
            val gap = (ora - rottaPrecedenteMs) / 1000.0
            if (gap > gapMassimoS) gapMassimoS = gap
            if (gap > GAP_ROTTA_SICURO_S) saltiRotta++
        }
        rottaPrecedente = gradi
        rottaPrecedenteMs = ora

        thetaAllUltimaRotta = thetaGiroRad
        nFixConRotta++
    }

    private fun scriviDiagnosticaRotta(durataS: Double, hz: Double, fermoVerificato: Boolean) {
        val theta = thetaGiroRad
        val secInt = secondiIntegratiGiro
        val secPersi = secondiPersiGiro
        val nGiro = campioniGiroIntegrati
        val rottaCum = rottaCumGradi
        val fix = nFixConRotta

        val dTheta = theta - snapTheta
        val dSec = secInt - snapSecInt
        val dPersi = secPersi - snapSecPersi
        val dCampioni = nGiro - snapCampioni
        val dRotta = rottaCum - snapRottaCum
        val dFix = fix - snapFix
        val dBuchi = buchiGiro - snapBuchi
        val dSalti = saltiRotta - snapSalti

        if (fermoVerificato && hz >= HZ_MINIMO_GIUDIZIO && dSec > 1.0) {
            val media = dTheta / dSec

            derivaGiroRadS = if (derivaGiroRadS.isNaN()) media
                             else derivaGiroRadS * 0.9 + media * 0.1
            finestreDeriva++
        }

        val giroInGradi = if (dCampioni > 0) -Math.toDegrees(dTheta) else Double.NaN

        val diff = if (dFix > 0 && dCampioni > 0) dRotta - giroInGradi else Double.NaN
        val diffCum = if (thetaAllOrigineRotta.isNaN() || nGiro <= 0) Double.NaN
                      else rottaCum + Math.toDegrees(theta - thetaAllOrigineRotta)
        val eta = if (rottaPrecedenteMs > 0L)
            (SystemClock.elapsedRealtime() - rottaPrecedenteMs) / 1000.0 else Double.NaN
        val vMed = if (diagVGpsCampioni > 0) diagVGpsSomma / diagVGpsCampioni else -1.0
        val rapportoFirma = if (diagRumoreAtteso > 0.0 && aMedia >= 0.0)
            aMedia / diagRumoreAtteso else -1.0

        if (SCRIVI_DIAG_ROTTA) PharosLog.write(PharosLog.T_SPEED,
            "MISURA DIAG: fin=${"%.1f".format(durataS)}s hz=${"%.0f".format(hz)}" +
            "${if (hz >= HZ_MINIMO_GIUDIZIO) "" else " NONgiudicabile"}" +
            " fermo=${if (fermoVerificato) "si" else "no"} · " +
            "giro[theta=${if (nGiro > 0) nd(theta) else "n/d"}rad " +
            "d=${if (dCampioni > 0) nd(dTheta) else "n/d"}rad sec=${"%.1f".format(dSec)} " +
            "persi=${"%.1f".format(dPersi)} buchi=$dBuchi n=$dCampioni " +
            "deriva=${nd5(derivaGiroRadS)}rad/s su=$finestreDeriva] · " +
            "gps[cum=${"%.1f".format(rottaCum)}gr d=${"%.1f".format(dRotta)}gr fix=$dFix " +
            "gap=${"%.1f".format(gapMassimoS)}s eta=${nd(eta)}s salti=$dSalti " +
            "v=${if (diagVGpsMin >= 0) "%.1f".format(diagVGpsMin) else "n/d"}..${
                if (vMed >= 0) "%.1f".format(vMed) else "n/d"}m/s] · " +
            "confronto[giro=${nd(giroInGradi)}gr diff=${nd(diff)}gr " +
            "diffCum=${nd(diffCum)}gr] · " +
            "firma[aMedia=${f5(aMedia)} n=$diagCampioniFirma sigma=${f5(diagSigmaCampione)} " +
            "atteso=${f5(diagRumoreAtteso)} rapporto=${f(rapportoFirma)}]")

        snapTheta = theta; snapSecInt = secInt; snapSecPersi = secPersi
        snapCampioni = nGiro; snapRottaCum = rottaCum; snapFix = fix
        snapBuchi = buchiGiro; snapSalti = saltiRotta
        gapMassimoS = 0.0
        diagVGpsMin = -1.0; diagVGpsSomma = 0.0; diagVGpsCampioni = 0
    }

    private fun scriviRiga(t: Long) {
        val durataS = (t - primoCampioneMs) / 1000.0
        val hz = if (durataS > 0.5) nCampioni / durataS else 0.0
        val liv = livello()
        hzUltimaFinestra = hz
        livelloUltimaFinestra = liv
        aggiornaFreno(liv, hz)

        val fermoVerificatoFinestra = nGiroFinestra > 0 && omegaTotPicco <= ROTAZIONE_MINIMA_VEICOLO
        chiudiFirmaTrasporto(fermoVerificatoFinestra, hz >= HZ_MINIMO_GIUDIZIO)
        aggiornaVmi(liv, hz, t)
        val rum = if (moduli.size >= 2) liv / sqrt(2.0 * (moduli.size - 1)) else -1.0

        PharosLog.write(PharosLog.T_SPEED,
            "MISURA vibrazione=${f(liv)} rumore=${f(rum)} su ${moduli.size} campioni · " +
            "hz=${"%.1f".format(hz)} · vert=${f(aVert)} oriz=${f(aOriz)} · " +
            "omegaPicco=${f(omegaPicco)} · " +
            "orientamento=${if (orientamentoNoto) "noto" else "IGNOTO"} · " +
            "vGps=${if (velocitaGpsMs >= 0) "%.1f".format(velocitaGpsMs * 3.6) + "km/h" else "n/d"}")

        if (SCRIVI_DIREZIONE && nDirezioni >= 10) {

            val stabilita = sqrt(sommaSeno * sommaSeno + sommaCoseno * sommaCoseno) / nDirezioni
            val asse = Math.toDegrees(Math.atan2(sommaSeno, sommaCoseno) / 2.0)
            val scarto = if (rottaGpsGradi >= 0) {
                var d = abs(asse - rottaGpsGradi) % 180.0
                if (d > 90.0) d = 180.0 - d
                "%.0f".format(d)
            } else "n/d"
            PharosLog.write(PharosLog.T_SPEED,
                "MISURA direzione: asse=${"%.0f".format(asse)}° stabilita=${f(stabilita)} " +
                "su $nDirezioni letture · rottaGps=${if (rottaGpsGradi >= 0) "%.0f".format(rottaGpsGradi) + "°" else "n/d"} " +
                "· scartoAsseRotta=$scarto°")
        }
        sommaSeno = 0.0; sommaCoseno = 0.0; nDirezioni = 0

        scriviFisica(durataS, t)

        if (SCRIVI_BANDE) { contaBande++; if (contaBande % 3 == 0) scriviBande() }

        if (curveVCalcolata.isNotEmpty()) {

            val sb = StringBuilder("MISURA curve(${curveVCalcolata.size}): ")
            for (i in curveVCalcolata.indices) {
                sb.append("[w=${f(curveOmega[i])} aLat=${f(curveALat[i])} " +
                          "v=${"%.1f".format(curveVCalcolata[i] * 3.6)} " +
                          "gps=${if (curveVGps[i] >= 0) "%.1f".format(curveVGps[i] * 3.6) else "n/d"}] ")
            }
            PharosLog.write(PharosLog.T_SPEED, sb.toString().trim())
            curveOmega.clear(); curveALat.clear(); curveVCalcolata.clear(); curveVGps.clear()
        }

        scriviDiagnosticaRotta(durataS, hz, fermoVerificatoFinestra)

        primoCampioneMs = t; nCampioni = 0; omegaPicco = 0.0
    }

    private fun scriviFisica(durataFinestraS: Double, ora: Long) {
        aggiornaPreseInMano()

        val sfG = sottoFinestraFresca()
        giudizioVeicolo = when {
            !orientamentoNoto || nOmega == 0 || sfG == null -> GIUDIZIO_NON_GIUDICABILE
            sfG.compatibileVeicolo                          -> GIUDIZIO_SI
            else                                            -> GIUDIZIO_NO
        }
        val assiale = if (sommaOmegaTot > 0.0) sommaOmegaZ / sommaOmegaTot else -1.0
        val vFine = velocitaGpsMs
        val dVgps = if (vGpsInizio >= 0.0 && vFine >= 0.0) vFine - vGpsInizio else Double.NaN
        val latMedia = if (tempoIntegrato > 0.0) integraleLat / tempoIntegrato else 0.0

        val sb = StringBuilder("MISURA fisica: ")
        sb.append("wZ=${f(abs(omegaPicco))}rad/s wTot=${f(omegaTotPicco)}rad/s ")

        val sfD = ultimaSottoFinestra
        if (sfD != null) {
            val marcia = when (sfD.origineMarcia) {
                OrigineMarcia.GPS -> "gps"

                OrigineMarcia.ACCELERAZIONE ->
                    if (vettori.versoArbitrario()) "asse?" else "aMedia"
                else -> "n/d"
            }
            sb.append("| VETTORI vHat=" + marcia + " ")

            if (vettori.episodioInCorso()) sb.append("episodio=aperto ")
            sb.append("dTheta=${nd(Math.toDegrees(sfD.dThetaRad))}gr ")
            sb.append("wPerpMed=${nd(sfD.omegaPerpMedia)}rad/s ")
            sb.append("wPerpAmp=${nd(sfD.omegaPerpAmp)}rad/s ")
            sb.append("rettil=${if (sfD.rettilineita < 0.0) "n/d" else nd(sfD.rettilineita)} ")
            sb.append("imbard=${nd(sfD.imbardataMedia)}±${nd(sfD.imbardataErr)}rad/s ")
            sb.append("imbardAmp=${nd(sfD.imbardataAmp)}rad/s ")
            sb.append("aLat=${nd(sfD.aLatMedia)}±${nd(sfD.aLatErr)}m/s2 ")
            sb.append("aLong=${nd(sfD.aLongMedia)}±${nd(sfD.aLongErr)}m/s2 ")
            sb.append("rollio=${nd(sfD.rollioMedio)}rad/s becc=${nd(sfD.beccheggioMedio)}rad/s ")

            sb.append("assePca=${nd(sfD.assePcaEst)}/${nd(sfD.assePcaNord)} ")
            sb.append("lambda=${nd(sfD.rapportoPca)} ")
            sb.append("sAsse=${nd(sfD.sigmaAsseRad)}rad ")
            sb.append("voto=${sfD.votoCurva} vStim=${nd(sfD.vStimataMs)}m/s ")
            sb.append("assetto=${if (sfD.assettoCompatibile) "ok" else "NO"} ")
            sb.append("imbardataOk=${if (sfD.imbardataCompatibile) "si" else "NO"} ")
            sb.append("noConsecutivi=$sottoFinestreIncompatibili ")
            sb.append("pCaso=${nd(probabilitaCasoVettori)} ")
            sb.append("veicoloDaiVettori=${if (vettoriConfermanoVeicolo) "SI" else "no"} ")
        }

        sb.append("verificaSegno[gps=${verificaGpsConcordi}/${verificaGpsVoti} " +
                  "acc=${verificaAccConcordi}/${verificaAccVoti}] ")
        val ic = indiceCorrente
        if (ic != null) {
            sb.append("| VMI=${nd(ic.vmi)} Z=${nd(ic.z)}sigma voci=${ic.testimoniAttivi} ")

            sb.append("eventiSegno=${vettori.episodiIndipendenti()}/${vettori.episodiConcordiCount()}conc ")
            sb.append("eventiMoto=${vettori.eventiMotoContati()}/${vettori.occasioniMotoContate()}occ ")

            if (sfD != null) sb.append("sTheta=${nd(sfD.sigmaThetaRad)}rad snr=${nd(sfD.snrMoto)} ")

            sb.append("eventiVibra=${vettori.eventiVibraContati()}/${vettori.occasioniVibraContate()}occ ")

            run {
                val d = decisioneCorrente
                if (d != null) {
                    sb.append("gps=${if (d.gpsComanda) "comanda" else "assente"} ")
                    sb.append("cont=${nd(d.continuita.z)}[${d.continuita.nota}] ")
                    sb.append("mov=${nd(d.movimento.z)}[${d.movimento.nota}] ")
                    sb.append("comp=${nd(d.compatibilita.z)}[${d.compatibilita.nota}] ")

                    sb.append("indice=${nd(d.convergenza)} ")
                    sb.append("cancello=${d.corpoContinuo} incomp=${d.incompatibile} ")
                    sb.append("vImp=${nd(vettori.ultimaVelocitaImplicata())}ms ")
                    sb.append("stato=${d.stato} ")

                    sb.append("EPISODIO[")
                    sb.append(if (d.episodioAperto) "aperto" else "chiuso")
                    sb.append(" t=${d.msDaInizioEpisodio / 1000}s")
                    sb.append(" dVLong=${nd(d.dVLongEpisodio)}m/s")
                    sb.append(" dVPca=${nd(d.dVPcaEpisodio)}m/s")
                    sb.append(" err=${nd(d.dVErrEpisodio)}m/s")
                    sb.append(" s~${nd(d.percorsoStimatoM)}m")
                    sb.append(" lambda=${nd(d.rapportoPca)}")
                    sb.append(" rettil=${nd(d.rettilineita)}")
                    sb.append("] ")
                    sb.append("perche'=\"${d.motivo}\" ")
                }

                sb.append("A-15 sfChiuse=$sfChiuse sfConsegnate=$sfConsegnate ")
            }

            if (grezzoN >= 2) {
                val durS = (grezzoUltimoMs - grezzoPrimoMs) / 1000.0
                val hzReale = if (durS > 0) grezzoN / durS else 0.0
                val mDt = grezzoSDt / (grezzoN - 1)
                val sDt = Math.sqrt(Math.max(0.0, grezzoSDt2 / (grezzoN - 1) - mDt * mDt))
                val mMod = grezzoSMod / grezzoN
                sb.append("grezzo[n=$grezzoN hz=${"%.1f".format(hzReale)} " +
                    "dt=${"%.3f".format(mDt)}±${"%.3f".format(sDt)}s " +
                    "|a|med=${"%.2f".format(mMod)}] ")
            } else sb.append("grezzo[assente] ")

            sb.append("peso=${nd(ic.pesoTotale)} ")
            for (tst in ic.testimoni) {
                sb.append("${tst.nome}=${if (tst.disponibile) nd(tst.z) else "muto"}")
                sb.append("(w=${nd(tst.peso)}) ")
            }
            sb.append("quiete=${if (ic.quiete) "SI" else "no"} ")
            if (!ic.noto) {

                val dubbioS = if (ultimaDecisioneMs > 0L)
                    (SystemClock.elapsedRealtime() - ultimaDecisioneMs) / 1000 else -1L
                sb.append("NONSO(da=${if (dubbioS < 0) "?" else "${dubbioS}s"}) ")
            }

            if (!orientamentoNoto) sb.append("ORIENTAMENTO-ASSENTE ")
            for (e in ic.testimoni)
                sb.append("${e.nome}=${if (e.disponibile) nd(e.z) + "s" else "n/d"} ")
            sb.append("limiti=${esitoLimiti}${if (motivoLimiti.isEmpty()) "" else " ($motivoLimiti)"} ")
        } else {
            sb.append("| VETTORI n/d (nessuna sotto-finestra chiusa) ")
        }
        sb.append("assiale=${if (assiale < 0) "n/d" else f(assiale)}(n=$nOmega) ")

        sb.append("veicoloPossibile=${when (giudizioVeicolo) {
            GIUDIZIO_SI -> "si"; GIUDIZIO_NO -> "NO"; else -> "n/d" }} ")

        sb.append("vmi=${f(vmi)} moto=${nomeStato(statoMoto)} ")
        sb.append("aMedia=${f(aMedia)} firmaFermo=${f(rifAMediaQuiete)} " +
                  "firmaVeicolo=${f(rifAMediaMoto)} confine=${f(confineTrasporto)}")
        sb.append(" ")
        sb.append("hz=${"%.0f".format(hzUltimaFinestra)}${if (finestraGiudicabile) "" else " NONgiudicabile"} · ")
        if (tempoIntegrato > 0.0) {
            sb.append("dVacc=${f(integraleLong)}m/s ")
            sb.append("dVgps=${if (dVgps.isNaN()) "n/d" else f(dVgps) + "m/s"} ")
            sb.append("latMedia=${f(latMedia)}m/s2 su=${"%.1f".format(tempoIntegrato)}s · ")
        } else {
            sb.append("dVacc=n/d (nessuna rotta GPS) · ")
        }
        sb.append("prese=${preseTragitto}(${finestreInMano}fin) · ")
        sb.append("finestra=${"%.1f".format(durataFinestraS)}s · vGps=")
        sb.append(if (vFine >= 0) "%.1f".format(vFine * 3.6) + "km/h" else "n/d")
        PharosLog.write(PharosLog.T_SPEED, sb.toString())

        omegaTotPicco = 0.0; sommaOmegaZ = 0.0; sommaOmegaTot = 0.0; nOmega = 0; nGiroFinestra = 0
        integraleLong = 0.0; integraleLat = 0.0; tempoIntegrato = 0.0
        vGpsInizio = velocitaGpsMs
    }

    private fun scriviBande() {

        if (!finestraGiudicabile) return
        val n = campioni.size
        if (n < 64) return
        val durata = (tempi[n - 1] - tempi[0]) / 1000.0
        if (durata < 0.5) return
        var media = 0.0
        for (c in campioni) media += c
        media /= n

        val bande = DoubleArray(4)
        var maxPot = 0.0; var freqDom = 0.0
        var fr = 0.5
        while (fr <= 45.0) {
            var re = 0.0; var im = 0.0
            for (i in 0 until n) {
                val tt = (tempi[i] - tempi[0]) / 1000.0
                val v = campioni[i] - media
                val ang = 2.0 * Math.PI * fr * tt
                re += v * Math.cos(ang); im += v * Math.sin(ang)
            }
            val pot = (re * re + im * im) / (n.toDouble() * n)
            val b = when {
                fr < 2.0  -> 0
                fr < 6.0  -> 1
                fr < 20.0 -> 2
                else      -> 3
            }
            bande[b] += pot
            if (pot > maxPot) { maxPot = pot; freqDom = fr }
            fr += 0.5
        }
        val tot = bande.sum()
        if (tot <= 0.0) return

        PharosLog.write(PharosLog.T_SPEED,
            "MISURA bande: <2Hz=${f(bande[0])} 2-6=${f(bande[1])} " +
            "6-20=${f(bande[2])} >20=${f(bande[3])} (m/s2)^2 · " +
            "dominante=${"%.1f".format(freqDom)}Hz · " +
            "campioni=$n in ${"%.1f".format(durata)}s")
    }

    private const val HZ_MINIMO_GIUDIZIO = 40.0

    @Volatile var hzUltimaFinestra = 0.0

    @Volatile var livelloUltimaFinestra = -1.0

    @Volatile var rapportoSottoFinestra = -1.0
        private set

    val finestraGiudicabile: Boolean get() = hzUltimaFinestra >= HZ_MINIMO_GIUDIZIO

    private const val FRENO_ATTIVA = 4.0

    private const val FRENO_RILASCIA = 2.5

    private const val FRENO_FINESTRE = 2
    private var rifQuiete = -1.0
    private var frenoConteggio = 0

    @Volatile var frenoAttivo = false

    private fun aggiornaFreno(livello: Double, hz: Double) {
        if (livello < 0) return

        if (hz < HZ_MINIMO_GIUDIZIO) { frenoConteggio = 0; return }

        val rotazioneCompatibile = omegaTotPicco > ROTAZIONE_MINIMA_VEICOLO

        val tranquillo = orientamentoNoto && abs(omegaPicco) < 0.5
        if (!tranquillo) {

            frenoConteggio = 0
            return
        }

        val nullaSiMuove = nGiroFinestra > 0 && omegaTotPicco <= ROTAZIONE_MINIMA_VEICOLO
        if (nullaSiMuove) {
            if (rifQuiete < 0.0) {
                rifQuiete = livello
                PharosLog.write(PharosLog.T_SPEED,
                    "FRENO: riferimento di quiete imparato ora = ${f(livello)} " +
                    "(wTot=${f(omegaTotPicco)}rad/s, sotto la soglia di moto ${f(ROTAZIONE_MINIMA_VEICOLO)})")
                salvaQuiete()
                return
            }
            if (livello < rifQuiete) rifQuiete = rifQuiete * 0.9 + livello * 0.1
            else rifQuiete = rifQuiete * 0.995 + livello * 0.005
            salvaQuiete()
        }

        if (rifQuiete < 0.0) { frenoConteggio = 0; return }

        val rapporto = livello / maxOf(rifQuiete, 1e-9)

        val vuole = if (frenoAttivo) rapporto > FRENO_RILASCIA
                    else (rapporto > FRENO_ATTIVA && rotazioneCompatibile)
        if (vuole == frenoAttivo) { frenoConteggio = 0; return }
        frenoConteggio++
        if (frenoConteggio < FRENO_FINESTRE) return
        frenoAttivo = vuole
        frenoConteggio = 0
        PharosLog.write(PharosLog.T_SPEED,
            "FRENO ${if (vuole) "ATTIVO" else "rilasciato"}: " +
            "livello=${f(livello)} quiete=${f(rifQuiete)} rapporto=${f(rapporto)} " +
            "hz=${"%.0f".format(hz)} wTot=${f(omegaTotPicco)}rad/s " +
            "· vGps=${if (velocitaGpsMs >= 0) "%.1f".format(velocitaGpsMs * 3.6) + "km/h" else "n/d"}")
    }

    private fun livello(): Double {
        if (moduli.size < 2) return -1.0
        var s = 0.0
        for (m in moduli) s += m
        val media = s / moduli.size
        var q = 0.0
        for (m in moduli) { val d = m - media; q += d * d }
        return sqrt(q / (moduli.size - 1))
    }

    private fun caricaQuiete() {
        if (rifQuiete > 0.0) return
        val v = try {
            appCtx?.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
                ?.getFloat(PREF_QUIETE, -1f)?.toDouble() ?: -1.0
        } catch (_: Exception) { -1.0 }
        if (v > 0.0 && v.isFinite()) {
            rifQuiete = v
            quieteSalvata = v
            PharosLog.write(PharosLog.T_SPEED,
                "quiete riletta dal telefono: ${f(v)} (misurata in un momento di " +
                "immobilita' verificata, in una sessione precedente)")
        } else {
            PharosLog.write(PharosLog.T_SPEED,
                "quiete non ancora nota su questo telefono: serve un momento di " +
                "immobilita' vera per impararla (Regola 9: fino ad allora non si giudica)")
        }
    }

    private fun caricaFirma() {
        try {
            val sp = appCtx?.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            val q = sp?.getFloat(PREF_AM_QUIETE, -1f)?.toDouble() ?: -1.0
            val m = sp?.getFloat(PREF_AM_MOTO, -1f)?.toDouble() ?: -1.0
            if (q > 0.0 && q.isFinite()) { rifAMediaQuiete = q; amQuieteSalvata = q }
            if (m > 0.0 && m.isFinite()) { rifAMediaMoto = m; amMotoSalvata = m }
        } catch (_: Exception) { }
        PharosLog.write(PharosLog.T_SPEED,
            "firma del trasporto: fermo=${f(rifAMediaQuiete)} veicolo=${f(rifAMediaMoto)} " +
            "confine=${f(confineTrasporto)}" +
            if (confineTrasporto < 0.0)
                " — non ancora imparata: serve un tragitto confermato dal GPS prima di poter " +
                "giudicare senza satellite (Regola 9)" else "")
    }

    private fun salvaFirma() {
        try {
            val sp = appCtx?.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
                ?: return
            var scrivi = false
            val e = sp.edit()
            if (rifAMediaQuiete > 0.0 &&
                (amQuieteSalvata <= 0.0 || abs(rifAMediaQuiete - amQuieteSalvata) >= 0.10 * amQuieteSalvata)) {
                e.putFloat(PREF_AM_QUIETE, rifAMediaQuiete.toFloat()); amQuieteSalvata = rifAMediaQuiete; scrivi = true
            }
            if (rifAMediaMoto > 0.0 &&
                (amMotoSalvata <= 0.0 || abs(rifAMediaMoto - amMotoSalvata) >= 0.10 * amMotoSalvata)) {
                e.putFloat(PREF_AM_MOTO, rifAMediaMoto.toFloat()); amMotoSalvata = rifAMediaMoto; scrivi = true
            }
            if (scrivi) e.apply()
        } catch (_: Exception) { }
    }

    private var campioniScartati = 0L

    private fun salvaQuiete() {
        if (!(rifQuiete > 0.0) || !rifQuiete.isFinite()) return
        if (quieteSalvata > 0.0 && abs(rifQuiete - quieteSalvata) < 0.10 * quieteSalvata) return
        try {
            appCtx?.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
                ?.edit()?.putFloat(PREF_QUIETE, rifQuiete.toFloat())?.apply()
            quieteSalvata = rifQuiete
        } catch (_: Exception) { }
    }

    private fun f(v: Double): String = if (v < 0) "n/d" else "%.3f".format(v)

    private fun nd(v: Double): String = if (v.isNaN()) "n/d" else "%.3f".format(v)

    private fun f5(v: Double): String =
        if (v.isNaN() || v < 0.0) "n/d" else "%.5f".format(v)

    private fun nd5(v: Double): String = if (v.isNaN()) "n/d" else "%.5f".format(v)
}
