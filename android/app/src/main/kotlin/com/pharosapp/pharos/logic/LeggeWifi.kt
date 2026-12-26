package com.pharosapp.pharos.logic

object LeggeWifi {

    const val PORTATA_MAX_M = 100.0

    const val V_VEICOLO_MS = 5.0

    const val T_MIN_MS: Long = (2.0 * PORTATA_MAX_M / V_VEICOLO_MS * 1000.0).toLong()

    fun testimoniaNonVeicolo(connessoDaMs: Long, mobile: Boolean): Boolean =
        connessoDaMs >= T_MIN_MS && !mobile

    fun reteMobile(metriConnesso: Double): Boolean = metriConnesso > 2.0 * PORTATA_MAX_M
}
