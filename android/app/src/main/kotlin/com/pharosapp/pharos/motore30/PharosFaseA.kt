package com.pharosapp.pharos.motore30

import java.io.File

object PharosFaseA {

    private const val INTERVALLO_SALVATAGGIO_MS = 5L * 60_000L

    fun semiNeutri(): Map<Famiglia, DoubleArray> = mapOf(
        Famiglia.R to doubleArrayOf(0.0, 1.0, 0.0, 1.0),
        Famiglia.A to doubleArrayOf(0.0, 1.0, 0.0, 1.0),
        Famiglia.LAT to doubleArrayOf(0.0, 1.0, 0.0, 1.0),
        Famiglia.T to doubleArrayOf(0.0, 1.0, 0.0, 1.0),
        Famiglia.V to doubleArrayOf(0.0, 1.0, 0.0, 1.0)
    )

    private val LOCK = Any()
    @Volatile private var apprendimento: Apprendimento? = null
    @Volatile private var motore: MotorePharos30? = null
    @Volatile private var ultimoSalvataggioTms: Long? = null
    @Volatile private var ultimoTms: Long? = null
    @Volatile private var cartella: File? = null
    @Volatile var attivo: Boolean = false
        private set
    @Volatile var ultimaMaturita: Maturita = Maturita.IMMATURO
        private set

    @Volatile var initRicevute: Int = 0
        private set

    data class StatoFaseA(
        val maturita: Maturita,
        val famiglieValidate: Int,
        val famiglieTotali: Int,
        val ultimoSalvataggioMs: Long?,

        val copertura: Boolean = false,
        val smentiteEccessive: Boolean = false,

        val coperturaFrazione: Double = Double.NaN
    )

    private fun frazioneInDominio(ap: Apprendimento): Double {
        val e = ap.esporta()
        return if (e.finestreTotali > 0) e.finestreInDominio.toDouble() / e.finestreTotali else Double.NaN
    }

    fun init(dir: File) {
        synchronized(LOCK) {
            initRicevute++
            val gia = cartella
            if (apprendimento != null && gia != null && gia.absolutePath == dir.absolutePath) {
                RegistroFaseA.evento("FASE A: init ripetuta (#$initRicevute) — modello in memoria conservato, nessuna ricarica")
                return
            }
            RegistroFaseA.init(dir)
            cartella = dir
            val ap = Apprendimento(semiNeutri())
            val caricato = ModelloPersistente.carica(dir, ap, semiNeutri())
            val esitoValidazione = ap.validazione.carica(dir)
            apprendimento = ap
            motore = nuovoMotore(ap)
            ultimoSalvataggioTms = null
            ultimoTms = null
            ultimaMaturita = ap.diagnosi().livello
            attivo = RegistroFaseA.pronto()
            RegistroFaseA.evento(
                (if (caricato) "FASE A: CARICATO" else "FASE A: nessun modello caricato") +
                " — ${ModelloPersistente.ultimoEsito}" +
                (if (ModelloPersistente.ultimoMigrato) " · MIGRATO dallo schema 1 (copia in ${ModelloPersistente.NOME_V1}), attivo=contesto ${ap.contestoAttivo}" else "") +
                " · un eventuale periodo in corso nel processo precedente non era persistito: le sue statistiche sono perse (§22)" +
                " · criterio nuovo (Fase A, osserva soltanto): $esitoValidazione")
            if (ModelloPersistente.ultimoEsito.startsWith("ILLEGGIBILE"))
                RegistroFaseA.evento("FASE A: modello illeggibile — ${ModelloPersistente.ultimoEsito}")
            if (caricato && ModelloPersistente.ultimoMigrato) {

                if (ModelloPersistente.salva(dir, ap)) ap.confermaSalvato()
                RegistroFaseA.evento("FASE A: schema 2 scritto dopo la migrazione — ${ModelloPersistente.stato()}")
            }
        }
    }

    fun osserva(
        tMs: Long,
        rapportoVibrazione: Double,
        imbardataAmp: Double,
        omegaPerpAmp: Double,
        omegaTotMedia: Double,
        aLatAmp: Double,
        dThetaRad: Double,
        gpsPresente: Boolean,
        gpsAffidabile: Boolean,
        velocitaGpsMs: Double,
        spostamentoCoerente: Boolean,
        periodicitaZ: Double = Double.NaN,
        imbardataAmpMedia: Double = imbardataAmp,
        aLongMedia: Double = Double.NaN,
        spettroAlto: Double = Double.NaN,
        ritmoPasso: Double = Double.NaN,
        accoppiamentoCurva: Double = Double.NaN,
        wifiNonVeicolo: Boolean = false,
        passi: Int = -1,
        durataFinestraMs: Long = -1L,
        cammino: Double = Double.NaN,
        camminoLegge: Boolean = false,
        pedalata: Boolean = false,
        tragittoAperto: Boolean = false
    ) {
        if (rapportoVibrazione < 0.0) return
        val ap = apprendimento ?: return
        val mt = motore ?: return

        val (rotLenta, stabVibra) = synchronized(LOCK) { storia(tMs, periodicitaZ, Scala.log10(rapportoVibrazione, 0.0)) }
        val c = Campione(
            tMs = tMs,
            rapportoVibrazione = rapportoVibrazione,
            imbAmp = imbardataAmp,
            wPerpAmp = omegaPerpAmp,
            wTot = omegaTotMedia,
            latMed = aLatAmp,
            imbardataSostenuta = imbardataAmpMedia,
            dTheta = dThetaRad,
            periodicita = rotLenta,
            stabilitaVibrazione = stabVibra,
            spettroAlto = spettroAlto, ritmoPasso = ritmoPasso, accoppiamentoCurva = accoppiamentoCurva,
            osservate = if (aLongMedia.isFinite()) mapOf("aLong" to aLongMedia) else emptyMap()
        )
        val fix = if (gpsPresente) FixGps(gpsAffidabile, velocitaGpsMs, spostamentoCoerente) else null
        synchronized(LOCK) {
            ultimoTms = tMs
            val verdetto = mt.passo(c)
            ultimoElapsedMs = try { android.os.SystemClock.elapsedRealtime() } catch (_: Throwable) { -1L }
            val esito = ap.osserva(c, fix, verdetto, Testimoni(wifiNonVeicolo, passi, durataFinestraMs, camminoLegge, pedalata, tragittoAperto))
            val d = ap.diagnosi()
            ultimaMaturita = d.livello
            RegistroFaseA.scrivi(
                RegistroFaseA.riga(
                    tMs = tMs,
                    maturita = d.livello,
                    famiglieAttive = mt.famiglieValidate(),
                    famiglieMute = mt.famiglieMute(c),
                    verdetto = verdetto,
                    gpsAffidabile = gpsAffidabile,
                    gpsPresente = gpsPresente,
                    velocitaGpsMs = velocitaGpsMs,
                    etichetta = esito.etichetta,
                    diagnosticaR = ap.diagnosticaFamiglia(Famiglia.R),
                    diagnosticaA = ap.diagnosticaFamiglia(Famiglia.A),
                    diagnosticaLat = ap.diagnosticaFamiglia(Famiglia.LAT),
                    diagnosticaALong = ap.diagnosticaALong(),
                    diagnosticaT = ap.diagnosticaFamiglia(Famiglia.T),
                    tGrezzo = c.periodicita,
                    aLongGrezzo = c.osservate["aLong"] ?: Double.NaN,
                    grezzi = ap.valoriGrezzi(c),
                    ombra = mapOf("sLAT" to c.accoppiamentoCurva, "sT" to c.ritmoPasso, "sV" to c.spettroAlto),
                    periodo = ap.periodoCorrente,
                    tipoPeriodo = ap.tipoPeriodo,
                    contesto = ap.contestoAttivo,
                    indipendenti = "wf${if (wifiNonVeicolo) 1 else 0},ps${if (passi < 0) "-" else passi.toString()}" +
                        ",nm=${ap.ultimaFonteMoto ?: "-"}" +
                        ",cm=${if (cammino.isFinite()) String.format(java.util.Locale.US, "%.1f", cammino) else "-"}"
                )
            )
            for (e in esito.eventi) registraEvento(e)

            seqVerdetti++

            if (verdetto.stato == Stato.VEICOLO) {
                if (veicoloFilaDaTms < 0L || veicoloUltimoTms < 0L || tMs - veicoloUltimoTms !in 0L..FILA_BUCO_MAX_MS)
                    veicoloFilaDaTms = tMs
                veicoloUltimoTms = tMs
                veicoloFilaMs = (tMs - veicoloFilaDaTms).coerceAtLeast(0L)
            } else { veicoloFilaDaTms = -1L; veicoloUltimoTms = -1L; veicoloFilaMs = 0L }

            if (verdetto.stato == Stato.VEICOLO) seqUltimoVeicolo = seqVerdetti
            if (verdetto.stato == Stato.NON_VEICOLO) seqUltimoNonVeicolo = seqVerdetti

            if (verdetto.stato == Stato.RIPOSO) motore = nuovoMotore(ap)
            if (ultimoSalvataggioTms == null) ultimoSalvataggioTms = tMs
            val tempoScaduto = tMs - ultimoSalvataggioTms!! >= INTERVALLO_SALVATAGGIO_MS
            if (ap.sporco && (esito.salvare || tempoScaduto)) salvaInterno(tMs, if (esito.salvare) "confine" else "5 minuti")
        }
    }

    const val STORIA_MS = 60_000L

    const val STORIA_MIN = 10
    private val storiaT = ArrayDeque<Pair<Long, Double>>()
    private val storiaV = ArrayDeque<Pair<Long, Double>>()
    @Volatile private var ultimoElapsedMs: Long = -1L

    private fun storia(tMs: Long, rho: Double, logV: Double): Pair<Double, Double> {
        for (d in listOf(storiaT, storiaV)) {

            if (d.isNotEmpty() && (tMs < d.last().first || tMs - d.last().first > STORIA_MS)) d.clear()
            while (d.isNotEmpty() && tMs - d.first().first > STORIA_MS) d.removeFirst()
        }
        if (rho.isFinite()) storiaT.addLast(tMs to rho)
        if (logV.isFinite()) storiaV.addLast(tMs to logV)
        fun quantile(v: List<Double>, q: Double): Double {
            val s = v.sorted(); val pos = q * (s.size - 1); val i = pos.toInt()
            return if (i + 1 < s.size) s[i] + (pos - i) * (s[i + 1] - s[i]) else s[i]
        }
        val t = storiaT.map { it.second }; val v = storiaV.map { it.second }
        val med = if (t.size >= STORIA_MIN) quantile(t, 0.5) else Double.NaN
        val iqr = if (v.size >= STORIA_MIN) quantile(v, 0.75) - quantile(v, 0.25) else Double.NaN
        return med to iqr
    }

    fun insegnaFalsoAllarme(daElapsedMs: Long, aElapsedMs: Long) {
        synchronized(LOCK) {
            val ap = apprendimento ?: return
            val ut = ultimoTms ?: return
            if (ultimoElapsedMs < 0L) return
            val scarto = ut - ultimoElapsedMs
            val n = ap.insegnaNonVeicolo(daElapsedMs + scarto, aElapsedMs + scarto)
            if (n > 0) RegistroFaseA.evento("MAESTRO: verifica GPS in falso allarme — $n finestre insegnano 'non veicolo'")
            if (ap.maestroScartate > 0) RegistroFaseA.evento("MAESTRO: verifica GPS in falso allarme senza cammino valido nel tratto — " +
                "${ap.maestroScartate} finestre NON insegnano (3.8.3: l'assenza di movimento non dimostra l'uscita dal veicolo)")
        }
    }

    private fun registraEvento(e: String) {
        RegistroFaseA.evento(e)
        if (e.startsWith("CRITERIO NUOVO") && (e.contains("CONFLITTO") || e.contains("CAMBIA STATO") || e.contains("PASSAGGIO")))
            try { com.pharosapp.pharos.PharosLog.write(com.pharosapp.pharos.PharosLog.T_STATE, e) } catch (_: Throwable) { }
    }

    fun fineGuardiano(tMs: Long) {
        synchronized(LOCK) {
            veicoloFilaDaTms = -1L; veicoloUltimoTms = -1L; veicoloFilaMs = 0L
            val ap = apprendimento ?: return

            val t = ultimoTms ?: tMs
            val esito = ap.fineGuardiano(t)
            for (e in esito.eventi) registraEvento(e)
            if (ap.sporco) salvaInterno(t, "fine del Guardiano")
        }
    }

    fun salvaOra(motivo: String) {
        synchronized(LOCK) {
            val ap = apprendimento ?: return
            if (ap.sporco) salvaInterno(ultimoTms ?: 0L, motivo)
        }
    }

    private fun salvaInterno(tMs: Long, motivo: String) {
        val ap = apprendimento ?: return
        val dir = cartella ?: return
        if (ModelloPersistente.salva(dir, ap)) {
            ap.confermaSalvato()
            ultimoSalvataggioTms = tMs
            ap.validazione.salva(dir)

            val d = ap.diagnosi(); val fr = frazioneInDominio(ap)
            RegistroFaseA.evento("FASE A: SALVATO ($motivo) — ${ModelloPersistente.stato()} · maturita=${d.livello} " +
                "validate=${ap.famiglieValidateAttivo()} situazioniConosciute=" +
                (if (fr.isNaN()) "n/d" else String.format(java.util.Locale.US, "%.1f%%", fr * 100.0)) +
                " (min ${String.format(java.util.Locale.US, "%.0f%%", (1.0 - Leggi.FRAZIONE) * 100.0)}) smentiteEccessive=${d.smentiteEccessive}" +
                " · criterio nuovo: ${ValidazioneV4.ultimoEsito}")
        } else {
            RegistroFaseA.evento("FASE A: salvataggio NON riuscito ($motivo) — ${ModelloPersistente.stato()}")
        }
    }

    fun stato(): String =
        if (!attivo) "fase A: non attiva"
        else "fase A: maturita=$ultimaMaturita · ${RegistroFaseA.stato()} · " + ModelloPersistente.stato()

    fun statoBreve(): StatoFaseA {
        synchronized(LOCK) {
            val ap = apprendimento
            val dir = cartella
            val d = ap?.diagnosi()
            return StatoFaseA(
                maturita = ultimaMaturita,
                famiglieValidate = ap?.famiglieValidateAttivo() ?: 0,
                famiglieTotali = semiNeutri().size,
                ultimoSalvataggioMs = if (dir != null) ModelloPersistente.ultimoSalvataggioMs(dir) else null,
                copertura = d?.copertura ?: false,
                smentiteEccessive = d?.smentiteEccessive ?: false,
                coperturaFrazione = if (ap != null) frazioneInDominio(ap) else Double.NaN
            )
        }
    }

    @Volatile private var seqVerdetti = 0L
    @Volatile private var seqUltimoVeicolo = 0L
    @Volatile private var seqUltimoNonVeicolo = 0L

    @Volatile private var veicoloFilaDaTms = -1L
    @Volatile private var veicoloFilaMs = 0L
    @Volatile private var veicoloUltimoTms = -1L

    private const val FILA_BUCO_MAX_MS = 6_000L

    @Volatile private var raValidateMotore = false

    private fun nuovoMotore(ap: Apprendimento): MotorePharos30 {
        val m = ap.modello()
        raValidateMotore = m.validate.contains(Famiglia.R) && m.validate.contains(Famiglia.A)
        return MotorePharos30(m)
    }

    data class PerProtezione(val raValidate: Boolean, val seqVeicolo: Long, val seqNonVeicolo: Long,

                             val veicoloDiFilaMs: Long = 0L)

    fun perProtezione(): PerProtezione =
        if (motore == null) PerProtezione(false, 0L, 0L)
        else PerProtezione(raValidateMotore, seqUltimoVeicolo, seqUltimoNonVeicolo, veicoloFilaMs)

    fun riepilogoApprendimento(): Map<String, Any?> {
        synchronized(LOCK) {
            val ap = apprendimento ?: return mapOf("attivo" to false)
            fun famiglieDi(ctx: Contesto) = ctx.fam.map { (f, fa) ->
                val dPred = fa.dPrimoPredittivo()
                val motivo = when {
                    !fa.numerosa() -> "NUMEROSITA"
                    !fa.replicataNota() -> "REPLICAZIONE"
                    dPred == null || dPred < Leggi.D_PRIMO_ZERO -> "SEPARAZIONE"
                    else -> ""
                }

                val fm = ap.famigliaControMoto(ctx, f)
                mapOf(
                    "famiglia" to f.name,

                    "usataDalMotore" to fa.validata(),
                    "nInfoV" to fa.v.replica.nInfoStimata,
                    "nInfoN" to fa.n.replica.nInfoStimata,
                    "nZero" to Leggi.N_ZERO,
                    "matura" to fa.validata(),
                    "motivo" to motivo,
                    "dPrimoPred" to dPred,
                    "tauNoto" to fa.replicataNota(),
                    "kV" to fa.v.replica.k,
                    "nInfoMoto" to (fm?.n?.replica?.nInfoStimata ?: 0.0),
                    "dPrimoPredMoto" to fm?.dPrimoPredittivo(),
                    "maturaMoto" to (fm?.validata() == true),
                    "kMoto" to (fm?.n?.replica?.k ?: 0)
                ) + ap.validazione.perFamiglia(ctx.id, f)
            }
            val d = ap.diagnosi()

            var principale = 0; var infoMax = -1.0
            for (id in 0 until d.contesti) {
                val ctx = ap.contestoNumeroSicuro(id) ?: continue
                if (ctx.nInfoV() > infoMax) { infoMax = ctx.nInfoV(); principale = id }
            }
            val contesti = ArrayList<Map<String, Any?>>()
            for (id in 0 until d.contesti) {
                val ctx = ap.contestoNumeroSicuro(id) ?: continue
                val haImparato = ctx.fam.values.any { it.v.replica.nInfoStimata > 0.0 }
                if (!haImparato && id != ap.contestoAttivo) continue
                contesti.add(mapOf("id" to id, "attivo" to (id == ap.contestoAttivo),
                    "principale" to (id == principale), "inProva" to ctx.inProva,
                    "mature" to ctx.fam.values.count { it.validata() },
                    "tragitti" to (ctx.fam.values.maxOfOrNull { it.v.replica.k } ?: 0),
                    "famiglie" to famiglieDi(ctx)))
            }
            contesti.sortBy { if (it["principale"] == true) 0 else if (it["attivo"] == true) 1 else 2 }
            val attivo = ap.contestoNumeroSicuro(ap.contestoAttivo)
            return mapOf(
                "attivo" to true,
                "famiglie" to (attivo?.let { famiglieDi(it) } ?: emptyList<Map<String, Any?>>()),
                "elencoContesti" to contesti,
                "contesti" to d.contesti,
                "contestoAttivo" to d.contestoAttivo,
                "principale" to principale,
                "dPrimoZero" to Leggi.D_PRIMO_ZERO,
                "criterioNuovoUnita" to ap.validazione.unitaTotali(),
                "livello" to d.livello.name
            )
        }
    }

    internal fun dimenticaProcessoPerProva() {
        synchronized(LOCK) {
            apprendimento = null; motore = null; cartella = null; attivo = false
            ultimoSalvataggioTms = null; ultimoTms = null; initRicevute = 0
        }
    }

    internal fun esportaPerProva(): StatoApprendimento? = synchronized(LOCK) { apprendimento?.esporta() }
}
