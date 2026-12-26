package com.pharosapp.pharos

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

class SvegliaReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent?.action != AutoStartService.ACTION_SVEGLIA) return
        if (!AutoStartService.running) return
        try {

            val w = context.applicationContext.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pharos:sveglia")?.apply { setReferenceCounted(false) }
            w?.acquire(10_000L)
            synchronized(SvegliaReceiver::class.java) { veglia = w }
            context.startService(Intent(context, AutoStartService::class.java).setAction(AutoStartService.ACTION_SVEGLIA))
        } catch (t: Throwable) {
            PharosLog.init(context)
            PharosLog.write(PharosLog.T_ERR, "sveglia della Sentinella: non riesco a passarla al servizio (${t.javaClass.simpleName})")
            rilascia()
        }
    }

    companion object {
        private var veglia: PowerManager.WakeLock? = null

        fun rilascia() {
            val w = synchronized(SvegliaReceiver::class.java) { val x = veglia; veglia = null; x }
            try { if (w?.isHeld == true) w.release() } catch (_: Throwable) { }
        }
    }
}
