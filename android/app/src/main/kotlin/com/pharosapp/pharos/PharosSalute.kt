package com.pharosapp.pharos

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.pharosapp.pharos.logic.LeggeSalute

object PharosSalute {
    private const val PREF = "pharos_salute"
    private const val K_ULTIMO_MS = "ultimo_controllo_ms"
    private const val K_NOTIF_SET = "notif_set"
    private const val K_NOTIF_MS = "notif_ms"
    private const val K_BOOT = "ultimo_boot"
    private const val INTERVALLO_MS = 3_600_000L
    internal const val ID_SALUTE = 4103

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun concesso(ctx: Context, nome: String): Boolean? = try {
        if (Build.VERSION.SDK_INT >= 23) ctx.checkSelfPermission(nome) == PackageManager.PERMISSION_GRANTED else true
    } catch (_: Throwable) { null }

    fun posizioneConcessa(ctx: Context): Boolean = concesso(ctx.applicationContext, Manifest.permission.ACCESS_FINE_LOCATION) != false

    fun misure(ctx: Context): LeggeSalute.Misure {
        val app = ctx.applicationContext
        val pos = concesso(app, Manifest.permission.ACCESS_FINE_LOCATION)
        val sempre = if (Build.VERSION.SDK_INT >= 29) concesso(app, Manifest.permission.ACCESS_BACKGROUND_LOCATION) else pos
        val gps = try {
            (app.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager)
                ?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)
        } catch (_: Throwable) { null }
        PharosAvvisi.misuraConsensoSeSicura(app)
        val vpnManca = PharosAvvisi.consensoVpnMancante(app)
        val viva = try {
            val p = app.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            val age = AutoStartService.beatAgeMs(p)
            AutoStartService.running || DriveService.isRunning || (age >= 0L && age <= AutoStartService.HEARTBEAT_MS * 3)
        } catch (_: Throwable) { null }
        val notif: Boolean? = try {
            if (Build.VERSION.SDK_INT >= 33) concesso(app, Manifest.permission.POST_NOTIFICATIONS)
            else if (Build.VERSION.SDK_INT >= 24) (app.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).areNotificationsEnabled()
            else true
        } catch (_: Throwable) { null }
        val pm = try { app.getSystemService(Context.POWER_SERVICE) as? PowerManager } catch (_: Throwable) { null }
        val batt: Boolean? = try {
            if (Build.VERSION.SDK_INT >= 23) pm?.isIgnoringBatteryOptimizations(app.packageName) else true
        } catch (_: Throwable) { null }
        val risparmio: Boolean? = try { pm?.isPowerSaveMode } catch (_: Throwable) { null }
        val att = if (Build.VERSION.SDK_INT >= 29) concesso(app, Manifest.permission.ACTIVITY_RECOGNITION) else true
        val mobile: Boolean? = try {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            @Suppress("DEPRECATION")
            cm.allNetworks.any { n ->
                val c = cm.getNetworkCapabilities(n)
                c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        } catch (_: Throwable) { null }
        val (ripOk, manuale) = PharosAvvio.statoRipartenza(app)

        val automatico = try {
            app.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE).getBoolean(AutoStartService.PREF_ENABLED, false)
        } catch (_: Throwable) { true }

        val risparmioGps: Boolean? = try {
            if (Build.VERSION.SDK_INT >= 28 && pm != null) when (pm.locationPowerSaveMode) {
                PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF,
                PowerManager.LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF -> true
                PowerManager.LOCATION_MODE_NO_CHANGE,
                PowerManager.LOCATION_MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF -> false
                else -> null
            } else null
        } catch (_: Throwable) { null }

        val qualsiasi: Boolean? = try {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            @Suppress("DEPRECATION")
            cm.allNetworks.any { n ->
                val c = cm.getNetworkCapabilities(n)
                c != null && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        } catch (_: Throwable) { null }
        return LeggeSalute.Misure(
            posizionePrecisa = pos, posizioneSempre = sempre, gpsAcceso = gps,
            consensoVpn = vpnManca?.not(), sentinellaViva = viva,
            notifiche = notif, batteriaLibera = batt, risparmioAcceso = risparmio,
            ripartenzaOk = ripOk, attivitaFisica = att, reteMobileAttiva = mobile, avvioManuale = manuale,
            avvioAutomatico = automatico, risparmioSpegneGps = risparmioGps, reteQualsiasiAttiva = qualsiasi,
            fermataUtente = PharosAvvio.terminataQuestaAccensione(app))
    }

    fun valutazione(ctx: Context): LeggeSalute.Valutazione = LeggeSalute.valuta(misure(ctx))

    fun comeMappa(v: LeggeSalute.Valutazione): Map<String, Any?> = mapOf(
        "sintesi" to v.sintesi.name,
        "nonServeOra" to v.nonServeOra,
        "avvioManuale" to v.avvioManuale,
        "voci" to v.voci.map { mapOf("id" to it.id, "livello" to it.livello.name, "esito" to it.esito.name) }
    )

    private fun riga(v: LeggeSalute.Valutazione): String =
        v.voci.joinToString(" ") { "${it.id}=${it.esito.name}" } + " → ${v.sintesi.name}" +
            (if (v.nonServeOra) " · nessuna rete attiva, ne' mobile ne' Wi-Fi (Φάρος non serve in questo momento)" else "") +
            (if (v.avvioManuale) " · avvio dopo lo spegnimento: MANUALE su questo telefono" else "")

    fun testoVoce(ctx: Context, id: String, altraVpn: Boolean = false): Pair<String, String> {
        fun t(it: String, en: String) = PharosLingua.t(ctx, it, en)
        return when (id) {
            "gps" -> t("Posizione spenta", "Location off") to
                t("Φάρος riconosce la guida con il GPS: con la posizione spenta Φάρος non può partire.",
                  "Φάρος recognises driving with GPS: with location off, Φάρος cannot start.")
            "vpn" -> if (altraVpn) t("Un'altra VPN è attiva", "Another VPN is active") to
                t("Android consente una sola VPN alla volta: con un'altra VPN accesa Φάρος non può bloccare i dati. Spegnila prima di guidare.",
                  "Android allows only one VPN at a time: with another VPN on, Φάρος cannot block data. Turn it off before driving.")
                else t("Permesso VPN mancante", "VPN permission missing") to
                t("Senza questo permesso Φάρος non può bloccare i dati mentre guidi.",
                  "Without this permission Φάρος cannot block data while you drive.")
            "posizione" -> t("Posizione precisa disattivata", "Precise location off") to
                t("Con la posizione approssimativa Φάρος non può misurare la velocità, quindi non può partire.",
                  "With approximate location Φάρος cannot measure speed, so it cannot start.")
            "posizione_sempre" -> t("Posizione non consentita «sempre»", "Location not allowed \"all the time\"") to
                t("Senza «Consenti sempre» Φάρος non vede la guida a schermo spento, quindi non può partire da sola.",
                  "Without \"Allow all the time\" Φάρος cannot see driving with the screen off, so it cannot start by itself.")
            "sentinella" -> t("Ascolto automatico fermo", "Automatic listening stopped") to
                t("Φάρος non è in ascolto: non partirà da sola al prossimo viaggio.",
                  "Φάρος is not listening: it will not start by itself on your next trip.")
            "risparmio" -> t("Il risparmio energetico spegne il GPS", "Battery saver turns GPS off") to
                t("Con il risparmio energetico acceso Android spegne il GPS a schermo spento: Φάρος non può partire.",
                  "With battery saver on, Android turns GPS off when the screen is off: Φάρος cannot start.")
            else -> id to ""
        }
    }

    fun periodico(ctx: Context, forza: Boolean = false) {
        try {
            val pr = prefs(ctx)
            val now = System.currentTimeMillis()
            val ult = pr.getLong(K_ULTIMO_MS, 0L)

            val boot = AutoStartService.bootId()
            val dopoAccensione = Math.abs(boot - pr.getLong(K_BOOT, 0L)) > 60_000L
            if (!forza && !dopoAccensione && now >= ult && now - ult < INTERVALLO_MS) return
            pr.edit().putLong(K_ULTIMO_MS, now).putLong(K_BOOT, boot).apply()
            val v = valutazione(ctx)
            PharosLog.write(PharosLog.T_RT, "SALUTE: " + riga(v))
            val da = v.daAvvisare()
            if (da.isEmpty()) {
                if (pr.getString(K_NOTIF_SET, "").orEmpty().isNotEmpty()) {
                    PharosAvvisi.togli(ctx, ID_SALUTE)
                    pr.edit().putString(K_NOTIF_SET, "").apply()
                    PharosLog.write(PharosLog.T_RT, "SALUTE: tutto cio' che era mancante e' tornato a posto — avviso tolto")
                }
                return
            }
            val ultSet = pr.getString(K_NOTIF_SET, "").orEmpty().split(',').filter { it.isNotEmpty() }.toSet()
            if (!LeggeSalute.daNotificare(da, ultSet, pr.getLong(K_NOTIF_MS, 0L), now)) return

            val altra = try { PharosAvvisi.altraVpnAttiva(ctx) == true } catch (_: Throwable) { false }
            val ordinate = da.sorted()
            val (titolo, testo) = if (ordinate.size == 1) {
                val (tt, ff) = testoVoce(ctx, ordinate[0], altra)
                tt to PharosLingua.t(ctx, "$ff Tocca qui.", "$ff Tap here.")
            } else {
                val elenco = ordinate.joinToString(" · ") { testoVoce(ctx, it, altra).first }
                PharosLingua.t(ctx, "Φάρος non può partire", "Φάρος cannot start") to
                    PharosLingua.t(ctx, "Da sistemare: $elenco. Tocca qui.", "To fix: $elenco. Tap here.")
            }
            val elenco = ordinate.joinToString(", ")
            PharosAvvisi.mostra(ctx, ID_SALUTE, titolo, testo)
            pr.edit().putString(K_NOTIF_SET, da.sorted().joinToString(",")).putLong(K_NOTIF_MS, now).apply()
            PharosLog.write(PharosLog.T_RT, "SALUTE: notifica mostrata ($elenco)")
        } catch (t: Throwable) {
            PharosRuntime.errore("salute.periodico", t)
        }
    }

    fun apri(ctx: Context, id: String): Boolean {
        val pkg = Uri.parse("package:" + ctx.packageName)
        val dettagli = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        val i: Intent = when (id) {
            "posizione", "posizione_sempre", "attivita" -> dettagli
            "gps" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "altra_vpn" -> Intent(Settings.ACTION_VPN_SETTINGS)
            "ibernazione" -> dettagli
            "notifiche" ->
                if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                else dettagli
            "batteria" ->
                if (Build.VERSION.SDK_INT >= 23) Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg) else dettagli
            "risparmio" ->
                if (Build.VERSION.SDK_INT >= 22) Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS) else dettagli
            else -> return false
        }
        return try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        catch (_: Throwable) {
            try { ctx.startActivity(dettagli.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: Throwable) { false }
        }
    }
}
