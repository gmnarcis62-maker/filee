package com.filee.pro.engine.media

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Muxer
import androidx.media3.muxer.MuxerException
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer

/**
 * خروجی WebM واقعی (ویدیو VP8 و صدای Opus) با MediaMuxer سیستم.
 * Muxer پیش‌فرض Media3 فقط MP4 می‌نویسد. نوشتن Opus در WebM به اندروید ۱۰ یا بالاتر نیاز دارد.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class WebmMuxerFactory : Muxer.Factory {

    override fun create(path: String): Muxer = WebmMuxer(path)

    override fun getSupportedSampleMimeTypes(trackType: Int): ImmutableList<String> = when (trackType) {
        C.TRACK_TYPE_VIDEO -> ImmutableList.of(MimeTypes.VIDEO_VP8)
        C.TRACK_TYPE_AUDIO -> ImmutableList.of(MimeTypes.AUDIO_OPUS)
        else -> ImmutableList.of()
    }

    private class WebmMuxer(path: String) : Muxer {
        private val muxer = try {
            MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM)
        } catch (e: Exception) {
            throw MuxerException("Cannot create WebM muxer", e)
        }
        private var started = false
        private var released = false

        override fun addTrack(format: Format): Int = try {
            val mime = requireNotNull(format.sampleMimeType)
            val mediaFormat = if (MimeTypes.isVideo(mime)) {
                MediaFormat.createVideoFormat(mime, format.width, format.height)
            } else {
                MediaFormat.createAudioFormat(mime, format.sampleRate, format.channelCount)
            }
            format.initializationData.forEachIndexed { index, data ->
                mediaFormat.setByteBuffer("csd-$index", ByteBuffer.wrap(data))
            }
            muxer.addTrack(mediaFormat)
        } catch (e: Exception) {
            throw MuxerException("Cannot add WebM track", e)
        }

        override fun writeSampleData(trackId: Int, byteBuffer: ByteBuffer, bufferInfo: BufferInfo) {
            try {
                if (!started) {
                    muxer.start()
                    started = true
                }
                val info = MediaCodec.BufferInfo()
                info.set(byteBuffer.position(), bufferInfo.size, bufferInfo.presentationTimeUs, bufferInfo.flags)
                muxer.writeSampleData(trackId, byteBuffer, info)
            } catch (e: Exception) {
                throw MuxerException("Cannot write WebM sample", e)
            }
        }

        override fun addMetadataEntry(metadataEntry: Metadata.Entry) = Unit

        override fun close() {
            if (released) return
            released = true
            try {
                if (started) muxer.stop()
            } catch (e: Exception) {
                throw MuxerException("Cannot finish WebM file", e)
            } finally {
                muxer.release()
            }
        }
    }
}
