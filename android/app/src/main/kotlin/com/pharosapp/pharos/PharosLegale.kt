package com.pharosapp.pharos

import android.content.Context

object PharosLegale {
    const val REV = 2L
    private const val ID_NOTIFICA = 4109

    private const val INTERVALLO_AVVISO_MS = 6 * 3_600_000L

    fun accettato(ctx: Context): Boolean = try {
        ctx.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE).getLong("flutter.legalRev", 0L) >= REV
    } catch (_: Throwable) { false }

    fun avvioRifiutato(ctx: Context, chi: String) {
        val p = ctx.getSharedPreferences("pharos_legale", Context.MODE_PRIVATE)
        val ora = System.currentTimeMillis()
        val ultimo = p.getLong("ultimo_avviso_ms", 0L)

        val build = PharosRuntime.PHAROS_BUILD + "/" + REV
        val stessaBuild = p.getString("ultimo_avviso_build", null) == build
        if (stessaBuild && ultimo in 1..ora && ora - ultimo < INTERVALLO_AVVISO_MS) return
        p.edit().putLong("ultimo_avviso_ms", ora).putString("ultimo_avviso_build", build).apply()
        PharosLog.write(PharosLog.T_LIFE, "$chi: NON avvio la protezione — testo legale (rev. $REV) non ancora accettato")
        PharosAvvisi.mostra(ctx, ID_NOTIFICA,
            PharosLingua.t(ctx, "Φάρος è ferma", "Φάρος is stopped"),

            PharosLingua.t(ctx, "A veicolo fermo, apri Φάρος e leggi le condizioni d'uso aggiornate: finché non le accetti Φάρος non parte.",
                "When the vehicle is stopped, open Φάρος and read the updated terms of use: until you accept them, Φάρος does not start."))
    }

    fun togliAvviso(ctx: Context) {
        PharosAvvisi.togli(ctx, ID_NOTIFICA)
        ctx.getSharedPreferences("pharos_legale", Context.MODE_PRIVATE).edit().remove("ultimo_avviso_ms").apply()
    }
}
