package com.fmmusic.client.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StreamDiagnosticEntry(
    val timestampMs: Long,
    val videoId: String,
    val stage: String,
    val status: String,
    val elapsedMs: Long = 0L,
    val detail: String = ""
) {
    fun formattedLine(): String {
        val timeText = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestampMs))
        val durPart = if (elapsedMs > 0L) " ${elapsedMs}ms" else ""
        val detailPart = if (detail.isNotBlank()) " — $detail" else ""
        return "[$timeText] $videoId • $stage: $status$durPart$detailPart"
    }
}

/**
 * Thread-safe bounded ring buffer capturing recent stream extraction, prefetch,
 * and ExoPlayer recovery events for instant on-device diagnostics.
 */
object StreamDiagnosticsLog {
    const val MAX_ENTRIES = 30

    private val lock = Any()
    private val buffer = ArrayDeque<StreamDiagnosticEntry>(MAX_ENTRIES)
    private val mutableEvents = MutableStateFlow<List<StreamDiagnosticEntry>>(emptyList())
    val events: StateFlow<List<StreamDiagnosticEntry>> = mutableEvents.asStateFlow()

    fun record(
        videoId: String,
        stage: String,
        status: String,
        elapsedMs: Long = 0L,
        detail: String = ""
    ) {
        val cleanId = videoId.trim().ifBlank { "unknown" }
        val entry = StreamDiagnosticEntry(
            timestampMs = System.currentTimeMillis(),
            videoId = cleanId,
            stage = stage.trim(),
            status = status.trim(),
            elapsedMs = elapsedMs.coerceAtLeast(0L),
            detail = detail.trim().take(180)
        )
        synchronized(lock) {
            buffer.addFirst(entry)
            while (buffer.size > MAX_ENTRIES) {
                buffer.removeLast()
            }
            mutableEvents.value = buffer.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            mutableEvents.value = emptyList()
        }
    }

    fun formatForClipboard(limit: Int = 12): String {
        val snapshot = synchronized(lock) {
            buffer.take(limit.coerceIn(1, MAX_ENTRIES))
        }
        return if (snapshot.isEmpty()) {
            "No stream events recorded yet."
        } else {
            snapshot.joinToString("\n") { it.formattedLine() }
        }
    }
}
