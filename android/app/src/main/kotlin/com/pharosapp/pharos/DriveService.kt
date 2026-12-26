package com.pharosapp.pharos

import android.app.*
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.*
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import com.pharosapp.pharos.logic.PharosMotionLogic
import com.pharosapp.pharos.logic.StatoViaggio
import com.pharosapp.pharos.logic.PharosDriveLogic
import com.pharosapp.pharos.motore30.ConfermaSpostamento
import org.json.JSONArray
import org.json.JSONObject
import java.util.*

class DriveService : Service() {

    enum class DriveState { IDLE, DRIVING, SLOWING, READY }

    companion object {
        const val CH_ID          = "pharos_ch"
        const val NOTIF_ID       = 1001
        const val ACTION_START   = "com.example.sereno.DRIVE_START"
        const val ACTION_STOP    = "com.example.sereno.DRIVE_STOP"
        const val ACTION_ARRIVED = "com.example.sereno.ARRIVED"

        const val ACTION_STOP_GESTO = "com.pharosapp.pharos.DRIVE_STOP_GESTO"

        const val ACTION_STOP_BARRA = "com.pharosapp.pharos.DRIVE_STOP_BARRA"

        const val ACTION_AGGIORNA_NOTIFICA = "com.pharosapp.pharos.DRIVE_AGGIORNA_NOTIFICA"

        const val ACTION_NOTIFICA_TOLTA = "com.pharosapp.pharos.DRIVE_NOTIFICA_TOLTA"

        const val ACTION_KILL_UI = "com.pharosapp.pharos.KILL_UI"

        const val EXTRA_KILL_UI  = "pharos_kill_ui"

        const val EXTRA_ETA_INIZIO_MS  = "pharos_eta_inizio_ms"

        const val EXTRA_METRI_INIZIALI = "pharos_metri_iniziali"

        const val EXTRA_RIPRESA_INIZIO_MS = "pharos_ripresa_inizio_ms"

        const val EXTRA_DA_SENTINELLA = "pharos_da_sentinella"

        const val PHAROS_BUILD = "3.8.7"

        const val INACTIVITY_LIMIT_MS = com.pharosapp.pharos.logic.PausaGesto.DURATA_MS

        const val TETTO_ASSOLUTO_MS   = 45 * 60_000L

        const val TETTO_PARACADUTE_MS = INACTIVITY_LIMIT_MS

        const val CAMMINO_FRESCO_MS   = 20_000L

        @Volatile var tragittoAperto = false

        const val INACT_MOVE_M        = 100f

        const val VOCE_ATTESA_MAX_MS = 15_000L

        const val INACT_STALL_MS      = 5 * 60_000L

        const val COUNTDOWN_SHOW_MS   = 3 * 60_000L

        const val GPS_LOST_MS         = 15_000L

        val LOCK = Any()

        @Volatile var state          = DriveState.IDLE
        @Volatile var speedKmh       = 0.0

        @Volatile var velocitaIncerta = false

        @Volatile var fixVelocitaIncerta = 0
        @Volatile var avgSpeedKmh    = 0.0
        @Volatile var sessionStartMs = 0L

        @Volatile var sessionMaxKmh = 0.0
        @Volatile var sessionKm      = 0.0
        @Volatile var vpnActive      = false
        @Volatile var isRunning      = false

        @Volatile var zeroSinceMs    = 0L
        @Volatile var gpsLost        = false

        @Volatile var gpsPersoDalMs  = 0L
        @Volatile var hadFirstFix    = false
        @Volatile var lastFixMs      = 0L
        @Volatile var closingInMs    = -1L

        @Volatile var killUiRequested = false
        @Volatile var killUiAtMs      = 0L
        const val KILL_UI_VALID_MS    = 2_500L

        fun killUiPending(): Boolean =
            killUiRequested && (SystemClock.elapsedRealtime() - killUiAtMs) <= KILL_UI_VALID_MS

        fun clearKillUi() { killUiRequested = false; killUiAtMs = 0L }

        fun chiudiInterfaccia(ctx: Context) {
            killUiRequested = true
            killUiAtMs = SystemClock.elapsedRealtime()

            try { ctx.sendBroadcast(Intent(ACTION_KILL_UI).setPackage(ctx.packageName).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)) } catch (_: Exception) {}
            try {
                val ki = Intent(ctx, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_KILL_UI, true)
                }
                ctx.startActivity(ki)
            } catch (_: Exception) {}
        }

        fun resetStatics() {
            synchronized(LOCK) {
                state = DriveState.IDLE; speedKmh = 0.0; avgSpeedKmh = 0.0
                sessionStartMs = 0L; sessionKm = 0.0; sessionMaxKmh = 0.0; vpnActive = false; fixVelocitaIncerta = 0; velocitaIncerta = false
                zeroSinceMs = 0L; gpsLost = false; gpsPersoDalMs = 0L; hadFirstFix = false; lastFixMs = 0L; closingInMs = -1L
            }
        }
    }

    private val handler      = Handler(Looper.getMainLooper())
    private val speedHistory = ArrayDeque<Pair<Long, Double>>()
    private var lastLoc      : Location? = null

    private var fixRiferimento: Location? = null
    private var riferimentoDaMs: Long = 0L

    private val RIFERIMENTO_MAX_MS = 60_000L

    private var frenoNegavaSosta = false
    private var aboveThreshMs= 0L
    private var locMgr       : LocationManager? = null
    private var listening    = false
    private var idleAnchor : Location? = null
    private var idleAnchorMs = 0L

    private var inactAnchor: Location? = null
    private var lastRealMoveMs = 0L
    private var ultimaVelocitaDaGuidaMs = 0L
    private var prontoAnnunciatoPer = -1L
    private var graziaScrittaPer = -1L
    private var contoNonAzzeratoScritto = -1L

    private var frozenLogged = false

    private var guidaCongelata = false

    private var fermoDaMs = 0L

    private var inizioRetrodatatoMs = 0L

    private var ripresaInizioWallMs = 0L

    private var metriPrimaDelGuardiano = 0f

    private var ultimaPrecisioneM = -1f

    private fun qualitaGps(now: Long): PharosMotionLogic.Qualita {
        val acceso = try {
            (getSystemService(Context.LOCATION_SERVICE) as? LocationManager)
                ?.isProviderEnabled(LocationManager.GPS_PROVIDER) ?: false
        } catch (_: Exception) { false }
        val da = if (lastFixMs > 0L) now - lastFixMs else -1L
        val q = PharosMotionLogic.qualitaSegnale(acceso, da, ultimaPrecisioneM, 35f, GPS_LOST_MS)

        return if (q == PharosMotionLogic.Qualita.BUONO && velocitaIncerta) PharosMotionLogic.Qualita.INCERTO else q
    }

    private var lastAccelSpeed = 0.0
    private var lastAccelMs    = 0L
    private var lastAccelKmhS: Double? = null
    private var speedLogCounter = 0
    private var tts          : TextToSpeech? = null
    private var ttsReady     = false

    @Volatile private var voceInAttesa: String? = null
    private var voceInAttesaMs = 0L
    private var pendingStop  = false

    private var sentinellaRiarmata = false

    private val locListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) = handleLocation(loc)
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {

            PharosLog.write(PharosLog.T_GPS, "GPS di sistema RIACCESO dall'utente durante la guida")
        }
        override fun onProviderDisabled(p: String) {

            PharosLog.write(PharosLog.T_GPS, "GPS di sistema SPENTO dall'utente durante la guida")
            synchronized(LOCK) {
                gpsLost = true
                speedKmh = 0.0; avgSpeedKmh = 0.0
                speedHistory.clear()

                if (zeroSinceMs == 0L) { zeroSinceMs = SystemClock.elapsedRealtime(); zeroDaFermo = false; zeroEreditabile = false }
                if (gpsPersoDalMs == 0L) gpsPersoDalMs = SystemClock.elapsedRealtime()
            }
            handler.post { refreshNotif() }
        }
    }

    private var giriTicker = 0

    @Volatile private var autoCloseRichiesto = false

    private val CAUSA_INATTIVITA = "inattivita' (15 min fermo o senza segnale)"
    private var causaChiusura = CAUSA_INATTIVITA

    private var replica: com.pharosapp.pharos.logic.ReplicaPartenza.Stato? = null

    private var replicaPrimoFix: Location? = null

    @Volatile private var chiusuraNonConfermata = false

    private fun valutaReplica(now: Long): Boolean {
        val r0 = replica ?: return false
        if (state != DriveState.IDLE) { replica = null; return false }
        val R = com.pharosapp.pharos.logic.ReplicaPartenza
        purgeOldSpeeds(now)
        val r1 = R.campione(r0, now, if (speedHistory.isEmpty()) Double.NaN else avgSpeedKmh)
        val (r2, esito) = R.valuta(r1, now)
        replica = r2
        return when (esito) {
            com.pharosapp.pharos.logic.ReplicaPartenza.Esito.CONFERMATA -> {
                PharosLog.write(PharosLog.T_STATE, "partenza REPLICATA dal Guardiano: ${r2.letture} letture sopra " +
                    "${R.SOGLIA_KMH} km/h in ${(now - r2.inizioMs) / 1000}s")
                replica = null; false
            }
            com.pharosapp.pharos.logic.ReplicaPartenza.Esito.PROROGATA -> {
                PharosLog.write(PharosLog.T_STATE, "replica: finestra scaduta ma " +
                    (if (r2.maxDistM >= R.PROROGA_DIST_M) "gia' ${"%.0f".format(r2.maxDistM)} m dal primo fix"
                     else "primo fix arrivato da poco") + " — prolungo una volta di ${R.PROROGA_MS / 1000}s")
                false
            }
            com.pharosapp.pharos.logic.ReplicaPartenza.Esito.NON_CONFERMATA -> {
                causaChiusura = "partenza non confermata: ${r2.letture} letture sopra ${R.SOGLIA_KMH} km/h in " +
                    "${(now - r2.inizioMs) / 1000}s" + (if (r2.primoFixMs < 0L) ", nessun fix utilizzabile" else "") +
                    " (non un tragitto: non si salva)"
                chiusuraNonConfermata = true
                replica = null; true
            }
            com.pharosapp.pharos.logic.ReplicaPartenza.Esito.IN_CORSO -> false
        }
    }
    private var arrivoIgnoratoScritto = false

    private var inizioGuidaMs = 0L

    private var sogliaKmhUltima = 10.0

    private var ultimoGpsBuonoKmh = Double.NaN
    private var ultimoGpsBuonoMs = 0L

    private var ultimoMotoVeicoloMs = 0L

    private var rifiutoCamminoScritto: String? = null

    private var paracadute = com.pharosapp.pharos.logic.PharosParacadute.Stato()

    private val ticker = object : Runnable {
        override fun run() {

            val now = SystemClock.elapsedRealtime()
            val close = synchronized(LOCK) {

                giriTicker++

                PharosMisura.gpsBuonoPerAncora =
                    qualitaGps(now) == PharosMotionLogic.Qualita.BUONO

                PharosMisura.battito()
                if (giriTicker % 5 == 0 && qualitaGps(now) != PharosMotionLogic.Qualita.BUONO) {

                    tick(now)
                }
                tragittoAperto = isInSession()

                val perNonConfermata = valutaReplica(now)
                val perInattivita = !perNonConfermata && evaluateInactivity(now)

                val perCammino = !perNonConfermata && arrivoPerCammino(now)

                val perWifi = !perNonConfermata && !perCammino && !perInattivita && arrivoPerWifi(now)
                perNonConfermata || perInattivita || autoCloseRichiesto || perCammino || perWifi
            }
            if (close) { autoCloseRichiesto = false; autoClose(); return }

            if (giriTicker % 60 == 0) PharosRuntime.battito(this@DriveService)
            if (giriTicker % 5 == 0) riconciliaVpn(now)
            handler.post { refreshNotif() }
            handler.postDelayed(this, 1_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        PharosLog.init(this)
        PharosLog.write(PharosLog.T_LIFE, "Guardiano onCreate")
        createChannel()
        locMgr = getSystemService(Context.LOCATION_SERVICE) as? LocationManager

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true

                try { tts?.setPitch(0.88f) } catch (_: Exception) {}

                try {
                    tts?.setAudioAttributes(AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                } catch (_: Exception) {}

                try {
                    tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?)  { handler.post { finalStop() } }
                        @Deprecated("api") override fun onError(id: String?) { handler.post { finalStop() } }
                    })
                } catch (_: Exception) {}

                handler.post {
                    val k = voceInAttesa; voceInAttesa = null
                    if (k != null && SystemClock.elapsedRealtime() - voceInAttesaMs <= VOCE_ATTESA_MAX_MS) speak(k)
                }
            } else {
                voceInAttesa = null
                PharosLog.write(PharosLog.T_ERR, "voce di sistema non disponibile (stato $status): gli avvisi vocali tacciono, resta la notifica")
            }
        }
    }

    private fun finalStop() {
        if (!pendingStop) return
        pendingStop = false
        if (isRunning) return
        stopForeground(STOP_FOREGROUND_REMOVE)

        try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (_: Exception) {}

        riarmaSentinella("a fine chiusura")
        userTerminated = false
        stopSelf()
    }

    private fun riarmaSentinella(quando: String) {
        if (sentinellaRiarmata) return

        if (userTerminated) { sentinellaRiarmata = true; return }
        sentinellaRiarmata = true
        val autoOn = autoStartAttivo()
        if (autoOn) {
            PharosLog.write(PharosLog.T_LIFE,
                "hand-off inverso ($quando): riaccendo la Sentinella per il prossimo viaggio")
            try {
                val i = Intent(this, AutoStartService::class.java).apply {
                    action = AutoStartService.ACTION_START

                    if (chiusuraNonConfermata) putExtra(AutoStartService.EXTRA_NON_CONFERMATA, true)
                }
                chiusuraNonConfermata = false
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                    startForegroundService(i) else startService(i)
            } catch (t: Throwable) {

                PharosRuntime.errore("riarmaSentinella", t)
                PharosRuntime.evento("RIARMO DELLA SENTINELLA FALLITO ($quando): nessun processo e' in ascolto fino alla prossima apertura dell'app o al riavvio")
            }
        } else {

            PharosLog.write(PharosLog.T_LIFE,
                "hand-off inverso NON eseguito ($quando): l'avvio automatico risulta " +
                "SPENTO nelle impostazioni — da qui in poi nessun processo " +
                "Φάρος e' in ascolto finche' l'utente non riapre l'app")
        }
    }

    private fun autoStartAttivo(): Boolean = try {
        getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            .getBoolean(AutoStartService.PREF_ENABLED, false)
    } catch (_: Exception) { false }

    private fun willAnnounce(): Boolean {

        if (!vpnActive && !PharosVpnService.running) return false
        return when (PharosVoce.come(this, PharosVoce.VPN_OFF)) {
            "voce"  -> ttsReady && tts != null
            "suono" -> true
            else    -> false
        }
    }

    private fun hideNotifNow() {
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {

        PharosRuntime.avvia(this, if (intent == null) "sticky-guardiano"
                                  else "guardiano:" + (intent.action?.substringAfterLast('.') ?: "-"))
        PharosLog.write(PharosLog.T_LIFE,
            "Guardiano onStartCommand action=${intent?.action ?: "NULL(rigenerato dal sistema)"} guida_già_attiva=$isRunning")

        if (intent == null) {
            if (autoStartAttivo()) {
                PharosLog.write(PharosLog.T_LIFE,
                    "Guardiano RIGENERATO dal sistema (intent nullo): non riparto una guida " +
                    "che nessuno ha chiesto — passo la mano alla Sentinella")

                try { startForeground(NOTIF_ID, buildNotif()) } catch (t: Throwable) { PharosRuntime.errore("guardiano.startForeground(rinascita)", t) }
                riarmaSentinella("resurrezione del Guardiano")
                try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
                try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (_: Exception) {}
                stopSelf()
                return START_NOT_STICKY
            }
            PharosLog.write(PharosLog.T_LIFE,
                "Guardiano RIGENERATO dal sistema (intent nullo) in modalità MANUALE: " +
                "nessuna Sentinella puo' prendere il posto, riprendo la guardia — " +
                "se non eri in viaggio, questa guardia non l'ha chiesta nessuno")
            startDrive(0L, 0f)
            return if (primoPianoRifiutato) START_NOT_STICKY else START_STICKY
        }

        if (!isRunning && !pendingStop && (intent.action == ACTION_AGGIORNA_NOTIFICA ||
                intent.action == ACTION_NOTIFICA_TOLTA || intent.action == ACTION_ARRIVED)) {
            PharosLog.write(PharosLog.T_LIFE, "Guardiano: comando ${intent.action?.substringAfterLast('.')} arrivato a protezione gia' chiusa — ignorato, mi spengo")
            sentinellaRiarmata = true
            stopSelf(startId); return START_NOT_STICKY
        }
        when (intent.action) {
            ACTION_AGGIORNA_NOTIFICA -> { if (isRunning) { createChannel(); refreshNotif() }; return START_STICKY }
            ACTION_NOTIFICA_TOLTA -> {

                if (isRunning && !userTerminated && !pendingStop) {
                    PharosLog.write(PharosLog.T_LIFE, "notifica della protezione TOLTA (dall'utente o dal sistema) — rimessa (stato=$state vpn=$vpnActive)")
                    createChannel(); refreshNotif()
                }
                return START_STICKY
            }
            ACTION_STOP    -> { stopDrive();  return START_NOT_STICKY }
            ACTION_STOP_GESTO -> { fermaPerGesto("GESTO D'EMERGENZA", "gesto d'emergenza"); return START_NOT_STICKY }
            ACTION_STOP_BARRA -> { fermaPerGesto("BARRA ROSSA", "barra rossa"); return START_NOT_STICKY }
            ACTION_ARRIVED -> { arrived();    return START_STICKY }
            ACTION_START   -> startDrive(
                intent?.getLongExtra(EXTRA_ETA_INIZIO_MS, 0L) ?: 0L,
                intent?.getFloatExtra(EXTRA_METRI_INIZIALI, 0f) ?: 0f,
                intent?.getLongExtra(EXTRA_RIPRESA_INIZIO_MS, 0L) ?: 0L,
                intent?.getBooleanExtra(EXTRA_DA_SENTINELLA, false) ?: false)
            else           -> startDrive(0L, 0f)
        }
        return if (primoPianoRifiutato) START_NOT_STICKY else START_STICKY
    }

    private var userTerminated = false

    private var primoPianoRifiutato = false

    private fun startDrive(etaInizioMs: Long = 0L, metriIniziali: Float = 0f, ripresaInizioMs: Long = 0L,
                           daSentinella: Boolean = false) {
        pendingStop = false
        if (isRunning) { refreshNotif(); return }

        try { startForeground(NOTIF_ID, buildNotif()) }
        catch (t: Throwable) {

            PharosRuntime.errore("guardiano.startForeground", t)
            PharosLog.write(PharosLog.T_ERR, "Guardiano: Android ha RIFIUTATO il primo piano (${t.javaClass.simpleName}) — protezione NON avviata, avviso l'utente")
            RipartenzaJob.avvisaGuardianoRifiutato(applicationContext)
            primoPianoRifiutato = true
            stopSelf()
            return
        }

        if (!PharosLegale.accettato(this)) {
            PharosLegale.avvioRifiutato(this, "Guardiano")
            primoPianoRifiutato = true
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
            stopSelf()
            return
        }

        PharosPausa.annulla(this, "protezione avviata")
        RipartenzaJob.togliAvvisoGuardianoRifiutato(applicationContext)

        if (sessionStartMs != 0L) PharosLog.write(PharosLog.T_STATE, "record di un tragitto precedente trovato all'avvio — azzerato (gia' salvato alla chiusura)")
        sessionStartMs = 0L; sessionKm = 0.0; sessionMaxKmh = 0.0; fixVelocitaIncerta = 0; velocitaIncerta = false

        inizioRetrodatatoMs = if (etaInizioMs in 1L..120_000L) etaInizioMs else 0L
        metriPrimaDelGuardiano = if (metriIniziali in 0f..2_000f) metriIniziali else 0f

        ripresaInizioWallMs = 0L
        val ripresaDurata = com.pharosapp.pharos.logic.PharosRuntimeLogic.ripresaDurata(ripresaInizioMs, System.currentTimeMillis())
        if (ripresaDurata > 0L) {
            inizioRetrodatatoMs = ripresaDurata
            ripresaInizioWallMs = ripresaInizioMs
            metriPrimaDelGuardiano = 0f
            PharosLog.write(PharosLog.T_STATE, "RIPRESA di una guida interrotta: inizio del record retrodatato di ${ripresaDurata / 1000}s " +
                "(i metri fatti prima dell'interruzione non sono noti)")
        } else if (ripresaInizioMs > 0L) {
            PharosRuntime.evento("RIPRESA ignorata: l'inizio indicato non e' credibile (${ripresaInizioMs})")
        }

        PharosRuntime.annullaRecupero("Guardiano acceso")

        PharosRuntime.marca(this, com.pharosapp.pharos.logic.PharosRuntimeLogic.ST_DRIVE,
            System.currentTimeMillis() - inizioRetrodatatoMs)
        PharosLog.guardSeparator(PharosLog.nextGuardNumber())
        PharosLog.write(PharosLog.T_LIFE, "Guardiano ATTIVO (guida iniziata)")

        synchronized(LOCK) {
            replica = if (daSentinella) com.pharosapp.pharos.logic.ReplicaPartenza.nuova(SystemClock.elapsedRealtime()) else null
            replicaPrimoFix = null; chiusuraNonConfermata = false
        }
        if (daSentinella) PharosLog.write(PharosLog.T_STATE, "partenza da REPLICARE: servono " +
            "${com.pharosapp.pharos.logic.ReplicaPartenza.LETTURE} letture del Guardiano sopra " +
            "${com.pharosapp.pharos.logic.ReplicaPartenza.SOGLIA_KMH} km/h (media 15 s, una ogni " +
            "${com.pharosapp.pharos.logic.ReplicaPartenza.CAMPIONE_MS / 1000} s) entro " +
            "${com.pharosapp.pharos.logic.ReplicaPartenza.FINESTRA_MS / 1000} s, altrimenti partenza non confermata")

        PharosMisura.avvia(this, "Guardiano")

        PharosMisura.nuovoTragitto()
        isRunning = true
        userTerminated = false

        sentinellaRiarmata = false

        if (AutoStartService.running) {
            try {
                startService(Intent(this, AutoStartService::class.java).apply {
                    action = AutoStartService.ACTION_STOP
                })
            } catch (t: Throwable) { PharosRuntime.errore("handoff.fermaSentinella", t) }
        }
        synchronized(LOCK) {

            idleAnchor = null; idleAnchorMs = 0L
            inactAnchor = null; lastRealMoveMs = 0L
            frozenLogged = false; guidaCongelata = false; fermoDaMs = 0L
            state = DriveState.IDLE
            aboveThreshMs = 0L; zeroSinceMs = 0L
            sostaAssolutaDaMs = 0L; margineDatoPerMs = 0L; zeroEreditabile = false
            speedKmh = 0.0; avgSpeedKmh = 0.0
            speedHistory.clear(); lastLoc = null

            gpsLost = false; gpsPersoDalMs = 0L; hadFirstFix = false; lastFixMs = SystemClock.elapsedRealtime(); closingInMs = -1L
        }
        startForeground(NOTIF_ID, buildNotif())
        startLocationUpdates()
        handler.postDelayed(ticker, 1_000)
    }

    private fun startLocationUpdates() {
        if (listening) return
        val mgr = locMgr ?: return
        try {
            val fine = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                       android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!fine) {
                PharosLog.write(PharosLog.T_ERR, "Guardiano NON puo' leggere il GPS: permesso posizione NEGATO")
                return
            }

            val bg = checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
                     android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!bg) PharosLog.write(PharosLog.T_ERR,
                "permesso posizione IN BACKGROUND non concesso (\"Consenti sempre\"): il GPS può essere limitato")

            if (!mgr.isProviderEnabled(LocationManager.GPS_PROVIDER))
                PharosLog.write(PharosLog.T_ERR, "Guardiano avviato ma GPS di sistema SPENTO: nessuna misura finche' non lo si riaccende (resto in ascolto)")

            mgr.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locListener, Looper.getMainLooper())

            listening = true
        } catch (t: Throwable) {

            PharosRuntime.errore("guardiano.requestLocationUpdates", t)
        }
    }

    private fun handleLocation(loc: Location) {

        if (loc.provider != LocationManager.GPS_PROVIDER) return
        if (!loc.hasAccuracy()) return

        val now = SystemClock.elapsedRealtime()

        synchronized(LOCK) {

            if (gpsLost) PharosLog.write(PharosLog.T_GPS, "segnale GPS RITROVATO")
            gpsLost     = false
            gpsPersoDalMs = 0L
            hadFirstFix = true
            lastFixMs   = now

            ultimaPrecisioneM = if (loc.hasAccuracy()) loc.accuracy else -1f
            if (!PharosMotionLogic.fixUtilizzabile(loc.hasAccuracy(), loc.accuracy, 35f)) {
                purgeOldSpeeds(now)
                tick(now)
                return
            }

            replica?.let { r ->
                val p = replicaPrimoFix
                if (p == null) replicaPrimoFix = loc
                replica = com.pharosapp.pharos.logic.ReplicaPartenza.fix(r, now, p?.distanceTo(loc) ?: 0f)
            }

            val incerta = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                loc.hasSpeed() && loc.hasSpeedAccuracy() && loc.speedAccuracyMetersPerSecond > 3f
            if (incerta) fixVelocitaIncerta++
            val spd: Double = when {
                !loc.hasSpeed() -> Double.NaN
                incerta -> Double.NaN
                else -> loc.speed * 3.6
            }

            if (isInSession() && spd >= 3.0) {
                lastLoc?.let { ll ->
                    val d = ll.distanceTo(loc) / 1000.0
                    if (d in 0.002..0.5) sessionKm += d
                }
            }

            if (state == DriveState.IDLE && aboveThreshMs > 0L) {
                lastLoc?.let { ll ->
                    val stepM = ll.distanceTo(loc)

                    val dtVero = (loc.elapsedRealtimeNanos - ll.elapsedRealtimeNanos) / 1e9
                    val secs = if (dtVero > 0.0 && dtVero < 600.0) maxOf(dtVero, 1.0) else 1.0

                    val vPrec = if (ll.hasSpeed()) ll.speed.toDouble() else 0.0
                    val vMargine = maxOf(if (spd.isNaN()) 0.0 else spd / 3.6, vPrec)
                    val maxStep = PharosMotionLogic.passoMassimoPlausibileM(vMargine, secs, 4.0).toFloat()
                    if (stepM > maxStep) {

                        PharosLog.write(PharosLog.T_SPEED,
                            "ancora RIPOSIZIONATA: salto ${"%.0f".format(stepM)}m > max plausibile ${"%.0f".format(maxStep)}m")
                        idleAnchor = loc; idleAnchorMs = now
                    }
                }
                if (idleAnchor == null) { idleAnchor = loc; idleAnchorMs = now }
            }

            val bearingChip = if (loc.hasBearing()) loc.bearing.toDouble() else null

            val spostamentoDimostrato = lastLoc?.let { prev ->
                ConfermaSpostamento.oltreIncertezza(
                    prev.distanceTo(loc).toDouble(),
                    prev.accuracy.toDouble(),
                    loc.accuracy.toDouble()
                )
            } ?: false
            val bearingCalcolato =
                if (spostamentoDimostrato) lastLoc?.bearingTo(loc)?.toDouble() else null

            if (spostamentoDimostrato) PharosMisura.confermaSpostamento()

            val rif = fixRiferimento
            if (rif == null) {
                fixRiferimento = loc
            } else {
                val percorso = rif.distanceTo(loc).toDouble()
                if (ConfermaSpostamento.spostamentoAccumulatoConfermato(
                        percorso, rif.accuracy.toDouble(), loc.accuracy.toDouble())) {
                    PharosMisura.confermaSpostamento()
                    fixRiferimento = loc
                } else if (now - riferimentoDaMs > RIFERIMENTO_MAX_MS) {

                    fixRiferimento = loc
                    riferimentoDaMs = now
                }
            }
            if (fixRiferimento === loc) riferimentoDaMs = now

            lastLoc = loc

            if (!spd.isNaN()) speedHistory.addLast(Pair(now, spd))
            purgeOldSpeeds(now)

            velocitaIncerta = spd.isNaN() && speedHistory.isEmpty()
            speedKmh = if (spd.isNaN()) 0.0 else spd

            if (sessionStartMs != 0L && speedHistory.size >= 3 && avgSpeedKmh > sessionMaxKmh) sessionMaxKmh = avgSpeedKmh

            PharosMisura.velocitaGpsMs = spd / 3.6

            PharosMisura.rottaGpsGradi = (bearingChip ?: bearingCalcolato)?.let {
                if (it < 0.0) it + 360.0 else it
            } ?: -1.0

            if (!spd.isNaN()) {
                lastAccelKmhS = if (lastAccelMs > 0L) {
                    val dt = (now - lastAccelMs) / 1000.0
                    if (dt in 0.2..5.0) (spd - lastAccelSpeed) / dt else null
                } else null
                lastAccelSpeed = spd; lastAccelMs = now
            }

            val anc = inactAnchor
            if (anc == null) {
                inactAnchor = loc; lastRealMoveMs = now
            } else if (loc.distanceTo(anc) >= INACT_MOVE_M) {

                val dtS = if (lastRealMoveMs > 0L) (now - lastRealMoveMs) / 1000.0 else Double.NaN
                if (dtS > 0.0 && loc.distanceTo(anc) / dtS > com.pharosapp.pharos.logic.RilevatoreCammino.VELOCITA_CAMMINO_MAX_MS) {
                    incertoDalMs = 0L

                    ultimoGpsBuonoKmh = Double.NaN
                    ultimoMotoVeicoloMs = now
                }
                inactAnchor = loc; lastRealMoveMs = now
            }

            tick(now)
        }
    }

    private fun purgeOldSpeeds(now: Long) {
        while (speedHistory.isNotEmpty() && now - speedHistory.first().first > 15_000) speedHistory.removeFirst()
        avgSpeedKmh = trimmedMean(speedHistory.map { it.second })
        if (speedHistory.isEmpty()) speedKmh = 0.0
    }

    private fun tick(now: Long) {
        val prefs     = prefs()
        val threshold = readInt(prefs, "flutter.threshold", 10).toDouble().coerceIn(10.0, 60.0)
        val unlockMs  = readInt(prefs, "flutter.unlockMinutes", 5).toLong().coerceIn(1, 30) * 60_000L
        sogliaKmhUltima = threshold

        val finestraCritica = (state == DriveState.IDLE && aboveThreshMs > 0L) || state == DriveState.SLOWING
        if (finestraCritica) {
            speedLogCounter++
            if (speedLogCounter % 5 == 1) {
                val moved = idleAnchor?.let { a -> lastLoc?.distanceTo(a) ?: 0f } ?: 0f
                PharosLog.write(PharosLog.T_SPEED,
                    "stato=$state media=${"%.1f".format(avgSpeedKmh)}km/h ist=${"%.1f".format(speedKmh)}km/h " +
                    "acc=${lastAccelKmhS?.let { "%.1f".format(it) } ?: "?"}km/h/s soglia=${threshold}km/h " +
                    "sopraSogliaDa=${if (aboveThreshMs > 0L) "${(now - aboveThreshMs) / 1000}s" else "-"} " +
                    "distanzaAncora=${"%.0f".format(moved)}m")
            }
        } else speedLogCounter = 0

        val movedOra = idleAnchor?.let { a -> lastLoc?.distanceTo(a) ?: 0f } ?: 0f
        val q = qualitaGps(now)

        PharosMisura.guidaCertaGps =
            state == DriveState.DRIVING &&
            q == PharosMotionLogic.Qualita.BUONO &&
            avgSpeedKmh >= threshold

        if (paracadute.attivo) return

        val esito = PharosDriveLogic.tick(PharosDriveLogic.Contesto(
            stato          = when (state) {
                DriveState.IDLE    -> PharosDriveLogic.Stato.IDLE
                DriveState.DRIVING -> PharosDriveLogic.Stato.DRIVING
                DriveState.SLOWING -> PharosDriveLogic.Stato.SLOWING
                DriveState.READY   -> PharosDriveLogic.Stato.READY
            },
            avgSpeedKmh    = avgSpeedKmh,
            thresholdKmh   = threshold,
            unlockMs       = unlockMs,
            now            = now,
            aboveThreshMs  = aboveThreshMs,
            idleAnchorMs   = idleAnchorMs,
            distanzaAncoraM = movedOra,
            zeroSinceMs    = zeroSinceMs,
            qualita        = q,

            sensoriDiconoFermo = PharosMisura.statoMoto == PharosMisura.MOTO_FERMO &&
                                 !(PharosMisura.frenoAttivo && PharosMisura.finestraGiudicabile),

            sensoriMovimentoDaMs =
                if (PharosMisura.veicoloCerto)
                    PharosMisura.daQuantoInStato(PharosMisura.MOTO_MOVIMENTO,
                                                 SystemClock.elapsedRealtime())
                else -1L,

            quieteAssoluta = PharosMisura.statoMoto == PharosMisura.MOTO_FERMO &&
                             PharosMisura.finestraGiudicabile &&
                             PharosMisura.vmi in 0.0..0.10,

            motoreVeicoloDaMs =
                PharosMisura.daQuantoMotoreDiceVeicolo(SystemClock.elapsedRealtime()),

            ultimoSpostamentoRealeMs = if (lastRealMoveMs > 0L) lastRealMoveMs else -1L
        ))

        if (state == DriveState.DRIVING || state == DriveState.SLOWING ||
            state == DriveState.READY) {
            val gpsBuono = qualitaGps(now) == PharosMotionLogic.Qualita.BUONO
            if (PharosMisura.statoViaggio(gpsBuono) == StatoViaggio.FINITO) {
                if (!arrivoIgnoratoScritto) {
                    PharosLog.write(PharosLog.T_STATE,
                        "QUIETE: veicolo fermo e telefono quieto" + (if (gpsBuono) " (GPS conferma lo zero)" else " (senza GPS)") +
                        " — NON chiudo: un semaforo e' identico. Aspetto il cammino o i 15 minuti.")
                    arrivoIgnoratoScritto = true
                }
            } else arrivoIgnoratoScritto = false
        }

        aboveThreshMs = esito.aboveThreshMs
        idleAnchorMs  = esito.idleAnchorMs

        if (zeroSinceMs == 0L && esito.zeroSinceMs != 0L) {
            zeroDaFermo = qualitaGps(now) == PharosMotionLogic.Qualita.BUONO || PharosMisura.statoMoto == PharosMisura.MOTO_FERMO
            zeroEreditabile = true
        }
        zeroSinceMs   = esito.zeroSinceMs

        if (esito.contoNonAzzerato && contoNonAzzeratoScritto != zeroSinceMs) {
            contoNonAzzeratoScritto = zeroSinceMs
            PharosLog.write(PharosLog.T_STATE, "conto alla rovescia NON azzerato: media ${"%.1f".format(avgSpeedKmh)} km/h " +
                "ma nessuno spostamento di ${INACT_MOVE_M.toInt()} m (ancora) dopo l'inizio del conto (rumore del GPS o coda quasi ferma) — " +
                "fermo da ${(now - zeroSinceMs) / 1000}s")
        }
        if (esito.piazzaAncora) idleAnchor = lastLoc

        if (esito.iniziaConferma) PharosLog.write(PharosLog.T_SPEED,
            "soglia superata (${"%.1f".format(avgSpeedKmh)} > ${threshold}km/h) — inizio conferma (serve 15s + 150m)")
        if (esito.congelaConferma && !frozenLogged) {
            frozenLogged = true
            PharosLog.write(PharosLog.T_GPS,
                "conferma CONGELATA: segnale non affidabile, il conto (${(now - aboveThreshMs) / 1000}s) e l'ancora restano")
        }
        if (esito.riprendeConferma && frozenLogged) {

            frozenLogged = false
            PharosLog.write(PharosLog.T_GPS,
                "conferma RIPRESA dopo il buco di segnale (conto a ${(now - aboveThreshMs) / 1000}s)")
        }
        if (esito.azzeraConferma) {
            frozenLogged = false
            idleAnchor = null
            PharosLog.write(PharosLog.T_SPEED, "conferma azzerata: sotto soglia con segnale buono")
        }
        if (esito.congelaGuida) {
            if (!guidaCongelata) {
                guidaCongelata = true
                PharosLog.write(PharosLog.T_GPS,
                    "guida CONGELATA: segnale non affidabile, resto in guida (VPN attiva)")
            }
        } else if (guidaCongelata && esito.stato == PharosDriveLogic.Stato.DRIVING) {
            guidaCongelata = false
            PharosLog.write(PharosLog.T_GPS, "guida SCONGELATA: segnale tornato buono")
        }

        if (esito.partitoDaiSensori) PharosLog.write(PharosLog.T_STATE,
            "PARTENZA VISTA DAI SENSORI (il GPS non poteva dirlo) — " +
            "vmi=${"%.3f".format(PharosMisura.vmi)} " +
            "aMedia=${"%.3f".format(PharosMisura.aMedia)} " +
            "confine=${"%.3f".format(PharosMisura.confineTrasporto)}. " +
            "⚠️ Questo tragitto non avra' km ne' velocita': senza satellite non si misurano.")
        if (esito.arrivoRapido) PharosLog.write(PharosLog.T_STATE,
            "ARRIVO RAPIDO: la vibrazione e' tornata al fondo di rumore del telefono " +
            "(vmi=${"%.3f".format(PharosMisura.vmi)}) — chiedo subito \"Sei arrivato?\" " +
            "invece di aspettare i minuti dello sblocco. Il blocco dati resta acceso " +
            "finche' rispondi.")
        if (esito.entraInDriving) { enterDriving(now); return }
        state = when (esito.stato) {
            PharosDriveLogic.Stato.IDLE    -> DriveState.IDLE
            PharosDriveLogic.Stato.DRIVING -> DriveState.DRIVING
            PharosDriveLogic.Stato.SLOWING -> DriveState.SLOWING
            PharosDriveLogic.Stato.READY   -> DriveState.READY
        }

        if (esito.entraInReady && (esito.zeroSinceMs == 0L || esito.zeroSinceMs != prontoAnnunciatoPer)) {
            prontoAnnunciatoPer = esito.zeroSinceMs
            handler.post { waveThenSpeak("ready") }
        }
    }

    private fun scriviParacadute(pe: com.pharosapp.pharos.logic.PharosParacadute.Esito) {
        val testo = when (pe.evento) {
            com.pharosapp.pharos.logic.PharosParacadute.Evento.ENTRA -> "PARACADUTE: GPS perso durante la protezione, R e A validate — da qui decide il motore 3.0 " +
                       "(RIPOSO/EPISODIO = non so, la protezione resta; chiusura dopo ${TETTO_PARACADUTE_MS / 60_000} min senza prove di veicolo, o subito col cammino)"
            com.pharosapp.pharos.logic.PharosParacadute.Evento.ESCE -> "PARACADUTE: fine del regime (GPS tornato, protezione chiusa o R/A non piu' validate) — decide la logica di sempre"
            com.pharosapp.pharos.logic.PharosParacadute.Evento.CONTRARIA_VISTA -> "PARACADUTE: il motore dice NON_VEICOLO — parte il conto di ${INACTIVITY_LIMIT_MS / 60_000} min"
            com.pharosapp.pharos.logic.PharosParacadute.Evento.CONTRARIA_AZZERATA -> "PARACADUTE: il motore dice di nuovo VEICOLO, di fila per almeno " +
                "${paracaduteVeicoloMinMs / 1000}s (il tempo di ${INACT_MOVE_M.toInt()} m a 10 km/h) — conto azzerato"
            com.pharosapp.pharos.logic.PharosParacadute.Evento.VEICOLO_BREVE -> {

                val t = SystemClock.elapsedRealtime()
                if (t - veicoloBreveScrittoMs < 60_000L) return
                veicoloBreveScrittoMs = t
                "PARACADUTE: il motore dice VEICOLO ma solo per pochi secondi (meno di ${paracaduteVeicoloMinMs / 1000}s di fila) — " +
                    "non e' una ripartenza, il conto continua"
            }
            com.pharosapp.pharos.logic.PharosParacadute.Evento.CHIUDI_CONTO -> "PARACADUTE: conto scaduto dopo il NON_VEICOLO — chiudo la protezione"
            com.pharosapp.pharos.logic.PharosParacadute.Evento.CHIUDI_TETTO -> "PARACADUTE: ${TETTO_PARACADUTE_MS / 60_000} min senza GPS e senza prove di veicolo — chiudo la protezione"
            com.pharosapp.pharos.logic.PharosParacadute.Evento.NESSUNO -> return
        }
        PharosLog.write(PharosLog.T_STATE, testo)
    }

    private fun arrivoPerCammino(now: Long): Boolean {
        if (!isInSession() || inizioGuidaMs <= 0L) return false
        val q = qualitaGps(now)
        if (q == PharosMotionLogic.Qualita.BUONO) { ultimoGpsBuonoKmh = avgSpeedKmh; ultimoGpsBuonoMs = now }

        if (q == PharosMotionLogic.Qualita.BUONO &&
            avgSpeedKmh >= com.pharosapp.pharos.logic.RilevatoreCammino.VELOCITA_CAMMINO_MAX_MS * 3.6) ultimoMotoVeicoloMs = now
        if (!PharosMisura.cammino.camminoDimostrato(now, inizioGuidaMs, CAMMINO_FRESCO_MS)) { rifiutoCamminoScritto = null; return false }
        val e = PharosMisura.cammino.ultimoEsito
        val vMaxKmh = com.pharosapp.pharos.logic.RilevatoreCammino.VELOCITA_CAMMINO_MAX_MS * 3.6
        val rifiuto: String? = when {
            q == PharosMotionLogic.Qualita.BUONO && avgSpeedKmh >= vMaxKmh ->
                "GPS ${"%.1f".format(avgSpeedKmh)} km/h, oltre il passo d'uomo (${"%.1f".format(vMaxKmh)}): pedalata o auto"
            q != PharosMotionLogic.Qualita.BUONO && !(ultimoGpsBuonoMs > inizioGuidaMs && ultimoGpsBuonoKmh < vMaxKmh) ->
                "GPS $q e nessuna sosta vista prima della perdita del segnale (ultimo GPS buono: " +
                (if (ultimoGpsBuonoMs > 0L) "${"%.1f".format(ultimoGpsBuonoKmh)} km/h" else "mai") + ")"
            else -> PharosCammino.obiezioneArrivo(this, e?.ampiezza ?: Double.NaN)
        }
        if (rifiuto != null) {
            if (rifiutoCamminoScritto != rifiuto) {
                rifiutoCamminoScritto = rifiuto
                PharosLog.write(PharosLog.T_STATE, "CAMMINO visto ma NON chiudo il tragitto: $rifiuto")
            }
            return false
        }
        causaChiusura = "arrivo: cammino dimostrato dopo la guida (chi cammina non guida)"
        try { PharosAmbiente.arrivoVerificato(this) } catch (_: Throwable) { }
        PharosLog.write(PharosLog.T_STATE,
            "ARRIVO DAL CAMMINO: statistica ${"%.1f".format(e?.terna ?: Double.NaN)} " +
            "(soglia ${com.pharosapp.pharos.logic.RilevatoreCammino.SOGLIA_TERNA}) " +
            "passo misurato ${e?.passoMisuratoHz?.takeIf { it.isFinite() }?.let { "%.2f".format(it) + "/s" } ?: "non so"} " +
            "ampiezza ${"%.2f".format(e?.ampiezza ?: Double.NaN)} m/s² · " +
            "GPS $q media ${"%.1f".format(avgSpeedKmh)} km/h — chiudo il tragitto")
        return true
    }

    private fun evaluateInactivity(now: Long): Boolean {

        if (lastFixMs > 0 && now - lastFixMs > GPS_LOST_MS) {
            if (!gpsLost) {
                gpsLost = true
                gpsPersoDalMs = lastFixMs
                PharosLog.write(PharosLog.T_GPS, "segnale GPS PERSO (nessun fix da ${(now - lastFixMs) / 1000}s)")
                speedKmh = 0.0; avgSpeedKmh = 0.0
                speedHistory.clear()
            }
        }

        run {
            val qi = qualitaGps(now)
            if (qi == PharosMotionLogic.Qualita.INCERTO) { if (incertoDalMs == 0L) incertoDalMs = now } else incertoDalMs = 0L
        }

        if (gpsLost && gpsPersoDalMs == 0L) gpsPersoDalMs = if (lastFixMs > 0L) lastFixMs else now

        val pm = com.pharosapp.pharos.motore30.PharosFaseA.perProtezione()

        paracaduteVeicoloMinMs = (INACT_MOVE_M / (10.0 / 3.6) * 1000.0).toLong()
        val primaDelGiro = paracadute
        val contoEreditando = contoDaEreditare(primaDelGiro.attivo, now)
        val pe = com.pharosapp.pharos.logic.PharosParacadute.giro(
            paracadute, gpsLost, isInSession(),
            com.pharosapp.pharos.logic.PharosParacadute.Motore(pm.raValidate, pm.seqVeicolo, pm.seqNonVeicolo, pm.veicoloDiFilaMs),
            now, INACTIVITY_LIMIT_MS, TETTO_PARACADUTE_MS,

            if (zeroDaFermo && ultimaVelocitaDaGuidaMs < zeroSinceMs) zeroSinceMs else 0L,
            paracaduteVeicoloMinMs,

            contoEreditando, margineDatoPerMs)
        paracadute = pe.stato
        scriviParacadute(pe)

        if (pe.evento == com.pharosapp.pharos.logic.PharosParacadute.Evento.ENTRA && pe.stato.contrariaDaMs > 0L &&
            contoEreditando > 0L && pe.stato.contrariaDaMs > contoEreditando) margineDatoPerMs = pe.stato.contrariaDaMs
        if (pe.evento == com.pharosapp.pharos.logic.PharosParacadute.Evento.ENTRA && pe.stato.contrariaDaMs > 0L)
            PharosLog.write(PharosLog.T_STATE, "PARACADUTE: il conto della sosta gia' in corso continua " +
                "(da ${(now - pe.stato.contrariaDaMs) / 1000}s) — un solo fatto, un solo conto")

        if (pe.evento == com.pharosapp.pharos.logic.PharosParacadute.Evento.ESCE) {

            val daContinuare = com.pharosapp.pharos.logic.PharosParacadute.ereditato(primaDelGiro.contrariaDaMs, now,
                INACTIVITY_LIMIT_MS, paracaduteVeicoloMinMs, margineDatoPerMs)
                ?: when {
                    primaDelGiro.contrariaDaMs !in 1L..now -> 0L
                    primaDelGiro.contrariaDaMs == margineDatoPerMs -> primaDelGiro.contrariaDaMs
                    else -> (now - (INACTIVITY_LIMIT_MS - 2 * paracaduteVeicoloMinMs)).also { margineDatoPerMs = it }
                }
            if (daContinuare > 0L && daContinuare != primaDelGiro.contrariaDaMs) margineDatoPerMs = daContinuare
            if (daContinuare in 1L..now && isInSession()) {
                zeroSinceMs = daContinuare; zeroDaFermo = false; zeroEreditabile = true
                PharosLog.write(PharosLog.T_STATE, "PARACADUTE: fine del regime con un conto in corso da ${(now - daContinuare) / 1000}s — " +
                    "lo continua la logica di sempre (si azzera solo con uno spostamento reale)")
            } else zeroSinceMs = 0L
        }

        run {

            if (pe.ripartenza) { zeroSinceMs = 0L; zeroEreditabile = false }
            val inizio = when {
                pe.stato.attivo -> if (pe.stato.contrariaDaMs > 0L) pe.stato.contrariaDaMs else 0L
                zeroSinceMs != 0L && zeroEreditabile -> zeroSinceMs
                else -> 0L
            }
            if (sostaAssolutaDaMs == 0L && inizio in 1L..now) sostaAssolutaDaMs = inizio
            if (sostaAssolutaDaMs > 0L && (lastRealMoveMs > sostaAssolutaDaMs || pe.ripartenza)) sostaAssolutaDaMs = 0L
        }
        if (sostaAssolutaDaMs > 0L && isInSession() && now - sostaAssolutaDaMs >= TETTO_ASSOLUTO_MS) {
            PharosLog.write(PharosLog.T_STATE, "TETTO DELLA SOSTA: ${(now - sostaAssolutaDaMs) / 60_000} min di sosta senza " +
                "nessuna prova di moto (GPS a intermittenza) — chiudo")
            causaChiusura = "tetto di ${TETTO_ASSOLUTO_MS / 60_000} min di sosta senza prove di moto"
            return true
        }
        if (pe.stato.attivo) {

            val restaAssoluto = minOf(if (gpsPersoDalMs > 0L) TETTO_ASSOLUTO_MS - (now - gpsPersoDalMs) else Long.MAX_VALUE,
                if (sostaAssolutaDaMs > 0L) TETTO_ASSOLUTO_MS - (now - sostaAssolutaDaMs) else Long.MAX_VALUE)
            val resta = if (pe.restantiMs >= 0L) minOf(pe.restantiMs, restaAssoluto) else restaAssoluto
            closingInMs = if (resta in 0L..COUNTDOWN_SHOW_MS) resta else -1L

            if (pe.evento == com.pharosapp.pharos.logic.PharosParacadute.Evento.CONTRARIA_VISTA && fermoDaMs == 0L)
                fermoDaMs = System.currentTimeMillis()

            if (pe.ripartenza || pe.evento == com.pharosapp.pharos.logic.PharosParacadute.Evento.CONTRARIA_AZZERATA) fermoDaMs = 0L
            if (pe.evento == com.pharosapp.pharos.logic.PharosParacadute.Evento.CHIUDI_CONTO)
                causaChiusura = "paracadute: il motore ha detto NON_VEICOLO e il conto e' scaduto"
            if (pe.evento == com.pharosapp.pharos.logic.PharosParacadute.Evento.CHIUDI_TETTO)
                causaChiusura = "paracadute: ${TETTO_PARACADUTE_MS / 60_000} min senza GPS e senza prove di veicolo"

            if (!pe.chiudi && gpsPersoDalMs > 0L && now - gpsPersoDalMs >= TETTO_ASSOLUTO_MS) {
                PharosLog.write(PharosLog.T_STATE, "TETTO ASSOLUTO nel paracadute: ${(now - gpsPersoDalMs) / 60_000} min senza GPS — " +
                    "si chiude anche se il motore dice ancora VEICOLO")
                causaChiusura = "tetto di ${TETTO_ASSOLUTO_MS / 60_000} min senza GPS (paracadute)"
                return true
            }
            return pe.chiudi
        }

        val stalled = lastRealMoveMs > 0L && (now - lastRealMoveMs) > INACT_STALL_MS

        val q = qualitaGps(now)
        val fermoCredibile = PharosMotionLogic.sostaCredibile(q, avgSpeedKmh, 5.0)

        val frenoDice = PharosMisura.frenoAttivo && PharosMisura.finestraGiudicabile

        val frenoNegaSosta = frenoDice && fermoCredibile
        if (frenoNegaSosta != frenoNegavaSosta) {
            frenoNegavaSosta = frenoNegaSosta
            PharosLog.write(PharosLog.T_STATE,
                if (frenoNegaSosta)
                    "FRENO: sosta NON creduta — la vibrazione dice che la strada " +
                    "scorre ancora (media=${"%.1f".format(avgSpeedKmh)}km/h)"
                else
                    "FRENO: la sosta torna credibile (media=" +
                    "${"%.1f".format(avgSpeedKmh)}km/h)")
        }

        val gpsTace = q != PharosMotionLogic.Qualita.BUONO
        val fermoDaiSensori = gpsTace &&
            PharosMisura.statoMoto == PharosMisura.MOTO_FERMO &&
            !frenoDice
        if (fermoDaiSensori && !fermoCredibile && zeroSinceMs == 0L) {
            PharosLog.write(PharosLog.T_STATE,
                "SOSTA VISTA DAI SENSORI (il GPS non poteva dirlo: segnale $q) — " +
                "vmi=${"%.3f".format(PharosMisura.vmi)} " +

                "fermo da ${PharosMisura.daQuantoInStato(
                    PharosMisura.MOTO_FERMO, SystemClock.elapsedRealtime()) / 1000}s")
        }
        val fermoAccettato = (fermoCredibile || fermoDaiSensori) && !frenoDice

        if (fermoAccettato || stalled) { if (fermoDaMs == 0L) fermoDaMs = System.currentTimeMillis() }
        else if (!gpsLost) fermoDaMs = 0L

        val motoreAfferma = PharosMisura.motoreAffermaViaggio(SystemClock.elapsedRealtime())

        if (incertoDalMs > 0L && now - incertoDalMs >= TETTO_ASSOLUTO_MS && isInSession()) {
            PharosLog.write(PharosLog.T_STATE, "TETTO ASSOLUTO: ${(now - incertoDalMs) / 60_000} min di GPS incerto senza interruzioni — chiudo")
            causaChiusura = "tetto di ${TETTO_ASSOLUTO_MS / 60_000} min con GPS incerto"
            return true
        }

        val ciecoGps = gpsLost || (q == PharosMotionLogic.Qualita.INCERTO && (lastRealMoveMs == 0L || stalled))
        val inactive = (ciecoGps && !motoreAfferma) || fermoAccettato || (stalled && q == PharosMotionLogic.Qualita.BUONO)
        if (inactive) {
            if (zeroSinceMs == 0L) {
                zeroSinceMs = now
                zeroDaFermo = !ciecoGps

                zeroEreditabile = !ciecoGps || (!gpsLost && lastRealMoveMs != 0L && stalled)

                PharosLog.write(PharosLog.T_STATE,
                    "CONTO ALLA ROVESCIA AVVIATO (15 min) — motivo: " +
                    (if (gpsLost) "GPS perso" else if (ciecoGps) "GPS incerto (velocita' o posizione non certe)"
                     else if (fermoDaiSensori && !fermoCredibile) "sosta vista dai sensori"
                     else if (fermoAccettato) "sosta confermata dal GPS" else "nessuno spostamento reale"))
            }

            val soglia = readInt(prefs(), "flutter.threshold", 10).toDouble().coerceIn(10.0, 60.0)
            if (q == PharosMotionLogic.Qualita.BUONO && avgSpeedKmh >= soglia) ultimaVelocitaDaGuidaMs = now
            val elapsed = now - zeroSinceMs
            val remaining = INACTIVITY_LIMIT_MS - elapsed
            closingInMs = if (remaining <= COUNTDOWN_SHOW_MS) remaining.coerceAtLeast(0L) else -1L
            if (remaining <= 0L) {

                val graziaMs = (INACT_MOVE_M / (10.0 / 3.6) * 1000.0).toLong()
                if (ultimaVelocitaDaGuidaMs >= zeroSinceMs && now - ultimaVelocitaDaGuidaMs < graziaMs && -remaining < graziaMs) {
                    if (graziaScrittaPer != zeroSinceMs) {
                        graziaScrittaPer = zeroSinceMs
                        PharosLog.write(PharosLog.T_STATE, "conto dei 15 minuti scaduto ma il GPS buono ha dichiarato una velocita' da guida ${(now - ultimaVelocitaDaGuidaMs) / 1000}s fa (ora ${"%.1f".format(avgSpeedKmh)} km/h): " +
                            "aspetto al massimo ${graziaMs / 1000}s uno spostamento reale di ${INACT_MOVE_M.toInt()} m prima di chiudere")
                    }
                    closingInMs = 0L
                } else return true
            }
        } else {

            if (ciecoGps && motoreAfferma) {

                if (zeroSinceMs == 0L) {
                    zeroSinceMs = now
                    zeroDaFermo = false
                    zeroEreditabile = false
                    PharosLog.write(PharosLog.T_STATE,
                        "CONTO ALLA ROVESCIA AVVIATO ma SOSPESO — GPS perso, " +
                        "ma il motore afferma il viaggio (tetto ${TETTO_ASSOLUTO_MS / 60_000} min)")
                }
                val da = now - zeroSinceMs
                if (da >= TETTO_ASSOLUTO_MS) {
                    PharosLog.write(PharosLog.T_STATE,
                        "TETTO ASSOLUTO raggiunto (${da / 60_000} min senza GPS): " +
                        "si chiude anche se il motore afferma il viaggio")
                    causaChiusura = "tetto di ${TETTO_ASSOLUTO_MS / 60_000} min senza GPS"
                    return true
                }
                val restaAlTetto = (TETTO_ASSOLUTO_MS - da) / 60_000
                closingInMs = -1L

                if (now - rinvioScrittoMs >= 60_000L) {
                    rinvioScrittoMs = now
                    PharosLog.write(PharosLog.T_STATE,
                        "conto alla rovescia RINVIATO dal motore (GPS assente o incerto, " +
                        "verdetto fisico vivo) — fermo a ${da / 1000}s, " +
                        "tetto fra $restaAlTetto min")
                }
                return false
            }

            if (!ciecoGps && state != DriveState.SLOWING && state != DriveState.READY) {
                if (zeroSinceMs != 0L) PharosLog.write(PharosLog.T_STATE,
                    "conto alla rovescia AZZERATO dopo ${(now - zeroSinceMs) / 1000}s " +
                    "(di nuovo attivo: media=${"%.1f".format(avgSpeedKmh)}km/h, " +
                    "moto=${PharosMisura.nomeStato(PharosMisura.statoMoto)})")
                zeroSinceMs = 0L
            }
            closingInMs = -1L
        }
        return false
    }

    private fun enterDriving(now: Long) {
        zeroDaFermo = false; incertoDalMs = 0L
        sostaAssolutaDaMs = 0L; margineDatoPerMs = 0L; zeroEreditabile = false

        PharosGesti.nuovaPartenza(this)

        PharosMisura.nuovoTragitto()
        inizioGuidaMs = now

        if (replica != null) PharosLog.write(PharosLog.T_STATE, "replica non piu' necessaria: in guida")
        replica = null
        AutoStartService.nonConfermateDiFila = 0
        PharosLog.write(PharosLog.T_STATE,
            "IDLE → DRIVING media=${"%.1f".format(avgSpeedKmh)}km/h " +
            "attesaConferma=${(now - aboveThreshMs) / 1000}s (soglia superata + spostamento reale confermato)")
        state = DriveState.DRIVING
        if (sessionStartMs == 0L) {

            sessionStartMs = if (ripresaInizioWallMs > 0L) ripresaInizioWallMs
                             else System.currentTimeMillis() - inizioRetrodatatoMs
            sessionKm = metriPrimaDelGuardiano / 1000.0
            if (inizioRetrodatatoMs > 0L) PharosLog.write(PharosLog.T_STATE,
                "inizio tragitto retrodatato di ${inizioRetrodatatoMs / 1000}s " +
                "e ${"%.0f".format(metriPrimaDelGuardiano)}m (ancora della verifica)")
        }
        zeroSinceMs = 0L; fermoDaMs = 0L

        PharosMisura.azzeraPreseInMano()
        handler.post { startVpn() }
    }

    fun stopDrive() {

        if (pendingStop) {

            if (!userTerminated) {
                userTerminated = true
                PharosAvvio.terminaUtente(this)
                killUiRequested = true
                killUiAtMs = SystemClock.elapsedRealtime()
                try { sendBroadcast(Intent(ACTION_KILL_UI).setPackage(packageName)) } catch (_: Exception) {}
                try {
                    startService(Intent(this, AutoStartService::class.java).apply {
                        action = AutoStartService.ACTION_STOP_USER
                    })
                } catch (_: Exception) {}

                PharosLog.write(PharosLog.T_USER, "TERMINA durante chiusura automatica — volontà registrata, la Sentinella viene spenta e non si riaccenderà")
            } else {
                PharosLog.write(PharosLog.T_USER, "TERMINA ripremuto — chiusura già in corso, ignorato")
            }
            return
        }

        PharosLog.write(PharosLog.T_USER, "TERMINA premuto — inizio chiusura totale (stato=$state vpn=$vpnActive)")
        userTerminated = true

        PharosAvvio.terminaUtente(this)
        chiudiInterfaccia(this)

        try {
            startService(Intent(this, AutoStartService::class.java).apply {
                action = AutoStartService.ACTION_STOP_USER
            })
        } catch (_: Exception) {}
        synchronized(LOCK) { saveSession() }
        quiesce()
        hideNotifNow()
        val announcing = willAnnounce()
        stopVpn()
        promemoriaDaFare = false
        pendingStop = true

        handler.postDelayed({ finalStop() }, if (announcing) 12_000 else 300)
    }

    fun arrived() {
        PharosLog.write(PharosLog.T_USER, "FINE GUIDA premuto dall'app")
        if (pendingStop || !isRunning) {
            PharosLog.write(PharosLog.T_USER, "FINE GUIDA: chiusura gia' in corso o Guardiano fermo — ignorato")
            return
        }
        causaChiusura = "fine guida premuto dall'app"

        if (sessionStartMs != 0L) try { PharosAmbiente.arrivoVerificato(this) } catch (_: Throwable) { }
        autoClose()
    }

    private var rifiutoWifiScritto: String? = null

    private fun arrivoPerWifi(now: Long): Boolean {
        if (!isInSession() || inizioGuidaMs <= 0L) return false

        val sostaDa = maxOf(ultimoMotoVeicoloMs, inizioGuidaMs)
        val rete = PharosAmbiente.reteDiArrivo(sostaDa) ?: run { rifiutoWifiScritto = null; return false }
        val q = qualitaGps(now)
        val vMaxKmh = com.pharosapp.pharos.logic.RilevatoreCammino.VELOCITA_CAMMINO_MAX_MS * 3.6
        val rifiuto = com.pharosapp.pharos.logic.LeggeArrivoWifi.rifiuto(
            q == PharosMotionLogic.Qualita.BUONO, avgSpeedKmh, vMaxKmh,
            ultimoGpsBuonoMs, ultimoGpsBuonoKmh, inizioGuidaMs,
            PharosMisura.cammino.ultimoCamminoMs, sostaDa,
            gpsLost, gpsPersoDalMs)

        val perPassi = PharosMisura.cammino.ultimoCamminoMs > sostaDa
        var rifiutoTot = rifiuto ?: (if (perPassi) PharosCammino.obiezioneArrivo(this, PharosMisura.cammino.ultimoEsito?.ampiezza ?: Double.NaN) else null)

        var perche = com.pharosapp.pharos.logic.LeggeArrivoWifi.perche(PharosMisura.cammino.ultimoCamminoMs, sostaDa)
        if (rifiuto == null && rifiutoTot != null && com.pharosapp.pharos.logic.LeggeArrivoWifi.rifiuto(
                q == PharosMotionLogic.Qualita.BUONO, avgSpeedKmh, vMaxKmh, ultimoGpsBuonoMs, ultimoGpsBuonoKmh, inizioGuidaMs,
                -1L, sostaDa, gpsLost, gpsPersoDalMs) == null) {
            rifiutoTot = null
            perche = com.pharosapp.pharos.logic.LeggeArrivoWifi.perche(-1L, sostaDa)
        }
        if (rifiutoTot != null) {
            val rifiuto = rifiutoTot
            if (rifiutoWifiScritto != rifiuto) {
                rifiutoWifiScritto = rifiuto
                PharosLog.write(PharosLog.T_STATE, "RETE D'ARRIVO $rete collegata ma NON chiudo: $rifiuto")
            }
            return false
        }
        causaChiusura = "arrivo: rete d'arrivo collegata a veicolo fermo, poi $perche"
        PharosLog.write(PharosLog.T_STATE,
            "ARRIVO DAL WI-FI: rete $rete (${PharosAmbiente.arriviDellaRete(rete)} arrivi verificati) collegata " +
            "${(now - sostaDa) / 1000}s dopo l'inizio della sosta, $perche · GPS $q" +
            (if (gpsLost && gpsPersoDalMs > 0L) " (senza fix da ${(now - gpsPersoDalMs) / 1000}s)" else "") + " — chiudo il tragitto")
        return true
    }

    private fun fermaPerGesto(chi: String, causa: String) {
        if (pendingStop || !isRunning) {
            PharosLog.write(PharosLog.T_USER,
                "$chi: nessun blocco da mettere in pausa (chiusura gia' in corso o Guardiano fermo) — ignorato")
            return
        }

        val fino = System.currentTimeMillis() + com.pharosapp.pharos.logic.PausaGesto.DURATA_MS
        PharosPausa.imposta(this, fino)
        val ora = com.pharosapp.pharos.logic.PausaGesto.ora(fino)
        PharosLog.write(PharosLog.T_USER,
            "$chi: blocco fermato (stato=$state vpn=$vpnActive) — pausa fino alle $ora, " +
            "poi l'ascolto automatico riparte da solo")
        causaChiusura = "$causa, pausa fino alle $ora"
        autoClose()
    }

    private fun contoDaEreditare(paracaduteGiaAttivo: Boolean, now: Long): Long {
        if (paracaduteGiaAttivo || !zeroEreditabile || zeroSinceMs !in 1L..now) return 0L
        if (ultimaVelocitaDaGuidaMs >= zeroSinceMs) return 0L
        return zeroSinceMs
    }

    @Volatile private var promemoriaDaFare = false

    private var margineDatoPerMs = 0L

    private var sostaAssolutaDaMs = 0L
    private fun promemoria() {
        if (!promemoriaDaFare) return
        promemoriaDaFare = false
        val app = applicationContext
        handler.post { PharosPromemoria.tragittoSalvato(app) }
    }

    private fun autoClose() {

        PharosLog.write(PharosLog.T_LIFE, "CHIUSURA AUTOMATICA: $causaChiusura")

        val arrivo = causaChiusura.startsWith("arrivo:") || causaChiusura.startsWith("fine guida") || causaChiusura == CAUSA_INATTIVITA ||
            causaChiusura.startsWith("paracadute: il motore ha detto NON_VEICOLO")
        causaChiusura = CAUSA_INATTIVITA; arrivoIgnoratoScritto = false
        synchronized(LOCK) { saveSession() }
        quiesce()
        hideNotifNow()

        riarmaSentinella("inizio chiusura")
        val announcing = willAnnounce()
        stopVpn()
        if (arrivo) promemoria() else promemoriaDaFare = false
        pendingStop = true
        handler.postDelayed({ finalStop() }, if (announcing) 12_000 else 300)
    }

    private fun quiesce() {
        isRunning = false

        tragittoAperto = false

        paracadute = com.pharosapp.pharos.logic.PharosParacadute.Stato()
        PharosGesti.fineTragitto(this)

        PharosRuntime.pulisci(this, "guardiano chiuso")
        PharosMisura.ferma("Guardiano")
        synchronized(LOCK) { state = DriveState.IDLE; closingInMs = -1L }
        handler.removeCallbacksAndMessages(null)
        try { locMgr?.removeUpdates(locListener) } catch (_: Exception) {}
        listening = false
    }

    private fun startVpn() {
        if (vpnActive) return
        PharosLog.write(PharosLog.T_VPN, "BLOCCO DATI acceso")
        vpnVoluto = true
        vpnActive = true
        vpnRichiestaMs = SystemClock.elapsedRealtime()
        vpnDivergenzaLoggata = false
        vpnRitentata = false
        vpnAnnunciato = false
        try { startService(Intent(this, PharosVpnService::class.java).apply { action = PharosVpnService.ACTION_START }) }
        catch (t: Throwable) {
            PharosLog.write(PharosLog.T_ERR, "BLOCCO DATI FALLITO: la VPN non si e' avviata (altra VPN attiva?)")
            PharosRuntime.errore("guardiano.startVpn", t)
            vpnActive = false; return
        }

    }

    private fun stopVpn() {

        vpnVoluto = false; vpnTentativi = 0
        if (!vpnActive && !PharosVpnService.running) { PharosAvvisi.bloccoDatiTornato(this); return }
        PharosLog.write(PharosLog.T_VPN, "BLOCCO DATI spento")
        PharosAvvisi.bloccoDatiTornato(this)
        vpnActive = false
        try { startService(Intent(this, PharosVpnService::class.java).apply { action = PharosVpnService.ACTION_STOP }) }
        catch (t: Throwable) { PharosRuntime.errore("guardiano.stopVpn", t) }
        waveThenSpeak("vpn_off")
    }

    private var vpnRichiestaMs = 0L
    private var vpnDivergenzaLoggata = false

    private var incertoDalMs = 0L

    private var zeroDaFermo = false

    private var zeroEreditabile = false

    private var paracaduteVeicoloMinMs = 36_000L
    private var veicoloBreveScrittoMs = 0L

    private var rinvioScrittoMs = 0L

    private var vpnRitentata = false

    private var vpnVoluto = false

    private var vpnAnnunciato = false
    private var vpnUltimoTentativoMs = 0L

    private var vpnTentativi = 0

    private fun riconciliaVpn(now: Long) {
        if (!vpnActive) {
            vpnDivergenzaLoggata = false

            if (vpnVoluto && isInSession() && !PharosVpnService.running &&
                vpnTentativi < 3 && now - vpnUltimoTentativoMs >= 20_000L &&
                PharosAvvisi.consensoVpnMancante(this) != true) {
                vpnUltimoTentativoMs = now; vpnTentativi++
                PharosRuntime.evento("BLOCCO DATI: il consenso VPN e' di nuovo di Φάρος — riaccendo il blocco")
                startVpn()
            }

            if (vpnVoluto && PharosVpnService.running) {
                PharosRuntime.evento("BLOCCO DATI: il tunnel e' nato in ritardo — ora e' attivo")
                vpnActive = true; vpnDivergenzaLoggata = false
                PharosAvvisi.bloccoDatiTornato(this)
                return
            }

            if (!vpnVoluto && PharosVpnService.running) {
                PharosRuntime.evento("BLOCCO DATI senza padrone: tunnel attivo ma il Guardiano non lo vuole — lo spengo")
                try { startService(Intent(this, PharosVpnService::class.java).apply { action = PharosVpnService.ACTION_STOP }) }
                catch (t: Throwable) { PharosRuntime.errore("guardiano.vpnSenzaPadrone", t) }
            }
            return
        }
        if (PharosVpnService.running) {
            vpnDivergenzaLoggata = false
            if (!vpnAnnunciato) { vpnAnnunciato = true; waveThenSpeak("vpn_on") }
            return
        }
        if (now - vpnRichiestaMs < 8_000L) return

        if (PharosVpnService.stato == "distrutta" && !vpnRitentata) {
            vpnRitentata = true
            PharosRuntime.evento("BLOCCO DATI: la VPN e' stata chiusa dal sistema con il tunnel attivo — riprovo una volta")
            vpnRichiestaMs = now
            try { startService(Intent(this, PharosVpnService::class.java).apply { action = PharosVpnService.ACTION_START }) }
            catch (t: Throwable) { PharosRuntime.errore("guardiano.riprovaVpn", t) }
            return
        }
        if (!vpnDivergenzaLoggata) {
            vpnDivergenzaLoggata = true
            PharosRuntime.evento("BLOCCO DATI NON ATTIVO: il Guardiano lo credeva acceso ma il tunnel non c'e' · " +
                "vpn=${PharosVpnService.stato} (${PharosVpnService.ultimoEsito.ifEmpty { "nessun esito" }}) · non riprovo")

            PharosAvvisi.bloccoDatiNonAttivo(this)
        }
        vpnActive = false
    }

    private fun velTesto(): String = if (velocitaIncerta) "N/A" else "${avgSpeedKmh.toInt()} km/h"

    private fun isInSession() = state == DriveState.DRIVING || state == DriveState.SLOWING || state == DriveState.READY

    private fun saveSession() {
        if (sessionStartMs == 0L) return

        val endMs  = if (fermoDaMs > 0) fermoDaMs else System.currentTimeMillis()

        val startMs = sessionStartMs
        val durMin  = ((endMs - startMs) / 60_000).toInt()
        val km      = sessionKm
        val maxKmh  = sessionMaxKmh
        val prese   = PharosMisura.preseInManoTragitto
        val incerti = fixVelocitaIncerta
        sessionStartMs = 0L; sessionKm = 0.0; sessionMaxKmh = 0.0; fixVelocitaIncerta = 0; velocitaIncerta = false

        if (endMs < startMs) {
            PharosLog.write(PharosLog.T_STATE,
                "tragitto SCARTATO per conto sbagliato: la fine (${(endMs - startMs) / 1000}s " +
                "rispetto all'inizio) precede l'inizio — km=${"%.2f".format(km)}")
            return
        }
        if (durMin < 1) {
            PharosLog.write(PharosLog.T_STATE,
                "tragitto SCARTATO perche' sotto il minuto: durata=${(endMs - startMs) / 1000}s " +
                "km=${"%.2f".format(km)} (fine calcolata dal fermo ${if (fermoDaMs > 0) "visto" else "non visto, uso l'ora di chiusura"})")
            return
        }
        PharosLog.write(PharosLog.T_STATE,
            "tragitto SALVATO: durata=${durMin}min km=${"%.2f".format(km)} " +
            "maxKmh=${"%.1f".format(maxKmh)} preseInMano=$prese fixVelocitaIncerta=$incerti")
        try {
            val p   = prefs()
            val arr = JSONArray(p.getString("flutter.sessions", "[]") ?: "[]")
            arr.put(JSONObject().apply {
                put("start", startMs)
                put("end",   endMs)
                put("km",    String.format(Locale.US, "%.2f", km).toDouble())
                put("dur",   durMin)

                put("maxKmh", String.format(Locale.US, "%.1f", maxKmh).toDouble())
            })
            val ed = p.edit()
            val trimmed = if (arr.length() > 500) {
                val t = JSONArray()
                for (i in (arr.length()-500) until arr.length()) t.put(arr.get(i))

                try { ed.putString("flutter.sessionsMensili", PharosTragitti.mensiliConAggiunta(p, arr, 0, arr.length() - 500)) }
                catch (t: Throwable) { PharosRuntime.errore("guardiano.riepilogoMensile", t) }
                t
            } else arr

            if (ed.putString("flutter.sessions", trimmed.toString()).commit())
            {
                PharosRuntime.tragittoSalvato(this, endMs)
                promemoriaDaFare = true
            }
            else PharosRuntime.errore("guardiano.saveSession", RuntimeException("commit=false: tragitto non salvato"))
        } catch (t: Throwable) { PharosRuntime.errore("guardiano.saveSession", t) }
    }

    private fun riassumiMensile(p: android.content.SharedPreferences, arr: JSONArray, da: Int, a: Int) =
        PharosTragitti.riassumiMensile(p, arr, da, a)

    private fun trimmedMean(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        if (values.size < 5) return values.average()
        val sorted = values.sorted()
        val trim = (sorted.size * 0.25).toInt().coerceAtLeast(1)
        val core = sorted.subList(trim, sorted.size - trim)
        return if (core.isEmpty()) sorted[sorted.size / 2] else core.average()
    }

    private fun waveThenSpeak(key: String) {
        val come = PharosVoce.come(this, key) { motivo ->
            PharosLog.write(PharosLog.T_STATE, "AVVISO taciuto ($key): $motivo")
        } ?: return
        if (come == "voce") { speak(key); return }
        val res = when (key) { "vpn_on" -> R.raw.glissando_blocco_scende; "vpn_off" -> R.raw.glissando_ripristino_sale; else -> return }
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val mp = MediaPlayer.create(this, res, attrs, 0) ?: return

            val vol = readInt(prefs(), "flutter.suoniVol", 100).coerceIn(10, 100) / 100f
            try { mp.setVolume(vol, vol) } catch (_: Exception) {}
            mp.setOnCompletionListener { m -> try { m.release() } catch (_: Exception) {}; handler.post { finalStop() } }
            mp.setOnErrorListener { m, _, _ -> try { m.release() } catch (_: Exception) {}; handler.post { finalStop() }; true }
            mp.start()
        } catch (_: Exception) { }
    }

    private fun speak(key: String) {
        if (tts == null) return
        if (!ttsReady) {

            if (PharosVoce.come(this, key) == "voce") { voceInAttesa = key; voceInAttesaMs = SystemClock.elapsedRealtime() }
            return
        }
        if (PharosVoce.come(this, key) != "voce") return
        val p = prefs()
        val lang = try { p.getString("flutter.language", "it") ?: "it" } catch (_: Exception) { "it" }
        try { tts?.language = if (lang == "en") Locale.ENGLISH else Locale.ITALIAN } catch (_: Exception) {}

        val rate = readInt(p, "flutter.voiceRate", 100).coerceIn(80, 120) / 100f
        try { tts?.setSpeechRate(rate) } catch (_: Exception) {}

        val name = if (lang == "en") "Pharos." else "Faros."
        val msg = when (key) {
            "vpn_on"  -> if (lang == "en") "$name Data flow interrupted."  else "$name Flusso dati interrotto."
            "vpn_off" -> if (lang == "en") "$name Data flow restored."     else "$name Flusso dati ripristinato."
            "ready"   -> if (lang == "en") "$name If you have arrived, tap End drive." else "$name Se sei arrivato, tocca Fine guida."
            else -> return
        }
        try { tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "pharos_" + key) } catch (_: Exception) {}
    }

    private fun readInt(p: android.content.SharedPreferences, key: String, def: Int): Int =
        try { p.getInt(key, def) } catch (_: Exception) {
            try { (p.getLong(key, def.toLong())).toInt() } catch (_: Exception) { def }
        }

    private fun prefs() = getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)

    private fun fmtCountdown(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun notifText(): String {

        fun t(it: String, en: String) = PharosLingua.t(this, it, en)
        val conto = fmtCountdown(closingInMs)
        val vicino = closingInMs in 0..COUNTDOWN_SHOW_MS
        if (gpsLost) {
            return if (vicino) t("Segnale GPS assente - chiusura tra $conto", "No GPS signal - closing in $conto")
                   else t("Segnale GPS assente", "No GPS signal")
        }
        return when (state) {
            DriveState.IDLE    -> if (vicino) t("In attesa - chiusura tra $conto", "Waiting - closing in $conto") else t("GPS attivo - In attesa", "GPS on - Waiting")

            DriveState.DRIVING -> if (PharosVpnService.running) t("In guida - blocco attivo - ${velTesto()}", "Driving - block on - ${velTesto()}")
                                  else t("In guida - blocco dati NON attivo", "Driving - data block NOT active")
            DriveState.SLOWING -> if (vicino) t("Fermo - chiusura tra $conto", "Stopped - closing in $conto")
                                  else if (PharosVpnService.running) t("Rallentando - blocco attivo", "Slowing down - block on")
                                  else t("Rallentando - blocco dati NON attivo", "Slowing down - data block NOT active")
            DriveState.READY   -> if (vicino) t("Arrivato? Chiusura tra $conto", "Arrived? Closing in $conto") else t("Sei arrivato? Premi Fine guida", "Arrived? Tap End drive")
        }
    }

    private fun buildNotif(): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java)
        val tap = PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(this, CH_ID)
            .setContentTitle("Pharos")
            .setContentText(notifText())
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(tap)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        b.addAction(0, PharosLingua.t(this, "Termina", "Stop"), MainActivity.intentoTermina(this, 3))
        b.setDeleteIntent(NotificaToltaReceiver.intento(this, NotificaToltaReceiver.GUARDIANO))
        return b.build()
    }

    private fun refreshNotif() {
        try { (getSystemService(NotificationManager::class.java)).notify(NOTIF_ID, buildNotif()) } catch (_: Exception) {}
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            val ch = NotificationChannel(CH_ID, PharosLingua.t(this, "Pharos — guida", "Pharos — driving"), NotificationManager.IMPORTANCE_LOW)
            ch.description = PharosLingua.t(this, "Monitoraggio guida", "Driving monitor"); ch.setShowBadge(false); ch.enableVibration(false)
            (getSystemService(NotificationManager::class.java)).createNotificationChannel(ch)
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        PharosLog.write(PharosLog.T_LIFE,
            "app chiusa dai recenti — il Guardiano resta vivo (stato=$state vpn=$vpnActive)")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        tragittoAperto = false

        PharosMisura.gpsBuonoPerAncora = false

        if (isRunning) {
            PharosLog.recordKill("Guardiano onDestroy — DURANTE LA GUIDA"); PharosRuntime.servizioDistrutto(this, "Guardiano")

            try { synchronized(LOCK) { saveSession() } } catch (t: Throwable) { PharosRuntime.errore("guardiano.saveSession(onDestroy)", t) }
        }
        else           PharosLog.write(PharosLog.T_LIFE, "Guardiano onDestroy (spegnimento regolare)")
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null; ttsReady = false
        try { locMgr?.removeUpdates(locListener) } catch (_: Exception) {}
        handler.removeCallbacksAndMessages(null)
        if (vpnActive || PharosVpnService.running) stopVpn()
        PharosMisura.ferma("Guardiano")
        isRunning = false; listening = false

        riarmaSentinella("morte del Guardiano")

        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (_: Exception) {}
        super.onDestroy()
    }
}
