package com.example.ui.player

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.lyrics.EditableLyricLine
import com.example.data.lyrics.LyricsExtractor
import com.example.data.lyrics.TrackLyricsData
import com.example.playback.PlaybackUiState
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun LyricsEditorDialog(
    playbackState: PlaybackUiState,
    lyricsData: TrackLyricsData,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (rawLyrics: String, plainLyrics: String, syncedLines: List<Pair<Long, String>>) -> Unit,
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()

    var nextLineId by remember { mutableLongStateOf(1L) }
    val editorLines = remember { mutableStateListOf<EditableLyricLine>() }
    var plainTextDraft by remember { mutableStateOf("") }
    var isSyncedMode by remember { mutableStateOf(false) }
    var editingLineIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(lyricsData.rawText) {
        editorLines.clear()
        val raw = lyricsData.rawText
        if (raw.isNotBlank()) {
            val lrcRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
            val metaRegex = Regex("""^\[(ti|ar|al|au|by|offset|length|re|ve):.*]$""", RegexOption.IGNORE_CASE)
            val builtPlain = StringBuilder()
            raw.lines().forEach { rawLine ->
                val trimmed = rawLine.trim()
                if (metaRegex.matches(trimmed)) return@forEach
                val match = lrcRegex.find(trimmed)
                if (match != null) {
                    val min = match.groupValues[1].toLongOrNull() ?: 0L
                    val sec = match.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = match.groupValues[3]
                    val fracMs = when (fracStr.length) {
                        0 -> 0L
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        else -> (fracStr.take(3).toLongOrNull() ?: 0L)
                    }
                    val ts = min * 60_000L + sec * 1000L + fracMs
                    val clean = rawLine.replace(lrcRegex, "").trim()
                    editorLines.add(EditableLyricLine(id = nextLineId++, text = clean, timestampMs = ts))
                    if (builtPlain.isNotEmpty()) builtPlain.append('\n')
                    builtPlain.append(clean)
                } else {
                    editorLines.add(EditableLyricLine(id = nextLineId++, text = rawLine, timestampMs = null))
                    if (builtPlain.isNotEmpty()) builtPlain.append('\n')
                    builtPlain.append(rawLine)
                }
            }
            plainTextDraft = builtPlain.toString()
        } else {
            plainTextDraft = ""
        }
    }

    fun reconcileLinesFromPlainText(newText: String) {
        val previous = editorLines.toList()
        val usedIndices = HashSet<Int>()
        val rawRows = if (newText.isEmpty()) emptyList() else newText.lines()
        val rebuilt = rawRows.mapIndexed { idx, lineText ->
            val trimmed = lineText.trim()
            val exactSamePos = previous.getOrNull(idx)?.takeIf {
                idx !in usedIndices && it.text.trim() == trimmed && trimmed.isNotEmpty()
            }
            val matchedIndex = when {
                exactSamePos != null -> idx
                trimmed.isNotEmpty() -> previous.indices.firstOrNull { prevIdx ->
                    prevIdx !in usedIndices && previous[prevIdx].text.trim() == trimmed
                }
                else -> previous.getOrNull(idx)?.let { prev ->
                    if (idx !in usedIndices && prev.text.isBlank()) idx else null
                }
            }
            if (matchedIndex != null) {
                usedIndices.add(matchedIndex)
                previous[matchedIndex].copy(text = lineText)
            } else {
                EditableLyricLine(id = nextLineId++, text = lineText, timestampMs = null)
            }
        }
        editorLines.clear()
        editorLines.addAll(rebuilt)
    }

    fun syncPlainTextFromLines() {
        plainTextDraft = editorLines.joinToString("\n") { it.text }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding(),
            ) {
                // Top Header: [X] | [Sencillo | Sincronizado] | [✓]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(46.dp)
                            .testTag("lyrics_editor_close_button"),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_lyrics_close_editor),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    // Mode switcher pill: Sencillo | Sincronizado
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ModeSegmentChip(
                                title = stringResource(R.string.lyrics_mode_simple),
                                selected = !isSyncedMode,
                                testTag = "lyrics_mode_simple_tab",
                                onClick = { isSyncedMode = false },
                            )
                            ModeSegmentChip(
                                title = stringResource(R.string.lyrics_mode_synced),
                                selected = isSyncedMode,
                                testTag = "lyrics_mode_synced_tab",
                                onClick = {
                                    reconcileLinesFromPlainText(plainTextDraft)
                                    isSyncedMode = true
                                },
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            if (!isSyncedMode) {
                                val trimmed = plainTextDraft.trim()
                                val parsed = LyricsExtractor.parseLyrics(trimmed, isUserSaved = true)
                                val plainOnly = if (parsed.isSynced) {
                                    parsed.lines.joinToString("\n") { it.text }.trim()
                                } else {
                                    trimmed
                                }
                                val syncedPairs = if (parsed.isSynced) {
                                    parsed.lines.mapNotNull { line ->
                                        line.timestampMs?.let { ts -> ts to line.text }
                                    }
                                } else {
                                    emptyList()
                                }
                                onSave(trimmed, plainOnly, syncedPairs)
                            } else {
                                val syncedPairs = editorLines.mapNotNull { line ->
                                    val ts = line.timestampMs
                                    val txt = line.text.trim()
                                    if (ts != null && txt.isNotEmpty()) ts to txt else null
                                }.sortedBy { it.first }

                                val rawLrc = editorLines.mapNotNull { line ->
                                    val txt = line.text.trim()
                                    when {
                                        line.timestampMs != null && txt.isNotEmpty() ->
                                            "${formatLrcBracket(line.timestampMs)}$txt"
                                        txt.isNotEmpty() -> txt
                                        else -> null
                                    }
                                }.joinToString("\n")

                                val plainOnly = editorLines.joinToString("\n") { it.text }.trim()
                                onSave(rawLrc, plainOnly, syncedPairs)
                            }
                        },
                        modifier = Modifier
                            .size(46.dp)
                            .testTag("lyrics_editor_save_button"),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = stringResource(R.string.cd_lyrics_save_editor),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }

                if (!isSyncedMode) {
                    // --- MODO SENCILLO ---
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp),
                    ) {
                        OutlinedTextField(
                            value = plainTextDraft,
                            onValueChange = { updated ->
                                plainTextDraft = updated
                                reconcileLinesFromPlainText(updated)
                            },
                            label = {
                                Text(
                                    text = stringResource(R.string.lyrics_editor_added_label),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            placeholder = {
                                Text(stringResource(R.string.lyrics_editor_hint))
                            },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Medium,
                                lineHeight = 23.sp,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .testTag("lyrics_editor_simple_input"),
                        )

                        // Bottom Sencillo toolbar: [Buscar]  [Pegar] [Limpiar]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val track = playbackState.currentTrack
                                    val query = if (track != null) {
                                        "${track.title} ${track.artist} lyrics"
                                    } else {
                                        "song lyrics"
                                    }
                                    val intent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}"),
                                    )
                                    runCatching { context.startActivity(intent) }.onFailure {
                                        onNotify(context.getString(R.string.msg_no_browser_found))
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("lyrics_editor_search_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.lyrics_editor_search_btn),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            IconButton(
                                onClick = {
                                    val clipText = clipboardManager.getText()?.text
                                    if (!clipText.isNullOrBlank()) {
                                        plainTextDraft = clipText
                                        reconcileLinesFromPlainText(clipText)
                                        onNotify(context.getString(R.string.msg_lyrics_pasted))
                                    } else {
                                        onNotify(context.getString(R.string.msg_clipboard_empty))
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("lyrics_editor_paste_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = stringResource(R.string.cd_lyrics_paste),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }

                            IconButton(
                                onClick = {
                                    plainTextDraft = ""
                                    editorLines.clear()
                                },
                                enabled = plainTextDraft.isNotEmpty(),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("lyrics_editor_clear_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = stringResource(R.string.cd_lyrics_clear_text),
                                    tint = if (plainTextDraft.isNotEmpty()) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    },
                                )
                            }
                        }
                    }
                } else {
                    // --- MODO SINCRONIZADO ---
                    val listState = rememberLazyListState()
                    val durationMs = playbackState.durationMs.coerceAtLeast(1L)
                    var isScrubbing by remember { mutableStateOf(false) }
                    var scrubPos by remember { mutableFloatStateOf(0f) }

                    val livePosMs = if (isScrubbing) {
                        scrubPos.toLong()
                    } else {
                        playbackState.positionMs.coerceIn(0L, durationMs)
                    }

                    // Determine currently playing synced line index
                    val activeLineIndex = remember(editorLines.toList(), livePosMs) {
                        var bestIdx = -1
                        var bestTs = -1L
                        editorLines.forEachIndexed { idx, line ->
                            val ts = line.timestampMs
                            if (ts != null && ts <= livePosMs && ts >= bestTs) {
                                bestTs = ts
                                bestIdx = idx
                            }
                        }
                        bestIdx
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (editorLines.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Timer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(42.dp),
                                )
                                Text(
                                    text = stringResource(R.string.lyrics_editor_empty_synced),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("lyrics_synced_editor_list"),
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 16.dp,
                                    top = 6.dp,
                                    bottom = 24.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                itemsIndexed(
                                    items = editorLines,
                                    key = { _, item -> item.id },
                                ) { index, line ->
                                    val isActive = index == activeLineIndex
                                    val hasTimestamp = line.timestampMs != null

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("lyrics_sync_row_$index"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        // Left stopwatch button + timestamp readout
                                        Column(
                                            modifier = Modifier
                                                .width(64.dp)
                                                .defaultMinSize(minHeight = 52.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    val stamped = playbackState.positionMs.coerceIn(0L, durationMs)
                                                    editorLines[index] = line.copy(timestampMs = stamped)
                                                    // Keep upcoming lines comfortably visible while tapping down
                                                    val visible = listState.layoutInfo.visibleItemsInfo
                                                    val lastVisibleIdx = visible.lastOrNull()?.index ?: 0
                                                    if (index >= lastVisibleIdx - 1 && index + 1 < editorLines.size) {
                                                        coroutineScope.launch {
                                                            listState.animateScrollToItem((index - 1).coerceAtLeast(0))
                                                        }
                                                    }
                                                }
                                                .padding(vertical = 6.dp, horizontal = 4.dp)
                                                .testTag("lyrics_sync_stamp_$index"),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Timer,
                                                contentDescription = stringResource(R.string.cd_lyrics_stamp_time),
                                                tint = if (hasTimestamp) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.size(22.dp),
                                            )
                                            if (line.timestampMs != null) {
                                                Text(
                                                    text = formatEditorTime(line.timestampMs),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.sp,
                                                    ),
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onBackground,
                                                    modifier = Modifier.padding(top = 2.dp),
                                                )
                                            }
                                        }

                                        // Right lyric card (tap to edit text/time; trailing ▶ seeks to timestamp)
                                        val cardBg by animateColorAsState(
                                            targetValue = if (isActive) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                            } else {
                                                Color.Transparent
                                            },
                                            animationSpec = tween(160),
                                            label = "sync_row_bg",
                                        )
                                        val borderColor = if (isActive) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                        }

                                        Surface(
                                            onClick = { editingLineIndex = index },
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 52.dp)
                                                .testTag("lyrics_sync_card_$index"),
                                            shape = RoundedCornerShape(10.dp),
                                            color = cardBg,
                                            border = BorderStroke(1.dp, borderColor),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(
                                                        start = 14.dp,
                                                        end = if (hasTimestamp) 4.dp else 14.dp,
                                                        top = 10.dp,
                                                        bottom = 10.dp,
                                                    ),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = line.text,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = if (hasTimestamp || isActive) {
                                                        FontWeight.SemiBold
                                                    } else {
                                                        FontWeight.Medium
                                                    },
                                                    color = if (hasTimestamp || isActive) {
                                                        MaterialTheme.colorScheme.onBackground
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                )

                                                if (line.timestampMs != null) {
                                                    IconButton(
                                                        onClick = { onSeekTo(line.timestampMs) },
                                                        modifier = Modifier
                                                            .size(48.dp)
                                                            .testTag("lyrics_sync_play_$index"),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.PlayArrow,
                                                            contentDescription = stringResource(R.string.cd_lyrics_play_line),
                                                            tint = MaterialTheme.colorScheme.onBackground,
                                                            modifier = Modifier.size(18.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Audio Scrubber + Play/Pause | Rewind | Forward | Live Stopwatch
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 6.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            Slider(
                                value = if (isScrubbing) scrubPos else livePosMs.toFloat(),
                                onValueChange = { v ->
                                    isScrubbing = true
                                    scrubPos = v
                                },
                                onValueChangeFinished = {
                                    onSeekTo(scrubPos.toLong())
                                    isScrubbing = false
                                },
                                valueRange = 0f..durationMs.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("lyrics_editor_seek_slider"),
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = onTogglePlayPause,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("lyrics_editor_play_pause"),
                                ) {
                                    Icon(
                                        imageVector = if (playbackState.isPlaying) {
                                            Icons.Rounded.Pause
                                        } else {
                                            Icons.Rounded.PlayArrow
                                        },
                                        contentDescription = stringResource(
                                            if (playbackState.isPlaying) R.string.cd_pause else R.string.cd_play,
                                        ),
                                        tint = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.size(28.dp),
                                    )
                                }

                                Spacer(Modifier.width(12.dp))

                                IconButton(
                                    onClick = {
                                        onSeekTo((playbackState.positionMs - 3000L).coerceAtLeast(0L))
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("lyrics_editor_rewind"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FastRewind,
                                        contentDescription = stringResource(R.string.cd_lyrics_rewind),
                                        tint = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        onSeekTo((playbackState.positionMs + 3000L).coerceAtMost(durationMs))
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("lyrics_editor_forward"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FastForward,
                                        contentDescription = stringResource(R.string.cd_lyrics_forward),
                                        tint = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }

                                Spacer(Modifier.weight(1f))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(end = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Timer,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = formatEditorTime(livePosMs),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val activeEditIndex = editingLineIndex
        if (activeEditIndex != null && activeEditIndex in editorLines.indices) {
            SyncLineEditDialog(
                line = editorLines[activeEditIndex],
                currentPlaybackMs = playbackState.positionMs,
                maxDurationMs = playbackState.durationMs.coerceAtLeast(1L),
                onDismiss = { editingLineIndex = null },
                onDelete = {
                    editorLines.removeAt(activeEditIndex)
                    syncPlainTextFromLines()
                    editingLineIndex = null
                },
                onApply = { updatedText, updatedTimestamp ->
                    editorLines[activeEditIndex] = editorLines[activeEditIndex].copy(
                        text = updatedText,
                        timestampMs = updatedTimestamp,
                    )
                    syncPlainTextFromLines()
                    editingLineIndex = null
                },
            )
        }
    }
}

@Composable
private fun ModeSegmentChip(
    title: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            Color.Transparent
        },
        animationSpec = tween(160),
        label = "mode_chip_bg",
    )

    Surface(
        onClick = onClick,
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(8.dp),
        color = bg,
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        } else {
            null
        },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) {
                    MaterialTheme.colorScheme.onBackground
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SyncLineEditDialog(
    line: EditableLyricLine,
    currentPlaybackMs: Long,
    maxDurationMs: Long,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onApply: (text: String, timestampMs: Long?) -> Unit,
) {
    var draftText by remember(line.id) { mutableStateOf(line.text) }
    var draftTimestamp by remember(line.id) { mutableStateOf(line.timestampMs) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // [-]  [ Hora / 0:02.28 ]  [+]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val base = draftTimestamp ?: currentPlaybackMs
                            draftTimestamp = (base - 100L).coerceAtLeast(0L)
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("lyrics_line_time_minus"),
                    ) {
                        Text(
                            text = "-",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Surface(
                        onClick = {
                            draftTimestamp = currentPlaybackMs.coerceIn(0L, maxDurationMs)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("lyrics_line_time_capture"),
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = draftTimestamp?.let(::formatEditorTime)
                                    ?: stringResource(R.string.lyrics_line_dialog_time_default),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            if (draftTimestamp != null) {
                                IconButton(
                                    onClick = { draftTimestamp = null },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Clear,
                                        contentDescription = stringResource(R.string.cd_lyrics_time_clear),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val base = draftTimestamp ?: currentPlaybackMs
                            draftTimestamp = (base + 100L).coerceAtMost(maxDurationMs)
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("lyrics_line_time_plus"),
                    ) {
                        Text(
                            text = "+",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    label = { Text(stringResource(R.string.lyrics_line_dialog_text_label)) },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lyrics_line_dialog_text_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("lyrics_line_dialog_delete"),
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_line_dialog_delete),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("lyrics_line_dialog_cancel"),
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_line_dialog_cancel),
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    TextButton(
                        onClick = { onApply(draftText, draftTimestamp) },
                        modifier = Modifier.testTag("lyrics_line_dialog_ok"),
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_line_dialog_ok),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

private fun formatEditorTime(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val minutes = safe / 60_000L
    val seconds = (safe % 60_000L) / 1000L
    val hundredths = (safe % 1000L) / 10L
    return String.format(Locale.US, "%d:%02d.%02d", minutes, seconds, hundredths)
}

private fun formatLrcBracket(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val minutes = safe / 60_000L
    val seconds = (safe % 60_000L) / 1000L
    val hundredths = (safe % 1000L) / 10L
    return String.format(Locale.US, "[%02d:%02d.%02d]", minutes, seconds, hundredths)
}
