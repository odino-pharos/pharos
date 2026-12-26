package com.pharosapp.pharos

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.pharosapp.pharos.logic.PharosTorsione
import java.io.File
import java.util.Locale

object PharosGesti {

    private const val CARTELLA = "gesti"
    private const val NOME = "gesti.txt"
    private const val NOME_VECCHIO = "gesti-1.txt"
    private const val MAX_BYTE = 3L * 1024 * 1024

    private const val CH_PROVA = "pharos_gesto_prova"
    private const val CH_AVVISI = "pharos_avvisi"
    private const val NOTIF_BASE = 5000

    const val ACTION_SI = "com.pharosapp.pharos.GESTO_SI"
    const val ACTION_NO = "com.pharosapp.pharos.GESTO_NO"
    const val ACTION_SCARTATA = "com.pharosapp.pharos.GESTO_SCARTATA"
    const val EXTRA_ID = "id"

    private val LOCK = Any()

    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, CARTELLA).apply { mkdirs() }
    fun fileCorrente(ctx: Context) = File(dir(ctx), NOME)
    fun fileVecchio(ctx: Context) = File(dir(ctx), NOME_VECCHIO)

    private fun f2(x: Double) = String.format(Locale.US, "%.2f", x)

    private fun scrivi(ctx: Context, testo: String) {
        synchronized(LOCK) {
            try {
                val f = fileCorrente(ctx)
                if (f.exists() && f.length() > MAX_BYTE) {
                    val v = fileVecchio(ctx)
                    if (v.exists()) v.delete()
                    f.renameTo(v)
                }
                fileCorrente(ctx).appendText(testo)
            } catch (t: Throwable) {
                PharosLog.write(PharosLog.T_ERR, "GESTO: scrittura del file gesti fallita (${t.javaClass.simpleName})")
            }
        }
    }

    fun registra(ctx: Context, e: PharosTorsione.Episodio, vGpsKmh: Double) {
        val id = System.currentTimeMillis()
        val sb = StringBuilder()
        sb.append("EPISODIO id=$id t=${e.inizioMs} verdetto=${e.verdetto} inv=${e.inversioni} invFin=${e.inversioniInFinestra} ")
        sb.append("durata=${e.durataMs}ms wmax=${f2(e.omegaMax)}rad/s fs=${f2(e.fsHz)}Hz ")
        sb.append("asse=${f2(e.asse[0])},${f2(e.asse[1])},${f2(e.asse[2])} ")
        sb.append("vGps=${if (vGpsKmh.isFinite()) f2(vGpsKmh) + "km/h" else "n/d"} ")
        sb.append("soglie=racc${PharosTorsione.INVERSIONI_RACCOLTA}/ric${PharosTorsione.INVERSIONI_RICONOSCIMENTO}in${PharosTorsione.FINESTRA_RICONOSCIMENTO_MS}ms\n")
        sb.append("G id=$id ")
        for (s in e.giro) sb.append("${s.tMs - e.inizioMs}:${f2(s.x)},${f2(s.y)},${f2(s.z)};")
        sb.append("\nA id=$id ")
        for (s in e.acc) sb.append("${s.tMs - e.inizioMs}:${f2(s.x)},${f2(s.y)},${f2(s.z)};")
        sb.append("\n")
        scrivi(ctx, sb.toString())
        PharosLog.write(PharosLog.T_LIFE,
            "GESTO: ${e.verdetto} · id=$id · inversioni=${e.inversioni} " +
            "(max ${e.inversioniInFinestra} in ${PharosTorsione.FINESTRA_RICONOSCIMENTO_MS / 1000}s) · " +
            "durata=${e.durataMs}ms · |w|max=${f2(e.omegaMax)}rad/s · campionamento=${f2(e.fsHz)}Hz · traccia salvata")

        if (e.verdetto == PharosTorsione.Verdetto.RICONOSCIUTO) terminaProtezione(ctx, id)
    }

    private fun terminaProtezione(ctx: Context, id: Long) {
        if (!DriveService.isRunning) return

        if (!DriveService.vpnActive) {
            PharosLog.write(PharosLog.T_USER,
                "GESTO (id=$id) riconosciuto ma IGNORATO: il blocco dei dati non e' attivo (stato=${DriveService.state})")
            return
        }
        PharosLog.write(PharosLog.T_USER, "GESTO D'EMERGENZA (id=$id): blocco fermato, pausa con ripartenza automatica")
        try {
            ctx.startService(Intent(ctx, DriveService::class.java).apply { action = DriveService.ACTION_STOP_GESTO })
        } catch (t: Throwable) {
            PharosLog.write(PharosLog.T_ERR, "GESTO: chiusura non riuscita (${t.javaClass.simpleName})")
            return
        }
        vibra(ctx)
        avvisoMotorolaUnaVolta(ctx)
    }

    private fun vibra(ctx: Context) {
        try {
            val ef = android.os.VibrationEffect.createOneShot(250L, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
            if (Build.VERSION.SDK_INT >= 31) {
                ctx.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator?.vibrate(ef)
            } else {
                @Suppress("DEPRECATION")
                (ctx.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator)?.vibrate(ef)
            }
        } catch (_: Throwable) { }
    }

    private fun avvisoMotorolaUnaVolta(ctx: Context) {
        if (!Build.MANUFACTURER.equals("motorola", ignoreCase = true)) return
        val p = ctx.getSharedPreferences("pharos_gesto", Context.MODE_PRIVATE)
        if (p.getBoolean("avviso_motorola", false)) return
        p.edit().putBoolean("avviso_motorola", true).apply()
        try {
            PharosAvvisi.canale(ctx)
            val n = NotificationCompat.Builder(ctx, CH_AVVISI)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(PharosLingua.t(ctx, "Gesto d'emergenza di Pharos", "Pharos emergency gesture"))
                .setStyle(NotificationCompat.BigTextStyle().bigText(PharosLingua.t(ctx,
                    "Su questo telefono lo stesso movimento può accendere anche la torcia o la fotocamera " +
                    "(gesti Motorola). Per Pharos è il gesto d'emergenza che mette in pausa il blocco. " +
                    "Se vuoi, puoi disattivare i gesti Motorola da Impostazioni → Gesti.",
                    "On this phone the same movement may also turn on the torch or the camera " +
                    "(Motorola gestures). For Pharos it is the emergency gesture that pauses the block. " +
                    "If you like, you can turn off Motorola gestures in Settings → Gestures.")))
                .setAutoCancel(true)
                .build()
            nm(ctx).notify(NOTIF_BASE - 1, n)
        } catch (_: Throwable) { }
    }

    @Suppress("UNUSED_PARAMETER")
    fun fineTragitto(ctx: Context) { }

    @Suppress("UNUSED_PARAMETER")
    fun nuovaPartenza(ctx: Context) { }

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
}

class GestoRispostaReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val id = i.getLongExtra(PharosGesti.EXTRA_ID, -1L)
        if (id <= 0L) return
        val fine = i.getBooleanExtra("fine", false)
        val quando = if (fine) "fine tragitto" else "in tragitto"

        PharosLog.init(ctx)
        PharosLog.write(PharosLog.T_USER, "GESTO id=$id: risposta a una vecchia domanda ignorata (${i.action}, $quando)")
    }
}
