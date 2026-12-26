package com.pharosapp.pharos.logic

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PausaGesto {

    const val DURATA_MS = 15 * 60_000L

    enum class Stato { NESSUNA, IN_CORSO, SCADUTA }

    fun stato(oraMs: Long, finoMs: Long): Stato = when {
        finoMs <= 0L -> Stato.NESSUNA
        oraMs >= finoMs -> Stato.SCADUTA
        finoMs - oraMs > DURATA_MS -> Stato.SCADUTA
        else -> Stato.IN_CORSO
    }

    fun ora(ms: Long): String = try {
        SimpleDateFormat("HH:mm", Locale.ITALY).format(Date(ms))
    } catch (_: Throwable) { "?" }
}
