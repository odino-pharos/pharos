package com.pharosapp.pharos

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import com.pharosapp.pharos.logic.PharosRuntimeLogic as L

object PharosRuntime {

    const val PHAROS_BUILD = "3.8.7"

    private const val PREFS = "FlutterSharedPreferences"
    private const val K_STATO = "pharos_rt_stato"
    private const val K_AVVIO = "pharos_rt_avvio_id"
    private const val K_GUIDA = "pharos_rt_guida_inizio_ms"
    private const val K_BOOT = "pharos_rt_boot"
    private const val K_SCRITTO = "pharos_rt_scritto_ms"
    private const val K_BOOT_VISTO = "pharos_rt_boot_visto"
    private const val K_MORTE_TIPO = "pharos_rt_morte_tipo"
    private const val K_MORTE_CAUSA = "pharos_rt_morte_causa"
    private const val K_MORTE_PREC = "pharos_rt_morte_prec"
    private const val K_MORTE_SEGNALE = "pharos_rt_morte_segnale_ms"
    private const val K_MORTE_RILEVATA = "pharos_rt_morte_rilevata_ms"
    private const val K_MORTE_VISTA = "pharos_rt_morte_vista"
    private const val K_MORTE_ACCENSIONE = "pharos_rt_morte_accensione_ms"
    private const val K_RECUPERO = "pharos_rt_recupero_ms"

    private const val MAX_ERRORI_PER_OP = 20

    private const val ORFANA_CONFERMA_MS = 5_000L

    private const val RECUPERO_VALIDITA_MS = 120_000L

    val avvioId: Long = run {
        val r = java.util.Random(System.nanoTime() xor android.os.Process.myPid().toLong())
        val x = r.nextLong() and Long.MAX_VALUE
        if (x < 2L) 2L else x
    }

    fun bootIdOra(): Long = System.currentTimeMillis() - SystemClock.elapsedRealtime()

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun evento(testo: String) {
        try { PharosLog.write(PharosLog.T_RT, testo) } catch (_: Throwable) {   }
    }

    private val conteggioErrori = HashMap<String, Int>()

    fun errore(operazione: String, t: Throwable) {
        val n = synchronized(conteggioErrori) {
            val c = (conteggioErrori[operazione] ?: 0) + 1
            conteggioErrori[operazione] = c
            c
        }
        if (n > MAX_ERRORI_PER_OP) return
        val msg = (t.message ?: "-").replace('\n', ' ').take(80)
        evento("ERRORE op=$operazione tipo=${t.javaClass.simpleName} msg=$msg" +
            if (n == MAX_ERRORI_PER_OP) " · (venti segnalazioni: da qui in silenzio per questa operazione)" else "")
    }

    private class DepositoPrefs(val p: SharedPreferences) : L.Deposito {
        override fun leggiMarker(): L.Marker? = try {
            if (!p.contains(K_STATO)) null
            else L.Marker(p.getString(K_STATO, null), p.getLong(K_AVVIO, 0L), p.getLong(K_GUIDA, 0L),
                p.getLong(K_BOOT, 0L), p.getLong(K_SCRITTO, 0L))
        } catch (_: Throwable) {

            L.Marker("?", 0L, 0L, 0L, 0L)
        }

        override fun leggiBattito(): L.Battito? = try {
            val w = p.getLong(AutoStartService.PREF_HEARTBEAT, 0L)
            val m = p.getLong(AutoStartService.PREF_HEARTBEAT_MONO, 0L)
            val b = p.getLong(AutoStartService.PREF_BOOT_ID, 0L)
            if (w == 0L && m == 0L && b == 0L) null else L.Battito(w, m, b)
        } catch (_: Throwable) { null }

        override fun leggiBootVisto(): Long = try { p.getLong(K_BOOT_VISTO, 0L) } catch (_: Throwable) { 0L }

        override fun scriviMarkerPulito(avvioId: Long, ora: Long, bootId: Long) {
            if (!p.edit().putString(K_STATO, L.ST_PULITO).putLong(K_AVVIO, avvioId).putLong(K_GUIDA, 0L)
                    .putLong(K_BOOT, bootId).putLong(K_SCRITTO, ora).commit())
                errore("marker.pulito", RuntimeException("commit=false"))
        }

        override fun scriviBootVisto(bootId: Long) {
            if (!p.edit().putLong(K_BOOT_VISTO, bootId).commit()) errore("boot.visto", RuntimeException("commit=false"))
        }

        override fun scriviUltimaMorte(tipo: String, causa: String, precedente: String, segnaleMs: Long, rilevataMs: Long) {
            if (!p.edit().putString(K_MORTE_TIPO, tipo).putString(K_MORTE_CAUSA, causa).putString(K_MORTE_PREC, precedente)
                    .putLong(K_MORTE_SEGNALE, segnaleMs).putLong(K_MORTE_RILEVATA, rilevataMs).putBoolean(K_MORTE_VISTA, false)

                    .putLong(K_MORTE_ACCENSIONE, System.currentTimeMillis() - SystemClock.elapsedRealtime())
                    .commit())
                errore("morte.scrittura", RuntimeException("commit=false"))
        }

        override fun scriviUltimoRecupero(ora: Long) {
            if (!p.edit().putLong(K_RECUPERO, ora).commit()) errore("recupero.scrittura", RuntimeException("commit=false"))
        }
    }

    private fun uscitaSistema(ctx: Context): L.Uscita? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
            val lista = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 8) ?: return null
            var migliore: android.app.ApplicationExitInfo? = null
            for (x in lista) {
                if (x.processName != ctx.packageName) continue
                if (migliore == null || x.timestamp > migliore.timestamp) migliore = x
            }
            migliore?.let { L.Uscita(it.reason, it.timestamp, it.status, it.description) }
        } catch (t: Throwable) { errore("ApplicationExitInfo", t); null }
    }

    class Foto(
        val risparmio: Boolean?, val idle: Boolean?, val schermoAcceso: Boolean?, val esenteBatteria: Boolean?,
        val bgRestricted: Boolean?, val bucket: Int, val memDispMb: Long, val memTotMb: Long, val memBassa: Boolean?,
        val battPct: Int, val carica: Boolean?
    ) {
        private fun sn(b: Boolean?) = when (b) { true -> "si"; false -> "no"; null -> "n/d" }
        fun bucketNome(): String = when (bucket) {
            10 -> "ACTIVE"; 20 -> "WORKING_SET"; 30 -> "FREQUENT"; 40 -> "RARE"; 45 -> "RESTRICTED"
            -1 -> "n/d"; else -> "ALTRO($bucket)"
        }
        fun testo(): String =
            "risparmio=${sn(risparmio)} idle=${sn(idle)} schermo=${if (schermoAcceso == null) "n/d" else if (schermoAcceso) "acceso" else "spento"} " +
            "esente_batteria=${sn(esenteBatteria)} bg_limitato=${sn(bgRestricted)} bucket=${bucketNome()} " +
            "mem=${if (memDispMb < 0) "n/d" else "$memDispMb/${memTotMb}MB"} mem_bassa=${sn(memBassa)} " +
            "batt=${if (battPct < 0) "n/d" else "$battPct%"} carica=${sn(carica)}"
    }

    fun fotografia(ctx: Context): Foto {
        var risparmio: Boolean? = null; var idle: Boolean? = null; var schermo: Boolean? = null; var esente: Boolean? = null
        try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                risparmio = pm.isPowerSaveMode
                idle = pm.isDeviceIdleMode
                schermo = pm.isInteractive
                esente = pm.isIgnoringBatteryOptimizations(ctx.packageName)
            }
        } catch (t: Throwable) { errore("foto.energia", t) }

        var bgRestr: Boolean? = null; var bucket = -1
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) bgRestr = am.isBackgroundRestricted
            } catch (t: Throwable) { errore("foto.bgRestricted", t) }
            try {
                val us = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                if (us != null) bucket = us.appStandbyBucket
            } catch (t: Throwable) { errore("foto.bucket", t) }
        }

        var disp = -1L; var tot = -1L; var bassa: Boolean? = null
        try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                disp = mi.availMem / (1024 * 1024); tot = mi.totalMem / (1024 * 1024); bassa = mi.lowMemory
            }
        } catch (t: Throwable) { errore("foto.memoria", t) }

        var pct = -1; var carica: Boolean? = null
        try {
            val bi = ctx.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (bi != null) {
                val lv = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val sc = bi.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (lv >= 0 && sc > 0) pct = lv * 100 / sc
                carica = bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            }
        } catch (t: Throwable) { errore("foto.batteria", t) }

        return Foto(risparmio, idle, schermo, esente, bgRestr, bucket, disp, tot, bassa, pct, carica)
    }

    @Volatile private var avviato = false
    @Volatile var esito: L.Esito? = null
        private set
    @Volatile var motivoAvvio: String = "?"
        private set
    @Volatile private var recuperoPendente = false
    @Volatile private var recuperoGuidaInizioMs = 0L
    @Volatile private var recuperoScadeElapsedMs = 0L
    @Volatile private var aperturaLoggata = false

    fun avvia(ctx: Context, motivo: String): L.Esito? {
        synchronized(this) {
            if (avviato) return esito
            avviato = true
            motivoAvvio = motivo
        }
        return try {
            val app = ctx.applicationContext

            PharosAvvio.fotografiaAvvio(app)
            PharosLog.init(app)
            val u = uscitaSistema(app)
            val e = L.avviaProcesso(DepositoPrefs(prefs(app)), avvioId, System.currentTimeMillis(),
                SystemClock.elapsedRealtime(), bootIdOra(), u, segnaleAccensione = (motivo == "boot"))
            esito = e
            evento(L.riga(e, motivo, u) + " · " + fotografia(app).testo())
            if (e.azione == L.Azione.RECUPERO) {
                recuperoPendente = true
                recuperoGuidaInizioMs = e.guidaInizioMs
                recuperoScadeElapsedMs = SystemClock.elapsedRealtime() + RECUPERO_VALIDITA_MS
                evento("RECUPERO richiesto: la Sentinella fara' subito una verifica GPS (stessi gate di sempre) · " +
                    (if (e.guidaInizioMs > 0L) "continuita' con la guida iniziata alle " + orario(e.guidaInizioMs)
                     else "nessuna continuita' (non c'era una guida in corso)"))
            }
            e
        } catch (t: Throwable) {
            errore("avvia", t)
            null
        }
    }

    private fun orario(ms: Long): String = try {
        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(ms))
    } catch (_: Throwable) { "?" }

    fun consumaRecupero(): Long {
        synchronized(this) {
            if (!recuperoPendente) return -1L
            recuperoPendente = false
            val g = recuperoGuidaInizioMs
            recuperoGuidaInizioMs = 0L
            if (SystemClock.elapsedRealtime() > recuperoScadeElapsedMs) {
                evento("RECUPERO scaduto: la Sentinella e' partita dopo piu' di ${RECUPERO_VALIDITA_MS / 1000}s dall'avvio del processo, non lo eseguo")
                return -1L
            }
            return g
        }
    }

    fun annullaRecupero(motivo: String) {
        synchronized(this) {
            if (!recuperoPendente) return
            recuperoPendente = false
            recuperoGuidaInizioMs = 0L
        }
        evento("RECUPERO annullato: $motivo")
    }

    @Volatile private var ultimoMarker: String? = null

    fun marca(ctx: Context, stato: String, guidaInizioMs: Long = 0L) {
        val chiave = "$stato|${if (stato == L.ST_DRIVE) guidaInizioMs else 0L}"
        synchronized(this) {
            if (chiave == ultimoMarker) return
            ultimoMarker = chiave
        }
        try {
            val ok = prefs(ctx).edit().putString(K_STATO, stato).putLong(K_AVVIO, avvioId)
                .putLong(K_GUIDA, if (stato == L.ST_DRIVE) guidaInizioMs else 0L)
                .putLong(K_BOOT, bootIdOra()).putLong(K_SCRITTO, System.currentTimeMillis()).commit()
            if (!ok) throw RuntimeException("commit=false")
        } catch (t: Throwable) {
            synchronized(this) { ultimoMarker = null }
            errore("marca($stato)", t)
        }
    }

    fun pulisci(ctx: Context, motivo: String) {
        synchronized(this) {
            if (ultimoMarker == "|0") return
            ultimoMarker = "|0"
        }
        try {
            val ok = prefs(ctx).edit().putString(K_STATO, L.ST_PULITO).putLong(K_AVVIO, avvioId).putLong(K_GUIDA, 0L)
                .putLong(K_BOOT, bootIdOra()).putLong(K_SCRITTO, System.currentTimeMillis()).commit()
            if (!ok) throw RuntimeException("commit=false")
        } catch (t: Throwable) {
            synchronized(this) { ultimoMarker = null }
            errore("pulisci($motivo)", t)
        }
    }

    @Volatile private var avvisoSpentaTolto = false

    fun battito(ctx: Context) {
        PharosAvvio.vivo(ctx)

        if (!avvisoSpentaTolto || RipartenzaJob.avvisoSpentaMostrato) {
            avvisoSpentaTolto = true; RipartenzaJob.avvisoSpentaMostrato = false
            try { RipartenzaJob.togliAvvisoSpenta(ctx.applicationContext) } catch (_: Throwable) { }
        }
        try {
            prefs(ctx).edit()
                .putLong(AutoStartService.PREF_HEARTBEAT, System.currentTimeMillis())
                .putLong(AutoStartService.PREF_HEARTBEAT_MONO, SystemClock.elapsedRealtime())
                .putLong(AutoStartService.PREF_BOOT_ID, bootIdOra())
                .apply()
        } catch (t: Throwable) { errore("battito", t) }
    }

    fun cancellaBattito(ctx: Context) {
        try {
            prefs(ctx).edit().remove(AutoStartService.PREF_HEARTBEAT)
                .remove(AutoStartService.PREF_HEARTBEAT_MONO).remove(AutoStartService.PREF_BOOT_ID).commit()
        } catch (t: Throwable) { errore("battito.cancella", t) }
    }

    fun servizioDistrutto(ctx: Context, nome: String) {
        evento("SERVIZIO DISTRUTTO DAL SISTEMA (il processo e' vivo): $nome · ${fotografia(ctx).testo()}")
    }

    private var orfanaDaMs = 0L

    fun controllaVpnOrfana(ctx: Context, fonte: String): Boolean {
        val orfana = PharosVpnService.running && !DriveService.isRunning
        val ora = SystemClock.elapsedRealtime()
        synchronized(this) {
            if (!orfana) { orfanaDaMs = 0L; return false }
            if (orfanaDaMs == 0L) {
                orfanaDaMs = ora
                evento("VPN: sospetta orfana (attiva senza Guardiano) · fonte=$fonte · ricontrollo fra poco")
                return false
            }
            if (ora - orfanaDaMs < ORFANA_CONFERMA_MS) return false
            orfanaDaMs = 0L
        }
        evento("VPN ORFANA: attiva senza Guardiano (fonte=$fonte) — la spengo. Stato VPN=${PharosVpnService.stato}")
        spegniVpn(ctx, "orfana")
        return true
    }

    fun spegniVpn(ctx: Context, motivo: String) {
        try {
            ctx.applicationContext.startService(Intent(ctx.applicationContext, PharosVpnService::class.java).apply {
                action = PharosVpnService.ACTION_STOP
            })
        } catch (t: Throwable) { errore("spegniVpn($motivo)", t) }
    }

    private const val K_ULTIMO_TRAGITTO = "ultimo_tragitto_fine_ms"
    fun tragittoSalvato(ctx: Context, fineMs: Long) {
        try { prefs(ctx).edit().putLong(K_ULTIMO_TRAGITTO, fineMs).apply() } catch (_: Throwable) { }
    }

    fun diagnosi(ctx: Context): Map<String, Any?>? = try {
        val p = prefs(ctx)
        val tipo = p.getString(K_MORTE_TIPO, "") ?: ""
        if (tipo.isEmpty() || p.getBoolean(K_MORTE_VISTA, true)) null
        else {
            val causa = p.getString(K_MORTE_CAUSA, "") ?: ""
            val ril = p.getLong(K_MORTE_RILEVATA, 0L)
            val battRistretta: Boolean? = try {
                if (android.os.Build.VERSION.SDK_INT >= 23)
                    (ctx.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager)?.isIgnoringBatteryOptimizations(ctx.packageName)?.not()
                else false
            } catch (_: Throwable) { null }

            val puoDipendereDallaBatteria = tipo == L.Tipo.KILL_MEMORIA.name || tipo == L.Tipo.NON_DETERMINABILE.name ||
                (tipo == L.Tipo.PROCESSO_TERMINATO.name && !causa.startsWith("AGGIORNAMENTO_APP"))
            val azione = if (puoDipendereDallaBatteria && battRistretta == true) "batteria" else ""
            val tragittoDopo = ril > 0L && p.getLong(K_ULTIMO_TRAGITTO, 0L) > ril
            if (tragittoDopo && azione.isEmpty()) {
                p.edit().putBoolean(K_MORTE_VISTA, true).apply()
                evento("SCHEDA INTERRUZIONE tolta da sola: Φάρος ha protetto un tragitto dopo l'interruzione ($tipo)")
                null
            } else mapOf(
                "tipo" to tipo,
                "causa" to causa,
                "precedente" to (p.getString(K_MORTE_PREC, "") ?: ""),
                "segnaleMs" to p.getLong(K_MORTE_SEGNALE, 0L),
                "rilevataMs" to ril,
                "accensioneMs" to p.getLong(K_MORTE_ACCENSIONE, 0L),

                "daSola" to (p.getLong(K_MORTE_ACCENSIONE, 0L).let { acc ->
                    if (acc > 0L && Math.abs(acc - (System.currentTimeMillis() - SystemClock.elapsedRealtime())) < 60_000L)
                        PharosAvvio.ripartitaDaSolaQuestaAccensione(ctx) else null }),

                "marca" to android.os.Build.MANUFACTURER.lowercase(),
                "azione" to azione
            )
        }
    } catch (t: Throwable) { errore("diagnosi", t); null }

    fun registraTermina(ctx: Context, daMs: Long) {
        try {
            val ora = System.currentTimeMillis()
            if (daMs <= 0L || daMs > ora) return
            if (!prefs(ctx).edit().putString(K_MORTE_TIPO, "TERMINA_UTENTE").putString(K_MORTE_CAUSA, "TERMINA")
                    .putString(K_MORTE_PREC, "").putLong(K_MORTE_SEGNALE, daMs).putLong(K_MORTE_RILEVATA, ora)
                    .putBoolean(K_MORTE_VISTA, false).putLong(K_MORTE_ACCENSIONE, 0L).commit())
                errore("termina.scrittura", RuntimeException("commit=false"))
            val f = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.ITALY)
            evento("apertura app · ascolto automatico spento per «Termina» (dal ${f.format(java.util.Date(daMs))} al ${f.format(java.util.Date(ora))})")
        } catch (t: Throwable) { errore("termina.registra", t) }
    }

    fun diagnosiVista(ctx: Context) {
        try { prefs(ctx).edit().putBoolean(K_MORTE_VISTA, true).apply() } catch (t: Throwable) { errore("diagnosi.vista", t) }
    }

    fun diagnosiSuApertura(ctx: Context) {
        synchronized(this) { if (aperturaLoggata) return; aperturaLoggata = true }
        try {
            val p = prefs(ctx)
            val tipo = p.getString(K_MORTE_TIPO, "") ?: ""
            if (tipo.isEmpty() || p.getBoolean(K_MORTE_VISTA, true)) return

            val ril = p.getLong(K_MORTE_RILEVATA, 0L)
            val t = L.diagnosiTesto(tipo, p.getString(K_MORTE_CAUSA, "") ?: "", p.getLong(K_MORTE_SEGNALE, 0L),
                                    if (ril > 0L) ril else System.currentTimeMillis())

            val seg = p.getLong(K_MORTE_SEGNALE, 0L); val fine = if (ril > 0L) ril else System.currentTimeMillis()
            val f = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.ITALY)
            val quando = if (seg > 0L) " (dal ${f.format(java.util.Date(seg))} al ${f.format(java.util.Date(fine))})" else ""
            if (t != null) evento("apertura app · $t$quando")
        } catch (t: Throwable) { errore("diagnosi.apertura", t) }
    }

    fun spiega(ctx: Context): String {
        val parti = ArrayList<String>()
        try {
            val e = esito
            if (e != null && e.precedente != L.Precedente.NESSUNO)
                parti.add("all'ultimo avvio: precedente=${e.precedente.name.lowercase()} tipo=${e.tipo.name} causa=${e.causa}")
            val p = prefs(ctx)
            val bootBeat = p.getLong(AutoStartService.PREF_BOOT_ID, 0L)
            val monoBeat = p.getLong(AutoStartService.PREF_HEARTBEAT_MONO, 0L)
            if (bootBeat > 0L) {
                val b = L.confrontaBoot(bootBeat, monoBeat, SystemClock.elapsedRealtime(), bootIdOra())
                parti.add(when (b) {
                    L.Boot.CAMBIATO -> "telefono riavviato dopo l'ultimo battito"
                    L.Boot.UGUALE   -> "nessun riavvio dopo l'ultimo battito: servizio morto senza riavvio rilevato"
                    L.Boot.AMBIGUO  -> "riavvio o salto d'orologio: non determinabile"
                    L.Boot.IGNOTO   -> "riavvio: non determinabile"
                })
            } else parti.add("nessun battito registrato (mai avviata o spenta a mano)")
        } catch (t: Throwable) { errore("spiega", t); parti.add("spiegazione non disponibile") }
        return parti.joinToString(" · ")
    }

    fun statoRuntime(ctx: Context): Map<String, Any?> {
        val f = fotografia(ctx)
        val e = esito
        val p = try { prefs(ctx) } catch (_: Throwable) { null }
        fun l(k: String): Long = try { p?.getLong(k, 0L) ?: 0L } catch (_: Throwable) { 0L }
        fun s(k: String): String = try { p?.getString(k, "") ?: "" } catch (_: Throwable) { "" }
        return mapOf(
            "rtMotivo" to motivoAvvio,
            "rtTipo" to (e?.tipo?.name ?: "n/d"),
            "rtPrecedente" to (e?.precedente?.name?.lowercase() ?: "n/d"),
            "rtBoot" to (e?.boot?.name?.lowercase() ?: "n/d"),
            "rtCausa" to (e?.causa ?: "n/d"),
            "rtAvvioId" to avvioId.toString(),
            "rtBootId" to bootIdOra(),
            "rtUltimoRecupero" to l(K_RECUPERO),
            "rtMorteTipo" to s(K_MORTE_TIPO),
            "rtMorteCausa" to s(K_MORTE_CAUSA),
            "rtMorteSegnaleMs" to l(K_MORTE_SEGNALE),
            "rtMorteRilevataMs" to l(K_MORTE_RILEVATA),
            "rtEsenteBatteria" to f.esenteBatteria,
            "rtBgLimitato" to f.bgRestricted,
            "rtBucket" to f.bucketNome(),
            "rtRisparmio" to f.risparmio,
            "rtIdle" to f.idle,
            "rtMemDispMb" to f.memDispMb,
            "rtMemTotMb" to f.memTotMb,
            "rtMemBassa" to f.memBassa,
            "rtBattPct" to f.battPct,
            "rtCarica" to f.carica,
            "rtVpnAttiva" to PharosVpnService.running,
            "rtVpnStato" to PharosVpnService.stato,
            "rtVpnEsito" to PharosVpnService.ultimoEsito,
            "rtVpnOrfana" to (PharosVpnService.running && !DriveService.isRunning),
            "rtSpiegazione" to spiega(ctx)
        )
    }
}
