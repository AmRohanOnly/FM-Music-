package com.fmmusic.client.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.fmmusic.client.model.MusicTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LocalAudioScanResult(
    val tracks: List<MusicTrack> = emptyList(),
    val discoveredFolders: List<String> = emptyList(),
    val hasPermission: Boolean = false
)

/**
 * Scans device audio via Android MediaStore and user-picked Storage Access Framework (SAF) folders.
 */
object LocalMusicRepository {
    private val supportedExtensions = setOf(
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "webm", "m4b"
    )

    fun hasAudioReadPermission(context: Context): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun formatTreeUriDisplayName(treeUriStr: String): String {
        val decoded = Uri.decode(treeUriStr)
        val afterColon = decoded.substringAfterLast(':', decoded)
        return afterColon.trim('/').ifBlank { "Selected Folder" }
    }

    suspend fun scanDeviceAudio(
        context: Context,
        selectedMediaFolders: Set<String> = emptySet(),
        customTreeUris: List<String> = emptyList()
    ): LocalAudioScanResult = withContext(Dispatchers.IO) {
        val hasPerm = hasAudioReadPermission(context)
        val discoveredFoldersSet = linkedSetOf<String>()
        val results = mutableListOf<MusicTrack>()
        val seenUris = mutableSetOf<String>()

        if (hasPerm) {
            scanMediaStoreAudio(
                context = context,
                selectedFolders = selectedMediaFolders,
                hasCustomTrees = customTreeUris.isNotEmpty(),
                discoveredFoldersOut = discoveredFoldersSet,
                tracksOut = results,
                seenUris = seenUris
            )
        }

        if (customTreeUris.isNotEmpty()) {
            for (rawTree in customTreeUris) {
                runCatching {
                    val treeUri = Uri.parse(rawTree)
                    scanSafDocumentTree(
                        context = context,
                        treeUri = treeUri,
                        tracksOut = results,
                        seenUris = seenUris
                    )
                }
            }
        }

        LocalAudioScanResult(
            tracks = results.sortedBy { it.title.lowercase() },
            discoveredFolders = discoveredFoldersSet.sorted(),
            hasPermission = hasPerm || customTreeUris.isNotEmpty()
        )
    }

    private fun scanMediaStoreAudio(
        context: Context,
        selectedFolders: Set<String>,
        hasCustomTrees: Boolean,
        discoveredFoldersOut: MutableSet<String>,
        tracksOut: MutableList<MusicTrack>,
        seenUris: MutableSet<String>
    ) {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.RELATIVE_PATH
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Audio.Media.DATA
        }

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(relCol)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.VOLUME_NAME)
            }
        }.toTypedArray()

        val selection = if (selectedFolders.isNotEmpty()) {
            "${MediaStore.Audio.Media.DURATION} >= 5000"
        } else {
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 15000"
        }
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val pathIdx = cursor.getColumnIndex(relCol)
                val volumeIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.VOLUME_NAME)
                } else {
                    -1
                }

                val filterByMediaFolders = selectedFolders.isNotEmpty()
                // If user picked only custom SAF trees and zero MediaStore folders, skip broad MediaStore dump
                val skipUnfilteredMediaStore = !filterByMediaFolders && hasCustomTrees

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idIdx)
                    val itemCollection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && volumeIdx >= 0) {
                        val volumeName = cursor.getString(volumeIdx)?.trim()
                        if (!volumeName.isNullOrBlank()) {
                            MediaStore.Audio.Media.getContentUri(volumeName)
                        } else {
                            collection
                        }
                    } else {
                        collection
                    }
                    val contentUri = ContentUris.withAppendedId(itemCollection, mediaId).toString()

                    val rawPath = if (pathIdx >= 0) cursor.getString(pathIdx).orEmpty() else ""
                    val folderLabel = normalizeMediaFolderLabel(rawPath)
                    if (folderLabel.isNotBlank()) {
                        discoveredFoldersOut.add(folderLabel)
                    }

                    if (skipUnfilteredMediaStore) continue
                    if (filterByMediaFolders && folderLabel !in selectedFolders) continue
                    if (!seenUris.add(contentUri)) continue

                    val displayName = cursor.getString(nameIdx).orEmpty()
                    val title = cursor.getString(titleIdx)
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: displayName.substringBeforeLast('.').ifBlank { "Local Audio" }

                    val artist = cursor.getString(artistIdx)
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: "Local Device"

                    val album = cursor.getString(albumIdx)
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: folderLabel.ifBlank { "Device Music" }

                    val durationSec = (cursor.getLong(durIdx) / 1000L).coerceAtLeast(1L)
                    val albumId = cursor.getLong(albumIdIdx)
                    val artUri = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && albumId > 0L) {
                        ContentUris.withAppendedId(
                            Uri.parse("content://media/external/audio/albumart"),
                            albumId
                        ).toString()
                    } else {
                        ""
                    }

                    tracksOut.add(
                        MusicTrack(
                            id = "local_ms_$mediaId",
                            title = title,
                            artist = artist,
                            album = album,
                            durationSeconds = durationSec,
                            vibe = folderLabel.ifBlank { "Local" },
                            youtubeId = "",
                            streamUrl = contentUri,
                            thumbnailUrl = artUri
                        )
                    )
                }
            }
        }
    }

    private fun normalizeMediaFolderLabel(rawPath: String): String {
        val clean = rawPath.replace('\\', '/').trim()
        if (clean.isBlank()) return "Device Audio"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            clean.trim('/').ifBlank { "Device Audio" }
        } else {
            val parent = clean.substringBeforeLast('/', "")
            val trimmedRoot = parent.removePrefix("/storage/emulated/0/")
            trimmedRoot.trim('/').ifBlank { "Device Audio" }
        }
    }

    private fun scanSafDocumentTree(
        context: Context,
        treeUri: Uri,
        tracksOut: MutableList<MusicTrack>,
        seenUris: MutableSet<String>
    ) {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val folderName = formatTreeUriDisplayName(treeUri.toString())
        val queue = ArrayDeque<String>()
        queue.add(rootDocId)
        var visitedDirs = 0

        while (queue.isNotEmpty() && visitedDirs < 64) {
            val currentDocId = queue.removeFirst()
            visitedDirs++
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )

            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)

                    while (cursor.moveToNext()) {
                        val docId = cursor.getString(idIdx) ?: continue
                        val displayName = cursor.getString(nameIdx).orEmpty()
                        val mime = cursor.getString(mimeIdx).orEmpty()

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.add(docId)
                            continue
                        }

                        val ext = displayName.substringAfterLast('.', "").lowercase()
                        if (!mime.startsWith("audio/") && ext !in supportedExtensions) continue

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
                        if (!seenUris.add(docUri)) continue

                        tracksOut.add(
                            extractSafAudioTrack(
                                context = context,
                                docUri = docUri,
                                fallbackTitle = displayName.substringBeforeLast('.').ifBlank { "Local Track" },
                                folderName = folderName
                            )
                        )
                    }
                }
            }
        }
    }

    private val safTrackCache = java.util.concurrent.ConcurrentHashMap<String, MusicTrack>()

    private fun extractSafAudioTrack(
        context: Context,
        docUri: String,
        fallbackTitle: String,
        folderName: String
    ): MusicTrack {
        val cacheKey = "$docUri|$folderName"
        safTrackCache[cacheKey]?.let { return it }

        var title = fallbackTitle
        var artist = "Local Device"
        var album = folderName
        var durationSec = 180L

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(docUri))
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()?.takeIf { it.isNotBlank() }?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()?.takeIf { it.isNotBlank() }?.let { album = it }
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            if (durMs > 1000L) {
                durationSec = durMs / 1000L
            }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }

        val track = MusicTrack(
            id = "local_saf_${docUri.hashCode().toUInt()}",
            title = title,
            artist = artist,
            album = album,
            durationSeconds = durationSec,
            vibe = folderName,
            youtubeId = "",
            streamUrl = docUri,
            thumbnailUrl = ""
        )
        safTrackCache[cacheKey] = track
        return track
    }
}
