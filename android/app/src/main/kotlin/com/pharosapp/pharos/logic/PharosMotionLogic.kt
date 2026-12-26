package com.pharosapp.pharos.logic

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

object PharosMotionLogic {

    const val PASSO_MINIMO_M = 25.0

    fun passoMassimoPlausibileM(velocitaMs: Double, intervalloS: Double, margine: Double): Double =
        max(PASSO_MINIMO_M, velocitaMs * intervalloS * margine)

    fun saltoImplausibile(passoM: Double, velocitaMs: Double, intervalloS: Double, margine: Double): Boolean =
        passoM > passoMassimoPlausibileM(velocitaMs, intervalloS, margine)

    fun fixUtilizzabile(haPrecisione: Boolean, precisioneM: Float, massimoM: Float): Boolean =
        !haPrecisione || precisioneM <= massimoM

    fun accordoGpsAccelerometro(
        velocitaPrecedenteKmh: Double,
        velocitaAttualeKmh: Double,
        intervalloS: Double,
        accelerazioneLongitudinaleMs2: Double
    ): Double {
        if (intervalloS <= 0.0) return -1.0

        val daGps = (velocitaAttualeKmh - velocitaPrecedenteKmh) / 3.6 / intervalloS
        val daSensore = accelerazioneLongitudinaleMs2
        val piuGrande = max(abs(daGps), abs(daSensore))

        if (piuGrande < 0.15) return 1.0

        if (daGps * daSensore < 0.0) return 0.0
        return (1.0 - abs(daGps - daSensore) / piuGrande).coerceIn(0.0, 1.0)
    }

    fun moduloRotazione(ox: Float, oy: Float, oz: Float): Float =
        sqrt(ox * ox + oy * oy + oz * oz)

    fun mediaInseguente(valorePrecedente: Float, valoreNuovo: Float, dtS: Double, costanteTempoS: Double): Float {
        if (dtS <= 0.0 || costanteTempoS <= 0.0) return valoreNuovo
        val k = Math.exp(-dtS / costanteTempoS).toFloat()
        return k * valorePrecedente + (1 - k) * valoreNuovo
    }

    enum class Qualita {

        BUONO,

        INCERTO,

        ASSENTE
    }

    fun qualitaSegnale(
        providerAcceso: Boolean,
        msDaUltimoFix: Long,
        precisioneM: Float,
        precisioneMassimaM: Float,
        limiteAssenzaMs: Long
    ): Qualita = when {
        !providerAcceso                    -> Qualita.ASSENTE
        msDaUltimoFix < 0L                 -> Qualita.ASSENTE
        msDaUltimoFix > limiteAssenzaMs    -> Qualita.ASSENTE
        precisioneM < 0f                   -> Qualita.INCERTO
        precisioneM > precisioneMassimaM   -> Qualita.INCERTO
        else                               -> Qualita.BUONO
    }

    enum class AzioneConto {

        PROSEGUI,

        CONGELA,

        AZZERA
    }

    fun azioneSulConto(qualita: Qualita, sopraSoglia: Boolean): AzioneConto = when (qualita) {
        Qualita.ASSENTE, Qualita.INCERTO -> AzioneConto.CONGELA
        Qualita.BUONO -> if (sopraSoglia) AzioneConto.PROSEGUI else AzioneConto.AZZERA
    }

    fun sostaCredibile(qualita: Qualita, velocitaMediaKmh: Double, sogliaFermoKmh: Double): Boolean =
        qualita == Qualita.BUONO && velocitaMediaKmh < sogliaFermoKmh
}
