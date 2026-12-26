package com.pharosapp.pharos.logic

object LeggePassi {

    const val CADENZA_MIN_HZ = 1.0

    const val CADENZA_MAX_HZ = 3.5

    const val PASSI_MIN = 2

    fun testimoniaCammino(passi: Int, durataMs: Long): Boolean {
        if (passi < PASSI_MIN || durataMs <= 0L) return false
        val cadenza = passi * 1000.0 / durataMs
        return cadenza >= CADENZA_MIN_HZ && cadenza <= CADENZA_MAX_HZ
    }
}
