package com.pharosapp.pharos.logic

object PharosGesto {

    data class CampioneGrezzo(val tMs: Long, val ax: Double, val ay: Double, val az: Double, val omegaTot: Double)

    const val AMPIEZZA_MIN_MS2 = 20.0

    const val AMPIEZZA_MAX_MS2 = 150.0

    const val CONTEGGIO_MINIMO = 4

    const val FINESTRA_MS = 4_000L

    const val FINESTRA_RESET_MS = 1_500L

    const val OMEGA_MIN_RAD_S = 1.0

    fun riconosciuto(campioni: List<CampioneGrezzo>): Boolean {
        if (campioni.isEmpty()) return false
        var conteggio = 0
        var tPrimoPicco: Long? = null
        var tUltimoPicco: Long? = null
        var sopraPicco = false

        for (c in campioni) {
            val mag = kotlin.math.sqrt(c.ax * c.ax + c.ay * c.ay + c.az * c.az)
            if (mag > AMPIEZZA_MAX_MS2) return false
            if (mag < AMPIEZZA_MIN_MS2) { sopraPicco = false; continue }
            if (sopraPicco) continue
            sopraPicco = true
            if (c.omegaTot < OMEGA_MIN_RAD_S) continue

            if (tUltimoPicco != null && c.tMs - tUltimoPicco > FINESTRA_RESET_MS) {

                conteggio = 0; tPrimoPicco = null
            }
            conteggio++
            if (tPrimoPicco == null) tPrimoPicco = c.tMs
            tUltimoPicco = c.tMs
        }

        if (conteggio < CONTEGGIO_MINIMO) return false
        val prima = tPrimoPicco ?: return false
        val ultima = tUltimoPicco ?: return false
        return (ultima - prima) <= FINESTRA_MS
    }

    data class Descrizione(val picchi: Int, val durataMs: Long, val magMax: Double, val campioni: Int, val scartatiLineari: Int)

    fun descrivi(campioni: List<CampioneGrezzo>): Descrizione {
        var conteggio = 0
        var tPrimoPicco: Long? = null
        var tUltimoPicco: Long? = null
        var sopraPicco = false
        var magMax = 0.0
        var lineari = 0
        for (c in campioni) {
            val mag = kotlin.math.sqrt(c.ax * c.ax + c.ay * c.ay + c.az * c.az)
            if (mag > magMax) magMax = mag
            if (mag < AMPIEZZA_MIN_MS2) { sopraPicco = false; continue }
            if (sopraPicco) continue
            sopraPicco = true
            if (c.omegaTot < OMEGA_MIN_RAD_S) { lineari++; continue }
            if (tUltimoPicco != null && c.tMs - tUltimoPicco > FINESTRA_RESET_MS) { conteggio = 0; tPrimoPicco = null }
            conteggio++
            if (tPrimoPicco == null) tPrimoPicco = c.tMs
            tUltimoPicco = c.tMs
        }
        val durata = if (tPrimoPicco != null && tUltimoPicco != null) tUltimoPicco - tPrimoPicco else 0L
        return Descrizione(conteggio, durata, magMax, campioni.size, lineari)
    }

    class Osservatore {
        private val buffer = ArrayDeque<CampioneGrezzo>()
        private var ultimoMs = Long.MIN_VALUE / 2
        fun campione(c: CampioneGrezzo): Descrizione? {
            buffer.addLast(c)
            while (buffer.isNotEmpty() && c.tMs - buffer.first().tMs > FINESTRA_MS + 2000L) buffer.removeFirst()
            if (c.tMs - ultimoMs <= 10_000L) return null
            val lista = buffer.toList()
            if (!riconosciuto(lista)) return null
            ultimoMs = c.tMs
            return descrivi(lista)
        }
        fun svuota() { buffer.clear() }
    }
}
