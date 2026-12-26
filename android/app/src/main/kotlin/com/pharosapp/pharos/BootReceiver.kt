package com.pharosapp.pharos

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

class BootReceiver : BroadcastReceiver() {

    companion object {

        const val PHAROS_BUILD = "3.8.7"
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val a = intent.action ?: return
        if (a != Intent.ACTION_BOOT_COMPLETED &&
            a != "android.intent.action.QUICKBOOT_POWERON" &&
            a != "android.intent.action.MY_PACKAGE_REPLACED") return

        PharosLog.init(context)
        PharosLog.write(PharosLog.T_LIFE, "BootReceiver CHIAMATO dal sistema (azione=$a)")

        if (a != "android.intent.action.MY_PACKAGE_REPLACED") PharosAvvio.ricevitoreChiamato(context)

        PharosRuntime.avvia(context, if (a == "android.intent.action.MY_PACKAGE_REPLACED") "aggiornamento-app" else "boot")

        RipartenzaJob.pianifica(context)

        val enabled = try {
            context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
                .getBoolean(AutoStartService.PREF_ENABLED, false)
        } catch (e: Exception) {
            PharosLog.write(PharosLog.T_ERR, "BootReceiver: impossibile leggere le impostazioni (${e.javaClass.simpleName})")
            false
        }
        if (!enabled) {
            PharosLog.write(PharosLog.T_LIFE, "BootReceiver: avvio automatico spento, non riaccendo nulla")
            return
        }

        if (PharosAvvio.terminataQuestaAccensione(context)) {
            PharosLog.write(PharosLog.T_LIFE, "BootReceiver: Sentinella fermata dall'utente (Termina) in questa accensione — non la riaccendo")
            return
        }

        if (!PharosLegale.accettato(context)) { PharosLegale.avvioRifiutato(context, "BootReceiver"); return }

        if (!PharosSalute.posizioneConcessa(context)) {
            PharosLog.write(PharosLog.T_LIFE, "BootReceiver: NON avvio la Sentinella — manca il permesso di posizione (lo segnala il controllo di salute)")
            PharosSalute.periodico(context, forza = true)
            return
        }

        try {
            val i = Intent(context, AutoStartService::class.java).apply { action = AutoStartService.ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(i)
            else context.startService(i)

            PharosLog.write(PharosLog.T_LIFE, "BootReceiver: avvio della Sentinella chiesto (conferma al primo battito)")
        } catch (e: Exception) {

            PharosLog.write(PharosLog.T_ERR,
                "BootReceiver: il sistema ha RIFIUTATO l'avvio della Sentinella (${e.javaClass.simpleName})")
            PharosRuntime.errore("boot.avvioSentinella", e)
        }
    }
}
