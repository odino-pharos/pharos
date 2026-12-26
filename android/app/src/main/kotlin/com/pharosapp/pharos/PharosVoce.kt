package com.pharosapp.pharos

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build

object PharosVoce {
    const val VPN_ON = "vpn_on"
    const val VPN_OFF = "vpn_off"
    const val READY = "ready"
    const val BATT_RALLENTA = "batt_rallenta"
    const val CALDO_RALLENTA = "caldo_rallenta"
    const val BATT_FERMA = "batt_ferma"
    const val CALDO_FERMA = "caldo_ferma"
    val TUTTI = listOf(VPN_ON, VPN_OFF, READY, BATT_RALLENTA, CALDO_RALLENTA, BATT_FERMA, CALDO_FERMA)

    val CON_SUONO = setOf(VPN_ON, VPN_OFF)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)

    fun modo(ctx: Context): String {
        val p = prefs(ctx)
        val m = try { p.getString("flutter.avvisi", null) } catch (_: Exception) { null }
        if (m == "voce" || m == "suoni" || m == "nessuno") return m
        val voce = try { p.getBoolean("flutter.voiceEnabled", true) } catch (_: Exception) { true }
        return if (voce) "voce" else "nessuno"
    }

    fun attivo(ctx: Context, chiave: String): Boolean =
        try { prefs(ctx).getBoolean("flutter.voce_$chiave", true) } catch (_: Exception) { true }

    fun nonDisturbare(ctx: Context): Boolean = try {
        if (Build.VERSION.SDK_INT < 23) false else {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val f = nm.currentInterruptionFilter
            f != NotificationManager.INTERRUPTION_FILTER_ALL && f != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        }
    } catch (_: Throwable) { false }

    fun inChiamata(ctx: Context): Boolean = try {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION ||
            am.mode == AudioManager.MODE_RINGTONE
    } catch (_: Exception) { false }

    fun come(ctx: Context, chiave: String, motivo: (String) -> Unit = {}): String? {
        val m = modo(ctx)
        when {
            m == "nessuno" -> { motivo("avvisi su Nessuno"); return null }
            !attivo(ctx, chiave) -> { motivo("messaggio spento dall'utente"); return null }
            m == "suoni" && chiave !in CON_SUONO -> { motivo("modalita' Suoni e il messaggio non ha un suono: resta la notifica"); return null }
            inChiamata(ctx) -> { motivo("telefonata in corso"); return null }
            nonDisturbare(ctx) -> { motivo("Non disturbare di Android acceso"); return null }
        }
        return if (m == "voce") "voce" else "suono"
    }
}
