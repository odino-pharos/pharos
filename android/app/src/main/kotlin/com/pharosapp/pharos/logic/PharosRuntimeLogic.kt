package com.pharosapp.pharos.logic

object PharosRuntimeLogic {

    const val ST_STANDBY = "standby"
    const val ST_VERIFY  = "verify"
    const val ST_DRIVE   = "drive"

    const val ST_PULITO  = ""

    const val TOLL_BOOT_MS          = 10_000L
    const val SOGLIA_CAMBIO_BOOT_MS = 60_000L
    const val TOLL_USCITA_MS        = 5_000L
    const val CONTINUITA_MAX_MS     = 15 * 60_000L
    const val TOLL_FUTURO_MS        = 60_000L

    const val RIPRESA_MAX_DURATA_MS = 24 * 3_600_000L

    const val EX_UNKNOWN            = 0
    const val EX_EXIT_SELF          = 1
    const val EX_SIGNALED           = 2
    const val EX_LOW_MEMORY         = 3
    const val EX_CRASH              = 4
    const val EX_CRASH_NATIVE       = 5
    const val EX_ANR                = 6
    const val EX_INIT_FAILURE       = 7
    const val EX_PERMISSION_CHANGE  = 8
    const val EX_EXCESSIVE_RESOURCE = 9
    const val EX_USER_REQUESTED     = 10
    const val EX_USER_STOPPED       = 11
    const val EX_DEPENDENCY_DIED    = 12
    const val EX_OTHER              = 13
    const val EX_FREEZER            = 14
    const val EX_PACKAGE_STATE      = 15
    const val EX_PACKAGE_UPDATED    = 16

    const val SIGKILL = 9

    enum class Boot { UGUALE, CAMBIATO, AMBIGUO, IGNOTO }

    enum class Precedente { NESSUNO, STANDBY, VERIFY, DRIVE, ILLEGGIBILE }

    enum class Tipo {
        AVVIO_NORMALE,
        REBOOT,
        PROCESSO_TERMINATO,
        CRASH,
        KILL_MEMORIA,
        RICHIESTA_UTENTE,
        NON_DETERMINABILE,

        RIAVVIO_ANDROID
    }

    enum class Azione { NESSUNA, RECUPERO }

    class Marker(
        val stato: String?,
        val avvioId: Long,
        val guidaInizioMs: Long,
        val bootId: Long,
        val scrittoMs: Long
    )

    class Battito(val wallMs: Long, val monoMs: Long, val bootId: Long)

    class Uscita(val ragione: Int, val quandoMs: Long, val stato: Int, val descrizione: String?)

    class Ingresso(
        val marker: Marker?,
        val battito: Battito?,

        val bootVisto: Long,
        val ora: Long,
        val elapsed: Long,
        val bootIdOra: Long,
        val avvioIdCorrente: Long,
        val uscita: Uscita?,

        val segnaleAccensione: Boolean = false
    )

    class Esito(
        val tipo: Tipo,
        val precedente: Precedente,
        val boot: Boot,
        val azione: Azione,

        val guidaInizioMs: Long,

        val causa: String,
        val uscitaCorrelata: Boolean,

        val etaSegnaleMs: Long,

        val ultimoSegnaleMs: Long,
        val stessoProcesso: Boolean,

        val nota: String
    )

    private fun attivo(s: String?) = s == ST_STANDBY || s == ST_VERIFY || s == ST_DRIVE

    private fun precedenteDi(s: String?): Precedente = when (s) {
        ST_STANDBY -> Precedente.STANDBY
        ST_VERIFY  -> Precedente.VERIFY
        ST_DRIVE   -> Precedente.DRIVE
        else       -> Precedente.NESSUNO
    }

    private fun valida(m: Marker?, ora: Long): Pair<Precedente, String> {
        if (m == null || m.stato == null) return Pair(Precedente.NESSUNO, "nessun marker")
        if (m.stato == ST_PULITO) return Pair(Precedente.NESSUNO, "marker pulito")
        if (!attivo(m.stato)) return Pair(Precedente.ILLEGGIBILE, "marker illeggibile: stato sconosciuto")
        if (m.avvioId <= 0L) return Pair(Precedente.ILLEGGIBILE, "marker incompleto: avvioId mancante")
        if (m.bootId <= 0L) return Pair(Precedente.ILLEGGIBILE, "marker incompleto: bootId mancante")
        if (m.scrittoMs <= 0L) return Pair(Precedente.ILLEGGIBILE, "marker incompleto: istante mancante")
        if (m.scrittoMs > ora + TOLL_FUTURO_MS)
            return Pair(Precedente.ILLEGGIBILE, "marker illeggibile: istante nel futuro")
        if (m.stato == ST_DRIVE) {
            if (m.guidaInizioMs <= 0L) return Pair(Precedente.ILLEGGIBILE, "marker incompleto: inizio guida mancante")
            if (m.guidaInizioMs > ora + TOLL_FUTURO_MS || m.guidaInizioMs > m.scrittoMs + TOLL_FUTURO_MS)
                return Pair(Precedente.ILLEGGIBILE, "marker illeggibile: inizio guida incoerente")
        }
        return Pair(precedenteDi(m.stato), "marker valido")
    }

    fun ripresaDurata(guidaInizioMs: Long, ora: Long): Long {
        if (guidaInizioMs <= 0L || ora <= 0L) return 0L
        val d = ora - guidaInizioMs
        return if (d in 1L..RIPRESA_MAX_DURATA_MS) d else 0L
    }

    private fun battitoOk(b: Battito?, ora: Long) =
        b != null && b.wallMs > 0L && b.wallMs <= ora + TOLL_FUTURO_MS

    fun confrontaBoot(refBoot: Long, refMono: Long, elapsed: Long, bootOra: Long): Boot {
        if (refBoot <= 0L) return Boot.IGNOTO

        if (refMono > 0L && elapsed >= 0L && elapsed < refMono) return Boot.CAMBIATO
        val d = Math.abs(bootOra - refBoot)
        return when {
            d < TOLL_BOOT_MS            -> Boot.UGUALE
            d >= SOGLIA_CAMBIO_BOOT_MS  -> Boot.CAMBIATO
            else                        -> Boot.AMBIGUO
        }
    }

    fun leggiUscita(u: Uscita): Pair<Tipo, String> = when (u.ragione) {
        EX_CRASH              -> Pair(Tipo.CRASH, "CRASH")
        EX_CRASH_NATIVE       -> Pair(Tipo.CRASH, "CRASH_NATIVO")
        EX_ANR                -> Pair(Tipo.CRASH, "ANR")
        EX_LOW_MEMORY         -> Pair(Tipo.KILL_MEMORIA, "LOW_MEMORY")
        EX_USER_REQUESTED     -> Pair(Tipo.RICHIESTA_UTENTE, "USER_REQUESTED")
        EX_USER_STOPPED       -> Pair(Tipo.RICHIESTA_UTENTE, "USER_STOPPED")

        EX_SIGNALED           -> Pair(Tipo.PROCESSO_TERMINATO,
                                      if (u.stato == SIGKILL) "SIGNALED_SIGKILL(motivo non specificato)"
                                      else "SIGNALED(${u.stato})")
        EX_EXIT_SELF          -> Pair(Tipo.PROCESSO_TERMINATO, "EXIT_SELF")
        EX_INIT_FAILURE       -> Pair(Tipo.PROCESSO_TERMINATO, "INIT_FALLITA")
        EX_PERMISSION_CHANGE  -> Pair(Tipo.PROCESSO_TERMINATO, "CAMBIO_PERMESSI")
        EX_EXCESSIVE_RESOURCE -> Pair(Tipo.PROCESSO_TERMINATO, "RISORSE_ECCESSIVE")
        EX_DEPENDENCY_DIED    -> Pair(Tipo.PROCESSO_TERMINATO, "DIPENDENZA_MORTA")
        EX_OTHER              -> Pair(Tipo.PROCESSO_TERMINATO, "OTHER")
        EX_FREEZER            -> Pair(Tipo.PROCESSO_TERMINATO, "FREEZER")
        EX_PACKAGE_STATE      -> Pair(Tipo.PROCESSO_TERMINATO, "STATO_PACCHETTO")
        EX_PACKAGE_UPDATED    -> Pair(Tipo.PROCESSO_TERMINATO, "AGGIORNAMENTO_APP")
        EX_UNKNOWN            -> Pair(Tipo.PROCESSO_TERMINATO, "UNKNOWN")
        else                  -> Pair(Tipo.PROCESSO_TERMINATO, "UNKNOWN(${u.ragione})")
    }

    fun nomeUscita(u: Uscita?): String =
        if (u == null) "nessuna" else leggiUscita(u).second + "/st=" + u.stato

    fun classifica(i: Ingresso): Esito {
        val (prec, nota0) = valida(i.marker, i.ora)
        val m = i.marker

        if (m != null && i.avvioIdCorrente > 0L && m.avvioId == i.avvioIdCorrente &&
            (prec != Precedente.ILLEGGIBILE)) {
            return Esito(Tipo.AVVIO_NORMALE, prec, Boot.UGUALE, Azione.NESSUNA, 0L, "-",
                false, -1L, 0L, true, "stesso processo: nessuna interruzione")
        }

        val bOk = battitoOk(i.battito, i.ora)
        val mAttivoValido = (prec == Precedente.STANDBY || prec == Precedente.VERIFY || prec == Precedente.DRIVE)
        val mScritto = if (mAttivoValido && m != null) m.scrittoMs else 0L
        val bWall = if (bOk) i.battito!!.wallMs else 0L

        val refBoot: Long
        var refMono = 0L
        if (bOk && i.battito!!.bootId > 0L && bWall >= mScritto) {
            refBoot = i.battito.bootId
            refMono = i.battito.monoMs
        } else if (mAttivoValido && m != null) {
            refBoot = m.bootId
        } else if (bOk && i.battito!!.bootId > 0L) {
            refBoot = i.battito.bootId
            refMono = i.battito.monoMs
        } else {
            refBoot = i.bootVisto
        }
        val boot = confrontaBoot(refBoot, refMono, i.elapsed, i.bootIdOra)

        val ultimoSegnale = maxOf(bWall, mScritto)
        val eta: Long = when {
            ultimoSegnale <= 0L -> -1L
            boot == Boot.UGUALE && refMono > 0L && bWall >= mScritto && i.elapsed >= refMono ->
                i.elapsed - refMono
            else -> maxOf(0L, i.ora - ultimoSegnale)
        }

        val u = i.uscita
        val correlata = u != null && ultimoSegnale > 0L &&
            u.quandoMs >= ultimoSegnale - TOLL_USCITA_MS && u.quandoMs <= i.ora + TOLL_FUTURO_MS

        if (prec == Precedente.NESSUNO) {

            val tipo = if (boot == Boot.CAMBIATO) Tipo.REBOOT else Tipo.AVVIO_NORMALE
            return Esito(tipo, Precedente.NESSUNO, boot, Azione.NESSUNA, 0L, "-",
                correlata, eta, ultimoSegnale, false, nota0)
        }

        if (prec == Precedente.ILLEGGIBILE) {
            val causa = if (correlata) leggiUscita(u!!).second else "NON_DETERMINABILE"
            return Esito(Tipo.NON_DETERMINABILE, Precedente.ILLEGGIBILE, boot, Azione.NESSUNA, 0L, causa,
                correlata, eta, ultimoSegnale, false, nota0)
        }

        val tipo: Tipo
        val causa: String
        if (correlata) {
            val (t, c) = leggiUscita(u!!)
            tipo = t; causa = c
        } else when (boot) {
            Boot.CAMBIATO -> { tipo = Tipo.REBOOT; causa = "REBOOT" }
            Boot.AMBIGUO  -> { tipo = Tipo.NON_DETERMINABILE; causa = "NON_DETERMINABILE(riavvio o salto d'orologio)" }
            Boot.UGUALE   ->

                if (i.segnaleAccensione) { tipo = Tipo.RIAVVIO_ANDROID; causa = "RIAVVIO_ANDROID" }
                else { tipo = Tipo.PROCESSO_TERMINATO; causa = "NON_DETERMINABILE" }
            else          -> { tipo = Tipo.PROCESSO_TERMINATO; causa = "NON_DETERMINABILE" }
        }

        val inCorso = (prec == Precedente.VERIFY || prec == Precedente.DRIVE)
        val recente = eta in 0L..CONTINUITA_MAX_MS
        val azione = if (inCorso && recente) Azione.RECUPERO else Azione.NESSUNA
        val continuita = if (azione == Azione.RECUPERO && prec == Precedente.DRIVE && m != null) m.guidaInizioMs else 0L

        val nota = when {
            inCorso && !recente -> "interruzione troppo vecchia per un recupero"
            else -> nota0
        }
        return Esito(tipo, prec, boot, azione, continuita, causa, correlata, eta, ultimoSegnale, false, nota)
    }

    interface Deposito {
        fun leggiMarker(): Marker?
        fun leggiBattito(): Battito?
        fun leggiBootVisto(): Long
        fun scriviMarkerPulito(avvioId: Long, ora: Long, bootId: Long)
        fun scriviBootVisto(bootId: Long)

        fun scriviUltimaMorte(tipo: String, causa: String, precedente: String, segnaleMs: Long, rilevataMs: Long)
        fun scriviUltimoRecupero(ora: Long)
    }

    private val LOCK = Any()
    private var cache: Esito? = null
    private var cacheAvvio: Long = 0L

    fun dimenticaPerProva() { synchronized(LOCK) { cache = null; cacheAvvio = 0L } }

    fun avviaProcesso(
        dep: Deposito, avvioIdCorrente: Long, ora: Long, elapsed: Long,
        bootIdOra: Long, uscita: Uscita?, segnaleAccensione: Boolean = false
    ): Esito {
        synchronized(LOCK) {
            val c = cache
            if (c != null && cacheAvvio == avvioIdCorrente) return c
            val e = classifica(Ingresso(
                dep.leggiMarker(), dep.leggiBattito(), dep.leggiBootVisto(),
                ora, elapsed, bootIdOra, avvioIdCorrente, uscita, segnaleAccensione))
            if (e.precedente != Precedente.NESSUNO) dep.scriviMarkerPulito(avvioIdCorrente, ora, bootIdOra)
            dep.scriviBootVisto(bootIdOra)
            if (e.precedente != Precedente.NESSUNO && e.tipo != Tipo.AVVIO_NORMALE)
                dep.scriviUltimaMorte(e.tipo.name, e.causa, e.precedente.name.lowercase(), e.ultimoSegnaleMs, ora)
            if (e.azione == Azione.RECUPERO) dep.scriviUltimoRecupero(ora)
            cache = e
            cacheAvvio = avvioIdCorrente
            return e
        }
    }

    fun durata(ms: Long): String {
        if (ms < 0L) return "?"
        val s = ms / 1000
        return when {
            s < 90        -> "${s}s"
            s < 90 * 60   -> "${(s + 30) / 60} min"
            s < 48 * 3600 -> "${(s + 1800) / 3600} ore"
            else          -> "${(s + 43200) / 86400} giorni"
        }
    }

    private fun bootTesto(b: Boot) = when (b) {
        Boot.UGUALE -> "uguale"; Boot.CAMBIATO -> "cambiato"
        Boot.AMBIGUO -> "ambiguo"; Boot.IGNOTO -> "ignoto"
    }

    fun riga(e: Esito, motivo: String, u: Uscita?): String {
        val desc = u?.descrizione?.replace('\n', ' ')?.take(60)
        return "avvio motivo=$motivo precedente=${e.precedente.name.lowercase()} " +
            "boot=${bootTesto(e.boot)} tipo=${e.tipo.name} causa=${e.causa} " +
            "segno_di_vita=${if (e.etaSegnaleMs < 0) "ignoto" else durata(e.etaSegnaleMs) + " fa"} " +
            "uscita=${nomeUscita(u)}${if (u != null && !e.uscitaCorrelata) "(non correlata)" else ""}" +
            (if (desc != null && desc.isNotEmpty()) " desc=\"$desc\"" else "") +
            " azione=${e.azione.name}" +
            (if (e.guidaInizioMs > 0L) " continuita=si" else "") +
            " · ${e.nota}"
    }

    fun diagnosiTesto(tipo: String, causa: String, segnaleMs: Long, ora: Long): String? {
        if (tipo.isEmpty() || tipo == Tipo.AVVIO_NORMALE.name) return null
        val da = if (segnaleMs <= 0L || ora < segnaleMs) "da un momento imprecisato" else "da " + durata(ora - segnaleMs)
        val c = when (tipo) {
            Tipo.REBOOT.name             -> "riavvio del telefono"
            Tipo.RIAVVIO_ANDROID.name    -> "riavvio di Android (il telefono e' rimasto acceso)"
            Tipo.CRASH.name              -> "errore dell'app"
            Tipo.KILL_MEMORIA.name       -> "memoria del telefono"
            Tipo.RICHIESTA_UTENTE.name   -> "chiusura dell'app"
            Tipo.PROCESSO_TERMINATO.name ->
                if (causa.startsWith("AGGIORNAMENTO_APP")) "aggiornamento dell'app"
                else if (causa.startsWith("NON_DETERMINABILE") || causa.startsWith("UNKNOWN") || causa.startsWith("SIGNALED_SIGKILL"))
                    "non determinabile" else "chiusura da parte del sistema"
            else                         -> "non determinabile"
        }
        return "Protezione interrotta $da — causa: $c"
    }
}
