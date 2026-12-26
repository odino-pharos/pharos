package com.pharosapp.pharos

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class NotificaToltaReceiver : BroadcastReceiver() {
    companion object {
        const val SENTINELLA = "sentinella"
        const val GUARDIANO = "guardiano"
        private const val ACTION = "com.pharosapp.pharos.NOTIFICA_TOLTA"
        private const val EXTRA_CHI = "chi"

        fun intento(ctx: Context, chi: String): PendingIntent {
            val i = Intent(ctx, NotificaToltaReceiver::class.java).setAction(ACTION).putExtra(EXTRA_CHI, chi)
            return PendingIntent.getBroadcast(ctx, if (chi == SENTINELLA) 12 else 13, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent?.action != ACTION) return
        val chi = intent.getStringExtra(EXTRA_CHI) ?: return
        try {
            when (chi) {
                SENTINELLA -> if (AutoStartService.running)
                    context.startService(Intent(context, AutoStartService::class.java).setAction(AutoStartService.ACTION_NOTIFICA_TOLTA))
                GUARDIANO -> if (DriveService.isRunning)
                    context.startService(Intent(context, DriveService::class.java).setAction(DriveService.ACTION_NOTIFICA_TOLTA))
            }
        } catch (t: Throwable) {

            PharosLog.init(context)
            PharosLog.write(PharosLog.T_ERR, "notifica $chi tolta: non riesco a rimetterla (${t.javaClass.simpleName})")
        }
    }
}
