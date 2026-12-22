package dev.neki

import kotlin.math.*

internal fun rgbChannel(color: Int, channel: Int) =
    (color ushr ((2 - channel) * 8)) and 255

internal fun withChannel(color: Int, channel: Int, value: Int): Int {
    val shift = (2 - channel) * 8
    return (color and (255 shl shift).inv()) or (value.coerceIn(0,255) shl shift)
}

// Project the rectangle onto the gradient axis so neither end is clipped.
internal fun gradientVector(width: Float, height: Float, degrees: Int): Pair<Float,Float> {
    val radians = Math.toRadians(degrees.toDouble())
    val x = cos(radians).toFloat()
    val y = sin(radians).toFloat()
    val half = (abs(x) * width + abs(y) * height) * .5f
    return x * half to y * half
}
