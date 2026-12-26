package com.pharosapp.pharos.motore30

import kotlin.math.log10

object Scala {

    const val EPS_LAT = 0.01

    fun log10(x: Double, eps: Double): Double =
        if (!x.isFinite() || x < 0.0 || x + eps <= 0.0) Double.NaN else log10(x + eps)
}
