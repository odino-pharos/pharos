package com.pharosapp.pharos.logic

object PharosDriveLogic {

    enum class Stato { IDLE, DRIVING, SLOWING, READY }

    data class Contesto(
        val stato: Stato,
        val avgSpeedKmh: Double,
        val thresholdKmh: Double,
        val unlockMs: Long,
        val now: Long,
        val aboveThreshMs: Long,
        val idleAnchorMs: Long,
        val distanzaAncoraM: Float,
        val zeroSinceMs: Long,

        val qualita: PharosMotionLogic.Qualita,

        val sensoriDiconoFermo: Boolean = false,

        val sensoriMovimentoDaMs: Long = -1L,

        val quieteAssoluta: Boolean = false,

        val motoreVeicoloDaMs: Long = -1L,

        val ultimoSpostamentoRealeMs: Long = -1L
    )

    data class Esito(
        val stato: Stato,
        val aboveThreshMs: Long,
        val idleAnchorMs: Long,
        val zeroSinceMs: Long,

        val piazzaAncora: Boolean = false,

        val iniziaConferma: Boolean = false,

        val entraInDriving: Boolean = false,

        val entraInReady: Boolean = false,

        val congelaConferma: Boolean = false,

        val azzeraConferma: Boolean = false,

        val congelaGuida: Boolean = false,

        val riprendeConferma: Boolean = false,

        val partitoDaiSensori: Boolean = false,

        val arrivoRapido: Boolean = false,

        val contoNonAzzerato: Boolean = false
    )

    const val CONFERMA_MS = 15_000L
    const val CONFERMA_DIST_M = 150f
    const val ANCORA_RINNOVO_MS = 90_000L
    const val SLOWING_KMH = 5.0

    fun tick(c: Contesto): Esito = when (c.stato) {
        Stato.IDLE    -> idle(c)
        Stato.DRIVING -> driving(c)
        Stato.SLOWING -> slowing(c)
        Stato.READY   -> ready(c)
    }

    private fun idle(c: Contesto): Esito {
        if (c.avgSpeedKmh > c.thresholdKmh) {
            val primaVolta = c.aboveThreshMs == 0L
            val aboveMs  = if (primaVolta) c.now else c.aboveThreshMs
            val ancoraMs = if (primaVolta) c.now else c.idleAnchorMs

            val rinnova = !primaVolta && (c.now - ancoraMs > ANCORA_RINNOVO_MS)
            val piazza  = primaVolta || rinnova
            val ancoraMsFinale = if (rinnova) c.now else ancoraMs

            val distanza = if (piazza) 0f else c.distanzaAncoraM
            val confermato = (c.now - aboveMs >= CONFERMA_MS) && (distanza >= CONFERMA_DIST_M)
            return if (confermato) {
                Esito(Stato.DRIVING, aboveThreshMs = c.now, idleAnchorMs = ancoraMsFinale,
                    zeroSinceMs = 0L, entraInDriving = true)
            } else {
                Esito(Stato.IDLE, aboveThreshMs = aboveMs, idleAnchorMs = ancoraMsFinale,
                    zeroSinceMs = c.zeroSinceMs, piazzaAncora = piazza,
                    iniziaConferma = primaVolta, riprendeConferma = !primaVolta)
            }
        }

        return when (PharosMotionLogic.azioneSulConto(c.qualita, false)) {
            PharosMotionLogic.AzioneConto.CONGELA ->
                Esito(Stato.IDLE, aboveThreshMs = c.aboveThreshMs, idleAnchorMs = c.idleAnchorMs,
                    zeroSinceMs = c.zeroSinceMs, congelaConferma = c.aboveThreshMs > 0L)
            else ->
                Esito(Stato.IDLE, aboveThreshMs = 0L, idleAnchorMs = c.idleAnchorMs,
                    zeroSinceMs = c.zeroSinceMs, azzeraConferma = c.aboveThreshMs > 0L)
        }
    }

    private fun driving(c: Contesto): Esito = when {

        c.avgSpeedKmh >= c.thresholdKmh ->
            if (mossoDopoIlConto(c)) Esito(Stato.DRIVING, aboveThreshMs = c.now, idleAnchorMs = c.idleAnchorMs, zeroSinceMs = 0L)
            else Esito(Stato.DRIVING, aboveThreshMs = c.now, idleAnchorMs = c.idleAnchorMs, zeroSinceMs = c.zeroSinceMs,
                contoNonAzzerato = true)

        c.avgSpeedKmh < SLOWING_KMH -> {

            val congela = PharosMotionLogic.azioneSulConto(c.qualita, false) ==
                          PharosMotionLogic.AzioneConto.CONGELA
            if (congela && !c.sensoriDiconoFermo)
                Esito(Stato.DRIVING, aboveThreshMs = c.aboveThreshMs, idleAnchorMs = c.idleAnchorMs,
                    zeroSinceMs = c.zeroSinceMs, congelaGuida = true)
            else
                Esito(Stato.SLOWING, aboveThreshMs = c.aboveThreshMs, idleAnchorMs = c.idleAnchorMs,
                    zeroSinceMs = if (c.zeroSinceMs == 0L) c.now else c.zeroSinceMs)
        }

        else ->
            Esito(Stato.DRIVING, aboveThreshMs = c.aboveThreshMs, idleAnchorMs = c.idleAnchorMs,
                zeroSinceMs = c.zeroSinceMs)
    }

    private fun mossoDopoIlConto(c: Contesto): Boolean =
        c.zeroSinceMs == 0L || c.ultimoSpostamentoRealeMs < 0L || c.ultimoSpostamentoRealeMs >= c.zeroSinceMs

    private fun slowing(c: Contesto): Esito {
        val e = slowingBase(c)

        return if (c.zeroSinceMs != 0L && c.avgSpeedKmh >= SLOWING_KMH && c.avgSpeedKmh < c.thresholdKmh &&
                   !mossoDopoIlConto(c) && e.zeroSinceMs == c.zeroSinceMs) e.copy(contoNonAzzerato = true) else e
    }

    private fun slowingBase(c: Contesto): Esito = when {

        c.avgSpeedKmh >= c.thresholdKmh ->
            if (mossoDopoIlConto(c)) Esito(Stato.DRIVING, aboveThreshMs = c.now, idleAnchorMs = c.idleAnchorMs, zeroSinceMs = 0L)
            else Esito(Stato.DRIVING, aboveThreshMs = c.now, idleAnchorMs = c.idleAnchorMs, zeroSinceMs = c.zeroSinceMs,
                contoNonAzzerato = true)

        c.motoreVeicoloDaMs >= CONFERMA_MS ->
            Esito(Stato.DRIVING, aboveThreshMs = c.now, idleAnchorMs = c.idleAnchorMs,
                zeroSinceMs = 0L, partitoDaiSensori = true)
        c.avgSpeedKmh >= SLOWING_KMH && mossoDopoIlConto(c) ->

            Esito(Stato.SLOWING, aboveThreshMs = c.aboveThreshMs, idleAnchorMs = c.idleAnchorMs, zeroSinceMs = 0L)
        else -> {

            val zero = if (c.zeroSinceMs == 0L) c.now else c.zeroSinceMs

            if (c.quieteAssoluta)
                Esito(Stato.READY, aboveThreshMs = c.aboveThreshMs, idleAnchorMs = c.idleAnchorMs,
                    zeroSinceMs = zero, entraInReady = true, arrivoRapido = true)
            else if (c.now - zero >= c.unlockMs)
                Esito(Stato.READY, aboveThreshMs = c.aboveThreshMs, idleAnchorMs = c.idleAnchorMs,
                    zeroSinceMs = zero, entraInReady = true)
            else
                Esito(Stato.SLOWING, aboveThreshMs = c.aboveThreshMs, idleAnchorMs = c.idleAnchorMs,
                    zeroSinceMs = zero)
        }
    }

    private fun ready(c: Contesto): Esito =

        if (c.avgSpeedKmh >= c.thresholdKmh) {
            if (mossoDopoIlConto(c)) Esito(Stato.DRIVING, aboveThreshMs = c.now, idleAnchorMs = c.idleAnchorMs, zeroSinceMs = 0L)
            else Esito(Stato.DRIVING, aboveThreshMs = c.now, idleAnchorMs = c.idleAnchorMs, zeroSinceMs = c.zeroSinceMs,
                contoNonAzzerato = true)
        }

        else if (c.motoreVeicoloDaMs >= CONFERMA_MS)
            Esito(Stato.DRIVING, aboveThreshMs = c.now, idleAnchorMs = c.idleAnchorMs,
                zeroSinceMs = 0L, partitoDaiSensori = true)
        else
            Esito(Stato.READY, aboveThreshMs = c.aboveThreshMs, idleAnchorMs = c.idleAnchorMs,
                zeroSinceMs = c.zeroSinceMs)
}
