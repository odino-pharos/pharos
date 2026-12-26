package com.pharosapp.pharos

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import java.io.BufferedWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ProvaPasso {

    const val ATTESA_MS = 10_000L
    const val PERIODO_US = 10_000
    const val DURATA_MIN_S = 30
    const val DURATA_MAX_S = 600
    private const val MAX_FILE = 12

    @Volatile var attiva = false; private set
    @Volatile private var inizioRegMs = 0L
    @Volatile private var fineRegMs = 0L
    @Volatile private var fileCorrente: File? = null
    private val conteggi = IntArray(6)
    private var writer: BufferedWriter? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var veglia: PowerManager.WakeLock? = null
    private var listener: SensorEventListener? = null
    private val LOCK = Any()

    fun cartella(ctx: Context): File = File(ctx.applicationContext.filesDir, "provapasso")

    fun file(ctx: Context): List<File> =
        (cartella(ctx).listFiles()?.filter { it.isFile && it.name.endsWith(".csv") } ?: emptyList()).sortedBy { it.name }

    fun avvia(ctx: Context, durataS: Int, velocitaKmh: Double): Boolean {
        synchronized(LOCK) {
            if (attiva) return false
            val app = ctx.applicationContext
            val sm = app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return false
            val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false
            val d = durataS.coerceIn(DURATA_MIN_S, DURATA_MAX_S)
            val dir = cartella(app).apply { mkdirs() }

            try { file(app).dropLast(MAX_FILE - 1).forEach { it.delete() } } catch (_: Throwable) { }
            val nome = "prova_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".csv"
            val f = File(dir, nome)
            val w = try { f.bufferedWriter(Charsets.UTF_8) } catch (t: Throwable) {
                PharosRuntime.errore("provapasso.file", t); return false
            }
            val ora = SystemClock.elapsedRealtime()
            val sensori = mutableListOf<Pair<Char, Sensor>>()
            sensori += 'A' to acc
            sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?.let { sensori += 'L' to it }
            sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sensori += 'G' to it }
            sm.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { sensori += 'R' to it }
            val passiOk = Build.VERSION.SDK_INT < 29 ||
                app.checkSelfPermission("android.permission.ACTIVITY_RECOGNITION") == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (passiOk) {
                sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.let { sensori += 'S' to it }
                sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let { sensori += 'C' to it }
            }
            try {
                w.write("# Φάρος — PROVA PASSO (dati grezzi dei sensori)\n")
                w.write("# versione=${DriveService.PHAROS_BUILD} telefono=${Build.MANUFACTURER} ${Build.MODEL} android=${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
                w.write("# inizio=" + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(System.currentTimeMillis() + ATTESA_MS)) +
                        " durata_s=$d velocita_tapis_kmh=${if (velocitaKmh.isFinite()) "%.1f".format(Locale.US, velocitaKmh) else "n/d"}" +
                        " periodo_chiesto_us=$PERIODO_US elapsedRealtime_inizio_ms=${ora + ATTESA_MS}\n")
                for ((c, s) in sensori) w.write("# sensore $c = ${s.name} · ${s.vendor} · fondo scala=${s.maximumRange} · risoluzione=${s.resolution}" +
                        " · ritardo minimo=${s.minDelay}us · fifo=${s.fifoMaxEventCount} · wakeup=${s.isWakeUpSensor}\n")
                if (!passiOk) w.write("# appoggi e contapassi di Android: permesso Attivita' fisica non concesso\n")
                w.write("# righe: tipo,t_ns(ora del sensore),x,y,z  (A=accelerometro m/s2, L=lineare m/s2, G=giroscopio rad/s, R=gravita' m/s2, S=appoggio, C=contapassi)\n")
            } catch (t: Throwable) { PharosRuntime.errore("provapasso.intestazione", t) }

            val th = HandlerThread("pharos-provapasso").apply { start() }
            val h = Handler(th.looper)
            for (i in conteggi.indices) conteggi[i] = 0
            val l = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    val now = SystemClock.elapsedRealtime()
                    if (now < inizioRegMs || now > fineRegMs) return
                    val tipo = when (e.sensor.type) {
                        Sensor.TYPE_ACCELEROMETER -> 'A'; Sensor.TYPE_LINEAR_ACCELERATION -> 'L'
                        Sensor.TYPE_GYROSCOPE -> 'G'; Sensor.TYPE_GRAVITY -> 'R'
                        Sensor.TYPE_STEP_DETECTOR -> 'S'; Sensor.TYPE_STEP_COUNTER -> 'C'; else -> return
                    }
                    val ww = writer ?: return
                    try {
                        val sb = StringBuilder(56).append(tipo).append(',').append(e.timestamp)
                        val n = if (tipo == 'S' || tipo == 'C') 1 else 3
                        for (k in 0 until minOf(n, e.values.size)) {
                            sb.append(',')
                            if (tipo == 'C') sb.append(e.values[k].toLong()) else sb.append(String.format(Locale.US, "%.4f", e.values[k]))
                        }
                        ww.write(sb.append('\n').toString())
                        conteggi["ALGRSC".indexOf(tipo)]++
                    } catch (_: Throwable) { }
                }
                override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            }
            val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val wl = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pharos:provapasso")
            try { wl?.setReferenceCounted(false); wl?.acquire(ATTESA_MS + d * 1000L + 15_000L) } catch (_: Throwable) { }

            writer = w; thread = th; handler = h; listener = l; veglia = wl; fileCorrente = f
            inizioRegMs = ora + ATTESA_MS; fineRegMs = inizioRegMs + d * 1000L
            attiva = true
            for ((_, s) in sensori) try { sm.registerListener(l, s, PERIODO_US, h) } catch (_: Throwable) { }
            PharosLog.write(PharosLog.T_USER, "PROVA PASSO avviata: ${d}s a ${if (velocitaKmh.isFinite()) "%.1f".format(velocitaKmh) else "?"} km/h, " +
                "parte fra ${ATTESA_MS / 1000}s · sensori ${sensori.joinToString("") { it.first.toString() }} · file ${f.name}")
            h.postDelayed({ vibra(app, 1) }, ATTESA_MS)
            h.postDelayed({ ferma(app, "durata finita") }, ATTESA_MS + d * 1000L + 200L)
            return true
        }
    }

    fun ferma(ctx: Context, motivo: String) {
        val app = ctx.applicationContext
        val f: File?
        synchronized(LOCK) {
            if (!attiva) return
            attiva = false
            try { (app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)?.unregisterListener(listener) } catch (_: Throwable) { }
            val h = handler
            val th = thread
            f = fileCorrente
            val w = writer
            writer = null; listener = null; thread = null; handler = null
            val n = conteggi.copyOf()
            try { h?.removeCallbacksAndMessages(null) } catch (_: Throwable) { }

            h?.post {
                try {
                    w?.write("# fine: $motivo · campioni A=${n[0]} L=${n[1]} G=${n[2]} R=${n[3]} S=${n[4]} C=${n[5]}\n")
                    w?.close()
                } catch (_: Throwable) { }
                try { th?.quitSafely() } catch (_: Throwable) { }
            }
            try { if (veglia?.isHeld == true) veglia?.release() } catch (_: Throwable) { }
            veglia = null
            PharosLog.write(PharosLog.T_USER, "PROVA PASSO finita ($motivo): campioni A=${n[0]} L=${n[1]} " +
                "G=${n[2]} R=${n[3]} appoggi=${n[4]} · file ${f?.name}")
        }
        if (motivo == "durata finita") vibra(app, 2)
    }

    fun conteggio(ctx: Context, passi: Int, velocitaKmh: Double): Boolean {
        if (attiva) return false
        val f = file(ctx).lastOrNull() ?: return false
        return try {
            f.appendText("# passi_contati_a_mano=$passi velocita_tapis_kmh=" +
                (if (velocitaKmh.isFinite()) "%.1f".format(Locale.US, velocitaKmh) else "n/d") + "\n")
            PharosLog.write(PharosLog.T_USER, "PROVA PASSO: passi contati a mano = $passi (file ${f.name})")
            true
        } catch (t: Throwable) { PharosRuntime.errore("provapasso.conteggio", t); false }
    }

    fun stato(): Map<String, Any> {
        val now = SystemClock.elapsedRealtime()
        val fase = when {
            !attiva -> "ferma"
            now < inizioRegMs -> "attesa"
            else -> "registra"
        }
        val restaS = when (fase) {
            "attesa" -> ((inizioRegMs - now) / 1000L).toInt() + 1
            "registra" -> ((fineRegMs - now).coerceAtLeast(0L) / 1000L).toInt()
            else -> 0
        }
        return mapOf("fase" to fase, "restaS" to restaS, "campioni" to conteggi[0])
    }

    private fun vibra(ctx: Context, volte: Int) {
        try {
            val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            val schema = if (volte <= 1) longArrayOf(0, 400) else longArrayOf(0, 300, 200, 300)
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(schema, -1))
            else @Suppress("DEPRECATION") v.vibrate(schema, -1)
        } catch (_: Throwable) { }
    }
}
