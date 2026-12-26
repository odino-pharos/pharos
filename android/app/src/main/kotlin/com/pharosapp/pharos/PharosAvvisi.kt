package com.pharosapp.pharos

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat

object PharosAvvisi {

    private const val CH = "pharos_avvisi"
    private const val ID_VPN = 4101
    private const val ID_POSIZIONE = 4102

    private const val PREF = "pharos_avvisi"
    private const val K_VPN = "vpn_stato"
    private const val K_POS = "posizione_spenta"
    private const val K_CONSENSO = "consenso_vpn"
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    @Volatile private var vecchiPuliti = false

    fun canale(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val ch = NotificationChannel(CH, PharosLingua.t(ctx, "Pharos — avvisi", "Pharos — alerts"), NotificationManager.IMPORTANCE_DEFAULT)
        ch.description = PharosLingua.t(ctx, "Problemi che impediscono a Φάρος di partire", "Problems that stop Φάρος from starting")
        ch.setShowBadge(true)
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun apriApp(ctx: Context): PendingIntent {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            ?: Intent(ctx, MainActivity::class.java)
        return PendingIntent.getActivity(ctx, 4100, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun apriConsensoVpn(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_CHIEDI_VPN, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, 4104, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    internal fun mostra(ctx: Context, id: Int, titolo: String, testo: String, tocco: PendingIntent? = null, riallerta: Boolean = false) {
        try {
            canale(ctx)

            if (riallerta) try { ctx.getSystemService(NotificationManager::class.java).cancel(id) } catch (_: Throwable) { }
            val n = NotificationCompat.Builder(ctx, CH)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(titolo)
                .setContentText(testo)
                .setStyle(NotificationCompat.BigTextStyle().bigText(testo))
                .setContentIntent(tocco ?: apriApp(ctx))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            ctx.getSystemService(NotificationManager::class.java).notify(id, n)
        } catch (t: Throwable) {
            PharosLog.write(PharosLog.T_ERR, "AVVISO non mostrato: $titolo (${t.javaClass.simpleName})")
        }
    }

    internal fun togli(ctx: Context, id: Int) {
        try { ctx.getSystemService(NotificationManager::class.java).cancel(id) } catch (_: Throwable) {}
    }

    fun consensoVpnMancante(ctx: Context): Boolean? = when (prefs(ctx).getString(K_CONSENSO, "")) {
        "si" -> false; "no" -> true; else -> null
    }

    fun misuraConsensoSeSicura(ctx: Context) {
        try {
            if (consensoVpnMancante(ctx) != null) return
            if (PharosVpnService.running) { registraConsenso(ctx, true); return }
            if (DriveService.isRunning) return
            if (qualcheVpnAttiva(ctx) != false) return
            if (android.net.VpnService.prepare(ctx.applicationContext) == null) registraConsenso(ctx, true)
        } catch (t: Throwable) { PharosRuntime.errore("avvisi.misuraConsenso", t) }
    }

    fun registraConsenso(ctx: Context, presente: Boolean) {
        val v = if (presente) "si" else "no"
        val pr = prefs(ctx)
        if (pr.getString(K_CONSENSO, "") == v) return
        pr.edit().putString(K_CONSENSO, v).apply()
        PharosLog.write(PharosLog.T_VPN, "consenso VPN misurato: " + (if (presente) "PRESENTE" else "MANCANTE"))

        if (!DriveService.isRunning) controllaVpn(ctx)
    }

    fun qualcheVpnAttiva(ctx: Context): Boolean? = try {
        if (PharosVpnService.running) false
        else {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            @Suppress("DEPRECATION")
            cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        }
    } catch (_: Throwable) { null }

    fun altraVpnAttiva(ctx: Context): Boolean? = try {
        if (PharosVpnService.running) false
        else {

            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
    } catch (_: Throwable) { null }

    private fun pulisciVecchi(ctx: Context) {
        if (vecchiPuliti) return
        vecchiPuliti = true
        togli(ctx, ID_POSIZIONE)
        if (!DriveService.isRunning) togli(ctx, ID_VPN)
    }

    fun controllaVpn(ctx: Context) {
        pulisciVecchi(ctx)
        val manca = consensoVpnMancante(ctx) ?: return
        val altra = if (manca) altraVpnAttiva(ctx) else false
        val stato = when { !manca -> ""; altra == true -> "ALTRA_VPN"; else -> "CONSENSO" }
        val pr = prefs(ctx)
        if (pr.getString(K_VPN, "") == stato) return
        pr.edit().putString(K_VPN, stato).apply()
        PharosLog.write(PharosLog.T_VPN, "STATO VPN cambiato: " + (if (stato.isEmpty()) "permesso presente" else stato) + " — rivaluto gli avvisi")
        PharosSalute.periodico(ctx, forza = true)
    }

    fun bloccoDatiNonAttivo(ctx: Context) {
        val manca = consensoVpnMancante(ctx)
        val altra = altraVpnAttiva(ctx)
        val stato = when {
            altra == true -> "ALTRA_VPN"
            manca == true -> "CONSENSO"
            else -> "NON_ATTIVO"
        }
        fun t(it: String, en: String) = PharosLingua.t(ctx, it, en)
        val (titolo, testo) = when (stato) {
            "ALTRA_VPN" -> t("Un'altra VPN è attiva", "Another VPN is active") to
                t("Android consente una sola VPN alla volta: ora i dati non sono bloccati. Φάρος riprova da sola; se non ci riesce, tocca qui e conferma: Android spegne l'altra VPN e Φάρος riaccende il blocco.",
                  "Android allows only one VPN at a time: data is not blocked right now. Φάρος retries by itself; if it cannot, tap here and confirm: Android turns the other VPN off and Φάρος turns the block back on.")
            "CONSENSO" -> t("Permesso VPN mancante", "VPN permission missing") to
                t("Senza questo permesso Φάρος non può bloccare i dati mentre guidi. Tocca qui e conferma: Φάρος riaccende subito il blocco.",
                  "Without this permission Φάρος cannot block data while you drive. Tap here and confirm: Φάρος turns the block back on.")
            else -> t("Blocco dati non attivo", "Data block not active") to
                t("Φάρος è partita ma il blocco dati non si è acceso: in questo momento i dati non sono bloccati. Tocca qui.",
                  "Φάρος started but the data block did not turn on: data is not blocked right now. Tap here.")
        }
        PharosLog.write(PharosLog.T_VPN, "AVVISO immediato: blocco dati non attivo durante la protezione ($stato) — notifica mostrata")
        mostra(ctx, ID_VPN, titolo, testo, if (stato == "NON_ATTIVO") null else apriConsensoVpn(ctx), riallerta = true)
        if (stato != "NON_ATTIVO") { prefs(ctx).edit().putString(K_VPN, stato).apply() }
    }

    private const val ID_ALTRA_VPN = 4110
    private const val K_ALTRA_SPENTA = "altra_vpn_spenta_da_noi"

    private const val ATTESA_VPN_MS = 30_000L
    @Volatile private var verificaVpnInAttesa: Runnable? = null

    fun altraVpnSpentaDaNoi(ctx: Context, cEra: Boolean) {
        togli(ctx, ID_ALTRA_VPN)

        try {
            if (cEra) prefs(ctx).edit().putBoolean(K_ALTRA_SPENTA, true).apply()
            else if (verificaVpnInAttesa == null) prefs(ctx).edit().putBoolean(K_ALTRA_SPENTA, false).apply()
        } catch (_: Throwable) { }
        if (cEra) PharosLog.write(PharosLog.T_VPN, "all'accensione del blocco era attiva la VPN di un'altra app: Android l'ha spenta " +
            "(una sola VPN alla volta). A fine tragitto controllo se e' tornata e, se no, lo dico all'utente")
    }

    fun controllaAltraVpnDopoIlBlocco(app: Context) {
        try {
            val pr = prefs(app)
            if (!pr.getBoolean(K_ALTRA_SPENTA, false)) return

            val h = android.os.Handler(android.os.Looper.getMainLooper())
            verificaVpnInAttesa?.let { h.removeCallbacks(it) }
            val r = Runnable {
                verificaVpnInAttesa = null
                try {
                    if (PharosVpnService.running) return@Runnable
                    if (!pr.getBoolean(K_ALTRA_SPENTA, false)) return@Runnable
                    val tornata = qualcheVpnAttiva(app)

                    try { pr.edit().putBoolean(K_ALTRA_SPENTA, false).apply() } catch (_: Throwable) { }
                    PharosLog.write(PharosLog.T_VPN, "VPN dell'altra app dopo il tragitto: " +
                        when (tornata) { true -> "tornata da sola"; false -> "NON tornata — avviso all'utente"; else -> "non rilevabile" })
                    if (tornata == false) mostra(app, ID_ALTRA_VPN,
                        PharosLingua.t(app, "La tua VPN è spenta", "Your VPN is off"),
                        PharosLingua.t(app, "Per bloccare i dati mentre guidavi Φάρος ha dovuto spegnerla (Android ne consente una sola alla volta). Riaccendila dalla sua app.",
                            "To block data while you were driving Φάρος had to turn it off (Android allows only one at a time). Turn it back on from its app."))
                } catch (_: Throwable) { }
            }
            verificaVpnInAttesa = r
            h.postDelayed(r, ATTESA_VPN_MS)
        } catch (_: Throwable) { }
    }

    fun bloccoDatiTornato(ctx: Context) = togli(ctx, ID_VPN)

    fun posizioneSpenta(ctx: Context) {
        pulisciVecchi(ctx)
        val pr = prefs(ctx)
        if (pr.getBoolean(K_POS, false)) return
        pr.edit().putBoolean(K_POS, true).apply()
        PharosLog.write(PharosLog.T_GPS, "posizione spenta — la protezione non puo' partire (dalla 3.1 parte solo col GPS) — rivaluto gli avvisi")
        PharosSalute.periodico(ctx, forza = true)
    }

    fun posizioneAccesa(ctx: Context) {
        val pr = prefs(ctx)
        if (!pr.getBoolean(K_POS, false)) return
        pr.edit().putBoolean(K_POS, false).apply()
        PharosSalute.periodico(ctx, forza = true)
    }
}
