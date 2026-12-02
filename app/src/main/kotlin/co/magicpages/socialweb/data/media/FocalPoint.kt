package co.magicpages.socialweb.data.media

/**
 * Where an image cropped to fill a frame is centered (Settings, Experimental, Smart image cropping): on its
 * faces, otherwise on what draws the eye, otherwise on its middle, as without the setting.
 */
sealed interface FocalPoint {
    /** Nothing stands out: the image's middle. */
    data object Center : FocalPoint

    /** A point in the image, each coordinate from 0 to 1, from the top left. */
    data class At(val x: Float, val y: Float) : FocalPoint
}

/** A rectangle in an image, each side from 0 to 1, from the top left. */
data class FocalBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val area: Float get() = (right - left).coerceAtLeast(0f) * (bottom - top).coerceAtLeast(0f)

    operator fun plus(other: FocalBox) = FocalBox(
        minOf(left, other.left),
        minOf(top, other.top),
        maxOf(right, other.right),
        maxOf(bottom, other.bottom),
    )
}

/** A face the detector found, with how sure it is (0 to 1). */
data class DetectedFace(val box: FocalBox, val confidence: Float)

/** The middle of [boxes] together, kept inside the image. */
internal fun pointOf(boxes: List<FocalBox>): FocalPoint {
    val union = boxes.reduceOrNull { all, box -> all + box } ?: return FocalPoint.Center
    return FocalPoint.At(((union.left + union.right) / 2).coerceIn(0f, 1f), ((union.top + union.bottom) / 2).coerceIn(0f, 1f))
}

/** Faces smaller than this share of the largest one are left out: a face in the background mustn't pull the crop off the person in front. */
private const val MAIN_FACE_SHARE = 0.25f

/** The platform's detector reports false faces at low confidence; this keeps the ones that are plausible. */
internal const val MIN_FACE_CONFIDENCE = 0.5f

/** The middle of the main faces, or null when there are none. */
internal fun focusOnFaces(faces: List<DetectedFace>): FocalPoint? {
    val boxes = faces.filter { it.confidence >= MIN_FACE_CONFIDENCE }.map { it.box }
    val largest = boxes.maxOfOrNull { it.area }?.takeIf { it > 0f } ?: return null
    return pointOf(boxes.filter { it.area >= largest * MAIN_FACE_SHARE })
}

/**
 * Focal points by image address, oldest first, kept to [limit]: past it the oldest quarter goes. Not
 * thread-safe; [FocalPoints] guards it.
 */
internal class FocalPointStore(private val limit: Int = DEFAULT_LIMIT) {
    private val points = LinkedHashMap<String, FocalPoint>()

    operator fun get(url: String): FocalPoint? = points[url]

    operator fun set(url: String, point: FocalPoint) {
        // An address already kept keeps its place in the order.
        points[url] = point
        if (points.size > limit) {
            val drop = points.keys.take(limit / 4)
            drop.forEach(points::remove)
        }
    }

    val size: Int get() = points.size

    fun clear() = points.clear()

    /** One address per line: a tab, then x, a tab and y; just the address for the middle. */
    fun encode(): String = buildString {
        for ((url, point) in points) {
            append(url)
            if (point is FocalPoint.At) append('\t').append(point.x).append('\t').append(point.y)
            append('\n')
        }
    }

    companion object {
        const val DEFAULT_LIMIT = 4000

        /** What [encode] wrote; lines that don't read are skipped. */
        fun decode(text: String, limit: Int = DEFAULT_LIMIT): FocalPointStore {
            val store = FocalPointStore(limit)
            for (line in text.lineSequence()) {
                val fields = line.split('\t')
                val url = fields[0].ifEmpty { continue }
                if (fields.size == 3) {
                    val x = fields[1].toFloatOrNull()
                    val y = fields[2].toFloatOrNull()
                    if (x != null && y != null) store[url] = FocalPoint.At(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
                } else if (fields.size == 1) {
                    store[url] = FocalPoint.Center
                }
            }
            return store
        }
    }
}
