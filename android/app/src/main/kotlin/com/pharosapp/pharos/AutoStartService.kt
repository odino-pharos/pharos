package com.pharosapp.pharos

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.*
import androidx.core.app.NotificationCompat
import com.pharosapp.pharos.logic.PharosMotionLogic
import kotlin.math.abs
import kotlin.math.sqrt

class AutoStartService : Service(), SensorEventListener {

    companion object {

        const val PHAROS_BUILD = "3.8.7"

        const val CH_ID    = "pharos_auto_ch"
        const val NOTIF_ID = 1003

        const val ACTION_START = "com.pharosapp.pharos.AUTO_START"

        const val EXTRA_NON_CONFERMATA = "pharos_partenza_non_confermata"

        @Volatile var nonConfermateDiFila = 0
        @Volatile var ultimaNonConfermataMs = 0L

        const val ACTION_STOP  = "com.pharosapp.pharos.AUTO_STOP"

        const val ACTION_STOP_USER = "com.pharosapp.pharos.AUTO_STOP_USER"

        const val ACTION_SVEGLIA = "com.pharosapp.pharos.AUTO_SVEGLIA"

        const val SVEGLIA_MS = 5 * 60_000L

        const val ACTION_NOTIFICA_TOLTA = "com.pharosapp.pharos.AUTO_NOTIFICA_TOLTA"

        const val ACTION_AGGIORNA_NOTIFICA = "com.pharosapp.pharos.AUTO_AGGIORNA_NOTIFICA"

        const val ACC_THRESHOLD      = 1.0f

        const val ACC_WINDOW_MS      = 6_000L

        const val ACC_MIN_SAMPLES    = 12

        const val ACC_HITS_FRACTION  = 0.15f

        const val ACC_HITS_MIN       = 10

        const val GRAVITY_TAU_S      = 1.5

        const val COH_TAU_S          = 3.0

        const val COH_MIN_NET        = 0.30f

        const val COH_MIN            = 0.60f

        const val SWEEP_INTERVAL_MS  = 4 * 60_000L
        const val SWEEP_MIN_HITS     = 3

        const val POLL_INTERVAL_MS   = 5_000L
        const val GPS_WINDOW_MS      = 90_000L

        const val V_MAX_VEICOLO_MS   = 50.0

        const val CONFIRM_KMH        = 9.0

        const val MAX_ACCURACY_M     = 35f

        const val CONFIRM_DIST_M     = 80f

        const val CONFIRM_HITS       = 2

        const val EARLY_ABORT_MS     = 40_000L
        const val EARLY_ABORT_DIST_M = 30f

        const val NO_FIX_ABORT_MS    = 60_000L

        const val FALSE_COOLDOWN_MS     = 90_000L

        const val FALSE_COOLDOWN_MAX_MS = 120_000L

        const val SOSPETTO_RETE_MS = 120_000L

        const val STREAK_RESET_MS       = 15 * 60_000L

        const val BLIND_COOLDOWN_MS     = 90_000L

        const val LIV_NORMALE  = 0
        const val LIV_RALLENTA = 1
        const val LIV_SOSPESO  = 2

        const val BATT_RALLENTA_PCT  = 20
        const val BATT_SOSPENDI_PCT  = 10

        const val BATT_TORNA_NORMALE_PCT = 25
        const val BATT_TORNA_RALLENTA_PCT = 15

        const val TEMP_RALLENTA_C    = 40.0
        const val TEMP_SOSPENDI_C    = 43.0
        const val TEMP_TORNA_NORMALE_C  = 37.0
        const val TEMP_TORNA_RALLENTA_C = 41.0

        const val SWEEP_RIDOTTO_MS   = 10 * 60_000L
        const val GUARD_CHECK_MS     = 60_000L

        const val HEARTBEAT_MS       = 60_000L
        const val PREF_HEARTBEAT     = "pharos_auto_heartbeat"

        const val PREF_HEARTBEAT_MONO = "pharos_auto_heartbeat_mono"

        const val PREF_BOOT_ID        = "pharos_auto_boot_id"

        fun bootId(): Long = System.currentTimeMillis() - SystemClock.elapsedRealtime()

        fun beatAgeMs(p: android.content.SharedPreferences): Long {
            val mono   = try { p.getLong(PREF_HEARTBEAT_MONO, 0L) } catch (_: Exception) { 0L }
            val stored = try { p.getLong(PREF_BOOT_ID, 0L) } catch (_: Exception) { 0L }
            if (mono > 0L && stored > 0L && Math.abs(bootId() - stored) < 10_000L) {
                return (SystemClock.elapsedRealtime() - mono).coerceAtLeast(0L)
            }
            val beat = try { p.getLong(PREF_HEARTBEAT, 0L) } catch (_: Exception) { 0L }
            return if (beat > 0L) (System.currentTimeMillis() - beat).coerceAtLeast(0L) else -1L
        }
        const val PREF_ENABLED       = "flutter.autoStartEnabled"

        @Volatile var running   = false
        @Volatile var paused    = false

        @Volatile var livelloGuardia = LIV_NORMALE

        @Volatile var livBatteria = LIV_NORMALE
        @Volatile var livCalore   = LIV_NORMALE

        @Volatile var battPct  = -1

        @Volatile var battTemp = 0.0
        @Volatile var verifying = false
        @Volatile var lastPauseReason = ""
    }

    private val handler = Handler(Looper.getMainLooper())
    private var sensorMgr: SensorManager? = null
    private var accel: Sensor? = null

    private var accelIsWakeup = false

    private var gx = 0f; private var gy = 0f; private var gz = 0f
    private var gravityReady = false

    private var usaLineare = false
    private var cohX = 0f; private var cohY = 0f; private var cohZ = 0f
    private var coerenza = 0f
    private var lastSampleMs = 0L

    private var orologioVerificato = false

    private var orologioSensoreOk = false

    private fun tempoCampione(e: SensorEvent, consegnaMs: Long): Long {
        val t = e.timestamp / 1_000_000L
        if (!orologioVerificato) {
            orologioVerificato = true
            val scarto = consegnaMs - t

            orologioSensoreOk = t > 0L && scarto >= -1_000L && scarto <= 5 * 60_000L
            PharosLog.write(PharosLog.T_SPEED,
                if (orologioSensoreOk)
                    "orologio del sensore VERIFICATO: uso i tempi veri di campionamento (ritardo di consegna ${scarto}ms)"
                else
                    "orologio del sensore NON utilizzabile (scarto ${scarto}ms) — ripiego sui tempi di consegna")
        }
        return if (orologioSensoreOk) t else consegnaMs
    }

    private var gyro: Sensor? = null
    private var rotMedia = 0f
    private var rotPicco = 0f
    private var lastGyroMs = 0L

    private var accordoGps = -1.0
    private var ultimaVKmh = -1.0
    private var ultimaVMs = 0L
    private var netCorrente = 0f
    private var locMgr: LocationManager? = null
    private var tts: android.speech.tts.TextToSpeech? = null
    private var ttsReady = false
    @Volatile private var voceInAttesa: String? = null
    private var voceInAttesaMs = 0L
    private var voceInAttesaChiave = ""

    private val hits = ArrayDeque<Long>()
    private val window = ArrayDeque<Long>()
    private val moves = ArrayDeque<Long>()

    private val hitSeconds = ArrayDeque<Long>()

    private var verifyAnchor: Location? = null
    private var verifyHits = 0
    private var verifyCamminoScritto = false
    private var sospettiACasa = 0
    private var verifyAnchorMs = 0L
    private var verifyLastLoc: Location? = null
    private var verifyMaxDist = 0f
    private var verifyUltimaPrecisioneM = -1f
    private var verifyUltimoFixMs = 0L

    private var falseStreak = 0
    private var cooldownUntilMs = 0L
    private var lastFalseMs = 0L

    private var blindStreak = 0
    private var lastBlindMs = 0L
    private var suppressed = 0

    private var primoBloccatoMs = 0L
    private var verificaBloccataDaMs = 0L
    private var primoBloccatoFinePausaMs = 0L
    private var verificaBloccataFinoMs = 0L
    private var ultimoSospettoACasaMs = 0L
    private var permessoNegatoDetto = false
    private var sospettiDaCammino = 0

    private var sospettiInPausaGesto = 0

    private var accPeak    = 0f
    private var accOver    = 0
    private var accSamples = 0
    private var beatN      = 0
    private var verifyStartedMs  = 0L
    private var gpsListening     = false

    private var verificaDiRecupero = false
    private var recuperoGuidaInizioMs = 0L

    override fun onCreate() {
        super.onCreate()
        PharosLog.init(this)
        PharosLog.write(PharosLog.T_LIFE, "Sentinella onCreate")
        createChannel()
        sensorMgr = getSystemService(Context.SENSOR_SERVICE) as? SensorManager

        fun pick(tipo: Int): Sensor? = try {
            sensorMgr?.getDefaultSensor(tipo, true) ?: sensorMgr?.getDefaultSensor(tipo)
        } catch (_: Exception) { sensorMgr?.getDefaultSensor(tipo) }

        accel = pick(Sensor.TYPE_LINEAR_ACCELERATION) ?: pick(Sensor.TYPE_ACCELEROMETER)

        gyro = pick(Sensor.TYPE_GYROSCOPE)
        usaLineare = accel?.type == Sensor.TYPE_LINEAR_ACCELERATION
        accelIsWakeup = try { accel?.isWakeUpSensor ?: false } catch (_: Exception) { false }
        PharosLog.write(PharosLog.T_SPEED,
            "sensore: ${if (accel == null) "ASSENTE" else if (usaLineare) "accelerazione lineare (gravità tolta dal sistema)" else "accelerometro semplice (gravità tolta da noi)"}" +
            "${if (accel == null) "" else if (accelIsWakeup) " · wakeup (lavora a schermo spento)" else " · NON-wakeup (può tacere a schermo spento)"}")
        locMgr    = getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    }

    private fun initTts() {
        if (tts != null) return
        try {
            tts = android.speech.tts.TextToSpeech(this) { st ->
                if (st == android.speech.tts.TextToSpeech.SUCCESS) {
                    ttsReady = true
                    try {
                        tts?.language = if (prefLang() == "en") java.util.Locale.ENGLISH else java.util.Locale.ITALIAN
                        tts?.setPitch(0.88f)

                        tts?.setSpeechRate(prefVoiceRate())
                    } catch (_: Exception) {}

                    handler.post {
                        val t = voceInAttesa; voceInAttesa = null
                        if (t != null && android.os.SystemClock.elapsedRealtime() - voceInAttesaMs <= DriveService.VOCE_ATTESA_MAX_MS)
                            speak(voceInAttesaChiave, t)
                    }
                } else voceInAttesa = null
            }
        } catch (_: Exception) {}
    }

    private fun prefLang(): String = try {
        getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            .getString("flutter.language", "it") ?: "it"
    } catch (_: Exception) { "it" }

    private fun prefVoiceRate(): Float = try {
        val p = getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        val v = try { p.getInt("flutter.voiceRate", 100) }
                catch (_: Exception) { p.getLong("flutter.voiceRate", 100L).toInt() }
        v.coerceIn(80, 120) / 100f
    } catch (_: Exception) { 1.00f }

    private fun speak(chiave: String, text: String) {
        val come = PharosVoce.come(this, chiave) { motivo ->
            PharosLog.write(PharosLog.T_STATE, "AVVISO taciuto ($chiave): $motivo")
        }
        if (come != "voce") return
        if (!ttsReady) { if (tts != null) { voceInAttesa = text; voceInAttesaChiave = chiave; voceInAttesaMs = android.os.SystemClock.elapsedRealtime() }; return }
        try { tts?.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "pharos_auto") } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {

        if (intent?.action == ACTION_SVEGLIA) {
            if (running) { sveglia(); return START_STICKY }

            SvegliaReceiver.rilascia()
            stopSelf(startId); return START_NOT_STICKY
        }

        PharosRuntime.avvia(this, if (intent == null) "sticky-sentinella"
                                  else "sentinella:" + (intent.action?.substringAfterLast('.') ?: "-"))

        RipartenzaJob.pianifica(this)

        PharosLog.write(PharosLog.T_LIFE,
            "Sentinella onStartCommand action=${intent?.action ?: "NULL(rigenerata dal sistema)"} " +
            "flags=$flags running=$running guidando=${DriveService.isRunning}")

        if (!running && (intent?.action == ACTION_AGGIORNA_NOTIFICA || intent?.action == ACTION_NOTIFICA_TOLTA)) {
            stopSelf(startId); return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_AGGIORNA_NOTIFICA -> { if (running) { createChannel(); refreshNotif() }; return START_STICKY }
            ACTION_NOTIFICA_TOLTA -> {

                if (running) {
                    PharosLog.write(PharosLog.T_LIFE, "notifica d'ascolto TOLTA (dall'utente o dal sistema) — rimessa: la Sentinella e' in ascolto")
                    createChannel(); refreshNotif()
                }
                return START_STICKY
            }
            ACTION_STOP -> { stopEverything(); return START_NOT_STICKY }
            ACTION_STOP_USER -> {

                PharosLog.write(PharosLog.T_USER, "TERMINA (Sentinella) — modalità automatica lasciata invariata · " +
                    "resta ferma fino alla riapertura dell'app o al prossimo riavvio del telefono")
                PharosAvvio.terminaUtente(this)

                try {
                    android.widget.Toast.makeText(applicationContext, PharosLingua.t(this,
                        "Φάρος è stata terminata. Riapri l'app per ripristinare l'avvio automatico.",
                        "Φάρος has been stopped. Reopen the app to restore automatic start."), android.widget.Toast.LENGTH_LONG).show()
                } catch (t: Throwable) { PharosRuntime.errore("sentinella.toastTermina", t) }

                if (!DriveService.killUiPending()) DriveService.chiudiInterfaccia(this)
                stopEverything(); return START_NOT_STICKY
            }
            else -> {

                if (DriveService.isRunning) {

                    try { startForeground(NOTIF_ID, buildNotif()) }
                    catch (t: Throwable) { PharosRuntime.errore("sentinella.startForeground(guardiano attivo)", t) }
                    stopEverything(); return START_NOT_STICKY
                }
                if (!startStandby()) return START_NOT_STICKY
                if (intent?.getBooleanExtra(EXTRA_NON_CONFERMATA, false) == true) partenzaNonConfermata()
            }
        }

        return START_STICKY
    }

    private fun partenzaNonConfermata() {
        val now = SystemClock.elapsedRealtime()
        if (ultimaNonConfermataMs > 0L && now - ultimaNonConfermataMs > STREAK_RESET_MS) nonConfermateDiFila = 0
        nonConfermateDiFila++
        ultimaNonConfermataMs = now
        if (nonConfermateDiFila < 2) {
            PharosLog.write(PharosLog.T_GPS, "partenza NON CONFERMATA dal Guardiano (la prima di fila): nessuna pausa, in ascolto")
            return
        }
        falseStreak = nonConfermateDiFila - 1
        lastFalseMs = now
        val pausa = minOf(FALSE_COOLDOWN_MS * falseStreak, FALSE_COOLDOWN_MAX_MS)
        cooldownUntilMs = now + pausa
        PharosLog.write(PharosLog.T_GPS, "partenza NON CONFERMATA dal Guardiano ($nonConfermateDiFila di fila): " +
            "conta come falso allarme · pausa ${pausa / 1000}s (falsi consecutivi: $falseStreak)")
    }

    private fun startStandby(): Boolean {
        if (running) { refreshNotif(); return true }
        PharosLog.write(PharosLog.T_LIFE, "Sentinella IN ASCOLTO (stand-by avviato)")

        try { startForeground(NOTIF_ID, buildNotif()) }
        catch (t: Throwable) {

            PharosRuntime.errore("sentinella.startForeground", t)
            PharosLog.write(PharosLog.T_ERR, "Sentinella: Android ha RIFIUTATO il primo piano (${t.javaClass.simpleName}) — mi fermo e avviso l'utente")
            RipartenzaJob.avvisaAvvioRifiutato(applicationContext)
            stopSelf()
            return false
        }

        if (!PharosLegale.accettato(this)) {
            PharosLegale.avvioRifiutato(this, "Sentinella")
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
            stopSelf()
            return false
        }
        PharosAmbiente.allaPerditaDelWifi = { handler.post(reteLasciata) }
        PharosRuntime.marca(this, com.pharosapp.pharos.logic.PharosRuntimeLogic.ST_STANDBY)

        PharosMisura.avvia(this, "Sentinella")
        running = true
        paused = false
        verifying = false
        lastPauseReason = ""
        initTts()
        startForeground(NOTIF_ID, buildNotif())
        registerBatteryReceiver()
        checkGuards()
        if (!paused) startAccel()
        handler.postDelayed(guardTicker, GUARD_CHECK_MS)
        handler.removeCallbacks(sweepTicker)
        handler.postDelayed(sweepTicker, intervalloSweep())
        handler.postDelayed(heartbeat, HEARTBEAT_MS)
        ultimoSweepMs = SystemClock.elapsedRealtime(); ultimoBattitoMs = ultimoSweepMs
        programmaSveglia()
        writeHeartbeat()

        val rec = PharosRuntime.consumaRecupero()
        if (rec >= 0L) handler.post { avviaRecupero(rec) }
        return true
    }

    private fun avviaRecupero(guidaInizioMs: Long) {
        if (!running) return
        if (paused || verifying) {
            PharosRuntime.evento("RECUPERO non eseguito: " + if (paused) "guardia attiva ($lastPauseReason)" else "verifica gia' in corso")
            return
        }
        PharosRuntime.evento("RECUPERO: verifica GPS immediata" +
            if (guidaInizioMs > 0L) " (con continuita' della guida iniziata alle ${
                java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(guidaInizioMs))})" else "")
        recuperoGuidaInizioMs = guidaInizioMs
        verificaDiRecupero = true
        beginGpsVerify(bypassCooldown = true, motivo = "recupero dopo interruzione del runtime")
        if (!verifying) { verificaDiRecupero = false; recuperoGuidaInizioMs = 0L }
    }

    private val reteLasciata = Runnable {
        val n = sospettiACasa
        if (!running || paused || verifying || n <= 0 || DriveService.isRunning) return@Runnable

        val ora = SystemClock.elapsedRealtime()
        if (ora - ultimoSospettoACasaMs > SOSPETTO_RETE_MS) return@Runnable
        if (PharosMisura.cammino.camminoDimostrato(ora, 0L, DriveService.CAMMINO_FRESCO_MS)) return@Runnable
        beginGpsVerify(bypassCooldown = true, motivo = "rete d'arrivo lasciata dopo $n sospetti ignorati")
    }

    private fun stopEverything(handOff: Boolean = false) {
        PharosAmbiente.allaPerditaDelWifi = null
        handler.removeCallbacks(reteLasciata)
        PharosLog.write(PharosLog.T_LIFE, "Sentinella SPENTA (stop richiesto)")
        PharosMisura.ferma("Sentinella")
        running = false; paused = false; verifying = false
        livelloGuardia = LIV_NORMALE; livBatteria = LIV_NORMALE; livCalore = LIV_NORMALE
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null; ttsReady = false
        moves.clear()
        stopAccel(); stopGps()
        unregisterBatteryReceiver()
        handler.removeCallbacksAndMessages(null)
        passaggioInCorso = false
        annullaSveglia(); rilasciaVeglia()
        clearHeartbeat()
        verificaDiRecupero = false; recuperoGuidaInizioMs = 0L

        if (!handOff && !DriveService.isRunning) PharosRuntime.pulisci(this, "sentinella spenta")
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (_: Exception) {}
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        PharosLog.write(PharosLog.T_LIFE,
            "app chiusa dai recenti — la Sentinella resta viva (running=$running)")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {

        if (running) { PharosLog.recordKill("Sentinella onDestroy"); PharosRuntime.servizioDistrutto(this, "Sentinella") }
        else         PharosLog.write(PharosLog.T_LIFE, "Sentinella onDestroy (spegnimento regolare)")
        running = false; verifying = false
        PharosAmbiente.allaPerditaDelWifi = null
        handler.removeCallbacks(reteLasciata)
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null; ttsReady = false
        stopAccel(); stopGps()
        unregisterBatteryReceiver()

        handler.removeCallbacksAndMessages(null)
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAccel() {
        val s = accel ?: return
        try {

            sensorMgr?.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL)
            gyro?.let { sensorMgr?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        } catch (t: Throwable) { PharosRuntime.errore("sentinella.registerListener", t) }
    }

    private fun stopAccel() {
        try { sensorMgr?.unregisterListener(this) } catch (_: Exception) {}
        hits.clear()
        window.clear()

        gravityReady = false
        cohX = 0f; cohY = 0f; cohZ = 0f; coerenza = 0f
        lastSampleMs = 0L; lastGyroMs = 0L; orologioVerificato = false
        rotMedia = 0f; rotPicco = 0f; lastGyroMs = 0L
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun aggiornaRotazione(e: SensorEvent) {

        val now = tempoCampione(e, SystemClock.elapsedRealtime())
        val dt = if (lastGyroMs > 0L && now > lastGyroMs) (now - lastGyroMs) / 1000.0 else 0.0
        lastGyroMs = now
        val om = PharosMotionLogic.moduloRotazione(e.values[0], e.values[1], e.values[2])
        if (om > rotPicco) rotPicco = om
        rotMedia = PharosMotionLogic.mediaInseguente(rotMedia, om, dt, COH_TAU_S)
    }

    private fun updateCoerenza(dx: Float, dy: Float, dz: Float, net: Float, dtS: Double) {

        if (net < COH_MIN_NET || dtS <= 0.0) return
        var ux = dx / net; var uy = dy / net; var uz = dz / net

        if (cohX * ux + cohY * uy + cohZ * uz < 0f) { ux = -ux; uy = -uy; uz = -uz }

        cohX = PharosMotionLogic.mediaInseguente(cohX, ux, dtS, COH_TAU_S)
        cohY = PharosMotionLogic.mediaInseguente(cohY, uy, dtS, COH_TAU_S)
        cohZ = PharosMotionLogic.mediaInseguente(cohZ, uz, dtS, COH_TAU_S)
        coerenza = sqrt(cohX * cohX + cohY * cohY + cohZ * cohZ).coerceIn(0f, 1f)
    }

    override fun onSensorChanged(e: SensorEvent?) {
        if (e == null || !running || paused || verifying) return
        val tipo = e.sensor?.type ?: return
        if (tipo == Sensor.TYPE_GYROSCOPE) { aggiornaRotazione(e); return }
        if (tipo != Sensor.TYPE_LINEAR_ACCELERATION && tipo != Sensor.TYPE_ACCELEROMETER) return

        val consegna = SystemClock.elapsedRealtime()
        val now = tempoCampione(e, consegna)
        val dtS = if (lastSampleMs > 0L && now > lastSampleMs) (now - lastSampleMs) / 1000.0 else 0.0
        lastSampleMs = now

        val ax = e.values[0]; val ay = e.values[1]; val az = e.values[2]
        val dx: Float; val dy: Float; val dz: Float
        if (usaLineare) {

            dx = ax; dy = ay; dz = az
        } else {

            if (!gravityReady) {
                gx = ax; gy = ay; gz = az; gravityReady = true
            } else if (dtS > 0.0) {
                gx = PharosMotionLogic.mediaInseguente(gx, ax, dtS, GRAVITY_TAU_S)
                gy = PharosMotionLogic.mediaInseguente(gy, ay, dtS, GRAVITY_TAU_S)
                gz = PharosMotionLogic.mediaInseguente(gz, az, dtS, GRAVITY_TAU_S)
            }
            dx = ax - gx; dy = ay - gy; dz = az - gz
        }
        val net = sqrt(dx * dx + dy * dy + dz * dz)

        if (DriveService.isRunning) { hits.clear(); return }

        accSamples++
        if (net > accPeak) accPeak = net
        if (net >= ACC_THRESHOLD) accOver++
        netCorrente = net
        updateCoerenza(dx, dy, dz, net, dtS)

        while (hits.isNotEmpty() && now - hits.first() > ACC_WINDOW_MS) hits.removeFirst()
        while (window.isNotEmpty() && now - window.first() > ACC_WINDOW_MS) window.removeFirst()
        while (moves.isNotEmpty() && now - moves.first() > SWEEP_INTERVAL_MS) moves.removeFirst()
        while (hitSeconds.isNotEmpty() && now - hitSeconds.first() > ACC_WINDOW_MS) hitSeconds.removeFirst()

        window.addLast(now)

        if (net >= 0.25f && (moves.isEmpty() || now - moves.last() >= 1_000L)) moves.addLast(now)

        if (net >= ACC_THRESHOLD) {
            hits.addLast(now)

            if (hitSeconds.isEmpty() || now - hitSeconds.last() >= 1_000L) hitSeconds.addLast(now)
            val tot = window.size

            if (tot < ACC_MIN_SAMPLES) return
            val needed = maxOf(ACC_HITS_MIN, Math.ceil(tot * ACC_HITS_FRACTION.toDouble()).toInt())

            if (hits.size >= needed && coerenza >= COH_MIN) {

                val hitCount = hits.size
                val secondiAttivi = hitSeconds.size
                hits.clear(); window.clear(); hitSeconds.clear()

                val riga = "accelerometro HA FATTO SCATTARE il sospetto: netto=${"%.2f".format(net)} " +
                    "picco=${"%.2f".format(accPeak)} soglia=$ACC_THRESHOLD " +
                    "hit=$hitCount/$tot campioni in ${ACC_WINDOW_MS/1000}s (ne servivano $needed) " +
                    "secondiAttivi=$secondiAttivi/${ACC_WINDOW_MS/1000} " +
                    "coerenza=${"%.2f".format(coerenza)} rotazione=${"%.2f".format(rotMedia)}/${"%.2f".format(rotPicco)}"
                beginGpsVerify(rigaSospetto = if (!inPausa(consegna)) riga else null)
            }
        }
    }

    private fun inPausa(now: Long): Boolean = now < cooldownUntilMs

    private fun beginGpsVerify(bypassCooldown: Boolean = false, motivo: String = "accelerometro ha sospettato un veicolo",
                               rigaSospetto: String? = null) {
        if (passaggioInCorso) return
        if (verifying || paused || !running) return

        if (PharosPausa.attiva(this)) { sospettiInPausaGesto++; return }
        if (sospettiInPausaGesto > 0) {
            PharosLog.write(PharosLog.T_GPS, "pausa del gesto finita: $sospettiInPausaGesto sospetti ignorati durante la pausa")
            sospettiInPausaGesto = 0
        }
        val now = SystemClock.elapsedRealtime()

        val aCasa = try { PharosAmbiente.aCasa() } catch (_: Throwable) { false }
        if (aCasa) {
            if (sospettiACasa == 0) PharosLog.write(PharosLog.T_GPS,
                "sospetto di veicolo IGNORATO: collegato alla rete d'arrivo ${PharosAmbiente.reteAttuale()} (non si guida dentro la portata del Wi-Fi di casa) — GPS spento")
            sospettiACasa++; ultimoSospettoACasaMs = now
            return
        }
        if (sospettiACasa > 1 && !motivo.startsWith("rete d'arrivo lasciata"))
            PharosLog.write(PharosLog.T_GPS, "rete d'arrivo lasciata: $sospettiACasa sospetti ignorati mentre si era collegati")
        sospettiACasa = 0

        if (!bypassCooldown && PharosMisura.cammino.camminoDimostrato(now, 0L, DriveService.CAMMINO_FRESCO_MS)) {
            if (sospettiDaCammino == 0) PharosLog.write(PharosLog.T_GPS,
                "sospetto di veicolo IGNORATO: il telefono sta dimostrando un cammino (chi cammina non guida) — GPS spento")
            sospettiDaCammino++
            return
        }
        if (sospettiDaCammino > 1) PharosLog.write(PharosLog.T_GPS,
            "cammino finito: $sospettiDaCammino sospetti ignorati mentre si camminava")
        sospettiDaCammino = 0
        if (!bypassCooldown && now < cooldownUntilMs) {

            if (suppressed == 0) { primoBloccatoMs = now; primoBloccatoFinePausaMs = cooldownUntilMs }
            suppressed++
            return
        }
        if (rigaSospetto != null) PharosLog.write(PharosLog.T_SPEED, rigaSospetto)
        PharosLog.write(PharosLog.T_GPS,
            "verifica GPS AVVIATA ($motivo)" +
            if (suppressed > 0) " · $suppressed sospetti bloccati dalla pausa" else "")
        verificaBloccataDaMs = if (suppressed > 0) primoBloccatoMs else 0L
        verificaBloccataFinoMs = if (suppressed > 0) primoBloccatoFinePausaMs else 0L
        suppressed = 0; primoBloccatoMs = 0L; primoBloccatoFinePausaMs = 0L
        verifying = true
        tieniSveglio()
        PharosRuntime.marca(this, com.pharosapp.pharos.logic.PharosRuntimeLogic.ST_VERIFY)
        verifyAnchor = null
        verifyAnchorMs = 0L
        verifyProlungata = false
        verifyLastLoc = null
        verifyHits = 0; verifyCamminoScritto = false
        accordoGps = -1.0; ultimaVKmh = -1.0; ultimaVMs = 0L
        verifyUltimaPrecisioneM = -1f; verifyUltimoFixMs = 0L
        verifyMaxDist = 0f
        verifyStartedMs = SystemClock.elapsedRealtime()
        stopAccel()
        refreshNotif()

        handler.postDelayed(verifyTimeout, GPS_WINDOW_MS)

        handler.postDelayed(verifyNessunFix, NO_FIX_ABORT_MS)
        startGps()
    }

    private enum class Esito {

        CONFERMATO,

        FALSO_ALLARME,

        NON_VISTO,

        INTERROTTA
    }

    private fun endGpsVerify(esito: Esito) {
        if (!verifying) return

        if (esito != Esito.CONFERMATO) rilasciaVeglia()
        val now = SystemClock.elapsedRealtime()
        var pausaS = 0L
        when (esito) {
            Esito.CONFERMATO -> {

                falseStreak = 0; blindStreak = 0
                cooldownUntilMs = 0L
                if (verificaBloccataDaMs > 0L && verifyStartedMs >= verificaBloccataDaMs) PharosLog.write(PharosLog.T_GPS,

                    "PAUSA misurata: partenza confermata; ritardo MASSIMO dovuto alla pausa " +
                    "${(minOf(verifyStartedMs, if (verificaBloccataFinoMs > 0L) verificaBloccataFinoMs else verifyStartedMs) - verificaBloccataDaMs).coerceAtLeast(0L) / 1000}s " +
                    "(dal primo sospetto bloccato alla fine della pausa o all'inizio di questa verifica)" +
                    (if (verificaBloccataFinoMs > 0L && verifyStartedMs > verificaBloccataFinoMs)
                        " · verifica partita ${(verifyStartedMs - verificaBloccataFinoMs) / 1000}s dopo la fine della pausa" else ""))
                verificaBloccataDaMs = 0L
            }
            Esito.FALSO_ALLARME -> {

                val corpoProvaFuori = try {
                    PharosMisura.cammino.camminoDimostrato(now, verifyStartedMs, now - verifyStartedMs)
                } catch (_: Throwable) { false }

                if (corpoProvaFuori) {
                    val daMs = maxOf(verifyStartedMs, PharosMisura.cammino.ultimoCamminoMs -
                        (com.pharosapp.pharos.logic.RilevatoreCammino.FINESTRE * com.pharosapp.pharos.logic.RilevatoreCammino.DURATA_S * 1000).toLong())
                    try { com.pharosapp.pharos.motore30.PharosFaseA.insegnaFalsoAllarme(daMs, now) } catch (_: Throwable) { }
                }
                else PharosLog.write(PharosLog.T_STATE, "falso allarme SENZA etichetta: nessun cammino nell'intervallo " +
                    "— il telefono poteva essere a bordo di un veicolo fermo (non so)")

                if (lastFalseMs > 0L && now - lastFalseMs > STREAK_RESET_MS) falseStreak = 0
                falseStreak++
                lastFalseMs = now
                val pausa = minOf(FALSE_COOLDOWN_MS * falseStreak, FALSE_COOLDOWN_MAX_MS)
                cooldownUntilMs = now + pausa
                pausaS = pausa / 1000
            }
            Esito.NON_VISTO -> {

                if (lastBlindMs > 0L && now - lastBlindMs > STREAK_RESET_MS) blindStreak = 0
                blindStreak = if (PharosMisura.statoMoto == PharosMisura.MOTO_FERMO) minOf(blindStreak + 1, 3) else 1
                lastBlindMs = now

                val pausa = minOf(BLIND_COOLDOWN_MS * blindStreak, FALSE_COOLDOWN_MAX_MS)
                cooldownUntilMs = now + pausa
                pausaS = pausa / 1000
            }
            Esito.INTERROTTA -> {   }
        }
        val descrizione = when (esito) {
            Esito.CONFERMATO    -> "CONFERMATO → passo al Guardiano"
            Esito.FALSO_ALLARME -> "falso allarme"
            Esito.NON_VISTO     -> "non visto (il GPS non ha potuto guardare)"
            Esito.INTERROTTA    -> "interrotta da Φάρος"
        }
        val codaPausa = when (esito) {
            Esito.FALSO_ALLARME -> " · pausa ${pausaS}s (falsi consecutivi: $falseStreak)"
            Esito.NON_VISTO     -> " · pausa ${pausaS}s (non è un falso allarme; non visti consecutivi da fermi: $blindStreak)"
            else                -> ""
        }
        PharosLog.write(PharosLog.T_GPS,
            "verifica GPS CONCLUSA esito=$descrizione " +
            "durata=${(now - verifyStartedMs) / 1000}s " +
            "allontanamento=${"%.0f".format(verifyMaxDist)}m letture=$verifyHits " +
            "accordoGps=${if (accordoGps < 0) "n/d" else "%.2f".format(accordoGps)}" +
            codaPausa)

        val inPausaGesto = esito == Esito.CONFERMATO && PharosPausa.attiva(this)
        if (inPausaGesto) PharosLog.write(PharosLog.T_LIFE,
            "partenza confermata ma PAUSA DEL GESTO in corso fino alle " +
            "${com.pharosapp.pharos.logic.PausaGesto.ora(PharosPausa.finoMs(this))}: il blocco non riparte ancora")
        val confirmed = esito == Esito.CONFERMATO && !inPausaGesto
        val eraRecupero = verificaDiRecupero
        val guidaRecuperata = recuperoGuidaInizioMs
        verificaDiRecupero = false; recuperoGuidaInizioMs = 0L
        verifying = false
        verifyAnchor = null
        verifyLastLoc = null
        handler.removeCallbacks(verifyTimeout)
        handler.removeCallbacks(verifyNessunFix)
        stopGps()

        if (confirmed) try { PharosCammino.partenza(this) } catch (_: Throwable) { }
        if (confirmed) try { PharosAmbiente.partenza() } catch (_: Throwable) { }
        if (confirmed) {
            var passato = false

            try {

                val nowWall = System.currentTimeMillis()
                val guidaInizio = if (eraRecupero && guidaRecuperata > 0L) guidaRecuperata
                                  else if (verifyAnchorMs > 0L) nowWall - (SystemClock.elapsedRealtime() - verifyAnchorMs)
                                  else nowWall
                PharosRuntime.marca(this, com.pharosapp.pharos.logic.PharosRuntimeLogic.ST_DRIVE, guidaInizio)
                val i = Intent(this, DriveService::class.java).apply {
                    action = DriveService.ACTION_START

                    if (eraRecupero && guidaRecuperata > 0L) putExtra(DriveService.EXTRA_RIPRESA_INIZIO_MS, guidaRecuperata)
                    if (verifyAnchorMs > 0L) {

                        putExtra(DriveService.EXTRA_ETA_INIZIO_MS,
                            SystemClock.elapsedRealtime() - verifyAnchorMs)
                        putExtra(DriveService.EXTRA_METRI_INIZIALI, verifyMaxDist)
                    }

                    putExtra(DriveService.EXTRA_DA_SENTINELLA, true)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
                passato = true
            } catch (t: Throwable) {

                PharosRuntime.errore("handoff.avvioGuardiano", t)
                PharosRuntime.evento("PASSAGGIO AL GUARDIANO FALLITO: la Sentinella resta in ascolto")
                PharosRuntime.marca(this, com.pharosapp.pharos.logic.PharosRuntimeLogic.ST_STANDBY)
            }
            if (passato) {

                passaggioInCorso = true
                passaggioDalMs = SystemClock.elapsedRealtime()
                handler.post(confermaPassaggio)
                return
            }
            rilasciaVeglia()
            if (running && !paused) startAccel()
            refreshNotif()
            return
        }
        rilasciaVeglia()
        if (running) PharosRuntime.marca(this, com.pharosapp.pharos.logic.PharosRuntimeLogic.ST_STANDBY)
        if (running && !paused) startAccel()
        refreshNotif()
    }

    private fun sensoriConfermanoPartenza(motivo: String): Boolean {
        val ora = SystemClock.elapsedRealtime()
        val da = PharosMisura.daQuantoInStato(PharosMisura.MOTO_MOVIMENTO, ora)
        val certo = PharosMisura.veicoloCerto

        val direbbe = certo && da >= GPS_WINDOW_MS

        val ok = false
        PharosLog.write(PharosLog.T_GPS,
            "SENSORI: il GPS non ha potuto guardare ($motivo) · " +
            "moto=${PharosMisura.nomeStato(PharosMisura.statoMoto)} " +
            "vmi=${"%.3f".format(PharosMisura.vmi)} " +
            "aMedia=${"%.3f".format(PharosMisura.aMedia)} " +
            "confine=${"%.3f".format(PharosMisura.confineTrasporto)} " +
            (if (da >= 0L) "da ${da / 1000}s" else "durata n/d") +
            " → ${if (direbbe) "avrei confermato, ma dalla 3.1 decide solo il GPS: non parto"
                  else if (PharosMisura.confineTrasporto <= 0.0)
                       "non posso: firma del trasporto non ancora imparata (serve un tragitto col GPS)"
                  else "non basta, resto in ascolto"}")
        return ok
    }

    private var verifyProlungata = false
    private val verifyTimeoutRif: Runnable get() = verifyTimeout
    private val verifyTimeout = Runnable {
        if (!verifying) return@Runnable

        val q = PharosMotionLogic.qualitaSegnale(
            true,
            if (verifyUltimoFixMs > 0L) SystemClock.elapsedRealtime() - verifyUltimoFixMs else -1L,
            verifyUltimaPrecisioneM, MAX_ACCURACY_M, NO_FIX_ABORT_MS)

        if (q == PharosMotionLogic.Qualita.BUONO) {

            val ora = SystemClock.elapsedRealtime()
            val giovane = verifyAnchorMs > 0L && ora - verifyAnchorMs < EARLY_ABORT_MS
            val lontano = verifyMaxDist >= EARLY_ABORT_DIST_M
            if (!verifyProlungata && (giovane || lontano)) {
                verifyProlungata = true
                PharosLog.write(PharosLog.T_GPS, "verifica GPS: finestra scaduta ma " +
                    (if (lontano) "gia' ${"%.0f".format(verifyMaxDist)} m dall'ancora" else "ancora posata da soli ${(ora - verifyAnchorMs) / 1000}s") +
                    " — prolungo una volta di ${EARLY_ABORT_MS / 1000}s prima di giudicare")
                try { veglia?.acquire(EARLY_ABORT_MS + 30_000L) } catch (_: Throwable) {}
                handler.postDelayed(verifyTimeoutRif, EARLY_ABORT_MS)
                return@Runnable
            }
            endGpsVerify(Esito.FALSO_ALLARME); return@Runnable
        }

        endGpsVerify(if (sensoriConfermanoPartenza("finestra di ${GPS_WINDOW_MS / 1000}s scaduta, segnale $q"))
                     Esito.CONFERMATO else Esito.NON_VISTO)
    }

    private val verifyNessunFix = Runnable {
        if (!verifying || verifyAnchor != null) return@Runnable
        val now = SystemClock.elapsedRealtime()
        val q = PharosMotionLogic.qualitaSegnale(
            true,
            if (verifyUltimoFixMs > 0L) now - verifyUltimoFixMs else -1L,
            verifyUltimaPrecisioneM, MAX_ACCURACY_M, NO_FIX_ABORT_MS)
        PharosLog.write(PharosLog.T_GPS,
            "nessun fix utilizzabile in ${(now - verifyStartedMs) / 1000}s (segnale $q) — verifica interrotta")
        endGpsVerify(if (sensoriConfermanoPartenza("nessun fix in ${(now - verifyStartedMs) / 1000}s"))
                     Esito.CONFERMATO else Esito.NON_VISTO)
    }

    private val gpsListener = object : LocationListener {

        override fun onLocationChanged(loc: Location) {
            if (!verifying) return

            if (loc.provider != LocationManager.GPS_PROVIDER) return

            val now = SystemClock.elapsedRealtime()
            val elapsed = now - verifyStartedMs
            val anchor = verifyAnchor

            if (anchor == null) {

                if (elapsed >= NO_FIX_ABORT_MS) {

                    val q = PharosMotionLogic.qualitaSegnale(
                        true,
                        if (verifyUltimoFixMs > 0L) now - verifyUltimoFixMs else -1L,
                        verifyUltimaPrecisioneM, MAX_ACCURACY_M, NO_FIX_ABORT_MS)
                    PharosLog.write(PharosLog.T_GPS,
                        "nessun fix utilizzabile in ${elapsed/1000}s (segnale $q) — verifica interrotta")

                    if (sensoriConfermanoPartenza("nessun fix in ${elapsed/1000}s")) {
                        endGpsVerify(Esito.CONFERMATO); return
                    }

                    endGpsVerify(Esito.NON_VISTO)
                }
            } else if (now - verifyAnchorMs >= EARLY_ABORT_MS && verifyMaxDist < EARLY_ABORT_DIST_M) {

                PharosLog.write(PharosLog.T_GPS,
                    "rumore GPS riconosciuto: solo ${"%.0f".format(verifyMaxDist)}m in ${(now - verifyAnchorMs)/1000}s dall'ancora — verifica interrotta")

                endGpsVerify(Esito.FALSO_ALLARME)
            }
            if (!verifying) return

            verifyUltimaPrecisioneM = if (loc.hasAccuracy()) loc.accuracy else -1f
            verifyUltimoFixMs = now

            if (!PharosMotionLogic.fixUtilizzabile(loc.hasAccuracy(), loc.accuracy, MAX_ACCURACY_M)) return

            if (anchor == null) { verifyAnchor = loc; verifyAnchorMs = now; verifyLastLoc = loc; return }

            val prev = verifyLastLoc
            if (prev != null) {
                val step = prev.distanceTo(loc)

                val dtVero = (loc.elapsedRealtimeNanos - prev.elapsedRealtimeNanos) / 1e9
                val secs = if (dtVero > 0.0 && dtVero < 600.0) maxOf(dtVero, POLL_INTERVAL_MS / 1000.0) else POLL_INTERVAL_MS / 1000.0

                val vNuovo = if (loc.hasSpeed()) loc.speed.toDouble() else -1.0
                val vPrec  = if (prev.hasSpeed()) prev.speed.toDouble() else -1.0
                val vms = maxOf(vNuovo, vPrec).let { if (it < 0.0) V_MAX_VEICOLO_MS else it }

                val maxStep = PharosMotionLogic.passoMassimoPlausibileM(vms, secs, 2.0).toFloat()
                if (step > maxStep) {
                    PharosLog.write(PharosLog.T_GPS,
                        "salto GPS implausibile: ${"%.0f".format(step)}m in ${"%.1f".format(secs)}s (max ${"%.0f".format(maxStep)}m) — ancora riposizionata")
                    verifyAnchor = loc; verifyAnchorMs = now
                    verifyMaxDist = 0f
                    verifyLastLoc = loc
                    return
                }
            }
            verifyLastLoc = loc

            val bearingCalcolato = prev?.let { p ->
                val spostamento = p.distanceTo(loc)
                if (spostamento > p.accuracy + loc.accuracy) p.bearingTo(loc).toDouble() else null
            }
            PharosMisura.rottaGpsGradi = (
                (if (loc.hasBearing()) loc.bearing.toDouble() else null) ?: bearingCalcolato
            )?.let { if (it < 0.0) it + 360.0 else it } ?: -1.0

            PharosMisura.velocitaGpsMs = when {
                !loc.hasSpeed() -> -1.0
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && loc.hasSpeedAccuracy() &&
                    loc.speedAccuracyMetersPerSecond > 3f -> Double.NaN
                else -> loc.speed.toDouble()
            }

            val dist = loc.distanceTo(anchor)
            if (dist > verifyMaxDist) verifyMaxDist = dist

            if (loc.hasSpeed()) {
                val vKmh = loc.speed * 3.6
                if (ultimaVKmh >= 0.0 && ultimaVMs > 0L) {

                    val aLong = PharosMisura.aLongMs2
                    accordoGps = if (aLong.isNaN()) -1.0
                        else PharosMotionLogic.accordoGpsAccelerometro(
                            ultimaVKmh, vKmh, (now - ultimaVMs) / 1000.0, aLong)
                }
                ultimaVKmh = vKmh; ultimaVMs = now
            }

            if (loc.hasSpeed() && loc.speed * 3.6 >= CONFIRM_KMH) verifyHits++

            if (PharosMisura.cammino.camminoDimostrato(now, verifyStartedMs, DriveService.CAMMINO_FRESCO_MS)) {
                if (!verifyCamminoScritto) {
                    verifyCamminoScritto = true
                    PharosLog.write(PharosLog.T_GPS, "verifica: il telefono sta dimostrando un cammino (chi cammina non guida) — conferma sospesa finche' cammina")
                }
                return
            }
            val incertezza = (if (anchor.hasAccuracy()) anchor.accuracy else MAX_ACCURACY_M.toFloat()) +
                             (if (loc.hasAccuracy()) loc.accuracy else MAX_ACCURACY_M.toFloat())
            if (verifyHits >= CONFIRM_HITS && dist >= CONFIRM_DIST_M && dist > incertezza) {
                PharosLog.write(PharosLog.T_GPS,
                    "conferma valida: ${"%.0f".format(dist)}m dall'ancora, $verifyHits letture sopra ${CONFIRM_KMH}km/h")
                endGpsVerify(Esito.CONFERMATO)
            }
        }
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) { PharosAvvisi.posizioneAccesa(this@AutoStartService) }
        override fun onProviderDisabled(p: String) {

            PharosAvvisi.posizioneSpenta(this@AutoStartService)
            endGpsVerify(if (sensoriConfermanoPartenza("posizione spenta dall'utente"))
                         Esito.CONFERMATO else Esito.NON_VISTO)
        }
    }

    private fun startGps() {
        if (gpsListening) return
        val mgr = locMgr ?: return
        try {
            val fine = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                       android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!fine) {
                PharosLog.write(PharosLog.T_ERR, "verifica GPS impossibile: permesso posizione NEGATO")

                if (!permessoNegatoDetto) { permessoNegatoDetto = true; try { PharosSalute.periodico(this, forza = true) } catch (_: Throwable) { } }

                endGpsVerify(Esito.NON_VISTO); return
            }
            permessoNegatoDetto = false
            if (!mgr.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                PharosLog.write(PharosLog.T_ERR, "verifica GPS impossibile: GPS di sistema SPENTO")
                PharosAvvisi.posizioneSpenta(this@AutoStartService)
                endGpsVerify(Esito.NON_VISTO); return
            }
            PharosAvvisi.posizioneAccesa(this@AutoStartService)

            val bg = checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
                     android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!bg) PharosLog.write(PharosLog.T_ERR,
                "permesso posizione IN BACKGROUND non concesso (\"Consenti sempre\"): la verifica GPS della Sentinella può non ricevere mai un fix")

            mgr.requestLocationUpdates(LocationManager.GPS_PROVIDER, POLL_INTERVAL_MS, 0f, gpsListener, Looper.getMainLooper())
            gpsListening = true
        } catch (_: Exception) { endGpsVerify(Esito.NON_VISTO) }
    }

    private fun stopGps() {
        if (!gpsListening) return
        try { locMgr?.removeUpdates(gpsListener) } catch (_: Exception) {}
        gpsListening = false
    }

    private var battReceiver: BroadcastReceiver? = null

    private var schermoAcceso = false
    private var schermoDalMs = 0L
    private var schermoAccesoMs = 0L
    private var intervalloDalMs = 0L
    private var caricaVista = false

    private fun schermoCambia(acceso: Boolean) {
        val ora = SystemClock.elapsedRealtime()
        if (schermoAcceso && schermoDalMs > 0L) schermoAccesoMs += (ora - schermoDalMs).coerceAtLeast(0L)
        schermoAcceso = acceso
        schermoDalMs = ora
    }

    private fun riepilogoSchermo(): String {
        val ora = SystemClock.elapsedRealtime()
        schermoCambia(schermoAcceso)
        val tot = if (intervalloDalMs > 0L) ora - intervalloDalMs else 0L
        val testo = if (tot <= 0L) "schermo n/d" else
            "schermo acceso ${"%.1f".format(schermoAccesoMs / 60000.0)} min su ${"%.1f".format(tot / 60000.0)}" +
            " · in carica ${if (caricaVista) "si'" else "no"}"
        schermoAccesoMs = 0L; intervalloDalMs = ora; caricaVista = inCarica
        return testo
    }
    private var inCarica = false

    private fun registerBatteryReceiver() {
        if (battReceiver != null) return
        battReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                if (i == null) return
                when (i.action) {
                    Intent.ACTION_SCREEN_ON -> { schermoCambia(true); return }
                    Intent.ACTION_SCREEN_OFF -> { schermoCambia(false); return }
                }
                val presa = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                val presaCambiata = presa != inCarica
                inCarica = presa; if (presa) caricaVista = true
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) battPct = (level * 100 / scale)

                val t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
                if (t > 0) battTemp = t / 10.0

                if (presaCambiata && running) checkGuards()
            }
        }
        PharosAmbiente.avvia(this)

        schermoAcceso = try { (getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive } catch (_: Throwable) { false }
        schermoDalMs = SystemClock.elapsedRealtime(); intervalloDalMs = schermoDalMs; schermoAccesoMs = 0L; caricaVista = false
        try {
            registerReceiver(battReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
                addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
            })
        }
        catch (t: Throwable) { PharosRuntime.errore("sentinella.registerReceiver(batteria)", t) }
    }

    private fun unregisterBatteryReceiver() {
        try { battReceiver?.let { unregisterReceiver(it) } } catch (_: Exception) {}
        battReceiver = null
    }

    private fun gradino(attuale: Int, scendiA1: Boolean, scendiA2: Boolean,
                        risaliA1: Boolean, risaliA0: Boolean): Int = when (attuale) {
        LIV_NORMALE  -> if (scendiA2) LIV_SOSPESO else if (scendiA1) LIV_RALLENTA else LIV_NORMALE
        LIV_RALLENTA -> if (scendiA2) LIV_SOSPESO else if (risaliA0) LIV_NORMALE else LIV_RALLENTA
        else         -> if (risaliA1) LIV_RALLENTA else LIV_SOSPESO
    }

    private fun checkGuards() {
        val pctNoto  = battPct >= 0
        val tempNota = battTemp > 0.0

        if (pctNoto) livBatteria = gradino(
            livBatteria,
            scendiA1 = battPct < BATT_RALLENTA_PCT,
            scendiA2 = battPct < BATT_SOSPENDI_PCT,
            risaliA1 = battPct >= BATT_TORNA_RALLENTA_PCT,
            risaliA0 = battPct >= BATT_TORNA_NORMALE_PCT)

        if (tempNota) livCalore = gradino(
            livCalore,
            scendiA1 = battTemp >= TEMP_RALLENTA_C,
            scendiA2 = battTemp >= TEMP_SOSPENDI_C,
            risaliA1 = battTemp <= TEMP_TORNA_RALLENTA_C,
            risaliA0 = battTemp <= TEMP_TORNA_NORMALE_C)

        val livBatt = if (inCarica) minOf(livBatteria, LIV_RALLENTA) else livBatteria
        val nuovo = maxOf(livBatt, livCalore)
        if (nuovo == livelloGuardia) return

        val prima = livelloGuardia
        livelloGuardia = nuovo
        lastPauseReason = if (livCalore >= livBatt && livCalore > LIV_NORMALE) "temp"
                          else if (livBatt > LIV_NORMALE) "battery" else ""
        paused = nuovo == LIV_SOSPESO

        PharosLog.write(PharosLog.T_GUARD,
            "GUARDIE ${nomeLivello(prima)} → ${nomeLivello(nuovo)} " +
            "motivo=${if (lastPauseReason.isEmpty()) "rientro" else lastPauseReason} " +
            "batteria=$battPct% temp=${battTemp}°C guidando=${DriveService.isRunning}")

        if (nuovo == LIV_SOSPESO) {
            if (verifying) endGpsVerify(Esito.INTERROTTA)
            stopAccel()
        } else if (prima == LIV_SOSPESO) {
            startAccel()
        }

        handler.removeCallbacks(sweepTicker)
        if (running) handler.postDelayed(sweepTicker, intervalloSweep())
        refreshNotif()

        if (DriveService.isRunning) return

        if (nuovo < prima) return

        val en = prefLang() == "en"
        val batteria = lastPauseReason == "battery"

        val nome = if (en) "Pharos." else "Faros."
        val chiave = when {
            nuovo == LIV_RALLENTA && batteria -> PharosVoce.BATT_RALLENTA
            nuovo == LIV_RALLENTA -> PharosVoce.CALDO_RALLENTA
            batteria -> PharosVoce.BATT_FERMA
            else -> PharosVoce.CALDO_FERMA
        }
        speak(chiave, when {
            nuovo == LIV_RALLENTA && batteria ->
                if (en) "$nome Battery low. I stay on in power saving mode. Charge your phone if you can."
                else    "$nome Batteria quasi scarica. Resto attiva in risparmio energetico. Se puoi, carica il telefono."
            nuovo == LIV_RALLENTA ->
                if (en) "$nome The phone is warm. I stay on in power saving mode."
                else    "$nome Il telefono è caldo. Resto attiva in risparmio energetico."
            batteria ->
                if (en) "$nome Battery at minimum. Auto-start stops: if you drive, start it yourself."
                else    "$nome Batteria al minimo. L'avvio automatico si ferma: se parti, avvialo tu."
            else ->
                if (en) "$nome The phone is too hot. Auto-start stops: if you drive, start it yourself."
                else    "$nome Il telefono è troppo caldo. L'avvio automatico si ferma: se parti, avvialo tu."
        })
    }

    private fun nomeLivello(l: Int) = when (l) {
        LIV_NORMALE  -> "NORMALE"
        LIV_RALLENTA -> "RALLENTA"
        else         -> "SOSPESO"
    }

    private fun intervalloSweep(): Long =
        if (livelloGuardia == LIV_NORMALE) SWEEP_INTERVAL_MS else SWEEP_RIDOTTO_MS

    private val guardTicker = object : Runnable {
        override fun run() {
            if (!running) return
            checkGuards()
            handler.postDelayed(this, GUARD_CHECK_MS)
        }
    }

    private val sweepTicker = object : Runnable {
        override fun run() {
            if (!running) return
            ultimoSweepMs = SystemClock.elapsedRealtime()
            if (!paused && !verifying && !DriveService.isRunning && moves.size >= SWEEP_MIN_HITS) {

                beginGpsVerify(bypassCooldown = true, motivo = "ricerca periodica (sweep)")
            }
            handler.postDelayed(this, intervalloSweep())
        }
    }

    private var passaggioInCorso = false
    private var passaggioDalMs = 0L

    private val ATTESA_PASSAGGIO_MS = 10_000L
    private val confermaPassaggio = object : Runnable {
        override fun run() {
            if (!passaggioInCorso) { rilasciaVeglia(); return }
            if (DriveService.isRunning) { passaggioInCorso = false; stopEverything(handOff = true); return }
            if (SystemClock.elapsedRealtime() - passaggioDalMs < ATTESA_PASSAGGIO_MS) { handler.postDelayed(this, 500L); return }
            passaggioInCorso = false
            rilasciaVeglia()
            PharosRuntime.evento("PASSAGGIO AL GUARDIANO NON CONFERMATO: Android ha accettato l'avvio ma il Guardiano " +
                "non e' vivo dopo ${ATTESA_PASSAGGIO_MS / 1000} s — la Sentinella resta in ascolto")
            if (!running) return
            PharosRuntime.marca(this@AutoStartService, com.pharosapp.pharos.logic.PharosRuntimeLogic.ST_STANDBY)
            if (!paused) startAccel()
            refreshNotif()
        }
    }

    private var ultimoSweepMs = 0L
    private var ultimoBattitoMs = 0L
    private var svegliePrese = 0
    private var veglia: PowerManager.WakeLock? = null

    private fun intentoSveglia(): PendingIntent =
        PendingIntent.getBroadcast(this, 14, Intent(this, SvegliaReceiver::class.java).setAction(ACTION_SVEGLIA),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun programmaSveglia() {
        try {
            val am = getSystemService(AlarmManager::class.java) ?: return
            val t = SystemClock.elapsedRealtime() + SVEGLIA_MS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, intentoSveglia())
            else am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, intentoSveglia())
        } catch (t: Throwable) { PharosRuntime.errore("sentinella.sveglia", t) }
    }

    private fun annullaSveglia() {
        try { getSystemService(AlarmManager::class.java)?.cancel(intentoSveglia()) } catch (_: Throwable) {}
    }

    private fun sveglia() {
        val now = SystemClock.elapsedRealtime()
        var recuperato = false
        if (now - ultimoBattitoMs >= HEARTBEAT_MS) { handler.removeCallbacks(heartbeat); heartbeat.run(); recuperato = true }
        if (now - ultimoSweepMs >= intervalloSweep()) { handler.removeCallbacks(sweepTicker); sweepTicker.run(); recuperato = true }
        if (recuperato) svegliePrese++
        checkGuards()
        programmaSveglia()
        SvegliaReceiver.rilascia()
    }

    private fun tieniSveglio() {
        try {
            if (veglia == null) veglia = getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pharos:verifica")?.apply { setReferenceCounted(false) }
            veglia?.acquire(GPS_WINDOW_MS + 30_000L)
        } catch (t: Throwable) { PharosRuntime.errore("sentinella.veglia", t) }
    }

    private fun rilasciaVeglia() {
        try { if (veglia?.isHeld == true) veglia?.release() } catch (_: Throwable) {}
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            if (!running) return
            ultimoBattitoMs = SystemClock.elapsedRealtime()
            writeHeartbeat()

            PharosRuntime.controllaVpnOrfana(this@AutoStartService, "sentinella-battito")

            beatN++

            if (pausaNotificata && !PharosPausa.attiva(this@AutoStartService)) { pausaNotificata = false; refreshNotif() }
            if (beatN % 10 == 1) {
                PharosLog.write(PharosLog.T_BEAT,
                    "Sentinella viva · batteria $battPct% · ${battTemp}°C · ${riepilogoSchermo()} · " +
                    "sensore ${if (usaLineare) "lineare" else "grezzo"}${if (accelIsWakeup) "/wakeup" else "/non-wakeup"}: " +
                    "picco=${"%.2f".format(accPeak)} soglia=$ACC_THRESHOLD " +
                    "sopraSoglia=$accOver/$accSamples campioni · coerenza=${"%.2f".format(coerenza)} " +
                    "· rotazione media=${"%.2f".format(rotMedia)} picco=${"%.2f".format(rotPicco)}" +
                    " · sveglie che hanno recuperato un ritardo=$svegliePrese")
                svegliePrese = 0
                rotPicco = 0f
                accPeak = 0f; accOver = 0; accSamples = 0
            }
            handler.postDelayed(this, HEARTBEAT_MS)
        }
    }

    private fun writeHeartbeat() {
        PharosRuntime.battito(this)

        PharosAvvisi.controllaVpn(this)

        PharosSalute.periodico(this)
    }

    private fun clearHeartbeat() { PharosRuntime.cancellaBattito(this) }

    @Volatile private var pausaNotificata = false

    private fun notifText(): String {

        fun t(it: String, en: String) = PharosLingua.t(this, it, en)
        return when {
            PharosPausa.attiva(this) -> {
                pausaNotificata = true
                val ora = com.pharosapp.pharos.logic.PausaGesto.ora(PharosPausa.finoMs(this))

                t("In pausa fino alle $ora — poi riparte da sola",
                  "Paused until $ora — then restarts by itself")
            }
            livelloGuardia == LIV_SOSPESO && lastPauseReason == "battery" ->
                t("Avvio automatico fermo — batteria al minimo", "Automatic start stopped — battery very low")
            livelloGuardia == LIV_SOSPESO ->
                t("Avvio automatico fermo — telefono troppo caldo", "Automatic start stopped — phone too hot")

            livelloGuardia == LIV_RALLENTA && lastPauseReason == "battery" ->
                t("Φάρος attiva — risparmio energetico (batteria $battPct%)", "Φάρος on — power saving (battery $battPct%)")
            livelloGuardia == LIV_RALLENTA ->
                t("Φάρος attiva — risparmio energetico (telefono caldo)", "Φάρος on — power saving (phone hot)")

            else -> t("Avvio automatico attivo — in ascolto", "Automatic start on — listening")
        }
    }

    private fun buildNotif(): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java)
        val tap = PendingIntent.getActivity(this, 10, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(this, CH_ID)
            .setContentTitle("Pharos")
            .setContentText(notifText())
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(tap)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        b.addAction(0, PharosLingua.t(this, "Termina", "Stop"), MainActivity.intentoTermina(this, 13))

        b.setDeleteIntent(NotificaToltaReceiver.intento(this, NotificaToltaReceiver.SENTINELLA))
        return b.build()
    }

    private fun refreshNotif() {
        if (!running) return
        try { (getSystemService(NotificationManager::class.java)).notify(NOTIF_ID, buildNotif()) } catch (_: Exception) {}
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CH_ID, PharosLingua.t(this, "Pharos — avvio automatico", "Pharos — automatic start"), NotificationManager.IMPORTANCE_LOW)
            ch.description = PharosLingua.t(this, "Ascolto in stand-by per l'avvio automatico", "Stand-by listening for automatic start")
            ch.setShowBadge(false); ch.enableVibration(false)
            (getSystemService(NotificationManager::class.java)).createNotificationChannel(ch)
        }
    }
}
