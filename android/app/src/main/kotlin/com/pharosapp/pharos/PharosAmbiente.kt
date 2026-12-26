package com.pharosapp.pharos

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.SystemClock
import com.pharosapp.pharos.logic.LeggeWifi
import java.security.MessageDigest

object PharosAmbiente {

    @Volatile var allaPerditaDelWifi: (() -> Unit)? = null
    private const val PREF = "pharos_ambiente"
    private const val K_MOBILI = "reti_mobili"
    private const val K_ARRIVI = "reti_arrivi"

    const val ARRIVI_MIN = 2

    private const val FINESTRA_CREDITO_MS = 5 * 60_000L
    @Volatile private var creditoInAttesaMs = -1L
    private var cb: ConnectivityManager.NetworkCallback? = null
    @Volatile private var appCtx: Context? = null
    @Volatile private var wifiId = ""
    @Volatile private var wifiLegacy = ""
    @Volatile private var connessoDalMs = -1L
    @Volatile private var mobili: Set<String>? = null

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun sale(ctx: Context): String {
        val p = prefs(ctx)
        var s = p.getString("sale", null)
        if (s == null) { s = java.util.UUID.randomUUID().toString(); p.edit().putString("sale", s).apply() }
        return s
    }

    private fun impronta(ctx: Context, grezzo: String): String = try {
        val h = MessageDigest.getInstance("SHA-256").digest((sale(ctx) + "|" + grezzo).toByteArray())
        h.take(3).joinToString("") { "%02x".format(it) }
    } catch (_: Throwable) { "" }

    private fun reteMobili(ctx: Context): Set<String> {
        mobili?.let { return it }
        val letto = try { prefs(ctx).getStringSet(K_MOBILI, emptySet())?.toSet() } catch (_: Throwable) { null } ?: emptySet()
        mobili = letto
        return letto
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun avvia(ctx: Context) {
        if (cb != null) return
        val app = ctx.applicationContext ?: ctx
        appCtx = app
        try {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val id = leggiWifi(app)
                    wifiLegacy = leggiBssid(app)
                    if (id != wifiId || connessoDalMs < 0L) { connessoDalMs = SystemClock.elapsedRealtime(); metriConnesso = 0.0; idPercorso = id }
                    wifiId = id
                    val tag = if (id.isNotEmpty() && eMobile(app)) " (rete MOBILE: non testimonia)"
                              else if (id.isNotEmpty() && arriviAttuale(app) > 0) " (rete d'arrivo: ${arriviAttuale(app)} arrivi verificati)" else ""
                    PharosLog.write(PharosLog.T_STATE, "AMBIENTE: Wi-Fi CONNESSO rete=${id.ifEmpty { "n/d" }}$tag")

                    val c = creditoInAttesaMs
                    if (c >= 0L && id.isNotEmpty()) {
                        creditoInAttesaMs = -1L
                        if (SystemClock.elapsedRealtime() - c <= FINESTRA_CREDITO_MS) accredita(app, id)
                    }
                }
                override fun onLost(network: Network) {
                    PharosLog.write(PharosLog.T_STATE, "AMBIENTE: Wi-Fi PERSO rete=${wifiId.ifEmpty { "n/d" }}")
                    wifiId = ""; wifiLegacy = ""; connessoDalMs = -1L; metriConnesso = 0.0; idPercorso = ""

                    try { allaPerditaDelWifi?.invoke() } catch (_: Throwable) { }
                }
            }
            val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            cm.registerNetworkCallback(req, callback)
            cb = callback
            PharosLog.write(PharosLog.T_STATE,
                "AMBIENTE: ascolto Wi-Fi avviato — testimone del non-veicolo dopo ${LeggeWifi.T_MIN_MS / 1000}s " +
                "di connessione continua (2R/v, R=${LeggeWifi.PORTATA_MAX_M.toInt()}m supposto, v=${LeggeWifi.V_VEICOLO_MS}m/s) · " +
                "reti mobili note: ${reteMobili(app).size}")
        } catch (t: Throwable) {
            PharosLog.write(PharosLog.T_ERR, "AMBIENTE: registrazione Wi-Fi non riuscita (${t.javaClass.simpleName})")
        }
    }

    @Volatile private var bssidCorrente = ""
    @Volatile private var bssidDalMs = -1L
    private fun connessoSullaStessaAntennaDa(ctx: Context, dal: Long): Long {
        val now = SystemClock.elapsedRealtime()
        val b = leggiBssid(ctx)
        if (b.isEmpty()) return dal
        if (b != bssidCorrente) { bssidCorrente = b; bssidDalMs = now }
        return maxOf(dal, bssidDalMs)
    }

    private fun idOra(ctx: Context): String {
        val id = wifiId
        if (id.isNotEmpty() || connessoDalMs < 0L) return id
        val n = leggiWifi(ctx)
        if (n.isNotEmpty() && connessoDalMs >= 0L) {
            wifiId = n
            if (idPercorso.isEmpty()) idPercorso = n
            PharosLog.write(PharosLog.T_STATE, "AMBIENTE: nome della rete Wi-Fi letto in ritardo rete=$n")
        }
        return n
    }

    fun testimoniaNonVeicolo(): Boolean {
        val ctx = appCtx ?: return false
        val id = idOra(ctx); val dal = connessoDalMs
        if (id.isEmpty() || dal < 0L) return false
        val dalAntenna = connessoSullaStessaAntennaDa(ctx, dal)
        return LeggeWifi.testimoniaNonVeicolo(SystemClock.elapsedRealtime() - dalAntenna, eMobile(ctx))
    }

    fun percorso(metri: Double) {
        val ctx = appCtx ?: return
        val id = idOra(ctx)

        if (connessoDalMs < 0L || !(metri > 0.0) || !metri.isFinite()) return
        if (id.isNotEmpty() && id != idPercorso) { idPercorso = id; metriConnesso = 0.0 }
        metriConnesso += metri
        if (!LeggeWifi.reteMobile(metriConnesso)) return

        if (id.isEmpty() && wifiLegacy.isEmpty()) return
        val m = reteMobili(ctx)
        if (eMobile(ctx)) return
        val nuove = m + listOf(id, wifiLegacy).filter { it.isNotEmpty() }
        mobili = nuove
        try { prefs(ctx).edit().putStringSet(K_MOBILI, HashSet(nuove)).apply() } catch (_: Throwable) { }
        PharosLog.write(PharosLog.T_STATE,
            "AMBIENTE: rete $id rimasta connessa per ${metriConnesso.toInt()} m di percorso GPS " +
            "(oltre 2R = ${(2 * LeggeWifi.PORTATA_MAX_M).toInt()} m) — viaggia con te, da ora non testimonia piu'")
    }
    @Volatile private var idPercorso = ""
    @Volatile private var metriConnesso = 0.0

    const val RETI_MAX = 64

    private fun leggiArriviTs(ctx: Context): Map<String, Pair<Int, Long>> = try {
        (prefs(ctx).getStringSet(K_ARRIVI, emptySet()) ?: emptySet()).mapNotNull {
            val p = it.split(':')
            if (p.size < 2 || p.size > 3) null
            else p[1].toIntOrNull()?.let { n -> p[0] to (n to (if (p.size == 3) (p[2].toLongOrNull() ?: 0L) else 0L)) }
        }.toMap()
    } catch (_: Throwable) { emptyMap() }

    private fun leggiArrivi(ctx: Context): Map<String, Int> = leggiArriviTs(ctx).mapValues { it.value.first }

    private fun arrivi(ctx: Context, id: String): Int = leggiArrivi(ctx)[id] ?: 0

    private fun eMobile(ctx: Context): Boolean {
        val m = reteMobili(ctx)
        return (wifiId.isNotEmpty() && wifiId in m) || (wifiLegacy.isNotEmpty() && wifiLegacy in m)
    }

    private fun arriviAttuale(ctx: Context): Int {
        val a = leggiArrivi(ctx)
        return maxOf(a[wifiId] ?: 0, if (wifiLegacy.isNotEmpty()) (a[wifiLegacy] ?: 0) else 0)
    }

    @Synchronized
    private fun accredita(ctx: Context, id: String) {
        if (id.isEmpty() || eMobile(ctx)) return

        if (id == idPercorso && LeggeWifi.reteMobile(metriConnesso)) return
        val m = leggiArriviTs(ctx).toMutableMap()

        val base = maxOf(m[id]?.first ?: 0, if (id == wifiId && wifiLegacy.isNotEmpty()) (m[wifiLegacy]?.first ?: 0) else 0)
        val n = minOf(base + 1, 1000); m[id] = n to System.currentTimeMillis()

        while (m.size > RETI_MAX) {
            val fuori = m.entries.filter { it.key != id }
                .minWithOrNull(compareBy<Map.Entry<String, Pair<Int, Long>>>({ it.value.second }, { it.value.first })) ?: break
            m.remove(fuori.key)
        }
        try { prefs(ctx).edit().putStringSet(K_ARRIVI, HashSet(m.map { "${it.key}:${it.value.first}:${it.value.second}" })).apply() } catch (_: Throwable) { }
        PharosLog.write(PharosLog.T_STATE, "AMBIENTE: rete $id — arrivo verificato n. $n" +
            if (n == ARRIVI_MIN) " (da ora e' una rete d'arrivo)" else "")
    }

    fun arrivoVerificato(ctx: Context) {
        val app = appCtx ?: ctx.applicationContext
        val id = idOra(app)
        if (id.isNotEmpty()) { creditoInAttesaMs = -1L; accredita(app, id) }
        else creditoInAttesaMs = SystemClock.elapsedRealtime()
    }

    fun partenza() { creditoInAttesaMs = -1L }

    fun reteDiArrivo(dopoMs: Long): String? {
        val ctx = appCtx ?: return null
        val id = idOra(ctx); val dal = connessoDalMs
        if (id.isEmpty() || dal < 0L || eMobile(ctx)) return null
        if (id == idPercorso && LeggeWifi.reteMobile(metriConnesso)) return null
        if (arriviAttuale(ctx) < ARRIVI_MIN) return null
        return if (dal >= dopoMs - 60_000L) id else null
    }

    fun aCasa(): Boolean {
        val ctx = appCtx ?: return false
        val id = idOra(ctx); val dal = connessoDalMs
        if (id.isEmpty() || dal < 0L || eMobile(ctx)) return false
        if (arriviAttuale(ctx) < ARRIVI_MIN) return false
        val dalAntenna = connessoSullaStessaAntennaDa(ctx, dal)
        return LeggeWifi.testimoniaNonVeicolo(SystemClock.elapsedRealtime() - dalAntenna, false)
    }
    fun reteAttuale(): String = wifiId
    fun arriviDellaRete(id: String): Int = appCtx?.let { if (id == wifiId) arriviAttuale(it) else arrivi(it, id) } ?: 0

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission", "HardwareIds")
    private fun leggiBssid(ctx: Context): String = try {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val bssid = wm.connectionInfo?.bssid
        if (bssid.isNullOrBlank() || bssid == "02:00:00:00:00:00") "" else impronta(ctx, bssid)
    } catch (_: Throwable) { "" }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission", "HardwareIds")
    private fun leggiWifi(ctx: Context): String = try {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val ssid = wm.connectionInfo?.ssid?.trim('"')
        if (ssid.isNullOrBlank() || ssid == "<unknown ssid>" || ssid == "0x") leggiBssid(ctx) else impronta(ctx, "S|$ssid")
    } catch (_: Throwable) { "" }
}
