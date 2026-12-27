// Derived from Arc DecodeOrderPtsVideoRenderer. See ARC.md.
package io.github.viren070.aiostreams.exoplayer.compat

import android.os.Build
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import java.nio.ByteBuffer

internal class FormatVideoRenderer(builder: MediaCodecVideoRenderer.Builder) : MediaCodecVideoRenderer(builder) {
    private var timestamps: DecodeOrderTimestamps? = null

    // The YYJ on Android 14 loses MPEG-4 Part 2 B pictures even after PTS repair.
    // Keep hardware fallback and leave all other devices, secure tracks and codecs alone.
    override fun getDecoderInfos(
        mediaCodecSelector: MediaCodecSelector, format: Format, requiresSecureDecoder: Boolean,
    ): List<MediaCodecInfo> {
        val codecs = super.getDecoderInfos(mediaCodecSelector, format, requiresSecureDecoder)
        if (format.sampleMimeType != MimeTypes.VIDEO_MP4V || requiresSecureDecoder ||
            Build.DEVICE != "YYJ" || Build.VERSION.SDK_INT != 34 ||
            codecs.firstOrNull()?.name != "c2.amlogic.mpeg4.decoder" ||
            format.width !in 1..960 || format.height !in 1..576 || format.frameRate > 30f
        ) return codecs
        return codecs.sortedByDescending { it.name == "c2.android.mpeg4.decoder" }
    }

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        val result = super.onInputFormatChanged(formatHolder)
        timestamps = formatHolder.format?.let { DecodeOrderTimestamps.maxReorderFramesFor(it) }?.let(::DecodeOrderTimestamps)
        return result
    }

    override fun onQueueInputBuffer(buffer: DecoderInputBuffer) {
        super.onQueueInputBuffer(buffer)
        timestamps?.onInputQueued(buffer.timeUs)
    }

    override fun resetCodecStateForFlush() {
        super.resetCodecStateForFlush()
        timestamps?.flush()
    }

    override fun processOutputBuffer(
        positionUs: Long,
        elapsedRealtimeUs: Long,
        codec: MediaCodecAdapter?,
        buffer: ByteBuffer?,
        bufferIndex: Int,
        bufferFlags: Int,
        sampleCount: Int,
        bufferPresentationTimeUs: Long,
        isDecodeOnlyBuffer: Boolean,
        isLastBuffer: Boolean,
        format: Format
    ): Boolean {
        val repair = timestamps
        val presentationTimeUs = repair?.outputTimeUs(bufferPresentationTimeUs) ?: bufferPresentationTimeUs
        // The caller judged "before the seek position" on the decode-order label.
        val decodeOnly = if (repair != null && repair.engaged) {
            presentationTimeUs < lastResetPositionUs
        } else {
            isDecodeOnlyBuffer
        }
        val wasConsumed = super.processOutputBuffer(
            positionUs,
            elapsedRealtimeUs,
            codec,
            buffer,
            bufferIndex,
            bufferFlags,
            sampleCount,
            presentationTimeUs,
            decodeOnly,
            isLastBuffer,
            format
        )
        if (wasConsumed && repair != null) {
            repair.onOutputConsumed(bufferPresentationTimeUs)
        }
        return wasConsumed
    }
}
