package io.github.viren070.aiostreams.exoplayer.video

import androidx.annotation.OptIn
import io.github.viren070.aiostreams.exoplayer.compat.DolbyVisionBaseLayerColor
import io.github.viren070.aiostreams.exoplayer.compat.DoviRpuGuard
import io.github.viren070.aiostreams.exoplayer.compat.Hdr10SeiInjector
import io.github.viren070.aiostreams.exoplayer.compat.HevcDvRpuStripper
import io.github.viren070.aiostreams.exoplayer.compat.HevcHdr10PlusStripper
import io.github.viren070.aiostreams.exoplayer.compat.ExposedByteArrayOutputStream
import io.github.viren070.aiostreams.exoplayer.compat.UnlabelledDolbyVision
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.TrackOutput
import io.github.viren070.aiostreams.exoplayer.extractor.FilteringTrackOutput
import io.github.viren070.aiostreams.exoplayer.extractor.SampleBytes

/** Passes samples through untouched until a format calls for stripping or converting. */
@OptIn(UnstableApi::class)
internal class DolbyVisionTrack(track: TrackOutput, private val router: DolbyVisionRouter, private val compatibility: Int = -1) :
    FilteringTrackOutput(track) {
    private var probe: Format? = null
    private var filterPlus = false
    private var staticSei = emptyList<ByteArray>()
    private var inspectBase = false
    private val filtered = ExposedByteArrayOutputStream(0)
    private var rewrite: DolbyVisionRoute? = null

    /** A format to convert, held back until the first sample shows whether its RPUs do. */
    private var held: Format? = null
    private val bytes = SampleBytes(minimum = 1 shl 20)
    private val sample = ParsableByteArray()

    override fun format(format: Format) {
        held = null
        inspectBase = false
        filterPlus = false
        staticSei = emptyList()
        probe = format.takeIf {
            it.sampleMimeType == MimeTypes.VIDEO_H265 && it.drmInitData == null &&
                UnlabelledDolbyVision.isCandidate(it.sampleMimeType, it.codecs, null)
        }
        val profile = dolbyVisionProfile(format)
        if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION || profile == null) {
            rewrite = null
            return track.format(format)
        }
        var route = router.route(profile)
        if (format.drmInitData != null) route = DolbyVisionRoute.DOLBY_VISION
        inspectBase = profile == 7 && route != DolbyVisionRoute.DOLBY_VISION &&
            format.colorInfo?.hdrStaticInfo == null
        if (route == DolbyVisionRoute.BASE_LAYER && profile == 8) {
            rewrite = DolbyVisionRoute.STRIPPED
            inspectBase = format.colorInfo?.hdrStaticInfo == null && transfer(format, profile) == C.COLOR_TRANSFER_ST2084
            emit(format, profile, route)
            return
        }
        if (route == DolbyVisionRoute.CONVERTED) {
            rewrite = route
            held = format
            return
        }
        rewrite = route.takeIf { it == DolbyVisionRoute.STRIPPED || it == DolbyVisionRoute.CONVERTED }
        emit(format, profile, route)
    }

    private fun transfer(format: Format, profile: Int) = DolbyVisionBaseLayerColor.baseLayerTransfer(
        profile, compatibility, format.colorInfo?.colorTransfer ?: Format.NO_VALUE,
    )

    private fun emit(format: Format, profile: Int, route: DolbyVisionRoute) {
        router.routed(format.codecs.orEmpty(), route)
        track.format(
            when (route) {
                DolbyVisionRoute.DOLBY_VISION -> format
                DolbyVisionRoute.CONVERTED -> format.buildUpon()
                    .setCodecs(format.codecs?.split('.')?.toMutableList()?.apply { this[1] = "08" }?.joinToString("."))
                    .build()
                // Without a codec string the decoder is chosen by type alone, as for any file that lacks one.
                else -> format.buildUpon().setSampleMimeType(baseLayerOf(profile)).setCodecs(null)
                    .setColorInfo(DolbyVisionBaseLayerColor.colorInfoFor(format.colorInfo, transfer(format, profile))).build()
            },
        )
    }

    override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
        if (rewrite == null && probe == null && !filterPlus) return track.sampleData(input, length, allowEndOfInput, sampleDataPart)
        return bytes.read(input, length, allowEndOfInput)
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        if (rewrite == null && probe == null && !filterPlus) return track.sampleData(data, length, sampleDataPart)
        bytes.add(data.data, data.position, length)
        data.skipBytes(length)
    }

    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
        if (rewrite == null && probe == null && !filterPlus) return track.sampleMetadata(timeUs, flags, size, offset, cryptoData)
        val pending = bytes.data
        val start = bytes.size - offset - size
        if (offset !in 0..bytes.size || size !in 0..(bytes.size - offset)) throw java.io.IOException("Invalid HEVC sample bounds")
        val first = probe
        probe = null
        val extra = flags and C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA != 0
        if (cryptoData != null || (extra && rewrite == null)) {
            held?.let { track.format(it) }
            held = null
            send(pending, start, size, timeUs, flags, cryptoData)
            return finish(offset)
        }
        var from = start
        var length = size
        if (extra && size >= 4) {
            sample.reset(pending, start + size)
            sample.position = start
            length = sample.readInt().takeIf { it in 0..size - 4 } ?: (size - 4)
            from += 4
        }
        val inspect = first != null || inspectBase
        val data = if (from != 0 && (inspect || filterPlus || staticSei.isNotEmpty()))
            pending.copyOfRange(from, from + length) else pending
        if (data !== pending) from = 0
        val relabelled = first?.let { UnlabelledDolbyVision.relabel(it, data, length, 0) }
        if (relabelled != null) {
            emit(relabelled, 5, DolbyVisionRoute.DOLBY_VISION)
        } else if (inspectBase) {
            inspectBase = false
            if (!Hdr10SeiInjector.hasHdr10StaticSei(data, length, true, 0)) {
                HevcDvRpuStripper.findRpuNalAnnexB(data, length)?.let { (pos, len) ->
                    val result = DoviRpuGuard.check(data, pos, len)
                    if (result.profile == 7 || result.profile == 8) {
                        staticSei = Hdr10SeiInjector.buildSeiNals(result.metadata)
                    }
                }
            }
        }
        if (rewrite != null) {
            val result = DolbyVisionNative.nativeRewrite(data, from, length, rewrite == DolbyVisionRoute.CONVERTED)
            length = result.toInt()
            held?.let {
                val route = if (result ushr 32 != 0L) DolbyVisionRoute.CONVERTED else DolbyVisionRoute.STRIPPED
                if (route == DolbyVisionRoute.CONVERTED) staticSei = emptyList()
                rewrite = route
                held = null
                emit(it, 7, route)
            }
        }
        var output = data
        if (filterPlus || (inspect && relabelled == null && router.needsHdr10Base && rewrite != DolbyVisionRoute.CONVERTED)) {
            if (HevcHdr10PlusStripper.stripHdr10PlusAnnexB(data, length, filtered)) {
                filterPlus = true
                output = filtered.backingArray()
                length = filtered.size()
            }
        }
        if (staticSei.isNotEmpty() && flags and C.BUFFER_FLAG_KEY_FRAME != 0 &&
            !Hdr10SeiInjector.hasHdr10StaticSei(output, length, true, 0)) {
            output = Hdr10SeiInjector.injectAnnexB(output, length, staticSei)
            length = output.size
        }
        send(output, from, length, timeUs, flags and C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA.inv(), null)
        finish(offset)
    }

    private fun send(data: ByteArray, start: Int, length: Int, timeUs: Long, flags: Int, crypto: TrackOutput.CryptoData?) {
        sample.reset(data, start + length)
        sample.position = start
        track.sampleData(sample, length)
        track.sampleMetadata(timeUs, flags, length, 0, crypto)
    }

    private fun finish(offset: Int) {
        bytes.keepLast(offset)
        // TS may have delivered the start of the next frame before this metadata.
        if (rewrite == null && !filterPlus && offset > 0) {
            sample.reset(bytes.data, offset)
            track.sampleData(sample, offset)
            bytes.keepLast(0)
        }
    }
}
