package com.fmmusic.client.ui

import android.net.Uri
import android.os.Environment
import android.os.StatFs
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.fmmusic.client.MusicApplication
import com.fmmusic.client.model.AppFontOption
import com.fmmusic.client.model.DensityScalePref
import com.fmmusic.client.model.LyricsAnimPref
import com.fmmusic.client.model.MiniPlayerTypePref
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.PaletteStylePref
import com.fmmusic.client.model.PlaybackUiState
import com.fmmusic.client.model.PlayerBackgroundPref
import com.fmmusic.client.model.PlayerTypePref
import com.fmmusic.client.model.ThemeModePref
import com.fmmusic.client.model.ThumbnailStylePref
import com.fmmusic.client.model.UserPlaylist
import com.fmmusic.client.network.ImportedPlaylistResult
import com.fmmusic.client.network.PlaylistImportRepository
import com.fmmusic.client.network.VisitorSessionState
import com.fmmusic.client.update.AppUpdateUiState
import com.fmmusic.client.model.RadioTunerMode
import com.fmmusic.client.model.SoundCapsuleSummary
import com.fmmusic.client.network.HandoffPullResult
import com.fmmusic.client.network.LanPeerDevice
import com.fmmusic.client.network.StreamDiagnosticsLog
import com.fmmusic.client.update.ReleaseUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListeningHistorySheet(
    historyTracks: List<MusicTrack>,
    playCounts: Map<String, Int>,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onOpenTrackOptions: (MusicTrack) -> Unit,
    onOpenSoundCapsule: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Listening History",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Recently played sessions in chronological order",
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                }
                if (onOpenSoundCapsule != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(palette.accentContainer)
                            .border(1.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .clickable {
                                onDismiss()
                                onOpenSoundCapsule()
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Sound Capsule",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))

            if (historyTracks.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = palette.surfaceCard,
                    border = BorderStroke(1.dp, palette.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Your listening history is empty. Play any song on Home or Search to populate it.",
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(18.dp)
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(historyTracks, key = { "hist_${it.id}" }) { track ->
                        val plays = playCounts[track.id] ?: 1
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.surfaceCard)
                                .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
                                .clickable {
                                    onPlayTrack(track, listOf(track))
                                    onDismiss()
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TrackArtworkImage(
                                url = track.resolvedThumbnailUrl,
                                contentDescription = track.title,
                                modifier = Modifier.size(50.dp),
                                cornerRadius = 12.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${track.artist} • $plays plays",
                                    fontSize = 12.sp,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable { onOpenTrackOptions(track) },
                                contentAlignment = Alignment.Center
                            ) {
                                MoreVertIcon(modifier = Modifier.size(16.dp), tint = palette.textSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunitySocialSheet(
    curatedCommunityTracks: List<MusicTrack>,
    currentTrack: MusicTrack?,
    sessionState: VisitorSessionState,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onShareCurrentTrack: (MusicTrack) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Community & Live Picks",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.surfaceCard,
                border = BorderStroke(1.dp, palette.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = if (sessionState.isPublicBrowsingActive) "Connected to Public Feed" else "FM Music Community",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent
                    )
                    Text(
                        text = "Discover and share live music",
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                    if (currentTrack != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.accentContainer)
                                .clickable { onShareCurrentTrack(currentTrack) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Share Now Playing: ${currentTrack.title}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Text(
                text = "Community Featured Rotation",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(curatedCommunityTracks.take(8), key = { "comm_${it.id}" }) { track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
                            .clickable {
                                onPlayTrack(track, listOf(track))
                                onDismiss()
                            }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrackArtworkImage(
                            url = track.resolvedThumbnailUrl,
                            contentDescription = track.title,
                            modifier = Modifier.size(48.dp),
                            cornerRadius = 12.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.artist} • ${track.vibe}",
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        PlayIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundCapsuleSheet(
    capsule: SoundCapsuleSummary,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onOpenArtist: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val totalMins = (capsule.totalListeningSeconds / 60L).coerceAtLeast(0L)
    val hrs = totalMins / 60L
    val mins = totalMins % 60L
    val formattedTime = if (hrs > 0L) "${hrs}h ${mins}m" else "${mins}m"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("Your Sound Capsule", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text("Local listening recap across your device", fontSize = 12.sp, color = palette.textSecondary)
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.accentContainer,
                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.4f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(formattedTime, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = palette.accent)
                            Text("Listened", fontSize = 11.sp, color = palette.textSecondary)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.surfaceCard,
                        border = BorderStroke(1.dp, palette.borderSubtle),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${capsule.totalPlays}", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = palette.textPrimary)
                            Text("Plays", fontSize = 11.sp, color = palette.textSecondary)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.surfaceCard,
                        border = BorderStroke(1.dp, palette.borderSubtle),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${capsule.uniqueTracks}", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = palette.textPrimary)
                            Text("Songs", fontSize = 11.sp, color = palette.textSecondary)
                        }
                    }
                }
            }
            if (capsule.topArtists.isNotEmpty()) {
                item {
                    Text("Top Artists", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                }
                items(capsule.topArtists, key = { "cap_art_${it.artist}" }) { art ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                            .clickable {
                                onDismiss()
                                onOpenArtist(art.artist)
                            }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrackArtworkImage(
                            url = art.thumbnailUrl,
                            contentDescription = art.artist,
                            modifier = Modifier.size(44.dp),
                            cornerRadius = 22.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(art.artist, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${art.plays} plays", fontSize = 12.sp, color = palette.textSecondary)
                        }
                        ChevronRightIcon(modifier = Modifier.size(16.dp), tint = palette.textMuted)
                    }
                }
            }
            if (capsule.topSongs.isNotEmpty()) {
                item {
                    Text("Top Songs", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                }
                itemsIndexed(capsule.topSongs, key = { idx, it -> "cap_song_${idx}_${it.track.id}" }) { idx, item ->
                    val queue = capsule.topSongs.map { it.track }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                            .clickable {
                                onPlayTrack(item.track, queue)
                                onDismiss()
                            }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("#${idx + 1}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.accent, modifier = Modifier.width(28.dp))
                        TrackArtworkImage(
                            url = item.track.resolvedThumbnailUrl,
                            contentDescription = item.track.title,
                            modifier = Modifier.size(44.dp),
                            cornerRadius = 10.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.track.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.track.artist} • ${item.plays} plays", fontSize = 12.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                item {
                    Text("Play some music first to populate your Sound Capsule.", fontSize = 13.sp, color = palette.textSecondary)
                }
            }
            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WifiHandoffSheet(
    savedPeerUrl: String,
    currentTrack: MusicTrack?,
    queue: List<MusicTrack>,
    positionSec: Int,
    playlists: List<com.fmmusic.client.model.UserPlaylist>,
    onDiscoverPeers: suspend () -> List<LanPeerDevice>,
    onSavePeerUrl: (String) -> Unit,
    onSendPlay: suspend (String, MusicTrack, List<MusicTrack>, Int) -> Boolean,
    onSendPlaylists: suspend (String, List<com.fmmusic.client.model.UserPlaylist>) -> Boolean,
    onPullState: suspend (String) -> HandoffPullResult?,
    onApplyPulledState: (HandoffPullResult) -> Unit,
    onStatusMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val scope = rememberCoroutineScope()
    var peerUrlInput by remember(savedPeerUrl) { mutableStateOf(savedPeerUrl) }
    var discoveredPeers by remember { mutableStateOf<List<LanPeerDevice>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        isScanning = true
        discoveredPeers = runCatching { onDiscoverPeers() }.getOrDefault(emptyList())
        if (peerUrlInput.isBlank() && discoveredPeers.isNotEmpty()) {
            peerUrlInput = discoveredPeers.first().url
            onSavePeerUrl(peerUrlInput)
        }
        isScanning = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Wi-Fi Handoff (PC / Mac)", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Text("Beam playback or sync playlists with FM Music Desktop on your local Wi-Fi.", fontSize = 12.sp, color = palette.textSecondary)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = peerUrlInput,
                    onValueChange = { peerUrlInput = it },
                    label = { Text("Desktop Wi-Fi URL (e.g. http://192.168.1.42:41337)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.borderSubtle,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary
                    )
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !isScanning,
                    onClick = {
                        scope.launch {
                            isScanning = true
                            discoveredPeers = runCatching { onDiscoverPeers() }.getOrDefault(emptyList())
                            if (discoveredPeers.isNotEmpty()) {
                                peerUrlInput = discoveredPeers.first().url
                                onSavePeerUrl(peerUrlInput)
                                onStatusMessage("Found ${discoveredPeers.first().deviceName}")
                            } else {
                                onStatusMessage("No desktop responder found; enter LAN URL shown in Desktop Settings")
                            }
                            isScanning = false
                        }
                    },
                    border = BorderStroke(1.dp, palette.borderSubtle)
                ) {
                    Text(if (isScanning) "Scanning..." else "Scan Wi-Fi", color = palette.textPrimary, fontSize = 12.sp)
                }

                if (discoveredPeers.isNotEmpty()) {
                    discoveredPeers.take(2).forEach { peer ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.accentContainer)
                                .clickable {
                                    peerUrlInput = peer.url
                                    onSavePeerUrl(peer.url)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(peer.deviceName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                        }
                    }
                }
            }

            Button(
                enabled = !isBusy && peerUrlInput.isNotBlank() && currentTrack != null,
                onClick = {
                    val targetUrl = peerUrlInput.trim()
                    onSavePeerUrl(targetUrl)
                    val track = currentTrack ?: return@Button
                    scope.launch {
                        isBusy = true
                        val ok = onSendPlay(targetUrl, track, queue, positionSec)
                        isBusy = false
                        onStatusMessage(if (ok) "Sent \"${track.title}\" to PC/Mac" else "Could not reach PC/Mac on Wi-Fi")
                        if (ok) onDismiss()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Play This Track & Queue on PC / Mac", fontWeight = FontWeight.Bold)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    enabled = !isBusy && peerUrlInput.isNotBlank(),
                    onClick = {
                        val targetUrl = peerUrlInput.trim()
                        onSavePeerUrl(targetUrl)
                        scope.launch {
                            isBusy = true
                            val res = onPullState(targetUrl)
                            isBusy = false
                            if (res != null && res.track != null) {
                                onApplyPulledState(res)
                                onStatusMessage("Pulled playback from ${res.deviceName}")
                                onDismiss()
                            } else {
                                onStatusMessage("Nothing active on PC/Mac or unreachable")
                            }
                        }
                    },
                    border = BorderStroke(1.dp, palette.borderSubtle),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Pull from PC/Mac", fontSize = 12.sp, color = palette.textPrimary)
                }

                OutlinedButton(
                    enabled = !isBusy && peerUrlInput.isNotBlank() && playlists.isNotEmpty(),
                    onClick = {
                        val targetUrl = peerUrlInput.trim()
                        onSavePeerUrl(targetUrl)
                        scope.launch {
                            isBusy = true
                            val ok = onSendPlaylists(targetUrl, playlists)
                            isBusy = false
                            onStatusMessage(if (ok) "Synced ${playlists.size} playlist(s) to PC/Mac" else "Playlist sync failed")
                        }
                    },
                    border = BorderStroke(1.dp, palette.borderSubtle),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Send Playlists (${playlists.size})", fontSize = 12.sp, color = palette.textPrimary)
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

private enum class SettingsPage(
    val title: String,
    val subtitle: String
) {
    DIRECTORY("Settings", "Appearance, playback, equalizer, downloads & backups"),
    APPEARANCE("Appearance & Theme", "Themes, dynamic accents, artwork & home shelves"),
    PLAYBACK("Playback & Audio", "Crossfade, speed, normalization, lyrics & handoff"),
    EQUALIZER("Equalizer", "5-band frequency filter & saved presets"),
    LIBRARY_DOWNLOADS("Library & Downloads", "Offline files, failed retries, cache & history"),
    BACKUPS("Backups & Restore", "Portable JSON export, merge or replace restore"),
    UPDATES_DIAGNOSTICS("Updates & Diagnostics", "App updates, permissions & audio engine status")
}

private data class SettingsSearchItem(
    val title: String,
    val subtitle: String,
    val keywords: String,
    val targetPage: SettingsPage,
    val directAction: String? = null
)

private val SettingsSearchIndex = listOf(
    SettingsSearchItem("Statistics & Wrapped", "Listening heatmap, top artists & shareable cards", "stats wrapped summary analytics history", SettingsPage.DIRECTORY, "WRAPPED"),
    SettingsSearchItem("Sound Capsule", "Listening highlights & top vibes", "sound capsule stats top songs", SettingsPage.DIRECTORY, "CAPSULE"),
    SettingsSearchItem("Theme & Colors", "Expressive, Glass, Cream & accent palette", "theme dark light glass cream color accent hex dynamic", SettingsPage.APPEARANCE),
    SettingsSearchItem("Theme Mode", "Auto, Light, Dark & Pure Black", "theme mode auto light dark pure black amoled oled", SettingsPage.APPEARANCE),
    SettingsSearchItem("Palette Style", "Tonal Spot, Dynamic, Vibrant, Neutral, Monochrome, Content", "palette style tonal vibrant monochrome neutral content dynamic", SettingsPage.APPEARANCE),
    SettingsSearchItem("App Font & Density", "Google Sans Flex, System font & display scale", "font typography google sans system density compact large scale", SettingsPage.APPEARANCE),
    SettingsSearchItem("Navigation & Chrome", "Floating bottom bar, slim nav & floating top bar", "floating bottom nav slim top bar chrome header", SettingsPage.APPEARANCE),
    SettingsSearchItem("Haptic Feedback", "Tactile feedback on controls, sliders & gestures", "haptics vibration tactile feedback", SettingsPage.APPEARANCE),
    SettingsSearchItem("Player Style", "Modern, Classic & Vintage Now Playing layouts", "player style modern classic vintage layout", SettingsPage.APPEARANCE),
    SettingsSearchItem("Player Background", "Liquid, blurred artwork, animated gradient & solid", "player background liquid blur gradient solid artwork", SettingsPage.APPEARANCE),
    SettingsSearchItem("Thumbnail Style", "Fullscreen bleed or compact rounded artwork", "thumbnail artwork fullscreen compact card", SettingsPage.APPEARANCE),
    SettingsSearchItem("Mini Player Type", "Expressive, Modern & Vintage mini player", "mini player expressive modern vintage bar", SettingsPage.APPEARANCE),
    SettingsSearchItem("Seekbar Slider Style", "Squiggly, wavy, metro, slim, linear & buffered", "slider seekbar progress squiggly wavy metro slim linear thickness", SettingsPage.APPEARANCE),
    SettingsSearchItem("Player Actions Placement", "Move utility actions to bottom thumb reach", "player actions bottom thumb reach controls", SettingsPage.APPEARANCE),
    SettingsSearchItem("Home Shelves & Startup", "Startup tab, Continue, Mixes, Charts & Moods", "home shelves startup tab continue mixes charts moods search artists", SettingsPage.APPEARANCE),
    SettingsSearchItem("Dynamic Island Capsule", "Floating playback capsule across apps", "dynamic island overlay capsule floating", SettingsPage.APPEARANCE),
    SettingsSearchItem("Widgets & Auto", "Home screen widgets (Pill, Expressive, Turntable) & Android Auto", "widgets home screen pill expressive turntable android auto car media", SettingsPage.APPEARANCE),
    SettingsSearchItem("Transition Editor", "Custom transition presets & dual-deck mix curve", "transition editor automix blend dissolve melt rise slam surge wave afterglow crossfade", SettingsPage.PLAYBACK),
    SettingsSearchItem("Crossfade & Speed", "Smooth song transitions & playback rate", "crossfade speed tempo transition playback rate", SettingsPage.PLAYBACK),
    SettingsSearchItem("Volume Normalization", "Keep loudness balanced across tracks", "volume normalization loudness balance audio", SettingsPage.PLAYBACK),
    SettingsSearchItem("Loudness Level", "Off, Balanced (-14 dB) & Aggressive (-7 dB)", "loudness level boost volume balanced aggressive enhancer", SettingsPage.PLAYBACK),
    SettingsSearchItem("Tempo & Pitch", "Independent speed, pitch semitones, Nightcore & Slowed", "tempo pitch speed semitones nightcore slowed playback rate", SettingsPage.PLAYBACK),
    SettingsSearchItem("Skip Silence & Segments", "Trim pauses & skip non-music intros", "skip silence sponsorblock intro outro segments", SettingsPage.PLAYBACK),
    SettingsSearchItem("Swipe Song Gesture", "Swipe rows to play next or add to queue", "swipe song gesture queue play next row", SettingsPage.PLAYBACK),
    SettingsSearchItem("Lyrics Animation Style", "Off, Simple, Apple, Braccato & Expressive", "lyrics animation style apple braccato expressive simple off", SettingsPage.PLAYBACK),
    SettingsSearchItem("Lyrics Size, Align & Offset", "Text scale, left/center align & timing sync", "lyrics size alignment offset timing sync", SettingsPage.PLAYBACK),
    SettingsSearchItem("Sleep Timer", "Pause playback automatically after a timer", "sleep timer stop pause", SettingsPage.PLAYBACK, "TIMER"),
    SettingsSearchItem("Wi-Fi Handoff", "Beam playback & playlists on local Wi-Fi", "wifi handoff desktop pc mac beam", SettingsPage.PLAYBACK, "HANDOFF"),
    SettingsSearchItem("Equalizer", "5-band EQ filter & audio presets", "equalizer eq bass treble preset bands", SettingsPage.EQUALIZER),
    SettingsSearchItem("Downloads & Cache", "Offline files, failed retries & local folders", "downloads offline cache local folders retry history", SettingsPage.LIBRARY_DOWNLOADS),
    SettingsSearchItem("Backups & Restore", "Export JSON backup, merge or replace restore", "backup restore export import json library", SettingsPage.BACKUPS),
    SettingsSearchItem("Updates & Diagnostics", "App updates, permissions & stream log", "updates diagnostics log permissions version", SettingsPage.UPDATES_DIAGNOSTICS),
    SettingsSearchItem("Advanced Endpoints", "Optional custom server URLs & scrobbling token", "advanced endpoints custom server wss listen together recognition api scrobbling token", SettingsPage.DIRECTORY)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSettingsSheet(
    sessionState: VisitorSessionState,
    historyCount: Int,
    totalPlays: Int,
    favoriteCount: Int,
    downloadCount: Int,
    dynamicColorEnabled: Boolean,
    notificationsAllowed: Boolean,
    dynamicIslandEnabled: Boolean = false,
    overlayAllowed: Boolean = true,
    updateState: AppUpdateUiState,
    onToggleDynamicColor: (Boolean) -> Unit,
    onOpenThemePicker: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onEnableNotifications: () -> Unit,
    onToggleDynamicIsland: (Boolean) -> Unit = {},
    onOpenImportPlaylist: () -> Unit = {},
    onOpenLocalSongs: () -> Unit = {},
    onOpenSleepTimer: () -> Unit = {},
    onOpenSoundCapsule: () -> Unit = {},
    onOpenHandoff: () -> Unit = {},
    onOpenUpdatesDialog: () -> Unit,
    onDismiss: () -> Unit,
    cachedSizeBytes: Long = 0L,
    onOpenWrapped: () -> Unit = {}
) {
    val palette = LocalAppPalette.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val app = MusicApplication.instance

    val currentThemeId by app.currentThemeId.collectAsState()
    val currentAccentHex by app.currentAccentHex.collectAsState()
    val artworkStyle by app.artworkStyle.collectAsState()
    val crossfadeSeconds by app.crossfadeSeconds.collectAsState()
    val mixTransitionPreset by app.mixTransitionPreset.collectAsState()
    val mixTransitionSeconds by app.mixTransitionSeconds.collectAsState()
    val listenTogetherServerUrl by app.listenTogetherServerUrl.collectAsState()
    val recognitionApiUrl by app.recognitionApiUrl.collectAsState()
    val scrobbleEndpointToken by app.scrobbleEndpointToken.collectAsState()
    val playbackSpeed by app.playbackSpeed.collectAsState()
    val sponsorBlockEnabled by app.sponsorBlockEnabled.collectAsState()
    val skipSilenceEnabled by app.skipSilenceEnabled.collectAsState()
    val loudnessLevel by app.loudnessLevel.collectAsState()
    val tempoSpeed by app.tempoSpeed.collectAsState()
    val pitchSemitones by app.pitchSemitones.collectAsState()
    val loudnessNormEnabled by app.loudnessNormalizationEnabled.collectAsState()
    val autoSyncWifiOnly by app.autoSyncWifiOnly.collectAsState()
    val hapticEnabled by app.hapticFeedbackEnabled.collectAsState()
    val hapticsEnabled by app.hapticsEnabled.collectAsState()
    val themeMode by app.themeMode.collectAsState()
    val paletteStyle by app.paletteStyle.collectAsState()
    val densityScale by app.densityScale.collectAsState()
    val appFont by app.appFont.collectAsState()
    val floatingBottomNav by app.floatingBottomNav.collectAsState()
    val slimBottomNav by app.slimBottomNav.collectAsState()
    val floatingTopBar by app.floatingTopBar.collectAsState()
    val playerType by app.playerType.collectAsState()
    val playerBgStyle by app.playerBgStyle.collectAsState()
    val thumbnailStyle by app.thumbnailStyle.collectAsState()
    val miniPlayerType by app.miniPlayerType.collectAsState()
    val sliderStyle by app.sliderStyle.collectAsState()
    val sliderThickness by app.sliderThickness.collectAsState()
    val lyricsAnimStyle by app.lyricsAnimStyle.collectAsState()
    val playerActionsAtBottom by app.playerActionsAtBottom.collectAsState()
    val swipeSongGesture by app.swipeSongGesture.collectAsState()
    val appHaptics = LocalAppHaptics.current
    val startupTab by app.startupTab.collectAsState()
    val showContinue by app.showContinueListening.collectAsState()
    val showMixes by app.showPersonalMixes.collectAsState()
    val showCharts by app.showRegionalCharts.collectAsState()
    val showMoods by app.showMoodTiles.collectAsState()
    val showSearchTopArtists by app.showSearchTopArtists.collectAsState()
    val searchTopArtistsCount by app.searchTopArtistsCount.collectAsState()
    val lyricsFontScale by app.lyricsFontScale.collectAsState()
    val lyricsAlign by app.lyricsAlign.collectAsState()
    val lyricsOffsetMs by app.lyricsOffsetMs.collectAsState()
    val playlists by app.playlists.collectAsState()
    val favoriteTracksMap by app.favoriteTracks.collectAsState()
    val listeningHistoryList by app.listeningHistory.collectAsState()
    val followedArtists by app.followedArtists.collectAsState()
    val blockedTrackIds by app.blockedTrackIds.collectAsState()
    val blockedArtists by app.blockedArtists.collectAsState()
    val continueListening by app.continueListening.collectAsState()
    val failedDownloads by app.failedDownloads.collectAsState()
    val lastDownloadError by app.lastDownloadError.collectAsState()
    val playbackState by app.playbackManager.state.collectAsState()
    val streamDiagnostics by StreamDiagnosticsLog.events.collectAsState()

    var currentPage by remember { mutableStateOf(SettingsPage.DIRECTORY) }
    var searchQuery by remember { mutableStateOf("") }
    var replaceOnRestore by remember { mutableStateOf(false) }
    var backupStatusText by remember { mutableStateOf<String?>(null) }
    var backupIsError by remember { mutableStateOf(false) }
    var customHexInput by remember(currentAccentHex) { mutableStateOf(currentAccentHex) }
    var hexValidationError by remember { mutableStateOf<String?>(null) }
    var displayCacheBytes by remember(cachedSizeBytes) { mutableStateOf(cachedSizeBytes) }
    var cacheStatusText by remember { mutableStateOf<String?>(null) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var copiedDiagnostics by remember { mutableStateOf(false) }
    var showTransitionEditor by remember { mutableStateOf(false) }
    var showAdvancedEndpoints by remember { mutableStateOf(false) }
    var listenTogetherInput by remember(listenTogetherServerUrl) { mutableStateOf(listenTogetherServerUrl) }
    var recognitionUrlInput by remember(recognitionApiUrl) { mutableStateOf(recognitionApiUrl) }
    var scrobbleTokenInput by remember(scrobbleEndpointToken) { mutableStateOf(scrobbleEndpointToken) }
    var revealScrobbleToken by remember { mutableStateOf(false) }
    var endpointsStatusMessage by remember { mutableStateOf<String?>(null) }
    var endpointsStatusIsError by remember { mutableStateOf(false) }

    LaunchedEffect(currentPage) {
        if (currentPage == SettingsPage.LIBRARY_DOWNLOADS || currentPage == SettingsPage.UPDATES_DIAGNOSTICS) {
            displayCacheBytes = withContext(Dispatchers.IO) {
                runCatching { app.mediaCache.cacheSpace }.getOrDefault(displayCacheBytes)
            }
        }
    }

    BackHandler(enabled = currentPage != SettingsPage.DIRECTORY) {
        currentPage = SettingsPage.DIRECTORY
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val json = app.exportBackupJson()
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Unable to open destination file.")
            }.onSuccess {
                backupIsError = false
                backupStatusText = "Full backup exported (library, history, resume & settings)."
            }.onFailure { err ->
                backupIsError = true
                backupStatusText = "Export failed: ${err.message ?: "unknown error"}"
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                    it.readText()
                }.orEmpty()
                app.importBackupJson(text, replaceExisting = replaceOnRestore)
            }.onSuccess { (likes, importedPls) ->
                backupIsError = false
                val modeLabel = if (replaceOnRestore) "Replaced" else "Merged"
                backupStatusText = "$modeLabel backup: $likes liked songs, $importedPls playlist updates & settings restored."
            }.onFailure { err ->
                backupIsError = true
                backupStatusText = "Invalid backup JSON: ${err.message ?: "parse error"}"
            }
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            // Sticky Multi-Page Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (currentPage != SettingsPage.DIRECTORY) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, CircleShape)
                            .clickable { currentPage = SettingsPage.DIRECTORY },
                        contentAlignment = Alignment.Center
                    ) {
                        BackArrowIcon(modifier = Modifier.size(18.dp), tint = palette.textPrimary)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentPage.title,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = currentPage.subtitle,
                        fontSize = 11.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.surfaceCard)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "v${updateState.currentVersionName}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            AnimatedContent(
                targetState = currentPage,
                transitionSpec = {
                    if (targetState != SettingsPage.DIRECTORY && initialState == SettingsPage.DIRECTORY) {
                        (slideInHorizontally(tween(200)) { it / 5 } + fadeIn(tween(170))) togetherWith
                            (slideOutHorizontally(tween(200)) { -it / 8 } + fadeOut(tween(130)))
                    } else {
                        (slideInHorizontally(tween(190)) { -it / 6 } + fadeIn(tween(170))) togetherWith
                            (slideOutHorizontally(tween(190)) { it / 5 } + fadeOut(tween(130)))
                    }
                },
                label = "settingsSubpageTransition"
            ) { page ->
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (page) {
                        SettingsPage.DIRECTORY -> {
                            item {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = {
                                        Text(
                                            text = "Search settings...",
                                            color = palette.textMuted,
                                            fontSize = 13.sp
                                        )
                                    },
                                    leadingIcon = {
                                        SearchIcon(
                                            modifier = Modifier.size(16.dp),
                                            tint = if (searchQuery.isNotBlank()) palette.accent else palette.textMuted
                                        )
                                    },
                                    trailingIcon = if (searchQuery.isNotBlank()) {
                                        {
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        appHaptics.perform(HapticEvent.PRESS)
                                                        searchQuery = ""
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                CloseIcon(
                                                    modifier = Modifier.size(13.dp),
                                                    tint = palette.textSecondary
                                                )
                                            }
                                        }
                                    } else null,
                                    singleLine = true,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = palette.textPrimary,
                                        unfocusedTextColor = palette.textPrimary,
                                        focusedContainerColor = palette.surfaceCard,
                                        unfocusedContainerColor = palette.surfaceCard,
                                        focusedBorderColor = palette.accent,
                                        unfocusedBorderColor = palette.borderSubtle
                                    )
                                )
                            }

                            val trimmedQuery = searchQuery.trim()
                            if (trimmedQuery.isNotEmpty()) {
                                val matches = SettingsSearchIndex.filter { item ->
                                    item.title.contains(trimmedQuery, ignoreCase = true) ||
                                        item.subtitle.contains(trimmedQuery, ignoreCase = true) ||
                                        item.keywords.contains(trimmedQuery, ignoreCase = true) ||
                                        item.targetPage.title.contains(trimmedQuery, ignoreCase = true)
                                }
                                if (matches.isEmpty()) {
                                    item {
                                        GroupedSectionCard(containerColor = palette.surfaceCard) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(18.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = "No matching settings",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = palette.textPrimary
                                                )
                                                Text(
                                                    text = "Try \"theme\", \"slider\", \"lyrics\", \"haptics\" or \"wrapped\"",
                                                    fontSize = 12.sp,
                                                    color = palette.textSecondary
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    itemsIndexed(
                                        items = matches,
                                        key = { idx, item -> "ssearch_${idx}_${item.title}" }
                                    ) { idx, item ->
                                        GroupedSectionCard(
                                            index = idx,
                                            count = matches.size,
                                            containerColor = palette.surfaceCard
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        appHaptics.perform(HapticEvent.PRESS)
                                                        searchQuery = ""
                                                        when (item.directAction) {
                                                            "WRAPPED" -> {
                                                                onDismiss()
                                                                onOpenWrapped()
                                                            }
                                                            "CAPSULE" -> {
                                                                onDismiss()
                                                                onOpenSoundCapsule()
                                                            }
                                                            "TIMER" -> {
                                                                onDismiss()
                                                                onOpenSleepTimer()
                                                            }
                                                            "HANDOFF" -> {
                                                                onDismiss()
                                                                onOpenHandoff()
                                                            }
                                                            else -> currentPage = item.targetPage
                                                        }
                                                    }
                                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = item.title,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = palette.textPrimary
                                                    )
                                                    Text(
                                                        text = item.subtitle,
                                                        fontSize = 11.sp,
                                                        color = palette.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                if (item.directAction == null) {
                                                    Text(
                                                        text = item.targetPage.title.substringBefore(" &"),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = palette.accent
                                                    )
                                                }
                                                ChevronRightIcon(
                                                    modifier = Modifier.size(15.dp),
                                                    tint = palette.textMuted
                                                )
                                            }
                                        }
                                    }
                                }
                                item { Spacer(modifier = Modifier.height(16.dp)) }
                            } else {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = palette.surfaceCard,
                                    border = BorderStroke(1.dp, palette.borderSubtle),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Listening Snapshot",
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.textPrimary
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(palette.accentContainer)
                                                    .clickable {
                                                        onDismiss()
                                                        onOpenSoundCapsule()
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                            ) {
                                                Text(
                                                    text = "Sound Capsule",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = palette.accent
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            StatPillColumn("Plays", totalPlays.toString(), Modifier.weight(1f))
                                            StatPillColumn("History", historyCount.toString(), Modifier.weight(1f))
                                            StatPillColumn("Liked", favoriteCount.toString(), Modifier.weight(1f))
                                            StatPillColumn("Offline", downloadCount.toString(), Modifier.weight(1f))
                                        }
                                    }
                                }
                            }

                            item {
                                GroupedSectionCard(containerColor = palette.accentContainer) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .springClickable(pressedScale = 0.98f, haptic = false) {
                                                appHaptics.perform(HapticEvent.PRESS)
                                                onDismiss()
                                                onOpenWrapped()
                                            }
                                            .padding(horizontal = 14.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(palette.accent),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            ChartIcon(
                                                modifier = Modifier.size(20.dp),
                                                tint = palette.onAccent
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Statistics & Wrapped",
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = palette.textPrimary
                                            )
                                            Text(
                                                text = "Activity heatmap, top artists & shareable story cards",
                                                fontSize = 12.sp,
                                                color = palette.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        ChevronRightIcon(
                                            modifier = Modifier.size(16.dp),
                                            tint = palette.accent
                                        )
                                    }
                                }
                            }

                            item {
                                SettingsDirectoryRow(
                                    title = "Appearance & Theme",
                                    subtitle = "${palette.theme.name} • ${if (dynamicColorEnabled) "Dynamic Color" else currentAccentHex}",
                                    onClick = { currentPage = SettingsPage.APPEARANCE }
                                ) {
                                    PaletteIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                                }
                            }

                            item {
                                SettingsDirectoryRow(
                                    title = "Playback & Audio",
                                    subtitle = "Crossfade ${if (crossfadeSeconds == 0) "Off" else "${crossfadeSeconds}s"} • ${String.format(java.util.Locale.US, "%.2f", tempoSpeed).trimEnd('0').trimEnd('.')}x • Lyrics",
                                    onClick = { currentPage = SettingsPage.PLAYBACK }
                                ) {
                                    SettingsIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                                }
                            }

                            item {
                                SettingsDirectoryRow(
                                    title = "Equalizer",
                                    subtitle = if (MusicEqualizerController.isEnabled) {
                                        "On • ${MusicEqualizerController.selectedPresetName}"
                                    } else {
                                        "Bypassed • ${MusicEqualizerController.selectedPresetName}"
                                    },
                                    onClick = { currentPage = SettingsPage.EQUALIZER }
                                ) {
                                    EqualizerIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                                }
                            }

                            item {
                                val dlSubtitle = if (failedDownloads.isNotEmpty()) {
                                    "${failedDownloads.size} download error(s) — tap to retry • $downloadCount offline"
                                } else {
                                    val mb = displayCacheBytes / (1024f * 1024f)
                                    "$downloadCount offline • ${"%.1f".format(java.util.Locale.US, mb)} MB cache • Local folders"
                                }
                                SettingsDirectoryRow(
                                    title = "Library & Downloads",
                                    subtitle = dlSubtitle,
                                    badgeText = if (failedDownloads.isNotEmpty()) "${failedDownloads.size} Retry" else null,
                                    badgeIsAlert = failedDownloads.isNotEmpty(),
                                    onClick = { currentPage = SettingsPage.LIBRARY_DOWNLOADS }
                                ) {
                                    DownloadIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                                }
                            }

                            item {
                                SettingsDirectoryRow(
                                    title = "Backups & Restore",
                                    subtitle = "$favoriteCount liked • ${playlists.size} playlists • ${continueListening.size} resume",
                                    onClick = { currentPage = SettingsPage.BACKUPS }
                                ) {
                                    FolderIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                                }
                            }

                            item {
                                SettingsDirectoryRow(
                                    title = "App Updates & Diagnostics",
                                    subtitle = if (updateState.availableUpdate != null) {
                                        "Update v${updateState.availableUpdate.versionName} ready"
                                    } else {
                                        "v${updateState.currentVersionName} • Permissions & Engine"
                                    },
                                    badgeText = if (updateState.availableUpdate != null) "New" else null,
                                    badgeIsAlert = false,
                                    onClick = { currentPage = SettingsPage.UPDATES_DIAGNOSTICS }
                                ) {
                                    CacheSyncIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                                }
                            }

                            item {
                                val configuredCount = listOf(
                                    listenTogetherServerUrl,
                                    recognitionApiUrl,
                                    scrobbleEndpointToken
                                ).count { it.isNotBlank() }
                                GroupedSectionCard(containerColor = palette.surfaceCard) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    appHaptics.perform(HapticEvent.PRESS)
                                                    showAdvancedEndpoints = !showAdvancedEndpoints
                                                    endpointsStatusMessage = null
                                                }
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(palette.surfaceElevated)
                                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(12.dp)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                SettingsIcon(modifier = Modifier.size(18.dp), tint = palette.textSecondary)
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Advanced Endpoints",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = palette.textPrimary
                                                )
                                                Text(
                                                    text = if (configuredCount > 0) {
                                                        "Optional · $configuredCount configured locally"
                                                    } else {
                                                        "Optional · Custom servers & scrobbling token"
                                                    },
                                                    fontSize = 11.sp,
                                                    color = palette.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (configuredCount > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(50))
                                                        .background(palette.accentContainer)
                                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                                ) {
                                                    Text(
                                                        text = "$configuredCount Set",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = palette.accent,
                                                        style = FmTabularNumberStyle
                                                    )
                                                }
                                            }
                                            ChevronRightIcon(
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .rotate(if (showAdvancedEndpoints) 90f else 0f),
                                                tint = palette.textMuted
                                            )
                                        }

                                        if (showAdvancedEndpoints) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Text(
                                                    text = "Leave blank to disable. Values stay on this device only and are never included in plain backup exports.",
                                                    fontSize = 11.sp,
                                                    color = palette.textSecondary
                                                )
                                                OutlinedTextField(
                                                    value = listenTogetherInput,
                                                    onValueChange = {
                                                        listenTogetherInput = it
                                                        endpointsStatusMessage = null
                                                    },
                                                    label = { Text("Listen Together server (wss://)", fontSize = 12.sp) },
                                                    placeholder = { Text("wss://server.example/ws or ws://192.168.1.10:8080", fontSize = 11.sp, color = palette.textMuted) },
                                                    singleLine = true,
                                                    modifier = Modifier.fillMaxWidth(),
                                                    colors = OutlinedTextFieldDefaults.colors(
                                                        focusedTextColor = palette.textPrimary,
                                                        unfocusedTextColor = palette.textPrimary,
                                                        focusedBorderColor = palette.accent,
                                                        unfocusedBorderColor = palette.borderSubtle
                                                    )
                                                )
                                                OutlinedTextField(
                                                    value = recognitionUrlInput,
                                                    onValueChange = {
                                                        recognitionUrlInput = it
                                                        endpointsStatusMessage = null
                                                    },
                                                    label = { Text("Audio Recognition API URL", fontSize = 12.sp) },
                                                    placeholder = { Text("https://api.example/recognize", fontSize = 11.sp, color = palette.textMuted) },
                                                    singleLine = true,
                                                    modifier = Modifier.fillMaxWidth(),
                                                    colors = OutlinedTextFieldDefaults.colors(
                                                        focusedTextColor = palette.textPrimary,
                                                        unfocusedTextColor = palette.textPrimary,
                                                        focusedBorderColor = palette.accent,
                                                        unfocusedBorderColor = palette.borderSubtle
                                                    )
                                                )
                                                OutlinedTextField(
                                                    value = scrobbleTokenInput,
                                                    onValueChange = {
                                                        scrobbleTokenInput = it
                                                        endpointsStatusMessage = null
                                                    },
                                                    label = { Text("Scrobbling token", fontSize = 12.sp) },
                                                    placeholder = { Text("Optional user-supplied token", fontSize = 11.sp, color = palette.textMuted) },
                                                    singleLine = true,
                                                    visualTransformation = if (revealScrobbleToken) {
                                                        VisualTransformation.None
                                                    } else {
                                                        PasswordVisualTransformation()
                                                    },
                                                    trailingIcon = {
                                                        TextButton(
                                                            onClick = { revealScrobbleToken = !revealScrobbleToken },
                                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                                        ) {
                                                            Text(
                                                                text = if (revealScrobbleToken) "Hide" else "Show",
                                                                fontSize = 11.sp,
                                                                color = palette.accent
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    colors = OutlinedTextFieldDefaults.colors(
                                                        focusedTextColor = palette.textPrimary,
                                                        unfocusedTextColor = palette.textPrimary,
                                                        focusedBorderColor = palette.accent,
                                                        unfocusedBorderColor = palette.borderSubtle
                                                    )
                                                )
                                                endpointsStatusMessage?.let { msg ->
                                                    Text(
                                                        text = msg,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = if (endpointsStatusIsError) Color(0xFFFF8A9B) else palette.accent
                                                    )
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Button(
                                                        onClick = {
                                                            val trimmedLt = listenTogetherInput.trim().trimEnd('/')
                                                            val trimmedRec = recognitionUrlInput.trim().trimEnd('/')
                                                            val trimmedTok = scrobbleTokenInput.trim()
                                                            when {
                                                                !MusicApplication.isValidListenTogetherUrl(trimmedLt) -> {
                                                                    endpointsStatusIsError = true
                                                                    endpointsStatusMessage = "Listen Together URL must use wss://, local ws://, or be blank."
                                                                }
                                                                !MusicApplication.isValidRecognitionApiUrl(trimmedRec) -> {
                                                                    endpointsStatusIsError = true
                                                                    endpointsStatusMessage = "Audio Recognition API URL must use https:// or be blank."
                                                                }
                                                                else -> {
                                                                    appHaptics.perform(HapticEvent.CONFIRM)
                                                                    app.setListenTogetherServerUrl(trimmedLt)
                                                                    app.setRecognitionApiUrl(trimmedRec)
                                                                    app.setScrobbleEndpointToken(trimmedTok)
                                                                    listenTogetherInput = trimmedLt
                                                                    recognitionUrlInput = trimmedRec
                                                                    scrobbleTokenInput = trimmedTok
                                                                    endpointsStatusIsError = false
                                                                    endpointsStatusMessage = "Saved locally."
                                                                }
                                                            }
                                                        },
                                                        colors = ButtonDefaults.buttonColors(
                                                            containerColor = palette.accent,
                                                            contentColor = palette.onAccent
                                                        ),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Text("Save Endpoints", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                    OutlinedButton(
                                                        onClick = {
                                                            appHaptics.perform(HapticEvent.PRESS)
                                                            listenTogetherInput = ""
                                                            recognitionUrlInput = ""
                                                            scrobbleTokenInput = ""
                                                            app.setListenTogetherServerUrl("")
                                                            app.setRecognitionApiUrl("")
                                                            app.setScrobbleEndpointToken("")
                                                            endpointsStatusIsError = false
                                                            endpointsStatusMessage = "Cleared."
                                                        },
                                                        border = BorderStroke(1.dp, palette.borderSubtle)
                                                    ) {
                                                        Text("Clear", fontSize = 12.sp, color = palette.textPrimary)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            item { Spacer(modifier = Modifier.height(16.dp)) }
                            }
                        }

                        SettingsPage.APPEARANCE -> {
                            item {
                                SettingsSectionCard(title = "Color & Dynamic Palette") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Dynamic Album-Art Colors",
                                                fontSize = 14.sp,
                                                color = palette.textPrimary,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = "Extract accents from active track artwork",
                                                fontSize = 12.sp,
                                                color = palette.textSecondary
                                            )
                                        }
                                        Switch(
                                            checked = dynamicColorEnabled,
                                            onCheckedChange = onToggleDynamicColor,
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = palette.onAccent,
                                                checkedTrackColor = palette.accent
                                            )
                                        )
                                    }

                                    Text(
                                        text = "Accent Color",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textSecondary
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        items(AccentPresets) { preset ->
                                            val selected = currentAccentHex.equals(preset.hex, ignoreCase = true)
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(preset.color)
                                                    .border(
                                                        width = if (selected) 2.5.dp else 1.dp,
                                                        color = if (selected) {
                                                            if (preset.color.luminance() > 0.34f) Color(0xFF0A0A0C) else Color.White
                                                        } else {
                                                            Color.White.copy(alpha = 0.22f)
                                                        },
                                                        shape = CircleShape
                                                    )
                                                    .clickable {
                                                        customHexInput = preset.hex
                                                        hexValidationError = null
                                                        app.setAccent(preset.hex)
                                                        app.setDynamicColorEnabled(false)
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (selected) {
                                                    CheckIcon(
                                                        modifier = Modifier.size(16.dp),
                                                        tint = if (preset.color.luminance() > 0.34f) Color(0xFF0A0A0C) else Color.White
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = customHexInput,
                                            onValueChange = {
                                                customHexInput = it
                                                hexValidationError = null
                                            },
                                            placeholder = { Text("#FF6B8B", color = palette.textMuted, fontSize = 12.sp) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedTextColor = palette.textPrimary,
                                                unfocusedTextColor = palette.textPrimary,
                                                focusedBorderColor = palette.accent,
                                                unfocusedBorderColor = palette.borderSubtle
                                            )
                                        )
                                        Button(
                                            onClick = {
                                                val clean = customHexInput.trim().let { if (it.startsWith("#")) it else "#$it" }
                                                if (clean.matches(Regex("^#[0-9A-Fa-f]{6}$"))) {
                                                    hexValidationError = null
                                                    app.setAccent(clean.uppercase())
                                                    app.setDynamicColorEnabled(false)
                                                } else {
                                                    hexValidationError = "Enter a 6-digit hex code like #007AFF."
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = palette.accent,
                                                contentColor = palette.onAccent
                                            )
                                        ) {
                                            Text("Apply")
                                        }
                                    }
                                    hexValidationError?.let { err ->
                                        Text(err, fontSize = 11.sp, color = Color(0xFFFF8A9B))
                                    }
                                }
                            }

                            item {
                                SettingsSectionCard(title = "Theme") {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        items(AppThemes, key = { "thm_prev_${it.id}" }) { themeSpec ->
                                            val selected = themeSpec.id == currentThemeId
                                            val previewAccent = when (themeSpec.id) {
                                                "EDITORIAL_CREAM" -> Color(0xFFD4E86B)
                                                "IOS_GLASS_LIGHT" -> Color(0xFFC0EBD2)
                                                "LIQUID_GLASS" -> Color(0xFF336851)
                                                else -> palette.accent
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .width(104.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(if (selected) palette.accentContainer else palette.surfaceElevated)
                                                    .border(
                                                        width = if (selected) 2.dp else 1.dp,
                                                        color = if (selected) palette.accent else palette.borderSubtle,
                                                        shape = RoundedCornerShape(14.dp)
                                                    )
                                                    .springClickable(pressedScale = 0.96f) { app.setTheme(themeSpec.id) }
                                                    .padding(8.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(62.dp)
                                                        .clip(RoundedCornerShape(9.dp))
                                                        .background(themeSpec.background)
                                                        .border(1.dp, if (themeSpec.isLight) Color(0x18000000) else Color(0x24FFFFFF), RoundedCornerShape(9.dp))
                                                        .padding(6.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(22.dp)
                                                            .align(Alignment.TopStart)
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(themeSpec.surfaceElevated)
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .width(34.dp)
                                                            .height(5.dp)
                                                            .align(Alignment.CenterStart)
                                                            .clip(CircleShape)
                                                            .background(themeSpec.textPrimary.copy(alpha = 0.65f))
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .size(14.dp)
                                                            .align(Alignment.BottomEnd)
                                                            .clip(CircleShape)
                                                            .background(previewAccent)
                                                    )
                                                }
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    if (selected) CheckIcon(modifier = Modifier.size(11.dp), tint = palette.accent)
                                                    Text(
                                                        text = themeSpec.name.substringBefore(" ("),
                                                        fontSize = 11.sp,
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                        color = palette.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Text(
                                                    text = if (themeSpec.id == "LIQUID_GLASS") "Glass Dark"
                                                    else if (themeSpec.id == "IOS_GLASS_LIGHT") "Glass Light"
                                                    else if (themeSpec.isLight) "Light"
                                                    else "Dark",
                                                    fontSize = 9.sp,
                                                    color = palette.textMuted,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                GroupedSectionCard(containerColor = palette.surfaceCard) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = "Theme Mode & Palette Style",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary
                                        )
                                        SettingsChipRow(
                                            label = "Theme Mode",
                                            options = ThemeModePref.entries.map { mode ->
                                                mode.name to when (mode) {
                                                    ThemeModePref.AUTO -> "Auto"
                                                    ThemeModePref.LIGHT -> "Light"
                                                    ThemeModePref.DARK -> "Dark"
                                                    ThemeModePref.PURE_BLACK -> "Pure Black"
                                                }
                                            },
                                            selectedId = themeMode,
                                            onSelect = {
                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                app.setThemeMode(it)
                                            }
                                        )
                                        SettingsChipRow(
                                            label = "Palette Style",
                                            options = PaletteStylePref.entries.map { ps ->
                                                ps.name to when (ps) {
                                                    PaletteStylePref.TONAL_SPOT -> "Tonal Spot"
                                                    PaletteStylePref.DYNAMIC -> "Dynamic"
                                                    PaletteStylePref.VIBRANT -> "Vibrant"
                                                    PaletteStylePref.NEUTRAL -> "Neutral"
                                                    PaletteStylePref.MONOCHROME -> "Monochrome"
                                                    PaletteStylePref.CONTENT -> "Content"
                                                }
                                            },
                                            selectedId = paletteStyle,
                                            onSelect = {
                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                app.setPaletteStyle(it)
                                            }
                                        )
                                    }
                                }
                            }

                            item {
                                GroupedSectionCard(containerColor = palette.surfaceCard) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(11.dp)
                                    ) {
                                        Text(
                                            text = "Typography, Density & Chrome",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary
                                        )
                                        SettingsChipRow(
                                            label = "App Font",
                                            options = AppFontOption.entries.map { it.name to it.label },
                                            selectedId = appFont,
                                            onSelect = {
                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                app.setAppFont(it)
                                            }
                                        )
                                        SettingsChipRow(
                                            label = "Density Scale",
                                            options = DensityScalePref.entries.map { it.name to it.label },
                                            selectedId = densityScale,
                                            onSelect = {
                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                app.setDensityScale(it)
                                            }
                                        )
                                        SettingsToggleRow(
                                            title = "Floating Bottom Navigation",
                                            subtitle = "Detached pill navigation bar above the system gesture area",
                                            checked = floatingBottomNav,
                                            onCheckedChange = {
                                                appHaptics.perform(if (it) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                                app.setFloatingBottomNav(it)
                                            }
                                        )
                                        SettingsToggleRow(
                                            title = "Slim Bottom Navigation",
                                            subtitle = "Compact icon-first navigation capsule",
                                            checked = slimBottomNav,
                                            onCheckedChange = {
                                                appHaptics.perform(if (it) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                                app.setSlimBottomNav(it)
                                            }
                                        )
                                        SettingsToggleRow(
                                            title = "Floating Top Bar",
                                            subtitle = "Elevated pill header across Home, Search & Library",
                                            checked = floatingTopBar,
                                            onCheckedChange = {
                                                appHaptics.perform(if (it) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                                app.setFloatingTopBar(it)
                                            }
                                        )
                                        SettingsToggleRow(
                                            title = "Tactile Haptics",
                                            subtitle = "Subtle vibration detents on controls, sliders & swipes",
                                            checked = hapticsEnabled,
                                            onCheckedChange = {
                                                appHaptics.perform(if (it) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                                app.setHapticsEnabled(it)
                                            }
                                        )
                                    }
                                }
                            }

                            item {
                                GroupedSectionCard(containerColor = palette.surfaceCard) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = "Player Style",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary
                                        )
                                        SettingsChipRow(
                                            label = "Player Layout",
                                            options = PlayerTypePref.entries.map { it.name to it.label },
                                            selectedId = playerType,
                                            onSelect = {
                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                app.setPlayerType(it)
                                            }
                                        )
                                        SettingsChipRow(
                                            label = "Player Background",
                                            options = PlayerBackgroundPref.entries.map { it.name to it.label },
                                            selectedId = playerBgStyle,
                                            onSelect = {
                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                app.setPlayerBgStyle(it)
                                            }
                                        )
                                        SettingsChipRow(
                                            label = "Artwork Thumbnail",
                                            options = ThumbnailStylePref.entries.map { it.name to it.label },
                                            selectedId = thumbnailStyle,
                                            onSelect = {
                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                app.setThumbnailStyle(it)
                                            }
                                        )
                                        SettingsChipRow(
                                            label = "Mini Player Type",
                                            options = MiniPlayerTypePref.entries.map { it.name to it.label },
                                            selectedId = miniPlayerType,
                                            onSelect = {
                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                app.setMiniPlayerType(it)
                                            }
                                        )
                                        SettingsChipRow(
                                            label = "Seekbar Slider Style",
                                            options = ExpressiveSliderStyle.entries.map { it.name to it.displayName },
                                            selectedId = sliderStyle,
                                            onSelect = {
                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                app.setSliderStyle(it)
                                            }
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Slider Thickness",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = palette.textSecondary
                                                )
                                                Text(
                                                    text = "${sliderThickness.toInt()} dp",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = palette.accent
                                                )
                                            }
                                            Slider(
                                                value = sliderThickness.coerceIn(2f, 10f),
                                                onValueChange = { app.setSliderThickness(it) },
                                                valueRange = 2f..10f,
                                                steps = 7,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = palette.accent,
                                                    activeTrackColor = palette.accent,
                                                    inactiveTrackColor = palette.surfaceElevated
                                                )
                                            )
                                        }
                                        SettingsToggleRow(
                                            title = "Player Actions at Bottom",
                                            subtitle = "Place lyrics, timer, equalizer & queue within thumb reach",
                                            checked = playerActionsAtBottom,
                                            onCheckedChange = {
                                                appHaptics.perform(if (it) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                                app.setPlayerActionsAtBottom(it)
                                            }
                                        )
                                    }
                                }
                            }

                            item {
                                val artworkShape by app.artworkShape.collectAsState()
                                val fontScaleMode by app.fontScaleMode.collectAsState()
                                SettingsSectionCard(title = "Artwork shape & font size") {
                                    Text("Artwork shape", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(
                                            "ROUNDED_SQUARE" to ("Rounded" to 10.dp),
                                            "SQUARE" to ("Square" to 2.dp),
                                            "ROUNDED_RECT" to ("Soft" to 6.dp),
                                            "CIRCLE" to ("Circle" to 50.dp)
                                        ).forEach { (id, pair) ->
                                            val (label, rad) = pair
                                            val selected = artworkShape == id
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (selected) palette.accentContainer else palette.surfaceElevated)
                                                    .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(12.dp))
                                                    .springClickable(pressedScale = 0.96f) { app.setArtworkShape(id) }
                                                    .padding(vertical = 8.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(28.dp)
                                                        .clip(RoundedCornerShape(rad))
                                                        .background(if (selected) palette.accent else palette.textMuted.copy(alpha = 0.45f))
                                                )
                                                Text(
                                                    text = label,
                                                    fontSize = 10.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    color = palette.textPrimary,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }

                                    Text("Font size", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf("SMALL" to "Small", "DEFAULT" to "Default", "LARGE" to "Large").forEach { (id, label) ->
                                            val selected = fontScaleMode == id
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(50))
                                                    .background(if (selected) palette.accent else palette.surfaceElevated)
                                                    .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(50))
                                                    .springClickable(pressedScale = 0.96f) { app.setFontScaleMode(id) }
                                                    .padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (selected) palette.onAccent else palette.textPrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                SettingsSectionCard(title = "Player Surface & Home Layout") {
                                    Text("Now Playing Artwork Style", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf("CARD" to "Card", "VINYL" to "Vinyl", "GLOW" to "Framed").forEach { (id, label) ->
                                            val selected = artworkStyle == id
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (selected) palette.accent else palette.surfaceElevated)
                                                    .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(10.dp))
                                                    .clickable { app.setArtworkStyle(id) }
                                                    .padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) palette.onAccent else palette.textSecondary
                                                )
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.surfaceElevated)
                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                                            .clickable { onToggleDynamicIsland(!dynamicIslandEnabled) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Dynamic Island Capsule", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            Text(
                                                text = when {
                                                    dynamicIslandEnabled && overlayAllowed -> "Active around front camera cutout"
                                                    dynamicIslandEnabled -> "Tap to grant Display Over Other Apps"
                                                    else -> "Floating capsule across apps"
                                                },
                                                fontSize = 11.sp,
                                                color = if (dynamicIslandEnabled && !overlayAllowed) palette.accent else palette.textSecondary
                                            )
                                        }
                                        Switch(
                                            checked = dynamicIslandEnabled,
                                            onCheckedChange = onToggleDynamicIsland,
                                            colors = SwitchDefaults.colors(checkedThumbColor = palette.onAccent, checkedTrackColor = palette.accent)
                                        )
                                    }

                                    Text("Startup Tab & Home Shelves", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf("HOME" to "Home", "SEARCH" to "Search", "LIBRARY" to "Library").forEach { (id, label) ->
                                            val selected = startupTab == id
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (selected) palette.accent else palette.surfaceElevated)
                                                    .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(12.dp))
                                                    .clickable { app.setStartupTab(id) }
                                                    .padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) palette.onAccent else palette.textSecondary
                                                )
                                            }
                                        }
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val row1 = listOf(
                                            Triple("Continue", showContinue) { v: Boolean -> app.setHomeSectionVisibility(continueListening = v) },
                                            Triple("Mixes", showMixes) { v: Boolean -> app.setHomeSectionVisibility(personalMixes = v) }
                                        )
                                        val row2 = listOf(
                                            Triple("Charts", showCharts) { v: Boolean -> app.setHomeSectionVisibility(regionalCharts = v) },
                                            Triple("Moods", showMoods) { v: Boolean -> app.setHomeSectionVisibility(moodTiles = v) }
                                        )
                                        listOf(row1, row2).forEach { pair ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                pair.forEach { (label, enabled, updater) ->
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(if (enabled) palette.accentContainer else palette.surfaceElevated)
                                                            .border(
                                                                1.dp,
                                                                if (enabled) palette.accent.copy(alpha = 0.45f) else palette.borderSubtle,
                                                                RoundedCornerShape(12.dp)
                                                            )
                                                            .clickable { updater(!enabled) }
                                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = "$label: ${if (enabled) "On" else "Off"}",
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = if (enabled) palette.accent else palette.textSecondary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.surfaceElevated)
                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                                            .clickable { app.setSearchTopArtistsEnabled(!showSearchTopArtists) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Top Artists in Search", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            Text("Show your most-listened singers instead of default chips", fontSize = 11.sp, color = palette.textSecondary)
                                        }
                                        Switch(
                                            checked = showSearchTopArtists,
                                            onCheckedChange = { app.setSearchTopArtistsEnabled(it) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = palette.onAccent, checkedTrackColor = palette.accent)
                                        )
                                    }
                                    if (showSearchTopArtists) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(palette.surfaceElevated)
                                                .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("Artists shown in Search", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
                                                Text("$searchTopArtistsCount / 10", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.accent)
                                            }
                                            Slider(
                                                value = searchTopArtistsCount.toFloat(),
                                                onValueChange = { app.setSearchTopArtistsCount(it.toInt().coerceIn(1, 10)) },
                                                valueRange = 1f..10f,
                                                steps = 8,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = palette.accent,
                                                    activeTrackColor = palette.accent,
                                                    inactiveTrackColor = palette.surfaceCard
                                                )
                                            )
                                        }
                                    }
                                }
                            }

                            item {
                                GroupedSectionCard(containerColor = palette.surfaceCard) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = "Home Screen Widgets & Auto",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary
                                        )
                                        Text(
                                            text = "Long-press your home screen to add an FM Music widget, or connect your vehicle display for hands-free browsing.",
                                            fontSize = 12.sp,
                                            color = palette.textSecondary
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf("FM Music Pill", "Expressive", "Turntable").forEach { label ->
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(palette.accentContainer)
                                                        .border(1.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                                        .padding(horizontal = 6.dp, vertical = 8.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = label,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = palette.accent,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = "Android Auto media browser & playback controls are enabled automatically.",
                                            fontSize = 11.sp,
                                            color = palette.textMuted
                                        )
                                    }
                                }
                            }

                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }

                        SettingsPage.PLAYBACK -> {
                            item {
                                val resolvedPreset = remember(mixTransitionPreset) {
                                    resolveMixTransitionPreset(mixTransitionPreset)
                                }
                                val transitionSummary = if (resolvedPreset.id == "NONE") {
                                    resolvedPreset.label
                                } else {
                                    "${resolvedPreset.label} · ${mixTransitionSeconds}s"
                                }
                                GroupedSectionCard(containerColor = palette.surfaceCard) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .springClickable(pressedScale = 0.98f, haptic = false) {
                                                appHaptics.perform(HapticEvent.PRESS)
                                                showTransitionEditor = true
                                            }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Transition Editor",
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.textPrimary
                                            )
                                            Text(
                                                text = "Dual-deck mix curve, EQ blend & duration preview",
                                                fontSize = 11.sp,
                                                color = palette.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(palette.accentContainer)
                                                .border(1.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(50))
                                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = transitionSummary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = palette.accent,
                                                style = FmTabularNumberStyle,
                                                maxLines = 1
                                            )
                                        }
                                        ChevronRightIcon(
                                            modifier = Modifier.size(16.dp),
                                            tint = palette.textMuted
                                        )
                                    }
                                }
                            }

                            item {
                                SettingsSectionCard(title = "Transitions & Speed") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Crossfade", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                        Text(
                                            text = if (crossfadeSeconds == 0) "Off" else "${crossfadeSeconds}s",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.accent
                                        )
                                    }
                                    Slider(
                                        value = crossfadeSeconds.toFloat(),
                                        onValueChange = { app.setCrossfadeSeconds(it.toInt()) },
                                        valueRange = 0f..12f,
                                        steps = 11,
                                        colors = SliderDefaults.colors(
                                            thumbColor = palette.accent,
                                            activeTrackColor = palette.accent,
                                            inactiveTrackColor = palette.surfaceElevated
                                        )
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(0, 3, 6, 9, 12).forEach { sec ->
                                            val selected = crossfadeSeconds == sec
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (selected) palette.accent else palette.surfaceElevated)
                                                    .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(12.dp))
                                                    .clickable { app.setCrossfadeSeconds(sec) }
                                                    .padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = if (sec == 0) "Off" else "${sec}s",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) palette.onAccent else palette.textSecondary
                                                )
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Playback Speed", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                        Text("${playbackSpeed}x", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.accent)
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { rate ->
                                            val selected = kotlin.math.abs(playbackSpeed - rate) < 0.02f
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (selected) palette.accent else palette.surfaceElevated)
                                                    .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(12.dp))
                                                    .clickable { app.setPlaybackSpeed(rate) }
                                                    .padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "${rate}x",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) palette.onAccent else palette.textSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                GroupedSectionCard(containerColor = palette.surfaceCard) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = "Audio Shaping & Pitch",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.textPrimary
                                        )

                                        SettingsToggleRow(
                                            title = "Skip silence",
                                            subtitle = "Trim silent pauses inside tracks automatically",
                                            checked = skipSilenceEnabled,
                                            onCheckedChange = {
                                                appHaptics.perform(if (it) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                                app.setSkipSilenceEnabled(it)
                                            }
                                        )

                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "Loudness level",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = palette.textPrimary
                                            )
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(
                                                    listOf(
                                                        "OFF" to "Off",
                                                        "BALANCED" to "Balanced (-14 dB)",
                                                        "AGGRESSIVE" to "Aggressive (-7 dB)"
                                                    ),
                                                    key = { it.first }
                                                ) { (id, label) ->
                                                    val selected = loudnessLevel.equals(id, ignoreCase = true)
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(if (selected) palette.accent else palette.surfaceElevated)
                                                            .border(
                                                                1.dp,
                                                                if (selected) palette.accent else palette.borderSubtle,
                                                                RoundedCornerShape(12.dp)
                                                            )
                                                            .clickable {
                                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                                app.setLoudnessLevel(id)
                                                            }
                                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = label,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = if (selected) palette.onAccent else palette.textSecondary,
                                                            maxLines = 1
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            val pitchRounded = kotlin.math.round(pitchSemitones).toInt()
                                            val pitchText = if (pitchRounded > 0) "+${pitchRounded} st" else "${pitchRounded} st"
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("Tempo", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                                Text(
                                                    text = String.format(java.util.Locale.US, "%.2f×", tempoSpeed),
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = palette.accent,
                                                    style = FmTabularNumberStyle
                                                )
                                            }
                                            Slider(
                                                value = tempoSpeed.coerceIn(0.5f, 2.0f),
                                                onValueChange = { app.setTempoAndPitch(it, pitchSemitones) },
                                                valueRange = 0.5f..2.0f,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = palette.accent,
                                                    activeTrackColor = palette.accent,
                                                    inactiveTrackColor = palette.surfaceElevated
                                                )
                                            )

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("Pitch", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                                Text(
                                                    text = pitchText,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = palette.accent,
                                                    style = FmTabularNumberStyle
                                                )
                                            }
                                            Slider(
                                                value = pitchSemitones.coerceIn(-12f, 12f),
                                                onValueChange = { app.setTempoAndPitch(tempoSpeed, kotlin.math.round(it)) },
                                                valueRange = -12f..12f,
                                                steps = 23,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = palette.accent,
                                                    activeTrackColor = palette.accent,
                                                    inactiveTrackColor = palette.surfaceElevated
                                                )
                                            )

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                listOf(
                                                    Triple("Normal", 1.0f, 0f),
                                                    Triple("Nightcore", 1.25f, 3f),
                                                    Triple("Slowed", 0.85f, -2f)
                                                ).forEach { (presetLabel, presetSpeed, presetPitch) ->
                                                    val selected = kotlin.math.abs(tempoSpeed - presetSpeed) < 0.02f &&
                                                        kotlin.math.abs(pitchSemitones - presetPitch) < 0.25f
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(if (selected) palette.accent else palette.surfaceElevated)
                                                            .border(
                                                                1.dp,
                                                                if (selected) palette.accent else palette.borderSubtle,
                                                                RoundedCornerShape(12.dp)
                                                            )
                                                            .clickable {
                                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                                app.setTempoAndPitch(presetSpeed, presetPitch)
                                                            }
                                                            .padding(vertical = 8.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = presetLabel,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = if (selected) palette.onAccent else palette.textSecondary,
                                                            maxLines = 1
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                SettingsSectionCard(title = "Audio Processing & Controls") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.surfaceElevated)
                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                                            .clickable {
                                                val next = !(loudnessNormEnabled && MusicEqualizerController.loudnessNormalizationEnabled)
                                                MusicEqualizerController.setLoudnessNormalization(next)
                                                app.setLoudnessNormalizationEnabled(next)
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Volume Normalization", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            Text("Keep volume balanced across songs", fontSize = 11.sp, color = palette.textSecondary)
                                        }
                                        Switch(
                                            checked = loudnessNormEnabled && MusicEqualizerController.loudnessNormalizationEnabled,
                                            onCheckedChange = {
                                                MusicEqualizerController.setLoudnessNormalization(it)
                                                app.setLoudnessNormalizationEnabled(it)
                                            },
                                            colors = SwitchDefaults.colors(checkedThumbColor = palette.onAccent, checkedTrackColor = palette.accent)
                                        )
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.surfaceElevated)
                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                                            .clickable { app.setSponsorBlockEnabled(!sponsorBlockEnabled) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Skip Non-Music Segments", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            Text("Automatically skip spoken intros, outros & off-topic parts", fontSize = 11.sp, color = palette.textSecondary)
                                        }
                                        Switch(
                                            checked = sponsorBlockEnabled,
                                            onCheckedChange = { app.setSponsorBlockEnabled(it) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = palette.onAccent, checkedTrackColor = palette.accent)
                                        )
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.surfaceElevated)
                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                                            .clickable { app.setAutoSyncWifiOnly(!autoSyncWifiOnly) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Auto-Sync Offline (Wi-Fi Only)", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            Text("Save mobile data by syncing playlists over Wi-Fi only", fontSize = 11.sp, color = palette.textSecondary)
                                        }
                                        Switch(
                                            checked = autoSyncWifiOnly,
                                            onCheckedChange = { app.setAutoSyncWifiOnly(it) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = palette.onAccent, checkedTrackColor = palette.accent)
                                        )
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.surfaceElevated)
                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                                            .clickable {
                                                val next = !hapticEnabled
                                                appHaptics.perform(if (next) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                                app.setHapticsEnabled(next)
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Tactile Haptics", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            Text("Subtle feedback on player controls & swipe gestures", fontSize = 11.sp, color = palette.textSecondary)
                                        }
                                        Switch(
                                            checked = hapticEnabled,
                                            onCheckedChange = {
                                                appHaptics.perform(if (it) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                                app.setHapticsEnabled(it)
                                            },
                                            colors = SwitchDefaults.colors(checkedThumbColor = palette.onAccent, checkedTrackColor = palette.accent)
                                        )
                                    }

                                    SettingsToggleRow(
                                        title = "Swipe Song Gesture",
                                        subtitle = "Swipe track rows right to play next or left to queue",
                                        checked = swipeSongGesture,
                                        onCheckedChange = {
                                            appHaptics.perform(if (it) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                            app.setSwipeSongGesture(it)
                                        }
                                    )

                                    ProfileActionRow(
                                        title = "Audio Equalizer",
                                        subtitle = if (MusicEqualizerController.isEnabled) {
                                            "Active preset: ${MusicEqualizerController.selectedPresetName}"
                                        } else {
                                            "Bypassed • ${MusicEqualizerController.selectedPresetName}"
                                        },
                                        onClick = { currentPage = SettingsPage.EQUALIZER }
                                    )

                                    val timerSub = playbackState.sleepTimerMinutesRemaining?.let {
                                        "Active: ${it}m remaining"
                                    } ?: "Automatically pause playback after a set duration"
                                    ProfileActionRow(
                                        title = "Sleep Timer",
                                        subtitle = timerSub,
                                        onClick = {
                                            onDismiss()
                                            onOpenSleepTimer()
                                        }
                                    )

                                    ProfileActionRow(
                                        title = "Wi-Fi Handoff (PC / Mac)",
                                        subtitle = "Beam songs & sync playlists on the same Wi-Fi",
                                        onClick = {
                                            onDismiss()
                                            onOpenHandoff()
                                        }
                                    )
                                }
                            }

                            item {
                                SettingsSectionCard(title = "Synced Lyrics Presentation") {
                                    SettingsChipRow(
                                        label = "Lyrics Animation Style",
                                        options = LyricsAnimPref.entries.map { it.name to it.label },
                                        selectedId = lyricsAnimStyle,
                                        onSelect = {
                                            appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                            app.setLyricsAnimStyle(it)
                                        }
                                    )

                                    Text("Lyrics Text Size", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf("COMPACT" to "Compact", "LARGE" to "Large", "XLARGE" to "Extra Large").forEach { (id, label) ->
                                            val selected = lyricsFontScale == id
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (selected) palette.accent else palette.surfaceElevated)
                                                    .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(10.dp))
                                                    .clickable { app.setLyricsFontScale(id) }
                                                    .padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) palette.onAccent else palette.textSecondary
                                                )
                                            }
                                        }
                                    }

                                    Text("Alignment", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf("LEFT" to "Left", "CENTER" to "Center").forEach { (id, label) ->
                                            val selected = lyricsAlign == id
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (selected) palette.accent else palette.surfaceElevated)
                                                    .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(10.dp))
                                                    .clickable { app.setLyricsAlign(id) }
                                                    .padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) palette.onAccent else palette.textSecondary
                                                )
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Lyrics Timing Offset", fontSize = 13.sp, color = palette.textPrimary)
                                        Text(
                                            text = "${if (lyricsOffsetMs >= 0L) "+" else ""}${lyricsOffsetMs} ms",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.accent
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(-250L to "-250ms", 0L to "Reset", 250L to "+250ms").forEach { (delta, label) ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(palette.surfaceElevated)
                                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                                                    .clickable {
                                                        val next = if (delta == 0L) 0L else lyricsOffsetMs + delta
                                                        app.setLyricsOffsetMs(next)
                                                    }
                                                    .padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                            }
                                        }
                                    }
                                }
                            }

                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }

                        SettingsPage.EQUALIZER -> {
                            item {
                                EqualizerControlsContent()
                            }
                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }

                        SettingsPage.LIBRARY_DOWNLOADS -> {
                            item {
                                val storageStats = remember(displayCacheBytes, downloadCount) {
                                    runCatching {
                                        val stat = StatFs(Environment.getDataDirectory().path)
                                        val total = stat.totalBytes.coerceAtLeast(1L)
                                        val free = stat.availableBytes.coerceIn(0L, total)
                                        val cacheB = displayCacheBytes.coerceAtLeast(0L)
                                        val usedB = (total - free).coerceAtLeast(cacheB)
                                        Triple(usedB, cacheB, total)
                                    }.getOrElse { Triple(displayCacheBytes, displayCacheBytes, 1L) }
                                }
                                val (usedBytes, cacheBytes, totalBytes) = storageStats
                                val usedGb = usedBytes / (1024f * 1024f * 1024f)
                                val totalGb = totalBytes / (1024f * 1024f * 1024f)
                                val cacheMb = cacheBytes / (1024f * 1024f)
                                val availGb = (totalBytes - usedBytes).coerceAtLeast(0L) / (1024f * 1024f * 1024f)
                                val usedFrac = (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0.02f, 1f)
                                val cacheFrac = (cacheBytes.toFloat() / totalBytes.toFloat()).coerceIn(0.01f, usedFrac)
                                val wifiOnlyDl by app.wifiOnlyDownloads.collectAsState()

                                SettingsSectionCard(title = "Storage") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        Text(
                                            text = "${"%.1f".format(java.util.Locale.US, usedGb)} GB of ${"%.1f".format(java.util.Locale.US, totalGb)} GB used",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.textPrimary,
                                            style = FmTabularNumberStyle
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(10.dp)
                                            .clip(CircleShape)
                                            .background(palette.surfaceElevated)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(usedFrac)
                                                .height(10.dp)
                                                .clip(CircleShape)
                                                .background(palette.textMuted.copy(alpha = 0.55f))
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(cacheFrac.coerceAtLeast(0.04f))
                                                .height(10.dp)
                                                .clip(CircleShape)
                                                .background(palette.accent)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Offline tracks: $downloadCount", fontSize = 12.sp, color = palette.textSecondary, style = FmTabularNumberStyle)
                                        Text("Cache: ${"%.1f".format(java.util.Locale.US, cacheMb)} MB", fontSize = 12.sp, color = palette.textSecondary, style = FmTabularNumberStyle)
                                    }
                                    Text(
                                        text = "Available on device: ${"%.1f".format(java.util.Locale.US, availGb)} GB",
                                        fontSize = 12.sp,
                                        color = palette.textMuted,
                                        style = FmTabularNumberStyle
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Wi-Fi only downloads", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            Text("Download offline tracks only on Wi-Fi", fontSize = 11.sp, color = palette.textSecondary)
                                        }
                                        Switch(
                                            checked = wifiOnlyDl,
                                            onCheckedChange = { app.setWifiOnlyDownloads(it) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = palette.onAccent, checkedTrackColor = palette.accent)
                                        )
                                    }
                                }
                            }
                            if (failedDownloads.isNotEmpty()) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = Color(0x28FF5C70),
                                        border = BorderStroke(1.dp, Color(0x55FF7B89)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Failed Downloads (${failedDownloads.size})",
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Color(0xFFFFB3BD)
                                                )
                                                if (failedDownloads.size > 1) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(50))
                                                            .background(palette.accent)
                                                            .clickable { app.retryAllFailedDownloads() }
                                                            .padding(horizontal = 12.dp, vertical = 5.dp)
                                                    ) {
                                                        Text(
                                                            text = "Retry All",
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = palette.onAccent
                                                        )
                                                    }
                                                }
                                            }

                                            failedDownloads.values.forEach { errInfo ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(palette.surfaceElevated)
                                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = errInfo.track.title,
                                                            fontSize = 13.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = palette.textPrimary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = errInfo.message,
                                                            fontSize = 11.sp,
                                                            color = Color(0xFFFF98A6),
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(50))
                                                            .background(palette.accent)
                                                            .clickable { app.retryDownload(errInfo.track) }
                                                            .padding(horizontal = 11.dp, vertical = 6.dp)
                                                    ) {
                                                        Text(
                                                            text = "Retry",
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = palette.onAccent
                                                        )
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .size(26.dp)
                                                            .clip(CircleShape)
                                                            .clickable { app.clearFailedDownload(errInfo.track.id) },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        CloseIcon(modifier = Modifier.size(12.dp), tint = palette.textMuted)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                val cacheMb = displayCacheBytes / (1024f * 1024f)
                                SettingsSectionCard(title = "Offline Downloads & Cache") {
                                    Text(
                                        text = "$downloadCount downloaded tracks saved in Internal Storage / Music / FM Music",
                                        fontSize = 12.sp,
                                        color = palette.textSecondary
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Stream Cache", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            Text("${"%.1f".format(java.util.Locale.US, cacheMb)} MB used (max 256 MB)", fontSize = 11.sp, color = palette.textSecondary)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    val remaining = app.clearMediaCache()
                                                    displayCacheBytes = remaining
                                                    cacheStatusText = "Cleared stream cache."
                                                }
                                            },
                                            border = BorderStroke(1.dp, palette.borderSubtle)
                                        ) {
                                            Text("Clear Cache", fontSize = 12.sp, color = palette.textPrimary)
                                        }
                                    }
                                    cacheStatusText?.let { msg ->
                                        Text(msg, fontSize = 12.sp, color = palette.accent)
                                    }

                                    ProfileActionRow(
                                        title = "Local Songs & Folders",
                                        subtitle = "Scan device audio or choose specific folders",
                                        onClick = {
                                            onDismiss()
                                            onOpenLocalSongs()
                                        }
                                    )
                                    ProfileActionRow(
                                        title = "Import Spotify & Playlists",
                                        subtitle = "Import from Spotify, YouTube Music, Apple Music, CSV or M3U",
                                        onClick = {
                                            onDismiss()
                                            onOpenImportPlaylist()
                                        }
                                    )
                                }
                            }

                            item {
                                SettingsSectionCard(title = "History & Resume Queue") {
                                    Text(
                                        text = "$historyCount tracks in listening history • ${continueListening.size} unfinished mix/podcast resume items",
                                        fontSize = 12.sp,
                                        color = palette.textSecondary
                                    )
                                    if (!confirmClearHistory) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            OutlinedButton(
                                                enabled = historyCount > 0,
                                                onClick = { confirmClearHistory = true },
                                                border = BorderStroke(1.dp, palette.borderSubtle),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    "Clear History",
                                                    fontSize = 12.sp,
                                                    color = if (historyCount > 0) palette.textPrimary else palette.textMuted
                                                )
                                            }
                                            OutlinedButton(
                                                enabled = continueListening.isNotEmpty(),
                                                onClick = { app.clearContinueListening() },
                                                border = BorderStroke(1.dp, palette.borderSubtle),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    "Clear Resume",
                                                    fontSize = 12.sp,
                                                    color = if (continueListening.isNotEmpty()) palette.textPrimary else palette.textMuted
                                                )
                                            }
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Clear all listening history?",
                                                fontSize = 12.sp,
                                                color = Color(0xFFFF98A6),
                                                modifier = Modifier.weight(1f)
                                            )
                                            Button(
                                                onClick = {
                                                    app.clearListeningHistory()
                                                    confirmClearHistory = false
                                                },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = Color(0xFFD94A5E),
                                                    contentColor = Color.White
                                                )
                                            ) {
                                                Text("Confirm", fontSize = 12.sp)
                                            }
                                            TextButton(onClick = { confirmClearHistory = false }) {
                                                Text("Cancel", fontSize = 12.sp, color = palette.textSecondary)
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                val knownTrackById = remember(favoriteTracksMap, listeningHistoryList, playlists) {
                                    buildMap {
                                        favoriteTracksMap.forEach { (id, t) -> put(id, t) }
                                        listeningHistoryList.forEach { t -> putIfAbsent(t.id, t) }
                                        playlists.forEach { pl -> pl.tracks.forEach { t -> putIfAbsent(t.id, t) } }
                                    }
                                }
                                SettingsSectionCard(title = "Taste, Followed & Blocked") {
                                    Text(
                                        text = "Manage artists you follow, blocked artists, and hidden tracks.",
                                        fontSize = 12.sp,
                                        color = palette.textSecondary
                                    )
                                    if (followedArtists.isNotEmpty()) {
                                        Text(
                                            text = "Followed Artists (${followedArtists.size})",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary
                                        )
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(followedArtists.toList(), key = { "set_follow_$it" }) { artistName ->
                                                Row(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(50))
                                                        .background(palette.accentContainer)
                                                        .border(1.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(50))
                                                        .clickable { app.toggleFollowArtist(artistName) }
                                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(artistName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    CloseIcon(modifier = Modifier.size(11.dp), tint = palette.accent)
                                                }
                                            }
                                        }
                                    }
                                    if (blockedArtists.isNotEmpty()) {
                                        Text(
                                            text = "Blocked Artists (${blockedArtists.size})",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary
                                        )
                                        blockedArtists.toList().forEach { artistKey ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(palette.surfaceElevated)
                                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(12.dp))
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = artistKey.replaceFirstChar { it.uppercase() },
                                                    fontSize = 13.sp,
                                                    color = palette.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                TextButton(onClick = { app.unblockArtist(artistKey) }) {
                                                    Text("Unblock", fontSize = 12.sp, color = palette.accent)
                                                }
                                            }
                                        }
                                    }
                                    if (blockedTrackIds.isNotEmpty()) {
                                        Text(
                                            text = "Hidden Tracks (${blockedTrackIds.size})",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary
                                        )
                                        blockedTrackIds.toList().forEach { trackId ->
                                            val resolved = knownTrackById[trackId]
                                            val label = if (resolved != null) "${resolved.title} • ${resolved.artist}" else trackId
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(palette.surfaceElevated)
                                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(12.dp))
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 12.sp,
                                                    color = palette.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                TextButton(onClick = { app.unblockTrack(trackId) }) {
                                                    Text("Restore", fontSize = 12.sp, color = palette.accent)
                                                }
                                            }
                                        }
                                    }
                                    if (blockedArtists.isNotEmpty() || blockedTrackIds.isNotEmpty()) {
                                        OutlinedButton(
                                            onClick = { app.clearAllBlockedTaste() },
                                            border = BorderStroke(1.dp, palette.borderSubtle),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Clear All Blocks", fontSize = 12.sp, color = palette.textPrimary)
                                        }
                                    } else if (followedArtists.isEmpty()) {
                                        Text(
                                            text = "No followed artists, blocked artists, or hidden tracks yet.",
                                            fontSize = 12.sp,
                                            color = palette.textMuted
                                        )
                                    }
                                }
                            }

                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }

                        SettingsPage.BACKUPS -> {
                            item {
                                SettingsSectionCard(title = "Portable JSON Backup") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        StatPillColumn("Liked", favoriteCount.toString(), Modifier.weight(1f))
                                        StatPillColumn("Playlists", playlists.size.toString(), Modifier.weight(1f))
                                        StatPillColumn("Offline", downloadCount.toString(), Modifier.weight(1f))
                                        StatPillColumn("Resume", continueListening.size.toString(), Modifier.weight(1f))
                                    }

                                    Text(
                                        text = "Full backup includes liked songs, playlists, listening history, play counts, resume positions, themes, accents, saved EQ profiles, and playback & audio settings.",
                                        fontSize = 12.sp,
                                        color = palette.textSecondary
                                    )

                                    Button(
                                        onClick = {
                                            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                                                .format(java.util.Date())
                                            exportBackupLauncher.launch("fm-music-backup-$stamp.json")
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.accent,
                                            contentColor = palette.onAccent
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Export Backup (.json)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }

                                    Text(
                                        text = "Restore Mode",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textSecondary
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(false to "Merge (Keep)", true to "Replace All").forEach { (isReplace, label) ->
                                            val selected = replaceOnRestore == isReplace
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (selected) palette.accent else palette.surfaceElevated)
                                                    .border(
                                                        1.dp,
                                                        if (selected) palette.accent else palette.borderSubtle,
                                                        RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable { replaceOnRestore = isReplace }
                                                    .padding(vertical = 9.dp, horizontal = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) palette.onAccent else palette.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                                        border = BorderStroke(1.dp, palette.borderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Import & Restore (.json)", fontSize = 13.sp, color = palette.textPrimary)
                                    }

                                    backupStatusText?.let { msg ->
                                        Text(
                                            text = msg,
                                            fontSize = 12.sp,
                                            color = if (backupIsError) Color(0xFFFF8A9B) else palette.accent,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }

                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }

                        SettingsPage.UPDATES_DIAGNOSTICS -> {
                            item {
                                SettingsSectionCard(title = "App Updates") {
                                    Text(
                                        text = "Installed: v${updateState.currentVersionName} (${updateState.currentVersionCode})",
                                        fontSize = 13.sp,
                                        color = palette.textPrimary,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (updateState.githubRepo.isNotBlank()) {
                                        Text(
                                            text = "Source: ${updateState.githubRepo}",
                                            fontSize = 11.sp,
                                            color = palette.textSecondary
                                        )
                                    }
                                    if (updateState.isChecking) {
                                        LinearProgressIndicator(
                                            color = palette.accent,
                                            trackColor = palette.surfaceElevated,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    if (updateState.isDownloading) {
                                        Text(
                                            text = "Downloading update (${(updateState.downloadProgress * 100).toInt()}%)...",
                                            fontSize = 12.sp,
                                            color = palette.accent
                                        )
                                        LinearProgressIndicator(
                                            progress = { updateState.downloadProgress },
                                            color = palette.accent,
                                            trackColor = palette.surfaceElevated,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    updateState.availableUpdate?.let { rel ->
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = palette.accentContainer,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(
                                                    text = "Update available: v${rel.versionName} (${rel.sizeFormatted})",
                                                    color = palette.accent,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp
                                                )
                                                if (rel.releaseNotes.isNotBlank()) {
                                                    Text(
                                                        text = rel.releaseNotes,
                                                        fontSize = 11.sp,
                                                        color = palette.textSecondary,
                                                        maxLines = 4,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Button(
                                                    onClick = { app.updateManager.downloadAndInstallUpdate(rel) },
                                                    enabled = !updateState.isDownloading,
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = palette.accent,
                                                        contentColor = palette.onAccent
                                                    )
                                                ) {
                                                    Text(if (updateState.isDownloading) "Downloading..." else "Install v${rel.versionName}")
                                                }
                                            }
                                        }
                                    }
                                    updateState.upToDateMessage?.let { Text(it, fontSize = 12.sp, color = palette.accent) }
                                    updateState.errorMessage?.let { Text(it, fontSize = 12.sp, color = Color(0xFFFF8A9B)) }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                app.updateManager.checkForUpdates(
                                                    forceManual = true,
                                                    openPromptDialog = false
                                                )
                                            },
                                            enabled = !updateState.isChecking && !updateState.isDownloading,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = palette.accent,
                                                contentColor = palette.onAccent
                                            ),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(if (updateState.isChecking) "Checking..." else "Check Latest", fontSize = 12.sp)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                onDismiss()
                                                onOpenUpdatesDialog()
                                            },
                                            border = BorderStroke(1.dp, palette.borderSubtle)
                                        ) {
                                            Text("Dialog", fontSize = 12.sp, color = palette.textPrimary)
                                        }
                                    }

                                    ProfileActionRow(
                                        title = "Playback Notifications",
                                        subtitle = if (notificationsAllowed) "Media controls enabled" else "Tap to grant notification permission",
                                        onClick = onEnableNotifications
                                    )
                                }
                            }

                            item {
                                val cacheMb = displayCacheBytes / (1024f * 1024f)
                                SettingsSectionCard(title = "Audio & Session Diagnostics") {
                                    DiagnosticLine("Public Feed", if (sessionState.isPublicBrowsingActive) "Active" else "Standby")
                                    DiagnosticLine("Stream Source", playbackState.streamSource ?: "Idle")
                                    DiagnosticLine("Codec / Mime", playbackState.streamMimeType ?: "—")
                                    DiagnosticLine(
                                        "Bitrate",
                                        playbackState.streamBitrate?.let { "${it / 1000} kbps" } ?: "—"
                                    )
                                    DiagnosticLine(
                                        "Equalizer HW",
                                        if (MusicEqualizerController.isAttachedToHardware) "Attached" else "Standby"
                                    )
                                    DiagnosticLine("Media Cache", "${"%.1f".format(java.util.Locale.US, cacheMb)} MB")
                                    DiagnosticLine("Playback Error", playbackState.errorMessage ?: "None")
                                    DiagnosticLine(
                                        "Download Error",
                                        lastDownloadError?.let { "${it.track.title}: ${it.message}" } ?: "None"
                                    )

                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Stream Resolution Log (${streamDiagnostics.size})",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textSecondary
                                        )
                                        if (streamDiagnostics.isNotEmpty()) {
                                            TextButton(
                                                onClick = { StreamDiagnosticsLog.clear() },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                            ) {
                                                Text(
                                                    text = "Clear Log",
                                                    fontSize = 11.sp,
                                                    color = palette.accent
                                                )
                                            }
                                        }
                                    }
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(palette.surfaceElevated.copy(alpha = 0.55f))
                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        if (streamDiagnostics.isEmpty()) {
                                            Text(
                                                text = "No stream events yet.",
                                                fontSize = 10.sp,
                                                color = palette.textSecondary
                                            )
                                        } else {
                                            streamDiagnostics.take(8).forEach { entry ->
                                                val lineColor = when {
                                                    entry.status.startsWith("OK") || entry.status == "HIT" -> palette.accent
                                                    entry.status == "FAILED" || entry.status == "ERR" || entry.status == "LOGIN_REQUIRED" -> Color(0xFFFF8A80)
                                                    else -> palette.textSecondary
                                                }
                                                Text(
                                                    text = entry.formattedLine(),
                                                    fontSize = 10.sp,
                                                    color = lineColor,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedButton(
                                        onClick = {
                                            val summary = buildString {
                                                appendLine("FM Music Android v${updateState.currentVersionName} (${updateState.currentVersionCode})")
                                                appendLine("Feed: ${if (sessionState.isPublicBrowsingActive) "Active" else "Standby"}")
                                                appendLine("Stream: ${playbackState.streamSource ?: "Idle"} | ${playbackState.streamMimeType ?: "-"}")
                                                appendLine("EQ HW: ${MusicEqualizerController.isAttachedToHardware} | Preset: ${MusicEqualizerController.selectedPresetName}")
                                                appendLine("Cache: ${"%.1f".format(java.util.Locale.US, cacheMb)} MB | Downloads: $downloadCount | Failed: ${failedDownloads.size}")
                                                appendLine("Playback Error: ${playbackState.errorMessage ?: "None"}")
                                                appendLine("Download Error: ${lastDownloadError?.message ?: "None"}")
                                                appendLine()
                                                appendLine("Recent Stream Log:")
                                                appendLine(StreamDiagnosticsLog.formatForClipboard(12))
                                            }.trim()
                                            clipboard.setText(AnnotatedString(summary))
                                            copiedDiagnostics = true
                                        },
                                        border = BorderStroke(1.dp, palette.borderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = if (copiedDiagnostics) "Diagnostics Copied" else "Copy Diagnostics",
                                            fontSize = 12.sp,
                                            color = palette.textPrimary
                                        )
                                    }
                                }
                            }

                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }
                    }
                }
            }
        }
    }

    if (showTransitionEditor) {
        TransitionEditorModalSheet(
            currentPresetId = mixTransitionPreset,
            currentDurationSec = mixTransitionSeconds,
            accentColor = palette.accent,
            onApply = { presetId, durationSec ->
                app.setMixTransitionPreset(presetId)
                app.setMixTransitionSeconds(durationSec)
                app.setCrossfadeSeconds(if (presetId == "NONE") 0 else durationSec.coerceIn(0, 12))
                showTransitionEditor = false
            },
            onDismiss = { showTransitionEditor = false }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    val palette = LocalAppPalette.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.surfaceCard,
        border = BorderStroke(1.dp, palette.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
            content = {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                content()
            }
        )
    }
}

@Composable
private fun SettingsDirectoryRow(
    title: String,
    subtitle: String,
    badgeText: String? = null,
    badgeIsAlert: Boolean = false,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    val palette = LocalAppPalette.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = palette.surfaceCard,
        border = BorderStroke(1.dp, palette.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surfaceElevated)
                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                icon()
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!badgeText.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (badgeIsAlert) Color(0x33FF6B7F) else palette.accentContainer)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (badgeIsAlert) Color(0xFFFF8A9B) else palette.accent
                    )
                }
            }
            ChevronRightIcon(modifier = Modifier.size(16.dp), tint = palette.textMuted)
        }
    }
}

@Composable
private fun SettingsChipRow(
    label: String,
    options: List<Pair<String, String>>,
    selectedId: String,
    onSelect: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textSecondary
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options, key = { "${label}_${it.first}" }) { (id, text) ->
                val selected = selectedId.equals(id, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) palette.accent else palette.surfaceElevated)
                        .border(
                            width = 1.dp,
                            color = if (selected) palette.accent else palette.borderSubtle,
                            shape = RoundedCornerShape(50)
                        )
                        .springClickable(pressedScale = 0.96f, haptic = false) { onSelect(id) }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = text,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) palette.onAccent else palette.textPrimary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceElevated)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = palette.textSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent
            )
        )
    }
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = palette.textSecondary
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StatPillColumn(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalAppPalette.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceElevated)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp)
    ) {
        Text(text = value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.accent, maxLines = 1)
        Text(text = label, fontSize = 11.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ProfileActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        ChevronRightIcon(modifier = Modifier.size(16.dp), tint = palette.textMuted)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpNextQueueSheet(
    state: PlaybackUiState,
    onPlayQueueIndex: (Int) -> Unit,
    onPlaySuggestion: (MusicTrack) -> Unit,
    onEnqueueSuggestion: (MusicTrack) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit = {},
    onMoveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    onSelectRadioTuner: (RadioTunerMode) -> Unit = {},
    onClearUpcoming: () -> Unit = {},
    onToggleAutoplay: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val queueTrackIds = remember(state.queue) {
        state.queue.mapTo(mutableSetOf()) { it.id }
    }
    val queuedSuggestedTracks = remember(state.suggestedTracks, queueTrackIds) {
        state.suggestedTracks.filterNot { it.id in queueTrackIds }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (state.isRadioActive) "Radio Queue" else "Up Next Queue",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.queue.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.accent)
                                    .springClickable(pressedScale = 0.96f) {
                                        onPlayQueueIndex(0)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                PlayIcon(modifier = Modifier.size(13.dp), tint = palette.onAccent)
                                Text(
                                    text = "Play all",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.onAccent
                                )
                            }
                        }
                        if (state.queue.size > 1) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.surfaceCard)
                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                    .springClickable(pressedScale = 0.96f, onClick = onClearUpcoming)
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                TrashIcon(modifier = Modifier.size(13.dp), tint = palette.textSecondary)
                                Text(
                                    text = "Clear",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(RadioTunerMode.entries, key = { "tuner_${it.id}" }) { mode ->
                        val active = state.radioTuner == mode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (active) palette.accent else palette.surfaceCard)
                                .border(
                                    1.dp,
                                    if (active) palette.accent else palette.borderSubtle,
                                    RoundedCornerShape(50)
                                )
                                .clickable { onSelectRadioTuner(mode) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) palette.onAccent else palette.textSecondary
                            )
                        }
                    }
                }
            }

            itemsIndexed(
                items = state.queue,
                key = { idx, track -> "q_${idx}_${track.id}" },
                contentType = { _, _ -> "queue_track" }
            ) { idx, track ->
                val isCurrent = idx == state.queueIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isCurrent) palette.accentContainer else palette.surfaceCard)
                        .border(
                            1.dp,
                            if (isCurrent) palette.accent.copy(alpha = 0.45f) else palette.borderSubtle,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { onPlayQueueIndex(idx) }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isCurrent) {
                        EqualizerBarsIcon(
                            modifier = Modifier.size(16.dp),
                            tint = palette.accent
                        )
                    } else {
                        DragHandleIcon(
                            modifier = Modifier.size(16.dp),
                            tint = palette.textMuted
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    TrackArtworkImage(
                        url = track.resolvedThumbnailUrl,
                        contentDescription = track.title,
                        modifier = Modifier.size(44.dp),
                        cornerRadius = 10.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isCurrent) palette.textPrimary else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.artist,
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = track.durationFormatted,
                        fontSize = 12.sp,
                        color = palette.textMuted,
                        style = FmTabularNumberStyle,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    if (!isCurrent) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (idx > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable { onMoveQueueItem(idx, idx - 1) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    ChevronDownIcon(
                                        modifier = Modifier
                                            .size(13.dp)
                                            .rotate(180f),
                                        tint = palette.textMuted
                                    )
                                }
                            }
                            if (idx < state.queue.lastIndex) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable { onMoveQueueItem(idx, idx + 1) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    ChevronDownIcon(
                                        modifier = Modifier.size(13.dp),
                                        tint = palette.textMuted
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable { onRemoveQueueIndex(idx) },
                                contentAlignment = Alignment.Center
                            ) {
                                CloseIcon(modifier = Modifier.size(13.dp), tint = palette.textMuted)
                            }
                        }
                    }
                }
            }

            if (queuedSuggestedTracks.isNotEmpty()) {
                items(queuedSuggestedTracks, key = { "sug_${it.id}" }) { sug ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                            .clickable { onPlaySuggestion(sug) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrackArtworkImage(
                            url = sug.resolvedThumbnailUrl,
                            contentDescription = sug.title,
                            modifier = Modifier.size(44.dp),
                            cornerRadius = 10.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sug.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${sug.artist} • ${sug.durationFormatted}",
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.accentContainer)
                                .clickable { onEnqueueSuggestion(sug) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("+ Queue", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun EqualizerControlsContent(
    showHeading: Boolean = false
) {
    val palette = LocalAppPalette.current
    val app = LocalContext.current.applicationContext as? MusicApplication
    val savedProfiles = if (app != null) {
        app.eqSavedProfiles.collectAsState().value
    } else {
        emptyList()
    }
    var showSavePresetRow by remember { mutableStateOf(false) }
    var customPresetName by remember { mutableStateOf("") }
    var showSaveProfileDialog by remember { mutableStateOf(false) }
    var profileNameInput by remember { mutableStateOf("") }
    val eqOn = MusicEqualizerController.isEnabled
    val isFlat = MusicEqualizerController.bandGainsDb.all { kotlin.math.abs(it) < 0.05f }
    val currentBandLevelsMb = MusicEqualizerController.bandGainsDb.map { (it * 100f).toInt() }
    val currentBassBoostMb = (MusicEqualizerController.bassBoostLevel * 1000f).toInt()
    val currentVirtualizerMb = (MusicEqualizerController.virtualizerLevel * 1000f).toInt()
    val peakReductionDb = app?.computeEqPeakReductionDb(currentBandLevelsMb, currentBassBoostMb) ?: 0f
    val peakBadgeText = if (peakReductionDb > 0.05f) {
        String.format(java.util.Locale.US, "Peak: -%.1f dB", peakReductionDb)
    } else {
        "Peak: 0.0 dB"
    }

    if (showSaveProfileDialog) {
        AlertDialog(
            onDismissRequest = { showSaveProfileDialog = false },
            containerColor = palette.surfaceLow,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Save EQ profile", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Saves all 5 EQ bands, bass boost, and virtualizer levels under a custom profile name.",
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = profileNameInput,
                        onValueChange = { profileNameInput = it },
                        placeholder = { Text("e.g. Studio Headphones", color = palette.textMuted, fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.borderSubtle
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        app?.saveEqProfile(
                            name = profileNameInput,
                            bandLevelsMb = currentBandLevelsMb,
                            bassBoost = currentBassBoostMb,
                            virtualizer = currentVirtualizerMb
                        )
                        profileNameInput = ""
                        showSaveProfileDialog = false
                    },
                    enabled = profileNameInput.isNotBlank() && app != null,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveProfileDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Equalizer Switch Card (Mockup 1)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.surfaceCard,
            border = BorderStroke(1.dp, palette.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = if (showHeading) "Equalizer" else "Equalizer (${MusicEqualizerController.selectedPresetName})",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (!eqOn) "Bypassed" else if (isFlat) "Flat • 0 dB" else "Active • ${MusicEqualizerController.selectedPresetName}",
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (peakReductionDb > 0.05f) palette.accentContainer else palette.surfaceElevated)
                                .border(
                                    1.dp,
                                    if (peakReductionDb > 0.05f) palette.accent.copy(alpha = 0.45f) else palette.borderSubtle,
                                    RoundedCornerShape(50)
                                )
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = peakBadgeText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (peakReductionDb > 0.05f) palette.accent else palette.textSecondary,
                                style = FmTabularNumberStyle,
                                maxLines = 1
                            )
                        }
                    }
                }
                Switch(
                    checked = eqOn,
                    onCheckedChange = { MusicEqualizerController.setEqEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.onAccent,
                        checkedTrackColor = palette.accent
                    )
                )
            }
        }

        // Saved Profiles Row (EQ bands + bass boost + virtualizer snapshots)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.surfaceCard,
            border = BorderStroke(1.dp, palette.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Saved profiles",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(palette.accentContainer)
                            .border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .springClickable(pressedScale = 0.96f) {
                                profileNameInput = ""
                                showSaveProfileDialog = true
                            }
                            .padding(horizontal = 11.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Save as…",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent
                        )
                    }
                }
                if (savedProfiles.isEmpty()) {
                    Text(
                        text = "No saved profiles yet — snapshot your current EQ, bass & virtualizer.",
                        fontSize = 11.sp,
                        color = palette.textMuted
                    )
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(savedProfiles, key = { "eq_prof_${it.id}" }) { profile ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.surfaceElevated)
                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                    .springClickable(pressedScale = 0.96f) {
                                        profile.bandLevelsMb.forEachIndexed { idx, mb ->
                                            if (idx < MusicEqualizerController.bandGainsDb.size) {
                                                MusicEqualizerController.setBandGainDb(idx, mb / 100f)
                                            }
                                        }
                                        MusicEqualizerController.setBassBoost((profile.bassBoost / 1000f).coerceIn(0f, 1f))
                                        MusicEqualizerController.setVirtualizer((profile.virtualizer / 1000f).coerceIn(0f, 1f))
                                    }
                                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = profile.name,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1
                                )
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .clickable { app?.deleteEqProfile(profile.id) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "×",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Preset Pills Row with checkmark on selected (Mockup 1)
        val builtInNames = remember { EqualizerPresets.map { it.name }.toSet() }
        val allPresets = EqualizerPresets + MusicEqualizerController.customPresets
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(allPresets, key = { idx, preset -> "eq_${idx}_${preset.name}" }) { _, preset ->
                val selected = MusicEqualizerController.selectedPresetName == preset.name
                val isCustom = !builtInNames.contains(preset.name)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) palette.accent else palette.surfaceCard)
                        .border(
                            1.dp,
                            if (selected) palette.accent else palette.borderSubtle,
                            RoundedCornerShape(50)
                        )
                        .springClickable(pressedScale = 0.96f) { MusicEqualizerController.selectPreset(preset) }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (selected) CheckIcon(modifier = Modifier.size(13.dp), tint = palette.onAccent)
                    Text(
                        text = preset.name,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) palette.onAccent else palette.textPrimary
                    )
                    if (isCustom) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .clickable { MusicEqualizerController.deleteCustomPreset(preset.name) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("×", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (selected) palette.onAccent else palette.textMuted)
                        }
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                        .springClickable(pressedScale = 0.96f) { showSavePresetRow = !showSavePresetRow }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (showSavePresetRow) "Cancel" else "+ Save",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent
                    )
                }
            }
        }

        if (showSavePresetRow) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = customPresetName,
                    onValueChange = { customPresetName = it },
                    placeholder = { Text("Custom preset name", color = palette.textMuted, fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.borderSubtle
                    )
                )
                Button(
                    onClick = {
                        if (MusicEqualizerController.saveCustomPreset(customPresetName)) {
                            customPresetName = ""
                            showSavePresetRow = false
                        }
                    },
                    enabled = customPresetName.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                ) {
                    Text("Save")
                }
            }
        }

        // Vertical 5-Band Slider Card (+12 dB / 0 dB / -12 dB — Mockup 1)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = palette.surfaceCard,
            border = BorderStroke(1.dp, palette.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .height(176.dp)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text("+12 dB", fontSize = 10.sp, color = palette.textMuted, style = FmTabularNumberStyle)
                    Text("0 dB", fontSize = 10.sp, color = palette.textMuted, style = FmTabularNumberStyle)
                    Text("-12 dB", fontSize = 10.sp, color = palette.textMuted, style = FmTabularNumberStyle)
                }

                MusicEqualizerController.bandLabels.forEachIndexed { idx, label ->
                    val gain = MusicEqualizerController.bandGainsDb[idx]
                    val norm = ((gain + 12f) / 24f).coerceIn(0f, 1f)
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(170.dp)
                                .pointerInput(idx) {
                                    detectTapGestures { offset ->
                                        val frac = (1f - (offset.y / size.height.coerceAtLeast(1))).coerceIn(0f, 1f)
                                        MusicEqualizerController.setBandGainDb(idx, frac * 24f - 12f)
                                    }
                                }
                                .draggable(
                                    orientation = Orientation.Vertical,
                                    state = rememberDraggableState { delta ->
                                        val cur = MusicEqualizerController.bandGainsDb[idx]
                                        val next = (cur - (delta / 170f) * 24f).coerceIn(-12f, 12f)
                                        MusicEqualizerController.setBandGainDb(idx, next)
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(164.dp)
                            ) {
                                val cx = size.width / 2f
                                val thumbY = size.height * (1f - norm)
                                val trackW = 5.dp.toPx()
                                drawLine(
                                    color = palette.textMuted.copy(alpha = 0.28f),
                                    start = Offset(cx, 0f),
                                    end = Offset(cx, size.height),
                                    strokeWidth = trackW,
                                    cap = StrokeCap.Round
                                )
                                drawLine(
                                    color = palette.accent,
                                    start = Offset(cx, size.height),
                                    end = Offset(cx, thumbY),
                                    strokeWidth = trackW,
                                    cap = StrokeCap.Round
                                )
                                drawCircle(
                                    color = if (palette.isLight) Color(0xFF3E4518) else palette.textPrimary,
                                    radius = 7.dp.toPx(),
                                    center = Offset(cx, thumbY)
                                )
                            }
                        }
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                            style = FmTabularNumberStyle,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Bass boost card (Mockup 1)
        val bassBoostLevel = MusicEqualizerController.bassBoostLevel
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.surfaceCard,
            border = BorderStroke(1.dp, palette.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Bass boost", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text("+${(bassBoostLevel * 10).toInt()} dB", fontSize = 12.sp, color = palette.textSecondary, style = FmTabularNumberStyle)
                }
                Slider(
                    value = bassBoostLevel,
                    onValueChange = { MusicEqualizerController.setBassBoost(it) },
                    colors = SliderDefaults.colors(
                        thumbColor = palette.accent,
                        activeTrackColor = palette.accent,
                        inactiveTrackColor = palette.surfaceElevated
                    )
                )
            }
        }

        // Virtualizer card (Mockup 1)
        val virtualizerLevel = MusicEqualizerController.virtualizerLevel
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.surfaceCard,
            border = BorderStroke(1.dp, palette.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Virtualizer", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text("+${(virtualizerLevel * 10).toInt()} dB", fontSize = 12.sp, color = palette.textSecondary, style = FmTabularNumberStyle)
                }
                Slider(
                    value = virtualizerLevel,
                    onValueChange = { MusicEqualizerController.setVirtualizer(it) },
                    colors = SliderDefaults.colors(
                        thumbColor = palette.accent,
                        activeTrackColor = palette.accent,
                        inactiveTrackColor = palette.surfaceElevated
                    )
                )
            }
        }

        // Full-width Reset button (Mockup 1)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(palette.surfaceElevated)
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                .springClickable(pressedScale = 0.97f) { MusicEqualizerController.resetAll() }
                .padding(vertical = 13.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Reset",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            EqualizerControlsContent(showHeading = true)
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackOptionsSheet(
    track: MusicTrack,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    sleepTimerMinutesRemaining: Int? = null,
    isArtistFollowed: Boolean = false,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit = {},
    onStartRadio: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    onOpenSleepTimer: () -> Unit = {},
    onToggleFavorite: () -> Unit,
    onToggleDownload: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenArtist: ((String) -> Unit)? = null,
    onOpenAlbum: ((String, String) -> Unit)? = null,
    onToggleFollowArtist: ((String) -> Unit)? = null,
    onNotInterested: (() -> Unit)? = null,
    onBlockArtist: ((String) -> Unit)? = null,
    onSendToDesktop: (() -> Unit)? = null,
    onShare: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TrackArtworkImage(
                    url = track.resolvedThumbnailUrl,
                    contentDescription = track.title,
                    modifier = Modifier.size(52.dp),
                    cornerRadius = 12.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${track.artist} • ${track.durationFormatted}",
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            OptionSheetRow("Play now", { onPlayNow(); onDismiss() }) {
                PlayIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
            }
            OptionSheetRow("Play next", { onPlayNext(); onDismiss() }) {
                NextIcon(modifier = Modifier.size(18.dp), tint = palette.textPrimary)
            }
            OptionSheetRow("Add to queue", { onAddToQueue(); onDismiss() }) {
                QueueMusicIcon(modifier = Modifier.size(18.dp), tint = palette.textPrimary)
            }
            OptionSheetRow("Start radio", { onStartRadio(); onDismiss() }) {
                RadioIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
            }
            OptionSheetRow("View queue", { onDismiss(); onOpenQueue() }) {
                ListViewIcon(modifier = Modifier.size(18.dp), tint = palette.textPrimary)
            }
            OptionSheetRow(
                if (sleepTimerMinutesRemaining != null) "Sleep timer (${sleepTimerMinutesRemaining}m left)" else "Sleep timer",
                { onDismiss(); onOpenSleepTimer() }
            ) {
                TimerIcon(
                    modifier = Modifier.size(18.dp),
                    tint = if (sleepTimerMinutesRemaining != null) palette.accent else palette.textPrimary
                )
            }
            OptionSheetRow(
                if (isFavorite) "Remove from Liked" else "Save to Liked",
                { onToggleFavorite(); onDismiss() }
            ) {
                HeartIcon(modifier = Modifier.size(18.dp), tint = palette.accent, isFilled = isFavorite)
            }
            val isLocalTrack = track.id.startsWith("local_") ||
                track.streamUrl.startsWith("file://") ||
                track.streamUrl.startsWith("content://")
            if (!isLocalTrack) {
                OptionSheetRow(
                    when {
                        isDownloading -> "Saving to Music/FM Music..."
                        isDownloaded -> "Saved in Music/FM Music (Remove)"
                        else -> "Download to Music/FM Music"
                    },
                    { onToggleDownload(); onDismiss() }
                ) {
                    DownloadIcon(modifier = Modifier.size(18.dp), tint = palette.textPrimary)
                }
            }
            OptionSheetRow("Add to playlist", { onAddToPlaylist(); onDismiss() }) {
                PlusIcon(modifier = Modifier.size(18.dp), tint = palette.textPrimary)
            }
            if (onOpenArtist != null && track.artist.isNotBlank()) {
                OptionSheetRow("Go to Artist (${track.artist})", { onDismiss(); onOpenArtist(track.artist) }) {
                    PersonProfileIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                }
            }
            if (onToggleFollowArtist != null && track.artist.isNotBlank()) {
                OptionSheetRow(
                    if (isArtistFollowed) "Following ${track.artist}" else "Follow ${track.artist}",
                    { onToggleFollowArtist(track.artist); onDismiss() }
                ) {
                    if (isArtistFollowed) {
                        CheckIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                    } else {
                        PlusIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                    }
                }
            }
            if (onNotInterested != null) {
                OptionSheetRow("Not interested in this track", { onNotInterested(); onDismiss() }) {
                    CloseIcon(modifier = Modifier.size(16.dp), tint = palette.textSecondary)
                }
            }
            if (onBlockArtist != null && track.artist.isNotBlank()) {
                OptionSheetRow("Don't recommend ${track.artist}", { onBlockArtist(track.artist); onDismiss() }) {
                    CloseIcon(modifier = Modifier.size(16.dp), tint = Color(0xFFFF6B6B))
                }
            }
            val ignoredAlbums = setOf("Single", "FM Music", "YouTube Music", "Search", "Up Next Radio", "Saved Track", "Podcast", "Album")
            if (onOpenAlbum != null && track.album.isNotBlank() && track.album !in ignoredAlbums) {
                OptionSheetRow("View Album (${track.album})", { onDismiss(); onOpenAlbum(track.album, track.artist) }) {
                    PinDiscIcon(modifier = Modifier.size(18.dp), tint = palette.textPrimary)
                }
            }
            if (onSendToDesktop != null) {
                OptionSheetRow("Beam to PC / Mac (Wi-Fi)", { onDismiss(); onSendToDesktop() }) {
                    RadioIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                }
            }
            OptionSheetRow("Share track", { onShare(); onDismiss() }) {
                ShareIcon(modifier = Modifier.size(18.dp), tint = palette.textPrimary)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

sealed interface BrowseSheetTarget {
    data class Artist(val name: String, val browseId: String = "") : BrowseSheetTarget
    data class Album(val title: String, val artist: String, val browseId: String = "") : BrowseSheetTarget
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistAlbumBrowseSheet(
    target: BrowseSheetTarget,
    activeTrackId: String?,
    downloadedIds: Set<String> = emptySet(),
    downloadingIds: Set<String> = emptySet(),
    isArtistFollowed: Boolean = false,
    onToggleFollowArtist: ((String) -> Unit)? = null,
    onFetchArtist: suspend (String, String) -> com.fmmusic.client.network.ArtistDetailResult,
    onFetchAlbum: suspend (String, String, String) -> com.fmmusic.client.network.AlbumDetailResult,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onOpenTrackOptions: (MusicTrack) -> Unit,
    onDownloadAllTracks: ((List<MusicTrack>) -> Unit)? = null,
    onNavigateTarget: (BrowseSheetTarget) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    var isLoading by remember(target) { mutableStateOf(true) }
    var artistDetail by remember(target) { mutableStateOf<com.fmmusic.client.network.ArtistDetailResult?>(null) }
    var albumDetail by remember(target) { mutableStateOf<com.fmmusic.client.network.AlbumDetailResult?>(null) }

    LaunchedEffect(target) {
        isLoading = true
        when (target) {
            is BrowseSheetTarget.Artist -> {
                artistDetail = runCatching { onFetchArtist(target.name, target.browseId) }.getOrNull()
                albumDetail = null
            }
            is BrowseSheetTarget.Album -> {
                albumDetail = runCatching { onFetchAlbum(target.title, target.artist, target.browseId) }.getOrNull()
                artistDetail = null
            }
        }
        isLoading = false
    }

    val tracks = when (target) {
        is BrowseSheetTarget.Artist -> artistDetail?.topSongs.orEmpty()
        is BrowseSheetTarget.Album -> albumDetail?.tracks.orEmpty()
    }
    val headerTitle = when (target) {
        is BrowseSheetTarget.Artist -> artistDetail?.name ?: target.name
        is BrowseSheetTarget.Album -> albumDetail?.title ?: target.title
    }
    val headerSubtitle = when (target) {
        is BrowseSheetTarget.Artist -> artistDetail?.subscriberCount?.takeIf { it.isNotBlank() } ?: "Artist"
        is BrowseSheetTarget.Album -> albumDetail?.subtitle?.takeIf { it.isNotBlank() } ?: target.artist
    }
    val headerThumb = when (target) {
        is BrowseSheetTarget.Artist -> artistDetail?.thumbnailUrl.orEmpty()
        is BrowseSheetTarget.Album -> albumDetail?.thumbnailUrl.orEmpty()
    }
    val description = when (target) {
        is BrowseSheetTarget.Artist -> artistDetail?.description.orEmpty()
        is BrowseSheetTarget.Album -> albumDetail?.description.orEmpty()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrackArtworkImage(
                        url = headerThumb,
                        contentDescription = headerTitle,
                        modifier = Modifier.size(72.dp),
                        cornerRadius = if (target is BrowseSheetTarget.Artist) 36.dp else 16.dp
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (target is BrowseSheetTarget.Artist) "ARTIST" else "ALBUM",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.accent,
                            letterSpacing = 1.2.sp
                        )
                        Text(
                            text = headerTitle,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = headerSubtitle,
                            fontSize = 13.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (description.isNotBlank()) {
                item {
                    Text(
                        text = description,
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (tracks.isNotEmpty()) {
                item {
                    val remaining = tracks.count { !downloadedIds.contains(it.id) }
                    val isBulkDl = tracks.any { downloadingIds.contains(it.id) }
                    val allOffline = remaining == 0
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.accent)
                                    .clickable { onPlayTrack(tracks.first(), tracks) }
                                    .padding(horizontal = 16.dp, vertical = 9.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PlayIcon(modifier = Modifier.size(15.dp), tint = palette.onAccent)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Play all", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.onAccent)
                                }
                            }
                        }
                        item {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.surfaceCard)
                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                    .clickable {
                                        val shuffled = tracks.shuffled()
                                        shuffled.firstOrNull()?.let { onPlayTrack(it, shuffled) }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 9.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ShuffleIcon(modifier = Modifier.size(15.dp), tint = palette.textPrimary)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Shuffle", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                }
                            }
                        }
                        if (target is BrowseSheetTarget.Artist && onToggleFollowArtist != null) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (isArtistFollowed) palette.accentContainer else palette.surfaceCard)
                                        .border(
                                            1.dp,
                                            if (isArtistFollowed) palette.accent.copy(alpha = 0.5f) else palette.borderSubtle,
                                            RoundedCornerShape(50)
                                        )
                                        .clickable { onToggleFollowArtist(headerTitle) }
                                        .padding(horizontal = 15.dp, vertical = 9.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (isArtistFollowed) {
                                            CheckIcon(modifier = Modifier.size(14.dp), tint = palette.accent)
                                        } else {
                                            PlusIcon(modifier = Modifier.size(14.dp), tint = palette.textPrimary)
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            if (isArtistFollowed) "Following" else "Follow",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isArtistFollowed) palette.accent else palette.textPrimary
                                        )
                                    }
                                }
                            }
                        }
                        if (onDownloadAllTracks != null) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (allOffline) palette.accentContainer else palette.surfaceCard)
                                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                        .clickable(enabled = !allOffline && !isBulkDl) { onDownloadAllTracks(tracks) }
                                        .padding(horizontal = 15.dp, vertical = 9.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (allOffline) {
                                            CheckIcon(modifier = Modifier.size(14.dp), tint = palette.accent)
                                        } else {
                                            DownloadIcon(modifier = Modifier.size(14.dp), tint = palette.textPrimary)
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = when {
                                                allOffline -> "Offline"
                                                isBulkDl -> "Downloading..."
                                                else -> "Download ($remaining)"
                                            },
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (allOffline) palette.accent else palette.textPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isLoading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), color = palette.accent)
                    }
                }
            } else {
                item {
                    Text(
                        text = if (target is BrowseSheetTarget.Artist) "Top Songs" else "Tracks (${tracks.size})",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                }
                itemsIndexed(tracks, key = { idx, t -> "browse_${idx}_${t.id}" }) { idx, track ->
                    val isActive = track.id == activeTrackId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isActive) palette.accentContainer else palette.surfaceCard)
                            .border(
                                1.dp,
                                if (isActive) palette.accent.copy(alpha = 0.5f) else palette.borderSubtle,
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { onPlayTrack(track, tracks) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textMuted,
                            modifier = Modifier.width(24.dp)
                        )
                        TrackArtworkImage(
                            url = track.resolvedThumbnailUrl,
                            contentDescription = track.title,
                            modifier = Modifier.size(44.dp),
                            cornerRadius = 10.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isActive) palette.accent else palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.artist} • ${track.durationFormatted}",
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable { onOpenTrackOptions(track) },
                            contentAlignment = Alignment.Center
                        ) {
                            MoreVertIcon(modifier = Modifier.size(16.dp), tint = palette.textSecondary)
                        }
                    }
                }

                val releaseCards = (artistDetail?.albums.orEmpty() + artistDetail?.singles.orEmpty())
                if (target is BrowseSheetTarget.Artist && releaseCards.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Albums & Singles",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                    }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            itemsIndexed(releaseCards, key = { idx, card -> "rel_${idx}_${card.browseId}" }) { _, card ->
                                Column(
                                    modifier = Modifier
                                        .width(132.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(palette.surfaceCard)
                                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                                        .clickable {
                                            onNavigateTarget(
                                                BrowseSheetTarget.Album(
                                                    title = card.title,
                                                    artist = headerTitle,
                                                    browseId = card.browseId
                                                )
                                            )
                                        }
                                        .padding(10.dp)
                                ) {
                                    TrackArtworkImage(
                                        url = card.thumbnailUrl,
                                        contentDescription = card.title,
                                        modifier = Modifier.size(112.dp),
                                        cornerRadius = 10.dp
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = card.title,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (card.subtitle.isNotBlank()) {
                                        Text(
                                            text = card.subtitle,
                                            fontSize = 11.sp,
                                            color = palette.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(18.dp)) }
        }
    }
}

@Composable
private fun OptionSheetRow(
    label: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceCard)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Spacer(modifier = Modifier.width(12.dp))
        Text(text = label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
    }
}

@Composable
fun ThemeCustomizationDialog(
    currentThemeId: String,
    currentAccentHex: String,
    dynamicColorEnabled: Boolean,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSelectTheme: (String) -> Unit,
    onSelectAccent: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val app = MusicApplication.instance
    val artworkStyle by app.artworkStyle.collectAsState()
    var customHexInput by remember(currentAccentHex) { mutableStateOf(currentAccentHex) }
    var hexValidationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceCard,
        title = { Text("Theme & Color Engine", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Dynamic Album Color", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                        Text("Palette API extraction", fontSize = 11.sp, color = palette.textSecondary)
                    }
                    Switch(
                        checked = dynamicColorEnabled,
                        onCheckedChange = onToggleDynamicColor,
                        colors = SwitchDefaults.colors(checkedThumbColor = palette.onAccent, checkedTrackColor = palette.accent)
                    )
                }

                Text("Now Playing Artwork Style", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("CARD" to "Card", "VINYL" to "Vinyl", "GLOW" to "Framed").forEach { (id, label) ->
                        val selected = artworkStyle == id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) palette.accent else palette.surfaceElevated)
                                .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(10.dp))
                                .clickable { app.setArtworkStyle(id) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) palette.onAccent else palette.textSecondary
                            )
                        }
                    }
                }

                Text("Surface Style", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                AppThemes.forEach { themeSpec ->
                    val selected = themeSpec.id == currentThemeId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) palette.accentContainer else palette.surfaceElevated)
                            .border(1.dp, if (selected) palette.accent else palette.borderSubtle, RoundedCornerShape(12.dp))
                            .clickable { onSelectTheme(themeSpec.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(themeSpec.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(themeSpec.subtitle, fontSize = 11.sp, color = palette.textSecondary)
                        }
                        if (selected) CheckIcon(modifier = Modifier.size(16.dp), tint = palette.accent)
                    }
                }

                Text("Idle / Manual Accent", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(AccentPresets) { preset ->
                        val selected = currentAccentHex.equals(preset.hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(preset.color)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) {
                                        if (preset.color.luminance() > 0.34f) Color(0xFF0A0A0C) else Color.White
                                    } else {
                                        Color.White.copy(alpha = 0.22f)
                                    },
                                    shape = CircleShape
                                )
                                .clickable {
                                    customHexInput = preset.hex
                                    hexValidationError = null
                                    onSelectAccent(preset.hex)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                CheckIcon(
                                    modifier = Modifier.size(16.dp),
                                    tint = if (preset.color.luminance() > 0.34f) Color(0xFF0A0A0C) else Color.White
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customHexInput,
                        onValueChange = {
                            customHexInput = it
                            hexValidationError = null
                        },
                        placeholder = { Text("#FF6B8B", color = palette.textMuted, fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.borderSubtle
                        )
                    )
                    Button(
                        onClick = {
                            val clean = customHexInput.trim().let { if (it.startsWith("#")) it else "#$it" }
                            if (clean.matches(Regex("^#[0-9A-Fa-f]{6}$"))) {
                                hexValidationError = null
                                onSelectAccent(clean.uppercase())
                            } else {
                                hexValidationError = "Enter a 6-digit hex code like #007AFF."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                    ) {
                        Text("Apply")
                    }
                }
                hexValidationError?.let { err ->
                    Text(err, fontSize = 11.sp, color = Color(0xFFFF8A9B))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
            ) {
                Text("Done")
            }
        }
    )
}

@Composable
fun CreatePlaylistDialog(
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceCard,
        title = { Text("New playlist", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text("Playlist name", color = palette.textMuted) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary,
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.borderSubtle
                )
            )
        },
        confirmButton = {
            Button(
                onClick = { if (name.trim().isNotEmpty()) onCreate(name.trim()) },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) }
        }
    )
}

@Composable
fun ImportPlaylistDialog(
    onImported: (ImportedPlaylistResult) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sourceInput by remember { mutableStateOf("") }
    var customName by remember { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    reader.readText()
                }.orEmpty()
            }.onSuccess { text ->
                if (text.isNotBlank()) {
                    sourceInput = text
                    errorMessage = null
                    statusText = "File loaded. Tap Import to match tracks."
                } else {
                    errorMessage = "Selected file is empty."
                }
            }.onFailure { err ->
                errorMessage = err.message ?: "Unable to read selected file."
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isImporting) onDismiss() },
        containerColor = palette.surfaceCard,
        title = {
            Text(
                text = "Import Playlist",
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Paste a public Spotify, YouTube Music, or Apple Music playlist link, Exportify CSV, M3U, or 'Song - Artist' lines.",
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    lineHeight = 17.sp
                )

                OutlinedTextField(
                    value = customName,
                    onValueChange = { if (!isImporting) customName = it },
                    placeholder = { Text("Custom playlist name (optional)", color = palette.textMuted, fontSize = 13.sp) },
                    singleLine = true,
                    enabled = !isImporting,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.borderSubtle
                    )
                )

                OutlinedTextField(
                    value = sourceInput,
                    onValueChange = {
                        if (!isImporting) {
                            sourceInput = it
                            errorMessage = null
                        }
                    },
                    placeholder = {
                        Text(
                            text = "https://open.spotify.com/playlist/...\nor paste Song - Artist lines",
                            color = palette.textMuted,
                            fontSize = 12.sp
                        )
                    },
                    minLines = 3,
                    maxLines = 5,
                    enabled = !isImporting,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.borderSubtle
                    )
                )

                OutlinedButton(
                    onClick = {
                        filePicker.launch(arrayOf("text/*", "application/json", "audio/x-mpegurl", "*/*"))
                    },
                    enabled = !isImporting,
                    border = BorderStroke(1.dp, palette.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Choose File (.csv, .m3u, .txt, .json)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent
                    )
                }

                if (isImporting) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(50)),
                        color = palette.accent,
                        trackColor = palette.surfaceElevated
                    )
                }

                if (!statusText.isNullOrBlank()) {
                    Text(
                        text = statusText!!,
                        fontSize = 11.sp,
                        color = palette.accent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage!!,
                        fontSize = 12.sp,
                        color = Color(0xFFFF7B89)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = sourceInput.trim()
                    if (trimmed.isEmpty() || isImporting) return@Button
                    isImporting = true
                    errorMessage = null
                    statusText = "Reading playlist..."
                    scope.launch {
                        runCatching {
                            PlaylistImportRepository.importPlaylist(
                                rawUrlOrText = trimmed,
                                customName = customName.trim(),
                                onStatus = { msg -> statusText = msg }
                            )
                        }.onSuccess { result ->
                            isImporting = false
                            onImported(result)
                        }.onFailure { err ->
                            isImporting = false
                            statusText = null
                            errorMessage = err.message ?: "Failed to import playlist."
                        }
                    }
                },
                enabled = !isImporting && sourceInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent
                )
            ) {
                Text(if (isImporting) "Importing..." else "Import")
            }
        },
        dismissButton = {
            TextButton(
                onClick = { if (!isImporting) onDismiss() },
                enabled = !isImporting
            ) {
                Text("Cancel", color = palette.textSecondary)
            }
        }
    )
}

@Composable
fun RenamePlaylistDialog(
    playlist: UserPlaylist,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    var name by remember(playlist.id) { mutableStateOf(playlist.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceCard,
        title = { Text("Rename playlist", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary,
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.borderSubtle
                )
            )
        },
        confirmButton = {
            Button(
                onClick = { if (name.trim().isNotEmpty()) onRename(name.trim()) },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) }
        }
    )
}

@Composable
fun AddToPlaylistDialog(
    track: MusicTrack,
    playlists: List<UserPlaylist>,
    onAddToPlaylist: (String) -> Unit,
    onCreateNewPlaylistAndAdd: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    var quickName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceCard,
        title = { Text("Add to playlist", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(track.title, fontSize = 12.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                playlists.forEach { pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceElevated)
                            .clickable { onAddToPlaylist(pl.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(pl.name, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("${pl.tracks.size}", color = palette.accent, fontSize = 12.sp)
                    }
                }
                OutlinedTextField(
                    value = quickName,
                    onValueChange = { quickName = it },
                    placeholder = { Text("Or create new playlist...", color = palette.textMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.borderSubtle
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (quickName.trim().isNotEmpty()) onCreateNewPlaylistAndAdd(quickName.trim()) else onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
            ) {
                Text(if (quickName.trim().isNotEmpty()) "Create & Add" else "Close")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerDialog(
    currentMinutes: Int?,
    sleepAtEndOfTrack: Boolean = false,
    onSetTimer: (Int) -> Unit,
    onSetEndOfTrack: () -> Unit = {},
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Selection ids: 0 = Off, 15/30/45/60 = minutes, -1 = End of track (Mockups 4 & 5)
    var selectedChoice by remember(currentMinutes, sleepAtEndOfTrack) {
        mutableStateOf(
            when {
                sleepAtEndOfTrack -> -1
                currentMinutes != null -> currentMinutes
                else -> 0
            }
        )
    }
    val options = listOf(
        0 to "Off",
        15 to "15 min",
        30 to "30 min",
        45 to "45 min",
        60 to "1 hour",
        -1 to "End of track"
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Sleep timer",
                color = palette.textPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            if (currentMinutes != null || sleepAtEndOfTrack) {
                Text(
                    text = if (sleepAtEndOfTrack) "Active: Stops after current track" else "Active: $currentMinutes min remaining",
                    color = palette.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    style = FmTabularNumberStyle
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            options.forEach { (id, label) ->
                val selected = selectedChoice == id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { selectedChoice = id }
                        .padding(horizontal = 6.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .border(
                                width = 2.dp,
                                color = if (selected) palette.accent else palette.textMuted,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                            )
                        }
                    }
                    Text(
                        text = label,
                        color = palette.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        style = FmTabularNumberStyle
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(palette.accent)
                    .springClickable(pressedScale = 0.96f) {
                        when (selectedChoice) {
                            0 -> onCancelTimer()
                            -1 -> onSetEndOfTrack()
                            else -> onSetTimer(selectedChoice)
                        }
                    }
                    .padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TimerIcon(modifier = Modifier.size(18.dp), tint = palette.onAccent)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (selectedChoice == 0) "Turn off timer" else "Set timer",
                    color = palette.onAccent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
fun AppUpdateSettingsDialog(
    state: AppUpdateUiState,
    notificationsAllowed: Boolean = true,
    onEnableNotifications: () -> Unit = {},
    onCheckNow: () -> Unit,
    onOpenAvailableUpdate: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current

    LaunchedEffect(Unit) {
        if (!state.isChecking && !state.isDownloading && state.availableUpdate == null) {
            onCheckNow()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceCard,
        title = { Text("App Updates", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Installed: v${state.currentVersionName} (${state.currentVersionCode})",
                    fontSize = 13.sp,
                    color = palette.textSecondary
                )

                if (state.isChecking) {
                    Text(
                        text = "Checking for the latest version...",
                        fontSize = 12.sp,
                        color = palette.accent
                    )
                    LinearProgressIndicator(
                        color = palette.accent,
                        trackColor = palette.surfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (state.isDownloading) {
                    Text(
                        text = "Downloading latest update (${(state.downloadProgress * 100).toInt()}%)...",
                        fontSize = 12.sp,
                        color = palette.accent
                    )
                    LinearProgressIndicator(
                        progress = { state.downloadProgress },
                        color = palette.accent,
                        trackColor = palette.surfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                state.availableUpdate?.let { rel ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.accentContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "Update available: v${rel.versionName} (${rel.sizeFormatted})",
                                color = palette.accent,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = onOpenAvailableUpdate,
                                enabled = !state.isDownloading,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                            ) {
                                Text(if (state.isDownloading) "Downloading..." else "Update to Latest")
                            }
                        }
                    }
                }

                state.upToDateMessage?.let { Text(it, fontSize = 12.sp, color = palette.accent) }
                state.errorMessage?.let { Text(it, fontSize = 12.sp, color = Color(0xFFFF8A9B)) }

                if (!notificationsAllowed) {
                    TextButton(onClick = onEnableNotifications) {
                        Text("Allow Media Notification Permission", color = palette.accent)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onCheckNow,
                enabled = !state.isChecking && !state.isDownloading,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
            ) {
                Text(if (state.isChecking) "Checking..." else "Check Latest")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = palette.textSecondary) }
        }
    )
}

@Composable
fun AutoUpdatePromptDialog(
    release: ReleaseUpdateInfo,
    isDownloading: Boolean,
    downloadProgress: Float,
    onInstall: () -> Unit,
    onSkip: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val isMandatory = release.isMandatory
    AlertDialog(
        onDismissRequest = { if (!isMandatory) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isMandatory,
            dismissOnClickOutside = !isMandatory
        ),
        containerColor = palette.surfaceCard,
        title = {
            Text(
                text = if (isMandatory) {
                    "Required Update Available (v${release.versionName})"
                } else {
                    "Update Available (v${release.versionName})"
                },
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isMandatory) {
                        "A required update of FM Music (${release.sizeFormatted}) must be installed to continue."
                    } else {
                        "A newer version of FM Music (${release.sizeFormatted}) is ready to install."
                    },
                    color = palette.textSecondary,
                    fontSize = 13.sp
                )
                if (isDownloading) {
                    Text(
                        text = "Downloading (${(downloadProgress * 100).toInt()}%)...",
                        fontSize = 12.sp,
                        color = palette.accent
                    )
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        color = palette.accent,
                        trackColor = palette.surfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onInstall,
                enabled = !isDownloading,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
            ) {
                Text(if (isDownloading) "Downloading..." else "Update Now")
            }
        },
        dismissButton = if (!isMandatory) {
            {
                Row {
                    TextButton(onClick = onSkip) { Text("Skip", color = palette.textMuted) }
                    TextButton(onClick = onDismiss) { Text("Later", color = palette.textSecondary) }
                }
            }
        } else null
    )
}
