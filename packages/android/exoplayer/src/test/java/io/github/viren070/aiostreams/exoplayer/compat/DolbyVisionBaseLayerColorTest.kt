// Adapted from Nuvio Arc e216dcd. See ARC.md.
package io.github.viren070.aiostreams.exoplayer.compat

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DolbyVisionBaseLayerColorTest {

    @Test
    fun test_compatibility_id_comes_from_the_high_nibble_of_the_fifth_byte() {
        assertEquals(1, DolbyVisionBaseLayerColor.compatibilityId(dvcc(profile = 8, compatibility = 1)))
        assertEquals(4, DolbyVisionBaseLayerColor.compatibilityId(dvcc(profile = 8, compatibility = 4)))
        assertEquals(6, DolbyVisionBaseLayerColor.compatibilityId(dvcc(profile = 7, compatibility = 6)))
        assertEquals(DolbyVisionBaseLayerColor.COMPATIBILITY_UNKNOWN, DolbyVisionBaseLayerColor.compatibilityId(null))
        assertEquals(
            DolbyVisionBaseLayerColor.COMPATIBILITY_UNKNOWN,
            DolbyVisionBaseLayerColor.compatibilityId(byteArrayOf(1, 0, 16, 0x35))
        )
    }

    @Test
    fun test_profile_seven_and_eight_point_one_base_layers_are_PQ() {
        assertEquals(C.COLOR_TRANSFER_ST2084, transfer(7, 6))
        assertEquals(C.COLOR_TRANSFER_ST2084, transfer(7, DolbyVisionBaseLayerColor.COMPATIBILITY_UNKNOWN))
        assertEquals(C.COLOR_TRANSFER_ST2084, transfer(8, 1))
        assertEquals(C.COLOR_TRANSFER_ST2084, transfer(8, 1, bitstream = C.COLOR_TRANSFER_HLG))
    }

    @Test
    fun test_profile_eight_point_four_base_layer_is_HLG_not_PQ() {
        assertEquals(C.COLOR_TRANSFER_HLG, transfer(8, 4))
        assertEquals(
            C.COLOR_TRANSFER_HLG,
            transfer(8, DolbyVisionBaseLayerColor.COMPATIBILITY_UNKNOWN, bitstream = C.COLOR_TRANSFER_HLG)
        )
    }

    @Test
    fun test_profile_eight_point_two_and_a_bitstream_that_says_SDR_are_left_unlabelled() {
        assertEquals(Format.NO_VALUE, transfer(8, 2))
        assertEquals(
            Format.NO_VALUE,
            transfer(8, DolbyVisionBaseLayerColor.COMPATIBILITY_UNKNOWN, bitstream = C.COLOR_TRANSFER_SDR)
        )
    }

    @Test
    fun test_profile_eight_with_nothing_to_go_on_keeps_the_PQ_fallback() {
        assertEquals(C.COLOR_TRANSFER_ST2084, transfer(8, 0))
        assertEquals(C.COLOR_TRANSFER_ST2084, transfer(8, DolbyVisionBaseLayerColor.COMPATIBILITY_UNKNOWN))
    }

    @Test
    fun test_profile_five_and_plain_HEVC_are_never_labelled() {
        assertEquals(Format.NO_VALUE, transfer(5, 0))
        assertEquals(Format.NO_VALUE, transfer(-1, 1))
    }

    @Test
    fun test_missing_colour_info_becomes_BT2020_limited_range_with_the_base_layer_transfer() {
        val info = DolbyVisionBaseLayerColor.colorInfoFor(null, C.COLOR_TRANSFER_HLG)!!
        assertEquals(C.COLOR_SPACE_BT2020, info.colorSpace)
        assertEquals(C.COLOR_RANGE_LIMITED, info.colorRange)
        assertEquals(C.COLOR_TRANSFER_HLG, info.colorTransfer)
    }

    @Test
    fun test_declared_HDR_transfer_is_kept_as_it_is() {
        val pq = ColorInfo.Builder().setColorSpace(C.COLOR_SPACE_BT2020).setColorRange(C.COLOR_RANGE_LIMITED)
            .setColorTransfer(C.COLOR_TRANSFER_ST2084).build()
        assertSame(pq, DolbyVisionBaseLayerColor.colorInfoFor(pq, C.COLOR_TRANSFER_HLG))
        val hlg = pq.buildUpon().setColorTransfer(C.COLOR_TRANSFER_HLG).build()
        assertSame(hlg, DolbyVisionBaseLayerColor.colorInfoFor(hlg, C.COLOR_TRANSFER_ST2084))
    }

    @Test
    fun test_partial_container_colour_keeps_its_range_and_static_metadata() {
        val staticInfo = ByteArray(25) { it.toByte() }
        val partial = ColorInfo.Builder().setColorRange(C.COLOR_RANGE_FULL).setHdrStaticInfo(staticInfo).build()
        val info = DolbyVisionBaseLayerColor.colorInfoFor(partial, C.COLOR_TRANSFER_ST2084)!!
        assertEquals(C.COLOR_SPACE_BT2020, info.colorSpace)
        assertEquals(C.COLOR_RANGE_FULL, info.colorRange)
        assertEquals(C.COLOR_TRANSFER_ST2084, info.colorTransfer)
        assertEquals(staticInfo.toList(), info.hdrStaticInfo!!.toList())
    }

    @Test
    fun test_no_transfer_to_apply_leaves_the_colour_info_alone() {
        assertNull(DolbyVisionBaseLayerColor.colorInfoFor(null, Format.NO_VALUE))
        val sdr = ColorInfo.SDR_BT709_LIMITED
        assertSame(sdr, DolbyVisionBaseLayerColor.colorInfoFor(sdr, Format.NO_VALUE))
    }

    private fun transfer(profile: Int, compatibility: Int, bitstream: Int = Format.NO_VALUE) =
        DolbyVisionBaseLayerColor.baseLayerTransfer(profile, compatibility, bitstream)

    companion object {
        fun dvcc(profile: Int, compatibility: Int, level: Int = 6): ByteArray {
            val bytes = ByteArray(24)
            bytes[0] = 1
            bytes[2] = ((profile shl 1) or (level shr 5)).toByte()
            bytes[3] = (((level and 0x1F) shl 3) or 0x04 or 0x01).toByte()
            bytes[4] = (compatibility shl 4).toByte()
            return bytes
        }
    }
}
