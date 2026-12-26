package com.pharosapp.pharos

import android.content.Context

object PharosLingua {

    fun inglese(ctx: Context): Boolean = try {
        ctx.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            .getString("flutter.language", "it") == "en"
    } catch (_: Throwable) { false }

    fun t(ctx: Context, it: String, en: String): String = if (inglese(ctx)) en else it
}
