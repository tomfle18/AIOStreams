// Adapted from Nuvio Arc e216dcd. See ARC.md.
package io.github.viren070.aiostreams.exoplayer.compat

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoInterlaceTest {

    private val ntsc30 = 30000f / 1001f

    private class Bits {
        private val bits = ArrayList<Int>()
        fun u(value: Int, count: Int) { for (i in count - 1 downTo 0) bits += (value shr i) and 1 }
        fun ue(value: Int) {
            val v = value + 1
            val length = 32 - Integer.numberOfLeadingZeros(v)
            u(0, length - 1)
            u(v, length)
        }
        fun bytes(): ByteArray {
            bits += 1
            while (bits.size % 8 != 0) bits += 0
            return ByteArray(bits.size / 8) { i -> (0 until 8).fold(0) { acc, b -> (acc shl 1) or bits[i * 8 + b] }.toByte() }
        }
    }

    private fun escape(rbsp: ByteArray): ByteArray {
        val out = ArrayList<Byte>()
        var zeros = 0
        for (b in rbsp) {
            if (zeros >= 2 && (b.toInt() and 0xFF) <= 3) { out += 3; zeros = 0 }
            out += b
            zeros = if (b.toInt() == 0) zeros + 1 else 0
        }
        return out.toByteArray()
    }

    /** Main profile 1920x1080 SPS NAL (header included), coded as fields or as frames. */
    private fun sps(interlaced: Boolean): ByteArray {
        val w = Bits()
        w.u(77, 8)
        w.u(0, 8)
        w.u(40, 8)
        w.ue(0)
        w.ue(0)
        w.ue(0)
        w.ue(0)
        w.ue(4)
        w.u(0, 1)
        w.ue(119)
        w.ue(if (interlaced) 33 else 67)
        w.u(if (interlaced) 0 else 1, 1)
        if (interlaced) w.u(1, 1)
        w.u(1, 1)
        w.u(1, 1)
        w.ue(0)
        w.ue(0)
        w.ue(0)
        w.ue(if (interlaced) 2 else 4)
        w.u(0, 1)
        return byteArrayOf(0x67) + escape(w.bytes())
    }

    private val start4 = byteArrayOf(0, 0, 0, 1)
    private val start3 = byteArrayOf(0, 0, 1)
    private val pps = byteArrayOf(0x68, 0xEE.toByte(), 0x3C, 0x80.toByte())

    private fun h264(vararg initData: ByteArray): Format = Format.Builder()
        .setSampleMimeType(MimeTypes.VIDEO_H264)
        .setWidth(1920)
        .setHeight(1080)
        .setFrameRate(ntsc30)
        .setInitializationData(initData.toList())
        .build()

    /** Sequence header for 1920x1080 then a sequence extension with the given progressive_sequence bit. */
    private fun mpeg2(progressive: Boolean): ByteArray = byteArrayOf(
        0, 0, 1, 0xB3.toByte(), 0x78, 0x04, 0x38, 0x34, 0xFF.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x18,
        0, 0, 1, 0xB5.toByte(), 0x14, if (progressive) 0x8A.toByte() else 0x82.toByte(), 0x00, 0x01, 0x00, 0x00
    )

    @Test
    fun test_an_H264_SPS_coded_as_fields_is_interlaced() {
        assertTrue(VideoInterlace.isInterlaced(h264(start4 + sps(true), start4 + pps)))
        assertTrue(VideoInterlace.isInterlaced(h264(start3 + sps(true), start3 + pps)))
        assertTrue(VideoInterlace.isInterlaced(h264(sps(true))))
    }

    @Test
    fun test_an_H264_SPS_coded_as_frames_is_progressive() {
        assertFalse(VideoInterlace.isInterlaced(h264(start4 + sps(false), start4 + pps)))
        assertFalse(VideoInterlace.isInterlaced(h264(sps(false))))
    }

    @Test
    fun test_SPS_and_PPS_in_one_buffer_are_read() {
        assertTrue(VideoInterlace.isInterlaced(h264(start4 + sps(true) + start4 + pps)))
        assertFalse(VideoInterlace.isInterlaced(h264(start4 + pps + start4 + sps(false))))
    }

    @Test
    fun test_MPEG_2_follows_progressive_sequence() {
        assertTrue(VideoInterlace.isInterlaced(MimeTypes.VIDEO_MPEG2, listOf(mpeg2(progressive = false))))
        assertFalse(VideoInterlace.isInterlaced(MimeTypes.VIDEO_MPEG2, listOf(mpeg2(progressive = true))))
    }

    @Test
    fun test_missing_or_broken_set_up_data_and_other_codecs_count_as_progressive() {
        assertFalse(VideoInterlace.isInterlaced(h264()))
        assertFalse(VideoInterlace.isInterlaced(h264(byteArrayOf(0, 0, 0, 1, 0x67))))
        assertFalse(VideoInterlace.isInterlaced(MimeTypes.VIDEO_H265, listOf(start4 + sps(true))))
        assertFalse(VideoInterlace.isInterlaced(MimeTypes.VIDEO_MPEG2, listOf(byteArrayOf(0, 0, 1, 0xB3.toByte()))))
    }
}
