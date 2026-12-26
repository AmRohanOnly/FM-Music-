package com.fmmusic.client.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale

private const val MAX_UNDO_HISTORY = 100
private const val TIMING_STEP_MS = 500L
private const val FEEDBACK_BANNER_DURATION_MS = 2400L

private val LrcTimestampRegex = Regex("""\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
private val LrcTimestampStartRegex = Regex("""^\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
private val LrcMetadataTagRegex = Regex("""^\[[a-zA-Z]{2,8}:.*]$""")
private val LrcSectionTagRegex = Regex("""^\[[A-Za-z][^:\]\r\n]*]$""")

/**
 * Formats a millisecond position as an LRC timestamp `[mm:ss.cc]`.
 * Negative values are clamped to `[00:00.00]`.
 */
fun formatLrcTimestamp(ms: Long): String {
    val totalCentis = ms.coerceAtLeast(0L) / 10L
    val minutes = totalCentis / 6000L
    val seconds = (totalCentis % 6000L) / 100L
    val centis = totalCentis % 100L
    return String.format(Locale.US, "[%02d:%02d.%02d]", minutes, seconds, centis)
}

/**
 * Shifts all valid LRC timestamps in [raw] by [deltaMs], clamping each timestamp at `0ms`.
 * Plain text lines and malformed bracket tokens are left untouched.
 */
fun shiftLrcTimestamps(raw: String, deltaMs: Long): String {
    return raw.replace(LrcTimestampRegex) { match ->
        val minutes = match.groupValues[1].toLongOrNull() ?: return@replace match.value
        val seconds = match.groupValues[2].toLongOrNull() ?: return@replace match.value
        val fracRaw = match.groupValues[3]
        val fracMs = when (fracRaw.length) {
            1 -> fracRaw.toLongOrNull()?.times(100L) ?: 0L
            2 -> fracRaw.toLongOrNull()?.times(10L) ?: 0L
            3 -> fracRaw.toLongOrNull() ?: 0L
            else -> 0L
        }
        val currentMs = minutes * 60_000L + seconds * 1_000L + fracMs
        val shiftedMs = (currentMs + deltaMs).coerceAtLeast(0L)
        formatLrcTimestamp(shiftedMs)
    }
}

/**
 * Validates LRC lines and returns the 1-indexed line number of the first line that starts with `[`
 * (after optional leading whitespace) with a malformed timestamp.
 * Valid timestamp shapes include `[mm:ss]`, `[mm:ss.d]`, `[mm:ss.cc]`, `[mm:ss.ccc]`, and `[mm:ss:cc]`.
 * Standard LRC metadata tags (e.g. `[ar:Artist]`, `[ti:Title]`), plain section tags (e.g. `[Chorus]`,
 * `[Verse 1]`), plain unsynced lines, and blank lines are considered valid.
 */
fun findInvalidLrcLine(raw: String): Int? {
    raw.lines().forEachIndexed { index, line ->
        val trimmed = line.trim()
        if (!trimmed.startsWith("[")) return@forEachIndexed
        if (LrcMetadataTagRegex.matches(trimmed)) return@forEachIndexed
        if (LrcSectionTagRegex.matches(trimmed)) return@forEachIndexed
        var remaining = trimmed
        while (remaining.startsWith("[")) {
            val match = LrcTimestampStartRegex.find(remaining) ?: return index + 1
            remaining = remaining.substring(match.value.length)
        }
    }
    return null
}

private fun insertOrReplaceTimestampAtFocusedLine(
    value: TextFieldValue,
    timestampMs: Long
): TextFieldValue {
    val text = value.text
    val tag = formatLrcTimestamp(timestampMs)
    val cursor = value.selection.start.coerceIn(0, text.length)
    val lineStart = if (cursor == 0) 0 else text.lastIndexOf('\n', cursor - 1) + 1
    val lineEnd = text.indexOf('\n', cursor).let { if (it == -1) text.length else it }
    val currentLine = text.substring(lineStart, lineEnd)

    val firstNonWs = currentLine.indexOfFirst { !it.isWhitespace() }.let { if (it == -1) 0 else it }
    val contentAfterWs = currentLine.substring(firstNonWs)
    val existingMatch = LrcTimestampStartRegex.find(contentAfterWs)
    val replaceStart = lineStart + firstNonWs
    val replaceEnd = if (existingMatch != null) replaceStart + existingMatch.value.length else replaceStart
    val updatedText = text.replaceRange(replaceStart, replaceEnd, tag)
    val deltaLen = tag.length - (replaceEnd - replaceStart)
    val newCursor = if (cursor <= replaceEnd) {
        (replaceStart + tag.length).coerceIn(0, updatedText.length)
    } else {
        (cursor + deltaLen).coerceIn(0, updatedText.length)
    }
    return TextFieldValue(
        text = updatedText,
        selection = TextRange(newCursor)
    )
}

/**
 * Modal bottom sheet for editing, timing, importing, and exporting synced LRC lyrics.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsEditorModalSheet(
    trackTitle: String,
    artistName: String,
    initialLrc: String,
    currentPositionMs: Long,
    accentColor: Color,
    onSave: (String) -> Unit,
    onRevertToProvider: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val haptics = LocalAppHaptics.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val onAccentColor = remember(accentColor) {
        if (accentColor.luminance() > 0.55f) Color(0xFF0D0D0E) else Color.White
    }
    val errorColor = if (palette.isLight) Color(0xFFB3261E) else Color(0xFFFF8A80)
    val errorContainer = errorColor.copy(alpha = if (palette.isLight) 0.12f else 0.16f)

    var draft by remember(Unit) {
        mutableStateOf(
            TextFieldValue(
                text = initialLrc,
                selection = TextRange(initialLrc.length)
            )
        )
    }
    val undoStack = remember(Unit) { mutableStateListOf<TextFieldValue>() }
    val redoStack = remember(Unit) { mutableStateListOf<TextFieldValue>() }

    var showImportDialog by remember { mutableStateOf(false) }
    var importBuffer by remember { mutableStateOf("") }
    var showRevertConfirm by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackToken by remember { mutableStateOf(0) }

    LaunchedEffect(feedbackToken) {
        if (feedbackMessage != null) {
            delay(FEEDBACK_BANNER_DURATION_MS)
            feedbackMessage = null
        }
    }

    fun showFeedback(message: String) {
        feedbackMessage = message
        feedbackToken += 1
    }

    fun pushUndo(snapshot: TextFieldValue) {
        undoStack.add(snapshot)
        if (undoStack.size > MAX_UNDO_HISTORY) {
            undoStack.removeAt(0)
        }
    }

    fun applyDraftChange(next: TextFieldValue) {
        if (next.text != draft.text) {
            pushUndo(draft)
            redoStack.clear()
        }
        draft = next
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val previous = undoStack.removeAt(undoStack.lastIndex)
        redoStack.add(draft)
        draft = previous
        haptics.perform(HapticEvent.PRESS)
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val next = redoStack.removeAt(redoStack.lastIndex)
        pushUndo(draft)
        draft = next
        haptics.perform(HapticEvent.PRESS)
    }

    val invalidLine by remember(draft.text) {
        derivedStateOf { findInvalidLrcLine(draft.text) }
    }
    val lineCount by remember(draft.text) {
        derivedStateOf {
            if (draft.text.isEmpty()) 0 else draft.text.lines().size
        }
    }
    val syncedLineCount by remember(draft.text) {
        derivedStateOf {
            if (draft.text.isEmpty()) 0
            else draft.text.lines().count { LrcTimestampStartRegex.containsMatchIn(it.trimStart()) }
        }
    }
    val currentTimestampLabel = formatLrcTimestamp(currentPositionMs)

    val subtitle = remember(trackTitle, artistName) {
        listOf(trackTitle.trim(), artistName.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" • ")
    }

    val editorTextStyle = remember(palette.textPrimary) {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = palette.textPrimary
        ).merge(FmTabularNumberStyle)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Edit lyrics",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HeaderIconButton(
                    enabled = undoStack.isNotEmpty(),
                    contentDescription = "Undo",
                    onClick = ::undo
                ) { tint ->
                    UndoIcon(modifier = Modifier.size(18.dp), tint = tint)
                }

                HeaderIconButton(
                    enabled = redoStack.isNotEmpty(),
                    contentDescription = "Redo",
                    onClick = ::redo
                ) { tint ->
                    RedoIcon(modifier = Modifier.size(18.dp), tint = tint)
                }

                HeaderIconButton(
                    enabled = true,
                    contentDescription = "Close editor",
                    onClick = {
                        haptics.perform(HapticEvent.PRESS)
                        onDismiss()
                    }
                ) { tint ->
                    CloseIcon(modifier = Modifier.size(16.dp), tint = tint)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Quick Timing Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToolbarChip(
                    label = "-0.5s all",
                    useTabular = true,
                    accentColor = accentColor,
                    onClick = {
                        val shifted = shiftLrcTimestamps(draft.text, -TIMING_STEP_MS)
                        if (shifted != draft.text) {
                            val clampedSel = TextRange(
                                draft.selection.start.coerceIn(0, shifted.length),
                                draft.selection.end.coerceIn(0, shifted.length)
                            )
                            applyDraftChange(TextFieldValue(text = shifted, selection = clampedSel))
                            haptics.perform(HapticEvent.SEGMENT_TICK)
                            showFeedback("Shifted timestamps by -0.5s")
                        } else {
                            haptics.perform(HapticEvent.PRESS)
                            showFeedback("No timestamps to shift")
                        }
                    }
                )

                ToolbarChip(
                    label = "+0.5s all",
                    useTabular = true,
                    accentColor = accentColor,
                    onClick = {
                        val shifted = shiftLrcTimestamps(draft.text, TIMING_STEP_MS)
                        if (shifted != draft.text) {
                            val clampedSel = TextRange(
                                draft.selection.start.coerceIn(0, shifted.length),
                                draft.selection.end.coerceIn(0, shifted.length)
                            )
                            applyDraftChange(TextFieldValue(text = shifted, selection = clampedSel))
                            haptics.perform(HapticEvent.SEGMENT_TICK)
                            showFeedback("Shifted timestamps by +0.5s")
                        } else {
                            haptics.perform(HapticEvent.PRESS)
                            showFeedback("No timestamps to shift")
                        }
                    }
                )

                ToolbarChip(
                    label = "Insert time",
                    trailingBadge = currentTimestampLabel,
                    highlighted = true,
                    useTabular = true,
                    accentColor = accentColor,
                    leadingIcon = { tint ->
                        TimerIcon(modifier = Modifier.size(15.dp), tint = tint)
                    },
                    onClick = {
                        val updated = insertOrReplaceTimestampAtFocusedLine(draft, currentPositionMs)
                        applyDraftChange(updated)
                        haptics.perform(HapticEvent.PRESS)
                        showFeedback("Inserted $currentTimestampLabel")
                    }
                )

                ToolbarChip(
                    label = "Import LRC",
                    accentColor = accentColor,
                    leadingIcon = { tint ->
                        DownloadIcon(modifier = Modifier.size(15.dp), tint = tint)
                    },
                    onClick = {
                        importBuffer = ""
                        showImportDialog = true
                        haptics.perform(HapticEvent.PRESS)
                    }
                )

                ToolbarChip(
                    label = "Export / Copy LRC",
                    accentColor = accentColor,
                    leadingIcon = { tint ->
                        CopyIcon(modifier = Modifier.size(15.dp), tint = tint)
                    },
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        if (clipboard != null) {
                            val clip = ClipData.newPlainText(
                                if (trackTitle.isNotBlank()) "$trackTitle LRC" else "LRC Lyrics",
                                draft.text
                            )
                            clipboard.setPrimaryClip(clip)
                            haptics.perform(HapticEvent.CONFIRM)
                            showFeedback("Copied LRC to clipboard")
                        } else {
                            haptics.perform(HapticEvent.REJECT)
                            showFeedback("Clipboard unavailable")
                        }
                    }
                )
            }

            // Live timestamp validation banner
            AnimatedVisibility(
                visible = invalidLine != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                val badLine = invalidLine ?: 0
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(errorContainer)
                        .border(1.dp, errorColor.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WarningIcon(modifier = Modifier.size(18.dp), tint = errorColor)
                    Text(
                        text = "Line $badLine has an invalid timestamp. Expected [mm:ss.cc] or plain text.",
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = errorColor,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Confirmation / feedback banner
            AnimatedVisibility(
                visible = feedbackMessage != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accentColor.copy(alpha = if (palette.isLight) 0.16f else 0.14f))
                        .border(1.dp, accentColor.copy(alpha = 0.40f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CheckIcon(modifier = Modifier.size(16.dp), tint = if (palette.isLight) palette.textPrimary else accentColor)
                    Text(
                        text = feedbackMessage.orEmpty(),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (palette.isLight) palette.textPrimary else accentColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Metadata line above editor
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (syncedLineCount > 0) {
                        "$lineCount lines • $syncedLineCount synced"
                    } else {
                        "$lineCount lines • unsynced"
                    },
                    style = FmTabularNumberStyle.merge(
                        TextStyle(fontSize = 11.sp, color = palette.textMuted)
                    )
                )
                Text(
                    text = "Playhead $currentTimestampLabel",
                    style = FmTabularNumberStyle.merge(
                        TextStyle(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textSecondary
                        )
                    )
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Editable LRC Text Area (preserves user draft even on invalid timestamp)
            OutlinedTextField(
                value = draft,
                onValueChange = ::applyDraftChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(min = 96.dp, max = 360.dp),
                textStyle = editorTextStyle,
                isError = invalidLine != null,
                placeholder = {
                    Text(
                        text = "[00:00.00] Type or paste synced LRC lyrics…\nPlain unsynced lines are also supported.",
                        style = editorTextStyle.copy(color = palette.textMuted)
                    )
                },
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = palette.borderSubtle,
                    errorBorderColor = errorColor,
                    focusedContainerColor = palette.surfaceCard,
                    unfocusedContainerColor = palette.surfaceCard,
                    errorContainerColor = palette.surfaceCard,
                    cursorColor = accentColor,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary,
                    errorTextColor = palette.textPrimary
                )
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Bottom Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        haptics.perform(HapticEvent.PRESS)
                        showRevertConfirm = true
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, palette.borderSubtle),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = palette.textSecondary
                    ),
                    modifier = Modifier.height(48.dp)
                ) {
                    TrashIcon(modifier = Modifier.size(16.dp), tint = palette.textSecondary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Revert to provider",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val canSave = invalidLine == null
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (canSave) accentColor else palette.surfaceElevated
                        )
                        .alpha(if (canSave) 1f else 0.55f)
                        .springClickable(
                            pressedScale = 0.96f,
                            haptic = false,
                            enabled = true,
                            onClick = {
                                if (canSave) {
                                    haptics.perform(HapticEvent.CONFIRM)
                                    onSave(draft.text)
                                } else {
                                    haptics.perform(HapticEvent.REJECT)
                                    val bad = invalidLine ?: 0
                                    showFeedback("Fix timestamp on line $bad before saving")
                                }
                            }
                        )
                        .semantics {
                            role = Role.Button
                            contentDescription = "Save lyrics"
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Save lyrics",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (canSave) onAccentColor else palette.textMuted,
                        maxLines = 1
                    )
                }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = palette.surfaceElevated,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = {
                Text(
                    text = "Import LRC",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste synced LRC content or plain lyrics to replace the current draft.",
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = importBuffer,
                        onValueChange = { importBuffer = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 140.dp, max = 240.dp),
                        textStyle = editorTextStyle,
                        placeholder = {
                            Text(
                                text = "[00:12.50] First line…",
                                style = editorTextStyle.copy(color = palette.textMuted)
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accentColor,
                            unfocusedBorderColor = palette.borderSubtle,
                            focusedContainerColor = palette.surfaceCard,
                            unfocusedContainerColor = palette.surfaceCard,
                            cursorColor = accentColor,
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        applyDraftChange(
                            TextFieldValue(
                                text = importBuffer,
                                selection = TextRange(importBuffer.length)
                            )
                        )
                        showImportDialog = false
                        haptics.perform(HapticEvent.CONFIRM)
                        val bad = findInvalidLrcLine(importBuffer)
                        if (bad != null) {
                            showFeedback("Imported with warning on line $bad")
                        } else {
                            showFeedback("Imported LRC lyrics")
                        }
                    },
                    enabled = importBuffer.isNotBlank(),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = onAccentColor
                    )
                ) {
                    Text("Import", fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (showRevertConfirm) {
        AlertDialog(
            onDismissRequest = { showRevertConfirm = false },
            containerColor = palette.surfaceElevated,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = {
                Text(
                    text = "Revert to provider lyrics?",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This discards your custom edits for this track and restores the lyrics provided by the source.",
                    fontSize = 13.sp,
                    color = palette.textSecondary
                )
            },
            dismissButton = {
                TextButton(onClick = { showRevertConfirm = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRevertConfirm = false
                        haptics.perform(HapticEvent.CONFIRM)
                        onRevertToProvider()
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = errorColor,
                        contentColor = if (errorColor.luminance() > 0.55f) Color(0xFF0D0D0E) else Color.White
                    )
                ) {
                    Text("Revert", fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

@Composable
private fun HeaderIconButton(
    enabled: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val palette = LocalAppPalette.current
    val tint = if (enabled) palette.textPrimary else palette.textMuted.copy(alpha = 0.45f)
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(palette.surfaceCard)
            .border(1.dp, palette.borderSubtle, CircleShape)
            .springClickable(
                pressedScale = 0.90f,
                haptic = false,
                enabled = enabled,
                onClick = onClick
            )
            .semantics {
                this.role = Role.Button
                this.contentDescription = contentDescription
            },
        contentAlignment = Alignment.Center
    ) {
        icon(tint)
    }
}

@Composable
private fun ToolbarChip(
    label: String,
    accentColor: Color,
    trailingBadge: String? = null,
    highlighted: Boolean = false,
    useTabular: Boolean = false,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val bgColor = if (highlighted) {
        accentColor.copy(alpha = if (palette.isLight) 0.18f else 0.16f)
    } else {
        palette.surfaceCard
    }
    val borderColor = if (highlighted) {
        accentColor.copy(alpha = 0.50f)
    } else {
        palette.borderSubtle
    }
    val contentColor = if (highlighted && !palette.isLight) accentColor else palette.textPrimary

    Surface(
        shape = RoundedCornerShape(50),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.springClickable(
            pressedScale = 0.95f,
            haptic = false,
            onClick = onClick
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (leadingIcon != null) {
                leadingIcon(contentColor)
            }
            Text(
                text = label,
                style = if (useTabular) {
                    FmTabularNumberStyle.merge(
                        TextStyle(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor
                        )
                    )
                } else {
                    TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor
                    )
                },
                maxLines = 1
            )
            if (trailingBadge != null) {
                Text(
                    text = trailingBadge,
                    style = FmTabularNumberStyle.merge(
                        TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = contentColor.copy(alpha = 0.80f)
                        )
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun UndoIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.10f
        drawArc(
            color = tint,
            startAngle = -140f,
            sweepAngle = 225f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.26f),
            size = Size(w * 0.60f, h * 0.56f),
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
        val head = Path().apply {
            moveTo(w * 0.16f, h * 0.22f)
            lineTo(w * 0.21f, h * 0.42f)
            lineTo(w * 0.40f, h * 0.36f)
        }
        drawPath(
            head,
            color = tint,
            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun RedoIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.10f
        drawArc(
            color = tint,
            startAngle = 95f,
            sweepAngle = 225f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.26f),
            size = Size(w * 0.60f, h * 0.56f),
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
        val head = Path().apply {
            moveTo(w * 0.84f, h * 0.22f)
            lineTo(w * 0.79f, h * 0.42f)
            lineTo(w * 0.60f, h * 0.36f)
        }
        drawPath(
            head,
            color = tint,
            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun WarningIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.095f
        val triangle = Path().apply {
            moveTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.88f, h * 0.82f)
            lineTo(w * 0.12f, h * 0.82f)
            close()
        }
        drawPath(
            triangle,
            color = tint,
            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.40f),
            end = Offset(w * 0.50f, h * 0.60f),
            strokeWidth = sw,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = tint,
            radius = sw * 0.55f,
            center = Offset(w * 0.50f, h * 0.71f)
        )
    }
}
