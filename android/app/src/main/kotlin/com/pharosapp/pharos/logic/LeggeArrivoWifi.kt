package com.pharosapp.pharos.logic

object LeggeArrivoWifi {
    fun rifiuto(gpsBuono: Boolean, mediaKmh: Double, vMaxKmh: Double,
                ultimoGpsBuonoMs: Long, ultimoGpsBuonoKmh: Double, inizioGuidaMs: Long,
                camminoVistoMs: Long, sostaDaMs: Long,
                gpsAssente: Boolean = false, gpsPersoDalMs: Long = 0L): String? = when {
        gpsBuono && !(mediaKmh < vMaxKmh) ->
            "GPS ${"%.1f".format(mediaKmh)} km/h, il veicolo si muove"
        !gpsBuono && !(ultimoGpsBuonoMs > inizioGuidaMs && ultimoGpsBuonoKmh < vMaxKmh) ->
            "GPS non buono e nessuna sosta vista prima della perdita del segnale"
        camminoVistoMs > sostaDaMs -> null

        !gpsBuono && gpsAssente && gpsPersoDalMs > 0L && sostaDaMs > inizioGuidaMs && gpsPersoDalMs >= sostaDaMs -> null
        else ->
            "ne' passi a piedi ne' GPS perso dopo la sosta (auto ferma all'aperto: puo' essere un semaforo)"
    }

    fun perche(camminoVistoMs: Long, sostaDaMs: Long): String =
        if (camminoVistoMs > sostaDaMs) "passi a piedi dopo la sosta" else "GPS perso dopo la sosta (dentro un edificio)"
}
