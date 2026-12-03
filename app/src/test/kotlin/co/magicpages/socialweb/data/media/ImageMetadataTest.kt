package co.magicpages.socialweb.data.media

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageMetadataTest {
    @Test
    fun `a JPEG loses its location, camera and text but keeps its pixels, colour profile and orientation`() {
        val plain = jpeg(progressive = false)
        val tagged = withSegments(plain, orientation = 6) + "SECRET-TRAILER".latin1()

        val stripped = ImageMetadata.strippedJpeg(tagged)!!

        assertFalse("metadata left behind", stripped.latin1String().contains("SECRET"))
        assertTrue("colour profile dropped", stripped.latin1String().contains("ICC_PROFILE"))
        assertTrue("orientation dropped", stripped.containsSequence(orientationEntry(6)))
        assertSamePixels(plain, stripped)
    }

    @Test
    fun `a progressive JPEG keeps every scan`() {
        val plain = jpeg(progressive = true)

        val stripped = ImageMetadata.strippedJpeg(withSegments(plain, orientation = 1))!!

        assertFalse(stripped.latin1String().contains("SECRET"))
        assertSamePixels(plain, stripped)
    }

    @Test
    fun `a JPEG that is upright gets no EXIF at all`() {
        val stripped = ImageMetadata.strippedJpeg(withSegments(jpeg(progressive = false), orientation = 1))!!

        assertFalse(stripped.latin1String().contains("Exif"))
    }

    @Test
    fun `stripping a JPEG twice changes nothing more`() {
        val once = ImageMetadata.strippedJpeg(withSegments(jpeg(progressive = false), orientation = 8))!!

        assertArrayEquals(once, ImageMetadata.strippedJpeg(once))
    }

    @Test
    fun `a broken JPEG is left for re-encoding`() {
        val plain = jpeg(progressive = false)

        assertNull(ImageMetadata.strippedJpeg("not a picture".latin1()))
        assertNull(ImageMetadata.strippedJpeg(plain.copyOf(plain.size / 2)))
    }

    @Test
    fun `a PNG loses its text and EXIF chunks and nothing else`() {
        val plain = png()
        val iend = plain.size - 12
        val tagged = plain.copyOfRange(0, iend) +
            pngChunk("tEXt", "Comment\u0000SECRET-TEXT".latin1()) +
            pngChunk("eXIf", "MM\u0000*SECRET-GPS".latin1()) +
            pngChunk("tIME", ByteArray(7)) +
            plain.copyOfRange(iend, plain.size) +
            "SECRET-TRAILER".latin1()

        assertArrayEquals(plain, ImageMetadata.strippedPng(tagged))
    }

    @Test
    fun `a turned PNG keeps only its orientation and still decodes`() {
        val plain = png()
        // eXIf has to come before the image data.
        val ihdrEnd = 8 + 25
        val tagged = plain.copyOfRange(0, ihdrEnd) +
            pngChunk("eXIf", tiff(orientation = 6) + "SECRET-GPS".latin1()) +
            plain.copyOfRange(ihdrEnd, plain.size)

        val stripped = ImageMetadata.strippedPng(tagged)!!

        assertFalse(stripped.latin1String().contains("SECRET"))
        assertTrue("orientation dropped", stripped.containsSequence(orientationEntry(6)))
        assertSamePixels(plain, stripped)
    }

    @Test
    fun `a WebP loses EXIF and XMP but keeps its image data and turns`() {
        val image = riffChunk("VP8L", "odd-sized frame".latin1())
        val tagged = webp(
            riffChunk("VP8X", byteArrayOf(0x0C, 0, 0, 0, 9, 0, 0, 9, 0, 0)) +
                image +
                riffChunk("EXIF", tiff(orientation = 3) + "SECRET-GPS".latin1()) +
                riffChunk("XMP ", "SECRET-XMP".latin1()),
        )

        val stripped = ImageMetadata.strippedWebp(tagged)!!

        assertFalse(stripped.latin1String().contains("SECRET"))
        assertTrue("image data changed", stripped.containsSequence(image))
        assertTrue("orientation dropped", stripped.containsSequence(orientationEntry(3)))
        assertEquals("RIFF size", stripped.size - 8, stripped.int32LE(4))
        // VP8X flags: EXIF still set for the orientation, XMP cleared.
        assertEquals(0x08, stripped[20].toInt())
    }

    @Test
    fun `an upright WebP keeps no EXIF chunk and clears its flag`() {
        val tagged = webp(
            riffChunk("VP8X", byteArrayOf(0x08, 0, 0, 0, 9, 0, 0, 9, 0, 0)) +
                riffChunk("VP8L", "frame".latin1()) +
                riffChunk("EXIF", tiff(orientation = 1) + "SECRET-GPS".latin1()),
        )

        val stripped = ImageMetadata.strippedWebp(tagged)!!

        assertFalse(stripped.latin1String().contains("EXIF"))
        assertEquals(0, stripped[20].toInt())
        assertEquals(stripped.size - 8, stripped.int32LE(4))
    }

    @Test
    fun `a HEIC is left for re-encoding and a GIF goes as it is`() {
        val bytes = "GIF89a...".latin1()

        assertNull(ImageMetadata.stripped(bytes, "image/heic"))
        assertNull(ImageMetadata.stripped(bytes, "image/heif"))
        assertArrayEquals(bytes, ImageMetadata.stripped(bytes, "image/gif"))
    }

    private fun jpeg(progressive: Boolean): ByteArray {
        val image = BufferedImage(48, 32, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 48) for (y in 0 until 32) image.setRGB(x, y, (x * 5 shl 16) or (y * 7 shl 8) or ((x + y) * 3))
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val out = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(out).use { stream ->
            writer.output = stream
            val param = writer.defaultWriteParam
            if (progressive) param.progressiveMode = ImageWriteParam.MODE_DEFAULT
            writer.write(null, IIOImage(image, null, null), param)
        }
        writer.dispose()
        return out.toByteArray()
    }

    private fun png(): ByteArray {
        val image = BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(3, 3, 0x7FFF0000)
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    /** [jpeg] with the kinds of segments phones and editors add, right after its start marker. */
    private fun withSegments(jpeg: ByteArray, orientation: Int): ByteArray {
        val exif = "Exif\u0000\u0000".latin1() + tiff(orientation) + "SECRET-GPS".latin1()
        val segments = jpegSegment(0xE1, exif) +
            jpegSegment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000SECRET-XMP".latin1()) +
            jpegSegment(0xE2, "ICC_PROFILE\u0000\u0001\u0001profile".latin1()) +
            jpegSegment(0xE2, "MPF\u0000SECRET-MPF".latin1()) +
            jpegSegment(0xED, "Photoshop 3.0\u0000SECRET-IPTC".latin1()) +
            jpegSegment(0xFE, "SECRET-COMMENT".latin1())
        return jpeg.copyOfRange(0, 2) + segments + jpeg.copyOfRange(2, jpeg.size)
    }

    /** Little-endian TIFF data with an orientation and a GPS pointer, as Android cameras write it. */
    private fun tiff(orientation: Int): ByteArray = byteArrayOf(
        'I'.code.toByte(), 'I'.code.toByte(), 42, 0, 8, 0, 0, 0,
        2, 0,
        0x12, 0x01, 3, 0, 1, 0, 0, 0, orientation.toByte(), 0, 0, 0,
        0x25, 0x88.toByte(), 4, 0, 1, 0, 0, 0, 38, 0, 0, 0,
        0, 0, 0, 0,
    )

    private fun orientationEntry(orientation: Int) = byteArrayOf(0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte())

    private fun jpegSegment(marker: Int, payload: ByteArray): ByteArray {
        val length = payload.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (length shr 8).toByte(), length.toByte()) + payload
    }

    private fun pngChunk(type: String, data: ByteArray): ByteArray {
        val crc = CRC32().apply { update(type.latin1()); update(data) }.value
        return int32BE(data.size) + type.latin1() + data + int32BE(crc.toInt())
    }

    private fun riffChunk(fourCc: String, data: ByteArray): ByteArray =
        fourCc.latin1() + int32LE(data.size) + data + (if (data.size % 2 == 1) byteArrayOf(0) else byteArrayOf())

    private fun webp(chunks: ByteArray): ByteArray = "RIFF".latin1() + int32LE(4 + chunks.size) + "WEBP".latin1() + chunks

    private fun assertSamePixels(expected: ByteArray, actual: ByteArray) {
        val a = ImageIO.read(ByteArrayInputStream(expected))
        val b = ImageIO.read(ByteArrayInputStream(actual))
        assertNotNull("doesn't decode", b)
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        assertArrayEquals(a.getRGB(0, 0, a.width, a.height, null, 0, a.width), b.getRGB(0, 0, b.width, b.height, null, 0, b.width))
    }

    private fun String.latin1() = toByteArray(Charsets.ISO_8859_1)
    private fun ByteArray.latin1String() = String(this, Charsets.ISO_8859_1)
    private fun int32BE(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    private fun int32LE(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
    private fun ByteArray.int32LE(at: Int) =
        (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8) or
            ((this[at + 2].toInt() and 0xFF) shl 16) or ((this[at + 3].toInt() and 0xFF) shl 24)

    private fun ByteArray.containsSequence(needle: ByteArray): Boolean =
        (0..size - needle.size).any { start -> needle.indices.all { this[start + it] == needle[it] } }
}
