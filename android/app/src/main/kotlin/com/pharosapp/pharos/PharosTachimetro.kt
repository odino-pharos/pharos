package com.pharosapp.pharos

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import com.pharosapp.pharos.logic.TachimetroLogica

object PharosTachimetro {
    private const val FINESTRA_MS = 15_000L
    private var lm: LocationManager? = null
    @Volatile private var acceso = false
    @Volatile private var permesso = true
    @Volatile private var ultimoFixMs = -1L
    private val storia = ArrayDeque<Pair<Long, Double>>()
    @Volatile private var ultimaIncerta = false

    private val ascolto = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            if (loc.provider != LocationManager.GPS_PROVIDER) return
            val now = SystemClock.elapsedRealtime()
            synchronized(storia) {
                ultimoFixMs = now
                val usabile = com.pharosapp.pharos.logic.PharosMotionLogic.fixUtilizzabile(loc.hasAccuracy(), loc.accuracy, 35f)
                val incerta = !usabile || !loc.hasSpeed() ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && loc.hasSpeedAccuracy() && loc.speedAccuracyMetersPerSecond > 3f)
                ultimaIncerta = incerta
                if (!incerta) storia.addLast(now to loc.speed * 3.6)
                while (storia.isNotEmpty() && now - storia.first().first > FINESTRA_MS) storia.removeFirst()
            }
        }
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    fun accendi(ctx: Context) {
        if (acceso || DriveService.isRunning) return
        val m = ctx.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        try {
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, ascolto, Looper.getMainLooper())
            lm = m; acceso = true; permesso = true
            synchronized(storia) { storia.clear(); ultimoFixMs = -1L; ultimaIncerta = false }
        } catch (_: SecurityException) {
            permesso = false
        } catch (t: Throwable) {
            PharosRuntime.errore("tachimetro.accendi", t)
        }
    }

    fun spegni() {
        if (!acceso) return
        try { lm?.removeUpdates(ascolto) } catch (_: Throwable) {}
        acceso = false; lm = null
        synchronized(storia) { storia.clear(); ultimoFixMs = -1L }
    }

    fun lettura(ctx: Context): Map<String, Any> {
        if (DriveService.isRunning) spegni()
        val lmSys = ctx.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val gpsOn = try { lmSys?.isProviderEnabled(LocationManager.GPS_PROVIDER) ?: false } catch (_: Throwable) { false }
        val now = SystemClock.elapsedRealtime()
        val (eta, kmh) = synchronized(storia) {
            while (storia.isNotEmpty() && now - storia.first().first > FINESTRA_MS) storia.removeFirst()
            val e = if (ultimoFixMs < 0L) -1L else now - ultimoFixMs
            val v = if (storia.isEmpty()) Double.NaN else TachimetroLogica.media(storia.map { it.second })
            e to v
        }
        return mapOf(
            "attivo" to acceso,
            "testo" to TachimetroLogica.testo(permesso, acceso && gpsOn, eta, kmh)
        )
    }
}
