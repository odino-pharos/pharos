package com.pharosapp.pharos

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PharosPromemoria {
    private const val PREF = "pharos_promemoria"
    private const val CH = "pharos_promemoria"
    private const val ID = 4112
    val VALUTA = longArrayOf(25, 75, 125, 225, 325, 425)
    val SOSTIENI = longArrayOf(50, 100, 150, 275, 375, 475)
    private const val URL_PLAY = "https://play.google.com/store/apps/details?id=com.pharosapp.pharos"
    private const val URL_SOSTIENI = "https://ko-fi.com/pharosapp"

    private fun oggi(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun tragittoSalvato(ctx: Context) {
        try {
            val p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val n = p.getLong("tragitti", 0L) + 1
            val e = p.edit().putLong("tragitti", n)

            if (n in VALUTA) e.putBoolean("attesa_valuta", true)
            if (n in SOSTIENI) e.putBoolean("attesa_sostieni", true)
            e.apply()
            mostraSePuoi(ctx)
        } catch (t: Throwable) { PharosRuntime.errore("promemoria", t) }
    }

    private fun mostraSePuoi(ctx: Context) {
        val p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val valuta = p.getBoolean("attesa_valuta", false); val sostieni = p.getBoolean("attesa_sostieni", false)
        if (!valuta && !sostieni) return
        if (p.getString("ultimo_giorno", "") == oggi()) return
        if (PharosVoce.nonDisturbare(ctx)) {
            PharosLog.write(PharosLog.T_STATE, "PROMEMORIA rimandato: Non disturbare acceso"); return
        }

        val nTr = p.getLong("tragitti", 0L)
        val sogliaV = VALUTA.lastOrNull { it <= nTr } ?: 0L
        val sogliaS = SOSTIENI.lastOrNull { it <= nTr } ?: 0L
        val tipoValuta = valuta && (!sostieni || sogliaV <= sogliaS)
        val url = if (tipoValuta) URL_PLAY else URL_SOSTIENI
        val titolo = if (tipoValuta) PharosLingua.t(ctx, "Ti piace Φάρος?", "Do you like Φάρος?")
                     else PharosLingua.t(ctx, "Φάρος è gratuita, senza pubblicità", "Φάρος is free, with no ads")
        val testo = if (tipoValuta)
            PharosLingua.t(ctx, "Se ti è utile, una valutazione su Google Play aiuta altri guidatori a trovarla.",
                "If it helps you, a rating on Google Play helps other drivers find it.")
        else PharosLingua.t(ctx, "Se ti è utile, un piccolo sostegno aiuta a lasciarla gratuita per tutti.",
                "If it helps you, a small contribution helps keep it free for everyone.")
        val apri = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tocco = PendingIntent.getActivity(ctx, ID, apri, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(CH, PharosLingua.t(ctx, "Φάρος — promemoria", "Φάρος — reminders"), NotificationManager.IMPORTANCE_LOW)
                ch.description = PharosLingua.t(ctx, "Rari inviti a valutare o sostenere Φάρος (silenziosi)",
                    "Rare invitations to rate or support Φάρος (silent)")
                ch.setSound(null, null); ch.enableVibration(false); ch.setShowBadge(false)
                ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
            }

            val nm = ctx.getSystemService(NotificationManager::class.java)
            val spento = !nm.areNotificationsEnabled() || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                nm.getNotificationChannel(CH)?.importance == NotificationManager.IMPORTANCE_NONE)
            if (spento) return

            val apriCondividi = Intent(ctx, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_APRI_CONDIVIDI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val condividi = PendingIntent.getActivity(ctx, ID + 1, apriCondividi, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, CH)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(titolo).setContentText(testo)
                .setStyle(NotificationCompat.BigTextStyle().bigText(testo))
                .setContentIntent(tocco).setAutoCancel(true)
                .addAction(0, PharosLingua.t(ctx, "Condividi", "Share"), condividi)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            ctx.getSystemService(NotificationManager::class.java).notify(ID, n)
            p.edit().putBoolean(if (tipoValuta) "attesa_valuta" else "attesa_sostieni", false)
                .putString("ultimo_giorno", oggi()).apply()
            PharosLog.write(PharosLog.T_STATE, "PROMEMORIA mostrato: ${if (tipoValuta) "valuta" else "sostieni"} (tragitto n. ${p.getLong("tragitti", 0L)})")
        } catch (t: Throwable) {

            PharosLog.write(PharosLog.T_STATE, "PROMEMORIA non mostrato (${t.javaClass.simpleName})")
        }
    }
}
