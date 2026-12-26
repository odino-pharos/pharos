package com.pharosapp.pharos

import android.content.Context
import com.pharosapp.pharos.logic.PausaGesto

object PharosPausa {
    private const val PREF = "pharos_pausa_gesto"
    private const val K_FINO = "fino_ms"
    private const val K_ULTIMO_USO = "ultimo_uso_ms"

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun imposta(ctx: Context, finoMs: Long) {

        try { p(ctx).edit().putLong(K_FINO, finoMs).putLong(K_ULTIMO_USO, System.currentTimeMillis()).commit() } catch (_: Throwable) { }
    }

    fun ultimoUsoMs(ctx: Context): Long = try { p(ctx).getLong(K_ULTIMO_USO, 0L) } catch (_: Throwable) { 0L }

    fun finoMs(ctx: Context): Long = try { p(ctx).getLong(K_FINO, 0L) } catch (_: Throwable) { 0L }

    fun attiva(ctx: Context, oraMs: Long = System.currentTimeMillis()): Boolean {
        val fino = finoMs(ctx)
        return when (PausaGesto.stato(oraMs, fino)) {
            PausaGesto.Stato.NESSUNA -> false
            PausaGesto.Stato.IN_CORSO -> true
            PausaGesto.Stato.SCADUTA -> {
                cancella(ctx)
                PharosLog.write(PharosLog.T_LIFE,
                    "PAUSA DEL GESTO FINITA (era fino alle ${PausaGesto.ora(fino)}): l'ascolto automatico e' di nuovo attivo")
                false
            }
        }
    }

    fun annulla(ctx: Context, motivo: String) {
        val fino = finoMs(ctx)
        if (fino <= 0L) return
        cancella(ctx)
        PharosLog.write(PharosLog.T_LIFE, "PAUSA DEL GESTO ANNULLATA ($motivo): era fino alle ${PausaGesto.ora(fino)}")
    }

    private fun cancella(ctx: Context) {
        try { p(ctx).edit().remove(K_FINO).commit() } catch (_: Throwable) { }
    }
}
