package com.pharosapp.pharos.logic

object TachimetroLogica {
    val FRESCHEZZA_MS get() = com.pharosapp.pharos.DriveService.GPS_LOST_MS
    const val SOGLIA_ZERO_KMH = 5.0

    fun testo(permesso: Boolean, gpsAcceso: Boolean, ultimoFixEtaMs: Long, kmh: Double): String = when {
        !permesso || !gpsAcceso -> "—"
        ultimoFixEtaMs < 0L -> "N/A"
        ultimoFixEtaMs > FRESCHEZZA_MS -> "N/A"
        kmh.isNaN() || kmh < 0.0 -> "N/A"
        kmh < SOGLIA_ZERO_KMH -> "0"
        else -> Math.round(kmh).toString()
    }

    fun media(valori: List<Double>): Double {
        if (valori.isEmpty()) return Double.NaN
        if (valori.size < 5) return valori.average()
        val s = valori.sorted()
        val t = (s.size * 0.25).toInt().coerceAtLeast(1)
        val c = s.subList(t, s.size - t)
        return if (c.isEmpty()) s[s.size / 2] else c.average()
    }
}
