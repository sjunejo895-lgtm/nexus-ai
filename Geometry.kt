package com.nexus.coach.analysis

import kotlin.math.sqrt

/**
 * Length of a 2-D vector in Float. kotlin.math.hypot only accepts Double, so the app uses this
 * everywhere it works with pixels or grid cells.
 */
fun hyp(x: Float, y: Float): Float = sqrt(x * x + y * y)
