package com.tinyasr.studio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import java.io.File
import java.nio.ByteOrder
import kotlin.math.floor

object AudioDecoder {
    private const val TARGET_RATE = 16_000

    fun decodeTo16kMono(
        context: Context,
        uri: Uri,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit
    ): FloatArray {
        val extractor = MediaExtractor()
        try {
            if (uri.scheme == "file" && uri.path != null) {
                extractor.setDataSource(uri.path!!)
            } else {
                extractor.setDataSource(context, uri, null)
            }

            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack < 0 || format == null) {
                error("No audio track found in media file.")
            }

            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
            } else {
                0L
            }
            var pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                format.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            val codec = MediaCodec.createDecoderByType(mime)
            val monoChunks = ArrayList<FloatArray>()
            var totalMonoSamples = 0
            try {
                codec.configure(format, null, null, 0)
                codec.start()

                val info = MediaCodec.BufferInfo()
                var sawInputEos = false
                var sawOutputEos = false

                while (!sawOutputEos) {
                    if (isCancelled()) error("Cancelled.")

                    if (!sawInputEos) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(
                                    inIdx, 0, sampleSize, extractor.sampleTime, 0
                                )
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val of = codec.outputFormat
                            if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channelCount = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                                of.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            ) {
                                pcmEncoding = of.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)

                                val ch = channelCount.coerceAtLeast(1)
                                val mono: FloatArray = if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    val fb = outBuf.asFloatBuffer()
                                    val total = fb.remaining()
                                    val frames = total / ch
                                    val arr = FloatArray(frames)
                                    for (fIdx in 0 until frames) {
                                        var sum = 0f
                                        for (c in 0 until ch) sum += fb.get(fIdx * ch + c)
                                        arr[fIdx] = (sum / ch).coerceIn(-1f, 1f)
                                    }
                                    arr
                                } else {
                                    val sb = outBuf.asShortBuffer()
                                    val total = sb.remaining()
                                    val frames = total / ch
                                    val arr = FloatArray(frames)
                                    for (fIdx in 0 until frames) {
                                        var sum = 0f
                                        for (c in 0 until ch) sum += sb.get(fIdx * ch + c) / 32768f
                                        arr[fIdx] = (sum / ch).coerceIn(-1f, 1f)
                                    }
                                    arr
                                }
                                if (mono.isNotEmpty()) {
                                    monoChunks.add(mono)
                                    totalMonoSamples += mono.size
                                }
                                if (durationUs > 0) {
                                    onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawOutputEos = true
                            }
                        }
                    }
                }
            } finally {
                try { codec.stop() } catch (_: Throwable) {}
                codec.release()
            }

            if (totalMonoSamples == 0) {
                error("Decoded audio stream is empty.")
            }

            val fullMono = FloatArray(totalMonoSamples)
            var pos = 0
            for (c in monoChunks) {
                System.arraycopy(c, 0, fullMono, pos, c.size)
                pos += c.size
            }
            onProgress(1f)
            return if (sampleRate == TARGET_RATE) {
                fullMono
            } else {
                resampleLinear(fullMono, sampleRate, TARGET_RATE)
            }
        } finally {
            extractor.release()
        }
    }

    fun decodeFileTo16kMono(
        context: Context,
        file: File,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit
    ): FloatArray = decodeTo16kMono(context, Uri.fromFile(file), isCancelled, onProgress)

    private fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate <= 0 || srcRate == dstRate) return input
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = ((input.size.toDouble() / ratio).toInt()).coerceAtLeast(1)
        val out = FloatArray(outLen)
        val maxIdx = input.size - 1
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = floor(srcPos).toInt().coerceIn(0, maxIdx)
            val idx1 = (idx0 + 1).coerceIn(0, maxIdx)
            val frac = (srcPos - idx0).toFloat()
            out[i] = input[idx0] * (1f - frac) + input[idx1] * frac
        }
        return out
    }
}
