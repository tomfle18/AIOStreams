// Derived from Arc DecodeOrderPtsVideoRenderer. See ARC.md.
package io.github.viren070.aiostreams.exoplayer.compat

import androidx.media3.common.Format
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import java.nio.ByteBuffer

internal class FormatVideoRenderer(builder: MediaCodecVideoRenderer.Builder) : MediaCodecVideoRenderer(builder) {
    private var timestamps: DecodeOrderTimestamps? = null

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
