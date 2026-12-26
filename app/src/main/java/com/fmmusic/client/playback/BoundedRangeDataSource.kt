package com.fmmusic.client.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener

/**
 * A custom Media3 [DataSource] that partitions requests to googlevideo.com into bounded
 * range chunks (256 KB).
 *
 * YouTube's CDN rejects unbounded requests (Range: bytes=0- or missing Range) with HTTP 403 Forbidden.
 * By enforcing bounded ranges for every chunk request, playback streams seamlessly without 403 errors,
 * and tracks play to completion without premature termination or seek crashes.
 */
@OptIn(UnstableApi::class)
class BoundedRangeDataSource(
    private val upstreamFactory: DataSource.Factory,
    private val chunkSize: Long = DEFAULT_CHUNK_SIZE
) : DataSource {

    private var currentUpstream: DataSource? = null
    private var originalDataSpec: DataSpec? = null
    private var currentPosition: Long = 0L
    private var bytesToReadTotal: Long = C.LENGTH_UNSET.toLong()
    private var totalStreamLength: Long = C.LENGTH_UNSET.toLong()
    private var bytesRemainingInCurrentChunk: Long = 0L
    private var isClosed = true
    private val listeners = mutableListOf<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners.add(transferListener)
        currentUpstream?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        originalDataSpec = dataSpec
        currentPosition = dataSpec.position
        bytesToReadTotal = dataSpec.length
        totalStreamLength = C.LENGTH_UNSET.toLong()
        bytesRemainingInCurrentChunk = 0L
        isClosed = false

        val uriString = dataSpec.uri.toString()
        val needsBoundedChunking = uriString.contains("googlevideo.com") &&
            !uriString.contains("c=VISIONOS") &&
            !uriString.contains("c=WEB_REMIX") &&
            !uriString.contains("c=WEB")

        if (!needsBoundedChunking) {
            val upstream = upstreamFactory.createDataSource()
            listeners.forEach { upstream.addTransferListener(it) }
            currentUpstream = upstream
            return upstream.open(dataSpec)
        }

        // Open first chunk with bounded range: [currentPosition, currentPosition + chunkSize - 1]
        val firstChunkLength = if (bytesToReadTotal != C.LENGTH_UNSET.toLong()) {
            minOf(chunkSize, bytesToReadTotal)
        } else {
            chunkSize
        }

        val firstChunkSpec = dataSpec.buildUpon()
            .setPosition(currentPosition)
            .setLength(firstChunkLength)
            .build()

        val upstream = upstreamFactory.createDataSource()
        listeners.forEach { upstream.addTransferListener(it) }
        currentUpstream = upstream
        val openedBytes = upstream.open(firstChunkSpec)
        bytesRemainingInCurrentChunk = if (openedBytes > 0) openedBytes else firstChunkLength

        // Parse total stream length from Content-Range header (e.g. bytes 0-262143/4557665)
        val responseHeaders = upstream.responseHeaders
        val contentRangeList = responseHeaders["Content-Range"] ?: responseHeaders["content-range"]
        val contentRangeHeader = contentRangeList?.firstOrNull()
        if (!contentRangeHeader.isNullOrBlank() && contentRangeHeader.contains("/")) {
            val totalStr = contentRangeHeader.substringAfter("/").trim()
            totalStreamLength = totalStr.toLongOrNull() ?: C.LENGTH_UNSET.toLong()
        }

        return if (bytesToReadTotal != C.LENGTH_UNSET.toLong()) {
            bytesToReadTotal
        } else if (totalStreamLength != C.LENGTH_UNSET.toLong()) {
            (totalStreamLength - currentPosition).coerceAtLeast(0L)
        } else {
            C.LENGTH_UNSET.toLong()
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (isClosed || currentUpstream == null) return C.RESULT_END_OF_INPUT
        val spec = originalDataSpec ?: return C.RESULT_END_OF_INPUT

        val uriString = spec.uri.toString()
        val needsBoundedChunking = uriString.contains("googlevideo.com") &&
            !uriString.contains("c=VISIONOS") &&
            !uriString.contains("c=WEB_REMIX") &&
            !uriString.contains("c=WEB")
        if (!needsBoundedChunking) {
            return currentUpstream?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
        }

        // When current chunk is exhausted, advance and open the next bounded chunk
        var readInCurrentChunk = 0L
        var consecutiveEmptyChunks = 0
        while (!isClosed) {
            while (bytesRemainingInCurrentChunk <= 0L) {
                if (isClosed) return C.RESULT_END_OF_INPUT
                if (totalStreamLength != C.LENGTH_UNSET.toLong() && currentPosition >= totalStreamLength) {
                    return C.RESULT_END_OF_INPUT
                }
                if (bytesToReadTotal != C.LENGTH_UNSET.toLong() && currentPosition >= (spec.position + bytesToReadTotal)) {
                    return C.RESULT_END_OF_INPUT
                }

                try {
                    currentUpstream?.close()
                } catch (_: Exception) {}
                currentUpstream = null

                val nextChunkLength = if (totalStreamLength != C.LENGTH_UNSET.toLong()) {
                    val remainingTotal = totalStreamLength - currentPosition
                    minOf(chunkSize, remainingTotal)
                } else if (bytesToReadTotal != C.LENGTH_UNSET.toLong()) {
                    val remainingTotal = (spec.position + bytesToReadTotal) - currentPosition
                    minOf(chunkSize, remainingTotal)
                } else {
                    chunkSize
                }

                if (nextChunkLength <= 0) {
                    return C.RESULT_END_OF_INPUT
                }

                val nextSpec = spec.buildUpon()
                    .setPosition(currentPosition)
                    .setLength(nextChunkLength)
                    .build()

                var attempts = 0
                var opened = false

                while (attempts < 4 && !opened) {
                    if (isClosed) return C.RESULT_END_OF_INPUT
                    attempts++
                    var nextUpstream: DataSource? = null
                    try {
                        val ds = upstreamFactory.createDataSource()
                        nextUpstream = ds
                        listeners.forEach { ds.addTransferListener(it) }
                        val chunkOpened = ds.open(nextSpec)
                        if (isClosed) {
                            runCatching { ds.close() }
                            return C.RESULT_END_OF_INPUT
                        }
                        currentUpstream = ds
                        bytesRemainingInCurrentChunk = if (chunkOpened > 0) chunkOpened else nextChunkLength
                        readInCurrentChunk = 0L
                        opened = true

                        if (totalStreamLength == C.LENGTH_UNSET.toLong()) {
                            val respHeaders = ds.responseHeaders
                            val crList = respHeaders["Content-Range"] ?: respHeaders["content-range"]
                            val cr = crList?.firstOrNull()
                            if (!cr.isNullOrBlank() && cr.contains("/")) {
                                val totalStr = cr.substringAfter("/").trim()
                                totalStreamLength = totalStr.toLongOrNull() ?: C.LENGTH_UNSET.toLong()
                            }
                        }
                    } catch (e: Exception) {
                        runCatching { nextUpstream?.close() }
                        if (isClosed) return C.RESULT_END_OF_INPUT
                        if (e is HttpDataSource.InvalidResponseCodeException &&
                            e.responseCode == 416 &&
                            currentPosition > spec.position
                        ) {
                            return C.RESULT_END_OF_INPUT
                        }
                        val nonTransientHttp = e is HttpDataSource.InvalidResponseCodeException &&
                            e.responseCode in setOf(403, 404, 410, 416)
                        if (nonTransientHttp || attempts >= 4) throw e
                        try {
                            val backoffMs = when (attempts) {
                                1 -> 180L
                                2 -> 450L
                                else -> 900L
                            }
                            Thread.sleep(backoffMs)
                        } catch (ie: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw java.io.InterruptedIOException("Stream retry interrupted").apply {
                                initCause(ie)
                            }
                        }
                        if (isClosed) return C.RESULT_END_OF_INPUT
                    }
                }
            }

            if (isClosed) return C.RESULT_END_OF_INPUT
            val toRead = minOf(length.toLong(), bytesRemainingInCurrentChunk).toInt()
            val bytesRead = currentUpstream?.read(buffer, offset, toRead) ?: C.RESULT_END_OF_INPUT

            if (bytesRead > 0) {
                bytesRemainingInCurrentChunk -= bytesRead
                currentPosition += bytesRead
                readInCurrentChunk += bytesRead
                consecutiveEmptyChunks = 0
                return bytesRead
            }

            // End of current bounded chunk: close it and advance to next chunk if more stream remains.
            bytesRemainingInCurrentChunk = 0L
            if (isClosed) return C.RESULT_END_OF_INPUT
            if (totalStreamLength != C.LENGTH_UNSET.toLong() && currentPosition >= totalStreamLength) {
                return C.RESULT_END_OF_INPUT
            }
            if (bytesToReadTotal != C.LENGTH_UNSET.toLong() && currentPosition >= (spec.position + bytesToReadTotal)) {
                return C.RESULT_END_OF_INPUT
            }
            if (readInCurrentChunk == 0L) {
                consecutiveEmptyChunks++
                if (totalStreamLength == C.LENGTH_UNSET.toLong() || consecutiveEmptyChunks >= 2) {
                    return C.RESULT_END_OF_INPUT
                }
            } else {
                consecutiveEmptyChunks = 0
            }
            readInCurrentChunk = 0L
        }
        return C.RESULT_END_OF_INPUT
    }

    override fun getUri(): Uri? = currentUpstream?.uri ?: originalDataSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        currentUpstream?.responseHeaders ?: emptyMap()

    override fun close() {
        if (!isClosed) {
            isClosed = true
            try {
                currentUpstream?.close()
            } catch (_: Exception) {}
            currentUpstream = null
            originalDataSpec = null
            bytesRemainingInCurrentChunk = 0L
        }
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE: Long = 512 * 1024L // 512 KB bounded chunk
    }
}

@OptIn(UnstableApi::class)
class BoundedRangeDataSourceFactory(
    private val upstreamFactory: DataSource.Factory,
    private val chunkSize: Long = BoundedRangeDataSource.DEFAULT_CHUNK_SIZE
) : DataSource.Factory {
    override fun createDataSource(): DataSource {
        return BoundedRangeDataSource(upstreamFactory, chunkSize)
    }
}
