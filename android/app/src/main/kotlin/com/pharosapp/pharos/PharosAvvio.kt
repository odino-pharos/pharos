package com.pharosapp.pharos

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.pharosapp.pharos.logic.LeggeSalute

object PharosAvvio {

    private const val PREFS = "pharos_avvio"
    private const val K_RICEVUTO = "ricevuto_boot"
    private const val K_VIVO = "vivo_ms"
    private const val K_ATTESA = "correzione_boot"
    private const val K_TENTATIVI = "correzione_tentativi"
    private const val K_RISOLTO_VISTO = "risolto_visto"

    private const val K_JOB = "ripartita_job_boot"
    private const val K_CONTA = "accensioni_senza_ripartenza"
    private const val K_CONTA_BOOT = "conta_boot"
    private const val K_LOGGATO_BOOT = "loggato_boot"
    private const val K_MANUALE_VISTO_BOOT = "manuale_visto_boot"

    private const val V = "_v36"

    private const val K_RIC_PEND = "ricevuto_attesa"
    private const val K_JOB_PEND = "job_attesa"
    private const val K_APERTA = "app_aperta"
    private const val K_CONTA_RIPRESA = "conta_ripresa"

    private const val TOLLERANZA_BOOT_MS = 60_000L

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun bootOra(): Long = System.currentTimeMillis() - SystemClock.elapsedRealtime()

    @Volatile private var idProcesso: String? = null
    fun idAccensione(ctx: Context): String {
        idProcesso?.let { return it }
        val n = try {
            if (Build.VERSION.SDK_INT >= 24) Settings.Global.getInt(ctx.applicationContext.contentResolver, Settings.Global.BOOT_COUNT, -1) else -1
        } catch (_: Throwable) { -1 }
        val id = if (n >= 0) "c:$n" else "t:${bootOra()}"
        idProcesso = id
        return id
    }

    internal fun stessoBoot(a: String?, b: String?): Boolean {
        if (a.isNullOrEmpty() || b.isNullOrEmpty()) return false
        if (a.startsWith("c:") && b.startsWith("c:")) return a == b
        if (a.startsWith("t:") && b.startsWith("t:")) {
            val x = a.substring(2).toLongOrNull() ?: return false
            val y = b.substring(2).toLongOrNull() ?: return false
            return x > 0L && y > 0L && kotlin.math.abs(x - y) <= TOLLERANZA_BOOT_MS
        }
        return false
    }
    private fun leggiId(pr: android.content.SharedPreferences, k: String): String? = try { pr.getString(k + V, null) } catch (_: Throwable) { null }

    @Volatile private var vivoPrimaDelProcesso = -2L

    @Synchronized fun fotografiaAvvio(ctx: Context) {
        if (vivoPrimaDelProcesso != -2L) return
        vivoPrimaDelProcesso = try { p(ctx).getLong(K_VIVO, 0L) } catch (_: Throwable) { 0L }
    }

    fun ricevitoreChiamato(ctx: Context) {
        try { p(ctx).edit().putString(K_RIC_PEND + V, idAccensione(ctx)).commit() } catch (_: Throwable) { }
    }

    fun ripartitaDaSolaQuestaAccensione(ctx: Context): Boolean = try {
        val pr = p(ctx); val id = idAccensione(ctx)
        stessoBoot(leggiId(pr, K_RICEVUTO), id) || stessoBoot(leggiId(pr, K_JOB), id)
    } catch (_: Throwable) { false }

    fun ripartitaDalControllo(ctx: Context) {
        try { p(ctx).edit().putString(K_JOB_PEND + V, idAccensione(ctx)).commit() } catch (_: Throwable) { }
    }

    private const val K_TERMINA = "termina_utente"
    private const val K_TERMINA_MS = "termina_utente_ms"
    fun terminaUtente(ctx: Context) {
        try { p(ctx).edit().putString(K_TERMINA + V, idAccensione(ctx)).putLong(K_TERMINA_MS + V, System.currentTimeMillis()).commit() } catch (_: Throwable) { }
    }
    fun terminataQuestaAccensione(ctx: Context): Boolean = try { stessoBoot(leggiId(p(ctx), K_TERMINA), idAccensione(ctx)) } catch (_: Throwable) { false }

    fun annullaTermina(ctx: Context) {
        try {
            val pr = p(ctx)
            if (!pr.contains(K_TERMINA + V)) return

            val da = pr.getLong(K_TERMINA_MS + V, 0L)
            if (da > 0L && terminataQuestaAccensione(ctx)) PharosRuntime.registraTermina(ctx, da)
            pr.edit().remove(K_TERMINA + V).remove(K_TERMINA_MS + V).apply()
        } catch (_: Throwable) { }
    }

    fun appAperta(ctx: Context) {
        try {
            val pr = p(ctx); val id = idAccensione(ctx)
            if (!stessoBoot(leggiId(pr, K_APERTA), id)) pr.edit().putString(K_APERTA + V, id).apply()
        } catch (_: Throwable) { }
    }

    fun vivo(ctx: Context) {
        try {
            val pr = p(ctx); val id = idAccensione(ctx)
            val e = pr.edit().putLong(K_VIVO, System.currentTimeMillis())
            if (!stessoBoot(leggiId(pr, K_APERTA), id)) {
                if (stessoBoot(leggiId(pr, K_RIC_PEND), id) && !stessoBoot(leggiId(pr, K_RICEVUTO), id)) {
                    e.putString(K_RICEVUTO + V, id)
                    PharosLog.write(PharosLog.T_RT, "AUTODIAGNOSI: primo battito dopo l'avviso di accensione — ripartenza CONFERMATA")
                }
                if (stessoBoot(leggiId(pr, K_JOB_PEND), id) && !stessoBoot(leggiId(pr, K_JOB), id)) {
                    e.putString(K_JOB + V, id)
                    PharosLog.write(PharosLog.T_RT, "AUTODIAGNOSI: primo battito dopo il controllo periodico — ripartenza CONFERMATA")
                }
            }
            e.apply()
        } catch (_: Throwable) { }
    }

    private fun ascoltoAttivo(ctx: Context): Boolean = try {
        ctx.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            .getBoolean(AutoStartService.PREF_ENABLED, false)
    } catch (_: Throwable) { false }

    private class Lettura(val boot: Long, val id: String, val ricevuto: Boolean, val job: Boolean, val misurabile: Boolean, val conta: Int) {
        val ripartita: Boolean get() = ricevuto || job
    }

    @Synchronized private fun leggi(ctx: Context): Lettura {
        fotografiaAvvio(ctx)
        val pr = p(ctx)
        val boot = bootOra()
        val id = idAccensione(ctx)
        val ricevuto = stessoBoot(leggiId(pr, K_RICEVUTO), id)
        val job = stessoBoot(leggiId(pr, K_JOB), id)
        val mis = LeggeSalute.misurabile(ascoltoAttivo(ctx), vivoPrimaDelProcesso, boot, SystemClock.elapsedRealtime())
        var conta = pr.getInt(K_CONTA, 0)
        if (!stessoBoot(leggiId(pr, K_CONTA_BOOT), id)) {
            if (ricevuto || job) {
                conta = 0
                pr.edit().putInt(K_CONTA, 0).putString(K_CONTA_BOOT + V, id).apply()
            } else if (mis) {
                conta = LeggeSalute.contaAccensioni(conta, false)
                pr.edit().putInt(K_CONTA, conta).putString(K_CONTA_BOOT + V, id).apply()
            }
        } else if ((ricevuto || job) && conta > 0 && !stessoBoot(leggiId(pr, K_CONTA_RIPRESA), id)) {

            PharosLog.write(PharosLog.T_RT, "AUTODIAGNOSI: ripartenza confermata in ritardo in questa accensione — conteggio azzerato (era $conta)")
            conta = 0
            pr.edit().putInt(K_CONTA, 0).putString(K_CONTA_RIPRESA + V, id).apply()
        }
        return Lettura(boot, id, ricevuto, job, mis, conta)
    }

    private fun scriviRiga(pr: android.content.SharedPreferences, l: Lettura, stato: String) {
        if (!(l.misurabile || l.ripartita)) return
        if (stessoBoot(leggiId(pr, K_LOGGATO_BOOT), l.id)) return
        pr.edit().putString(K_LOGGATO_BOOT + V, l.id).apply()
        val quando = try { java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.ITALY).format(java.util.Date(l.boot)) } catch (_: Throwable) { "?" }
        PharosLog.write(PharosLog.T_RT, "AUTODIAGNOSI: accensione delle $quando · avviso di accensione del sistema: " +
            (if (l.ricevuto) "RICEVUTO" else "NON ricevuto") + " · ripartenza dal controllo periodico: " + (if (l.job) "si'" else "no") +
            " · accensioni consecutive senza ripartenza: ${l.conta} (soglia ${LeggeSalute.SOGLIA_ACCENSIONI}) · esito: $stato · accensione ${l.id}")
    }

    fun diagnosi(ctx: Context): Map<String, Any?>? = try {
        val pr = p(ctx)
        val l = leggi(ctx)
        val attesa = leggiId(pr, K_ATTESA)

        val correzionePrima = !attesa.isNullOrEmpty() && !stessoBoot(attesa, l.id)

        val inVerifica = !attesa.isNullOrEmpty() && stessoBoot(attesa, l.id)
        val st = LeggeSalute.statoAvvio(l.misurabile, l.ripartita, l.conta, correzionePrima)
        scriviRiga(pr, l, st.name)
        when {
            correzionePrima && l.ripartita -> {
                if (!pr.getBoolean(K_RISOLTO_VISTO, false)) {
                    PharosLog.write(PharosLog.T_RT, "AUTODIAGNOSI: dopo la correzione il telefono ha fatto ripartire Φάρος all'accensione — RISOLTO")
                    mapOf("stato" to "RISOLTO", "marca" to Build.MANUFACTURER, "accensioneMs" to l.boot)
                } else null
            }
            st == LeggeSalute.StatoAvvio.BLOCCATO || st == LeggeSalute.StatoAvvio.ANCORA_BLOCCATO ->
                mapOf("stato" to st.name, "marca" to Build.MANUFACTURER, "accensioneMs" to l.boot,
                      "vivoMs" to vivoPrimaDelProcesso, "conta" to l.conta, "inVerifica" to inVerifica,
                      "pagina" to paginaDisponibile(ctx, pr.getInt(K_TENTATIVI, 0)).second)
            st == LeggeSalute.StatoAvvio.MANUALE ->
                if (!stessoBoot(leggiId(pr, K_MANUALE_VISTO_BOOT), l.id))
                    mapOf("stato" to "MANUALE", "marca" to Build.MANUFACTURER, "accensioneMs" to l.boot, "conta" to l.conta)
                else null
            else -> null
        }
    } catch (t: Throwable) { PharosRuntime.errore("avvio.diagnosi", t); null }

    fun statoRipartenza(ctx: Context): Pair<Boolean?, Boolean> = try {
        val pr = p(ctx)
        val l = leggi(ctx)
        val ok: Boolean? = if (l.ripartita) true else if (l.conta > 0) false else null
        val manuale = !l.ripartita && l.conta >= LeggeSalute.SOGLIA_ACCENSIONI && !leggiId(pr, K_ATTESA).isNullOrEmpty()
        ok to manuale
    } catch (_: Throwable) { null to false }

    fun risoltoVisto(ctx: Context) {
        try { p(ctx).edit().putBoolean(K_RISOLTO_VISTO, true).remove(K_ATTESA + V).putInt(K_TENTATIVI, 0).apply() } catch (_: Throwable) { }
    }

    fun avvioManualeVisto(ctx: Context) {
        try { p(ctx).edit().putString(K_MANUALE_VISTO_BOOT + V, idAccensione(ctx)).apply() } catch (_: Throwable) { }
    }

    private fun candidati(ctx: Context): List<Pair<Intent, String>> {
        val m = Build.MANUFACTURER.lowercase()
        val l = ArrayList<Pair<Intent, String>>()
        fun t(it: String, en: String) = PharosLingua.t(ctx, it, en)
        fun comp(pkg: String, cls: String, nome: String) =
            l.add(Intent().setComponent(ComponentName(pkg, cls)) to nome)

        val battRistretta = try {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                (ctx.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager)?.isIgnoringBatteryOptimizations(ctx.packageName) == false
        } catch (_: Throwable) { false }
        val battIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)) else null
        if (battRistretta && battIntent != null) l.add(battIntent to t("batteria senza restrizioni", "unrestricted battery"))
        when {
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") ->
                comp("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity", t("avvio automatico (Xiaomi)", "autostart (Xiaomi)"))
            m.contains("oppo") || m.contains("realme") || m.contains("oneplus") -> {
                comp("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity", t("avvio automatico (ColorOS)", "startup manager (ColorOS)"))
                comp("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity", t("avvio automatico (ColorOS)", "startup manager (ColorOS)"))
                comp("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity", t("avvio automatico (Oppo)", "startup manager (Oppo)"))
            }
            m.contains("vivo") || m.contains("iqoo") -> {
                comp("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity", t("avvio in background (Vivo)", "background start (Vivo)"))
                comp("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity", t("avvio automatico (iQOO)", "autostart (iQOO)"))
            }
            m.contains("huawei") || m.contains("honor") -> {
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity", t("avvio app (Huawei)", "app launch (Huawei)"))
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity", t("app protette (Huawei)", "protected apps (Huawei)"))
            }
            m.contains("asus") -> comp("com.asus.mobilemanager", "com.asus.mobilemanager.entry.FunctionActivity", t("avvio automatico (Asus)", "autostart (Asus)"))
            m.contains("samsung") -> comp("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity", t("batteria (Samsung)", "battery (Samsung)"))
        }

        try { ctx.packageManager.getLaunchIntentForPackage("com.mediatek.duraspeed")?.let { l.add(it to "DuraSpeed") } } catch (_: Throwable) { }
        if (!battRistretta && battIntent != null) l.add(battIntent to t("batteria senza restrizioni", "unrestricted battery"))
        l.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)) to t("pagina di Φάρος nelle impostazioni", "Φάρος page in settings"))
        return l
    }

    private fun paginaDisponibile(ctx: Context, tentativo: Int): Pair<Intent?, String> {
        val c = candidati(ctx).filter { (i, _) ->
            try { i.resolveActivity(ctx.packageManager) != null } catch (_: Throwable) { false }
        }
        if (c.isEmpty()) return null to ""
        val (i, nome) = c[minOf(tentativo, c.size - 1)]
        return i to nome
    }

    fun apriCorrezione(a: Activity): String {
        val pr = p(a)
        val tentativo = pr.getInt(K_TENTATIVI, 0)
        val (i, nome) = paginaDisponibile(a, tentativo)
        val aperta = try {
            if (i == null) false else { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        } catch (_: Throwable) {
            try { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
            catch (_: Throwable) { false }
        }
        pr.edit().putString(K_ATTESA + V, idAccensione(a)).putInt(K_TENTATIVI, tentativo + 1).putBoolean(K_RISOLTO_VISTO, false).apply()
        PharosLog.write(PharosLog.T_RT, "AUTODIAGNOSI: aperta la correzione '$nome' (tentativo ${tentativo + 1}, marca ${Build.MANUFACTURER}) — " +
            (if (aperta) "verifica alla prossima accensione del telefono" else "pagina NON apribile"))
        return if (aperta) nome else ""
    }
}
