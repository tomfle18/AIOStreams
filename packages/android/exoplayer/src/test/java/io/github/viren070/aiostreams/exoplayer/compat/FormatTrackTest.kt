package io.github.viren070.aiostreams.exoplayer.compat

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.ForwardingTrackOutput
import io.github.viren070.aiostreams.exoplayer.video.DolbyVisionRoute
import io.github.viren070.aiostreams.exoplayer.video.DolbyVisionRouter
import io.github.viren070.aiostreams.exoplayer.video.DolbyVisionTrack
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class FormatTrackTest {
    private val bytes = ByteArrayOutputStream()
    private var last: Format? = null
    private val output = object : ForwardingTrackOutput(DiscardingTrackOutput()) {
        override fun format(format: Format) { last = format }
        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            bytes.write(data.data, data.position, length)
            data.skipBytes(length)
        }
        override fun sampleData(data: ParsableByteArray, length: Int) = sampleData(data, length, 0)
    }
    private fun track(strip: Boolean = false) = DolbyVisionTrack(output, object : DolbyVisionRouter {
        override val needsHdr10Base = strip
        override fun route(profile: Int) = DolbyVisionRoute.DOLBY_VISION
        override fun routed(codecs: String, route: DolbyVisionRoute) {}
    }).also { it.format(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).build()) }

    private val frame = byteArrayOf(0,0,0,1,38,1,5,6,7)
    private val plus = byteArrayOf(0,0,0,1,78,1,4,5,0xb5.toByte(),0,60,0,1,0x80.toByte())
    private fun DolbyVisionTrack.submit(data: ByteArray, offset: Int = 0) {
        sampleData(ParsableByteArray(data), data.size)
        sampleMetadata(0, C.BUFFER_FLAG_KEY_FRAME, data.size - offset, offset, null)
    }

    @Test fun ordinaryHevcKeepsReadAheadBytes() {
        val track = track()
        track.submit(frame + frame.take(3).toByteArray(), 3)
        track.sampleData(ParsableByteArray(frame.drop(3).toByteArray()), frame.size - 3)
        track.sampleMetadata(40000, 0, frame.size, 0, null)
        assertArrayEquals(frame + frame, bytes.toByteArray())
        assertEquals(MimeTypes.VIDEO_H265, last?.sampleMimeType)
    }

    @Test fun hdr10PlusIsKeptOnCompatibleDisplays() {
        track().submit(plus + frame)
        assertArrayEquals(plus + frame, bytes.toByteArray())
    }

    @Test fun hdr10FallbackKeepsTheBaseLayerAcrossFrames() {
        val track = track(true)
        repeat(2) { track.submit(plus + frame) }
        assertArrayEquals(frame + frame, bytes.toByteArray())
    }

    @Test fun profile5ChangesLabelWithoutChangingPayload() {
        val hex = javaClass.getResourceAsStream("/dovi/rpu-guard-cases.txt")!!.bufferedReader().useLines {
            it.first { line -> line.startsWith("p5 ") }.split(" ").last()
        }
        val payload = frame + byteArrayOf(0,0,1) + hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        track().submit(payload)
        assertArrayEquals(payload, bytes.toByteArray())
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, last?.sampleMimeType)
    }
}
