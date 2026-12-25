package io.github.andr3w7911.hitokoma.detection

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Makes a page [size] pixels wide and high, by averaging the pixels that each new one covers, like OpenCV's INTER_AREA.
 * The page is squashed and not padded, because both models expect that.
 *
 * Returns numbers from 0 to 255, one for each pixel if [gray], and otherwise its red, green and blue.
 */
internal fun PagePixels.shrink(size: Int, gray: Boolean): FloatArray {
    val row = FloatArray(if (gray) size else size * 3)
    val shrunk = FloatArray(size * row.size)
    val scaleX = width.toFloat() / size
    val scaleY = height.toFloat() / size
    for (y in 0 until height) {
        shrinkRow(y, scaleX, gray, row)
        var newY = (y / scaleY).toInt()
        while (newY < size && newY * scaleY < y + 1) {
            val weight = covered(y, newY * scaleY, (newY + 1) * scaleY) / scaleY
            if (weight > 0) for (i in row.indices) shrunk[newY * row.size + i] += weight * row[i]
            newY++
        }
    }
    return shrunk
}

private fun PagePixels.shrinkRow(y: Int, scale: Float, gray: Boolean, row: FloatArray) {
    val size = if (gray) row.size else row.size / 3
    for (newX in 0 until size) {
        val from = newX * scale
        val to = (newX + 1) * scale
        var red = 0f
        var green = 0f
        var blue = 0f
        var brightness = 0f
        for (x in from.toInt() until min(width, ceil(to).toInt())) {
            val weight = covered(x, from, to)
            if (weight <= 0) continue
            val color = argb[y * width + x]
            val r = color shr 16 and 255
            val g = color shr 8 and 255
            val b = color and 255
            if (gray) {
                brightness += weight * (0.299f * r + 0.587f * g + 0.114f * b)
            } else {
                red += weight * r
                green += weight * g
                blue += weight * b
            }
        }
        if (gray) {
            row[newX] = brightness / scale
        } else {
            row[newX * 3] = red / scale
            row[newX * 3 + 1] = green / scale
            row[newX * 3 + 2] = blue / scale
        }
    }
}

/** How much of a pixel is between [from] and [to]. */
private fun covered(pixel: Int, from: Float, to: Float) = min(to, pixel + 1f) - max(from, pixel.toFloat())
