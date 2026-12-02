package co.magicpages.socialweb.data.media

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Where the eye goes in a picture with no faces. Android has no attention model, so this is a cheap
 * stand-in: how sharply the brightness changes at each cell (edges) plus how far its colour is from the
 * picture's average (a subject against a plain background), smoothed. The cells that stand out from the
 * rest give the point.
 *
 * [pixels] are ARGB values, row by row; the picture should be small (the caller shrinks it to a few dozen
 * cells a side). Returns [FocalPoint.Center] when nothing stands out, or what stands out covers nearly the
 * whole picture (more than 85%, as iOS decides it): then the middle is as good as any.
 */
internal fun salientPoint(pixels: IntArray, width: Int, height: Int): FocalPoint {
    if (width < 3 || height < 3 || pixels.size < width * height) return FocalPoint.Center
    val count = width * height
    val luma = FloatArray(count)
    val red = FloatArray(count)
    val green = FloatArray(count)
    val blue = FloatArray(count)
    var sumRed = 0f
    var sumGreen = 0f
    var sumBlue = 0f
    for (i in 0 until count) {
        val pixel = pixels[i]
        val r = (pixel shr 16 and 0xFF).toFloat()
        val g = (pixel shr 8 and 0xFF).toFloat()
        val b = (pixel and 0xFF).toFloat()
        red[i] = r
        green[i] = g
        blue[i] = b
        luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        sumRed += r
        sumGreen += g
        sumBlue += b
    }
    val meanRed = sumRed / count
    val meanGreen = sumGreen / count
    val meanBlue = sumBlue / count

    val energy = FloatArray(count)
    for (y in 0 until height) {
        for (x in 0 until width) {
            val i = y * width + x
            val across = luma[y * width + min(x + 1, width - 1)] - luma[y * width + max(x - 1, 0)]
            val down = luma[min(y + 1, height - 1) * width + x] - luma[max(y - 1, 0) * width + x]
            val edge = (abs(across) + abs(down)) / (2 * 255f)
            val dr = red[i] - meanRed
            val dg = green[i] - meanGreen
            val db = blue[i] - meanBlue
            val distance = sqrt(dr * dr + dg * dg + db * db) / MAX_COLOR_DISTANCE
            energy[i] = edge + COLOR_WEIGHT * distance
        }
    }

    val map = blur(energy, width, height, radius = max(1, max(width, height) / 32))
    var mean = 0f
    var peak = 0f
    for (value in map) {
        mean += value
        peak = max(peak, value)
    }
    mean /= count
    // A flat picture, or one that is evenly busy: no point stands out.
    if (peak - mean < MIN_CONTRAST) return FocalPoint.Center
    var variance = 0f
    for (value in map) variance += (value - mean) * (value - mean)
    val threshold = mean + sqrt(variance / count)

    var weight = 0f
    var sumX = 0f
    var sumY = 0f
    var minX = width
    var maxX = -1
    var minY = height
    var maxY = -1
    for (y in 0 until height) {
        for (x in 0 until width) {
            val above = map[y * width + x] - threshold
            if (above <= 0f) continue
            weight += above
            sumX += above * (x + 0.5f)
            sumY += above * (y + 0.5f)
            minX = min(minX, x)
            maxX = max(maxX, x)
            minY = min(minY, y)
            maxY = max(maxY, y)
        }
    }
    if (weight <= 0f) return FocalPoint.Center
    val covered = (maxX - minX + 1).toFloat() / width * (maxY - minY + 1) / height
    if (covered > MAX_COVERED) return FocalPoint.Center
    return FocalPoint.At((sumX / weight / width).coerceIn(0f, 1f), (sumY / weight / height).coerceIn(0f, 1f))
}

/** Each cell as the average of the cells within [radius] of it, at the edges of those inside the picture. */
private fun blur(source: FloatArray, width: Int, height: Int, radius: Int): FloatArray {
    val out = FloatArray(source.size)
    for (y in 0 until height) {
        for (x in 0 until width) {
            var sum = 0f
            var cells = 0
            for (yy in max(0, y - radius)..min(height - 1, y + radius)) {
                for (xx in max(0, x - radius)..min(width - 1, x + radius)) {
                    sum += source[yy * width + xx]
                    cells++
                }
            }
            out[y * width + x] = sum / cells
        }
    }
    return out
}

/** The distance between black and white in RGB. */
private const val MAX_COLOR_DISTANCE = 441.67f

/** A colour far from the average counts half as much as an edge. */
private const val COLOR_WEIGHT = 0.5f

/** The least the brightest area must stand above the average for the picture to have a subject. */
private const val MIN_CONTRAST = 0.02f

/** More of the picture than this standing out means all of it is as interesting. */
private const val MAX_COVERED = 0.85f
