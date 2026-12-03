package co.magicpages.socialweb.data.media

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/**
 * Takes the metadata out of a picture before it's uploaded, without encoding it again: location, camera,
 * dates and text are dropped, and the pixels stay byte for byte. Only the orientation survives, since the
 * service turns the picture by it. The service strips metadata too when it re-encodes an upload, but it
 * keeps the original file whenever that fails, so this doesn't rely on it. Matches iOS's `ImagePreparer`.
 */
object ImageMetadata {
    /**
     * [bytes] of type [mimeType] without their metadata, or null when that can't be done here: a HEIC or
     * HEIF (there's no way to rewrite one without decoding it), a file that doesn't parse, or a type this
     * doesn't know. The caller then encodes the picture again, which leaves the metadata behind as well.
     */
    fun stripped(bytes: ByteArray, mimeType: String): ByteArray? = when (mimeType) {
        "image/jpeg" -> strippedJpeg(bytes)
        "image/png" -> strippedPng(bytes)
        "image/webp" -> strippedWebp(bytes)
        // Phones and GIF sites don't write location or camera details into GIFs, and re-encoding one would
        // stop it moving, so a GIF goes as it is.
        "image/gif" -> bytes
        else -> null
    }

    /**
     * Keeps the image itself (frame, tables, scans) plus JFIF, the ICC colour profile and Adobe's colour
     * transform. Drops every other APPn and comment: EXIF and XMP (APP1), IPTC (APP13), camera makers' own
     * segments and the multi-picture index (APP2 "MPF"). Everything after the end of the first image goes
     * too: Ultra HDR gain maps and Samsung's trailer, which carry their own metadata.
     */
    fun strippedJpeg(bytes: ByteArray): ByteArray? {
        if (bytes.size < 4 || bytes.u8(0) != 0xFF || bytes.u8(1) != MARKER_SOI) return null
        val out = ByteArrayOutputStream(bytes.size)
        out.write(0xFF)
        out.write(MARKER_SOI)
        var orientation = 1
        val kept = ByteArrayOutputStream(bytes.size)
        var i = 2
        while (true) {
            // Markers may be padded with any number of 0xFF fill bytes.
            if (i >= bytes.size || bytes.u8(i) != 0xFF) return null
            while (i < bytes.size && bytes.u8(i) == 0xFF) i++
            if (i >= bytes.size) return null
            val marker = bytes.u8(i++)
            when {
                marker == MARKER_EOI -> {
                    kept.write(0xFF)
                    kept.write(MARKER_EOI)
                    break
                }
                marker in MARKER_RST0..MARKER_RST7 || marker == MARKER_TEM -> {
                    kept.write(0xFF)
                    kept.write(marker)
                }
                else -> {
                    if (i + 2 > bytes.size) return null
                    val length = (bytes.u8(i) shl 8) or bytes.u8(i + 1)
                    if (length < 2 || i + length > bytes.size) return null
                    val segment = bytes.copyOfRange(i - 2, i + length)
                    val payloadStart = i + 2
                    i += length
                    if (marker == MARKER_APP1 && bytes.startsWith(EXIF_HEADER, payloadStart)) {
                        exifOrientation(bytes, payloadStart + EXIF_HEADER.size, i)?.let { orientation = it }
                    }
                    if (keepsJpegSegment(marker, bytes, payloadStart)) kept.write(segment)
                    if (marker == MARKER_SOS) {
                        // Entropy-coded data runs to the next marker that isn't a stuffed 0xFF00 or a restart.
                        val end = scanEnd(bytes, i) ?: return null
                        kept.write(bytes, i, end - i)
                        i = end
                    }
                }
            }
        }
        if (orientation != 1) {
            val tiff = orientationTiff(orientation)
            val length = 2 + EXIF_HEADER.size + tiff.size
            out.write(0xFF)
            out.write(MARKER_APP1)
            out.write(length shr 8)
            out.write(length and 0xFF)
            out.write(EXIF_HEADER)
            out.write(tiff)
        }
        kept.writeTo(out)
        return out.toByteArray()
    }

    /**
     * Drops the chunks that carry metadata (EXIF, text and XMP, modification time) and anything after the
     * end; every other chunk, the image data and colour chunks among them, is copied as it was. An EXIF
     * orientation that isn't the default stays, in an EXIF chunk of its own where the old one was.
     */
    fun strippedPng(bytes: ByteArray): ByteArray? {
        if (!bytes.startsWith(PNG_SIGNATURE, 0)) return null
        val out = ByteArrayOutputStream(bytes.size)
        out.write(PNG_SIGNATURE)
        var i = PNG_SIGNATURE.size
        while (true) {
            if (i + 12 > bytes.size) return null
            val length = bytes.int32BE(i)
            if (length < 0 || i + 12L + length > bytes.size) return null
            val type = String(bytes, i + 4, 4, Charsets.ISO_8859_1)
            val end = i + 12 + length
            if (type == "eXIf") {
                val orientation = exifOrientation(bytes, i + 8, i + 8 + length) ?: 1
                if (orientation != 1) out.write(pngChunk(PNG_EXIF_CHUNK, orientationTiff(orientation)))
            } else if (type !in PNG_METADATA_CHUNKS) {
                out.write(bytes, i, end - i)
            }
            i = end
            if (type == "IEND") break
        }
        return out.toByteArray()
    }

    private fun pngChunk(type: ByteArray, data: ByteArray): ByteArray {
        val crc = CRC32().apply {
            update(type)
            update(data)
        }.value.toInt()
        return ByteArrayOutputStream(12 + data.size).apply {
            writeInt32BE(data.size)
            write(type)
            write(data)
            writeInt32BE(crc)
        }.toByteArray()
    }

    /**
     * Drops the EXIF and XMP chunks and clears their flags in the extended header, keeping the orientation
     * in an EXIF chunk of its own when it isn't the default. An animated WebP keeps moving.
     */
    fun strippedWebp(bytes: ByteArray): ByteArray? {
        if (bytes.size < 12 || !bytes.startsWith(RIFF, 0) || !bytes.startsWith(WEBP, 8)) return null
        val riffEnd = 8L + bytes.int32LE(4).toLong().and(0xFFFFFFFFL)
        if (riffEnd > bytes.size) return null
        val chunks = ByteArrayOutputStream(bytes.size)
        var orientation = 1
        var extendedHeaderAt = -1
        var i = 12
        while (i < riffEnd) {
            if (i + 8 > riffEnd) return null
            val fourCc = String(bytes, i, 4, Charsets.ISO_8859_1)
            val size = bytes.int32LE(i + 4).toLong().and(0xFFFFFFFFL)
            // Chunks are padded to an even length.
            val end = i + 8 + size + (size and 1)
            if (end > riffEnd) return null
            when (fourCc) {
                "EXIF" -> {
                    // Some writers keep JPEG's "Exif\0\0" in front of the TIFF data; the specification doesn't.
                    val start = if (bytes.startsWith(EXIF_HEADER, i + 8)) i + 8 + EXIF_HEADER.size else i + 8
                    exifOrientation(bytes, start, (i + 8 + size).toInt())?.let { orientation = it }
                }
                "XMP " -> Unit
                else -> {
                    if (fourCc == "VP8X") extendedHeaderAt = chunks.size() + 8
                    chunks.write(bytes, i, (end - i).toInt())
                }
            }
            i = end.toInt()
        }
        val body = chunks.toByteArray()
        if (extendedHeaderAt >= 0 && extendedHeaderAt < body.size) {
            val flags = body[extendedHeaderAt].toInt() and (WEBP_FLAG_EXIF or WEBP_FLAG_XMP).inv()
            body[extendedHeaderAt] = (if (orientation != 1) flags or WEBP_FLAG_EXIF else flags).toByte()
        }
        val exif = if (orientation != 1 && extendedHeaderAt >= 0) {
            val tiff = orientationTiff(orientation)
            ByteArrayOutputStream().apply {
                write(EXIF_CHUNK)
                writeInt32LE(tiff.size)
                write(tiff)
                if (tiff.size % 2 == 1) write(0)
            }.toByteArray()
        } else {
            ByteArray(0)
        }
        return ByteArrayOutputStream(12 + body.size + exif.size).apply {
            write(RIFF)
            writeInt32LE(4 + body.size + exif.size)
            write(WEBP)
            write(body)
            write(exif)
        }.toByteArray()
    }

    private fun keepsJpegSegment(marker: Int, bytes: ByteArray, payloadStart: Int): Boolean = when (marker) {
        MARKER_APP0, MARKER_APP14 -> true
        MARKER_APP2 -> bytes.startsWith(ICC_HEADER, payloadStart)
        MARKER_COM -> false
        in MARKER_APP0..MARKER_APP15 -> false
        else -> true
    }

    /** Where the entropy-coded data that starts at [from] ends: the 0xFF of the next real marker. */
    private fun scanEnd(bytes: ByteArray, from: Int): Int? {
        var i = from
        while (i + 1 < bytes.size) {
            if (bytes.u8(i) == 0xFF) {
                val next = bytes.u8(i + 1)
                if (next != 0x00 && next != 0xFF && next !in MARKER_RST0..MARKER_RST7) return i
            }
            i++
        }
        return null
    }

    /** The orientation in the TIFF data of an EXIF block between [start] and [end], if it has a valid one. */
    private fun exifOrientation(bytes: ByteArray, start: Int, end: Int): Int? {
        if (start + 8 > end) return null
        val bigEndian = when {
            bytes.u8(start) == 'M'.code && bytes.u8(start + 1) == 'M'.code -> true
            bytes.u8(start) == 'I'.code && bytes.u8(start + 1) == 'I'.code -> false
            else -> return null
        }
        fun u16(at: Int) = if (bigEndian) (bytes.u8(at) shl 8) or bytes.u8(at + 1) else bytes.u8(at) or (bytes.u8(at + 1) shl 8)
        fun u32(at: Int) = if (bigEndian) bytes.int32BE(at) else bytes.int32LE(at)
        val ifd = start + u32(start + 4)
        if (ifd < start || ifd + 2 > end) return null
        val count = u16(ifd)
        for (entry in 0 until count) {
            val at = ifd + 2 + entry * 12
            if (at + 12 > end) return null
            if (u16(at) == TAG_ORIENTATION && u16(at + 2) == TYPE_SHORT) {
                return u16(at + 8).takeIf { it in 1..8 }
            }
        }
        return null
    }

    /** TIFF data with one entry, the orientation, in big-endian byte order. */
    private fun orientationTiff(orientation: Int): ByteArray = byteArrayOf(
        'M'.code.toByte(), 'M'.code.toByte(), 0, 42, // byte order and TIFF magic
        0, 0, 0, 8, // the first IFD follows the header
        0, 1, // one entry
        0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, // Orientation, SHORT, 1 value
        0, 0, 0, 0, // no next IFD
    )

    private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xFF

    private fun ByteArray.int32BE(at: Int) =
        (u8(at) shl 24) or (u8(at + 1) shl 16) or (u8(at + 2) shl 8) or u8(at + 3)

    private fun ByteArray.int32LE(at: Int) =
        u8(at) or (u8(at + 1) shl 8) or (u8(at + 2) shl 16) or (u8(at + 3) shl 24)

    private fun ByteArray.startsWith(prefix: ByteArray, at: Int): Boolean {
        if (at < 0 || at + prefix.size > size) return false
        for (k in prefix.indices) if (this[at + k] != prefix[k]) return false
        return true
    }

    private fun ByteArrayOutputStream.writeInt32BE(value: Int) {
        write((value shr 24) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun ByteArrayOutputStream.writeInt32LE(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 24) and 0xFF)
    }

    private const val MARKER_SOI = 0xD8
    private const val MARKER_EOI = 0xD9
    private const val MARKER_SOS = 0xDA
    private const val MARKER_TEM = 0x01
    private const val MARKER_RST0 = 0xD0
    private const val MARKER_RST7 = 0xD7
    private const val MARKER_APP0 = 0xE0
    private const val MARKER_APP1 = 0xE1
    private const val MARKER_APP2 = 0xE2
    private const val MARKER_APP14 = 0xEE
    private const val MARKER_APP15 = 0xEF
    private const val MARKER_COM = 0xFE
    private const val TAG_ORIENTATION = 0x0112
    private const val TYPE_SHORT = 3
    private const val WEBP_FLAG_EXIF = 0x08
    private const val WEBP_FLAG_XMP = 0x04

    private val EXIF_HEADER = byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0)
    private val ICC_HEADER = "ICC_PROFILE".toByteArray(Charsets.ISO_8859_1) + 0
    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)
    private val PNG_METADATA_CHUNKS = setOf("tEXt", "zTXt", "iTXt", "tIME")
    private val PNG_EXIF_CHUNK = "eXIf".toByteArray(Charsets.ISO_8859_1)
    private val RIFF = "RIFF".toByteArray(Charsets.ISO_8859_1)
    private val WEBP = "WEBP".toByteArray(Charsets.ISO_8859_1)
    private val EXIF_CHUNK = "EXIF".toByteArray(Charsets.ISO_8859_1)
}
