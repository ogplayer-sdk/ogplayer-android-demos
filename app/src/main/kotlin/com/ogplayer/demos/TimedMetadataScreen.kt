package com.ogplayer.demos

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ogplayer.api.OGMediaItem
import com.ogplayer.api.OGPlayer
import com.ogplayer.api.OGTimedMetadata
import com.ogplayer.api.OGTimedMetadataType
import com.ogplayer.api.PlaybackListener
import com.ogplayer.ui.ActivityFullscreenHandler
import com.ogplayer.ui.OGPlayerView
import com.ogplayer.ui.OGUiConfig
import java.util.Locale
import kotlin.math.abs

/** Tears of Steel with timed metadata, in three packagings of the same 90 s program. */
internal enum class MetadataFormat(val label: String, val url: String) {
    HLS_TS("HLS TS", "https://media.ogplayer.tv/tos-metadata/hls-ts/master.m3u8"),
    HLS_CMAF("HLS CMAF", "https://media.ogplayer.tv/tos-metadata/hls-cmaf/master.m3u8"),
    DASH("DASH", "https://media.ogplayer.tv/tos-metadata/dash/manifest.mpd"),
}

/** The DATERANGE CLASS this stream gives its ad break. */
private const val AD_BREAK_CLASS = "urn:ogplayer:demo:ad-break"

/**
 * Timed metadata: the cues a stream carries on its own timeline (ID3 tags,
 * EMSG events, HLS DATERANGE tags) arrive through
 * [PlaybackListener.onTimedMetadata] as the playhead reaches them.
 *
 * Under the player, every cue lands in a list, newest first. The
 * "Ad break · 0:10" chip and the tracking beacons are what an SSAI tracking
 * SDK does with that callback, simulated here in demo code: the chip and the
 * beacons are driven ONLY by the ad-break cue (startMs + durationMs) and the
 * playhead position (onProgress, plus where a seek lands).
 */
@Composable
internal fun TimedMetadataDemo() {
    val context = LocalContext.current
    val activity = context as Activity
    var isFullscreen by remember { mutableStateOf(false) }
    val fullscreenHandler = remember {
        ActivityFullscreenHandler(activity, lockLandscape = true) { isFullscreen = it }
    }
    val player = remember { OGPlayer.Builder(context).build() }
    val log = remember { EventLogState() }
    val cues = remember { TimedMetadataLog(log) }
    // One audio rendition and no subtitles: the two buttons that would open
    // an empty menu are hidden.
    val uiConfig = remember {
        OGUiConfig.Builder()
            .setShowSubtitleButton(false)
            .setShowAudioTrackButton(false)
            .build()
    }
    var format by remember { mutableStateOf(MetadataFormat.HLS_TS) }

    DisposableEffect(Unit) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        player.attachEventLogging(log, includeProgress = false)
        player.addListener(cues)
        onDispose { player.release() }
    }

    LaunchedEffect(format) {
        cues.reset()
        log.add("— loading ${format.label} —")
        player.load(
            OGMediaItem.Builder(format.url).setTitle("Timed metadata").build(),
            playWhenReady = true,
        )
    }

    Surface(Modifier.fillMaxSize()) {
        Column(if (isFullscreen) Modifier.fillMaxSize() else Modifier.safeDrawingPadding()) {
            Box(
                if (isFullscreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                },
            ) {
                OGPlayerView(
                    player = player,
                    modifier = Modifier.fillMaxSize(),
                    uiConfig = uiConfig,
                    fullscreenHandler = fullscreenHandler,
                    autoFullscreenOnRotate = true,
                )
                cues.adChipText()?.let { AdBreakChip(it, Modifier.align(Alignment.TopStart)) }
            }
            if (!isFullscreen) {
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    MetadataFormat.entries.forEach { f ->
                        FilterChip(
                            selected = format == f,
                            onClick = { format = f },
                            label = { Text(f.label) },
                        )
                    }
                }
                Text(
                    text = "Timed metadata is data carried inside the stream (ID3, EMSG, " +
                        "DATERANGE), handed to the app by onTimedMetadata as the playhead " +
                        "reaches it — the callback an SSAI tracking SDK plugs into.",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
                CueList(cues, Modifier.weight(1f))
                EventLogView(log, Modifier.weight(0.45f))
            }
        }
    }
}

/** "Ad break · 0:07" over the player while the playhead is inside the break. */
@Composable
private fun AdBreakChip(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color(0xFF1A1A1A),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
            // Fullscreen: clear of a cutout.
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(12.dp)
            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun CueList(cues: TimedMetadataLog, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    // Newest first: keep the head in view as rows arrive (a keyed list would
    // otherwise hold on to the row that was on top).
    LaunchedEffect(cues.rows.size) {
        if (cues.rows.isNotEmpty()) listState.animateScrollToItem(0)
    }
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
    ) {
        if (cues.rows.isEmpty()) {
            item {
                Text(
                    "Cues appear here as the playhead reaches them.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
        }
        items(cues.rows, key = { it.seq }) { row -> CueRowView(row) }
    }
}

@Composable
private fun CueRowView(row: CueRow) {
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                formatPosition(row.atMs),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                row.kind,
                color = row.kindColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .background(Color(0x17FFFFFF), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
            row.durationMs?.let {
                Spacer(Modifier.width(8.dp))
                Text(
                    String.format(Locale.US, "%.1f s", it / 1000.0),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(row.details, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** One line of the cue list: an SDK cue, or a beacon of the simulated tracker. */
internal class CueRow(
    val seq: Long,
    val atMs: Long,
    val kind: String,
    val kindColor: Color,
    val durationMs: Long?,
    val details: String,
)

/**
 * The cue list plus a simulated SSAI tracker: it watches for ad-break cues —
 * a DATERANGE of CLASS [AD_BREAK_CLASS], or any cue carrying SCTE-35 (an
 * `SCTE35-OUT` attribute, an `urn:scte:scte35…` EMSG scheme) — and fires
 * start / quartile / complete beacons as the playhead crosses them.
 * Overlapping carriers of the same break (DATERANGE + EMSG, in-band + MPD
 * EventStream) count as one break. The TV launcher's scenario (MainTvActivity)
 * runs the same tracker.
 */
internal class TimedMetadataLog(private val log: EventLogState) : PlaybackListener {

    private class AdBreak(val startMs: Long, val endMs: Long, val label: String) {
        /** The seek pass the break was last announced in. */
        var pass = -1

        /** Playhead position the beacons were last evaluated at. */
        var cursorMs = 0L
        val fired = mutableSetOf<Beacon>()
    }

    private enum class Beacon(val label: String, val fraction: Double) {
        START("start", 0.0),
        FIRST_QUARTILE("first quartile", 0.25),
        MIDPOINT("midpoint", 0.5),
        THIRD_QUARTILE("third quartile", 0.75),
        COMPLETE("complete", 1.0),
    }

    /** Newest first. */
    val rows = mutableStateListOf<CueRow>()
    private val breaks = mutableStateListOf<AdBreak>()
    private var positionMs by mutableLongStateOf(0L)
    private var seq = 0L

    /** Every seek starts a new pass: a break announced again after it is a new impression. */
    private var pass = 0
    private var seeking = false

    fun reset() {
        rows.clear()
        breaks.clear()
        positionMs = 0L
        pass++
        seeking = false
    }

    /** The chip text while the playhead is inside an ad break, else null. */
    fun adChipText(): String? {
        val pos = positionMs
        val brk = breaks.firstOrNull { pos >= it.startMs && pos < it.endMs } ?: return null
        val remaining = (brk.endMs - pos + 999) / 1000
        return String.format(Locale.US, "Ad break · %d:%02d", remaining / 60, remaining % 60)
    }

    override fun onTimedMetadata(metadata: OGTimedMetadata) {
        rows.add(
            0,
            CueRow(
                seq = seq++,
                atMs = metadata.startMs,
                kind = metadata.type.name,
                kindColor = when (metadata.type) {
                    OGTimedMetadataType.ID3 -> Color(0xFF82B1FF)
                    OGTimedMetadataType.EMSG -> Color(0xFFCE93D8)
                    OGTimedMetadataType.DATERANGE -> Color(0xFFF6C445)
                },
                durationMs = metadata.durationMs,
                details = describe(metadata),
            ),
        )
        if (metadata.isAdBreak()) announceBreak(metadata)
    }

    override fun onProgress(positionMs: Long, bufferedMs: Long, durationMs: Long) =
        moveTo(positionMs, crossing = !seeking)

    override fun onSeekStarted(fromMs: Long, toMs: Long) {
        seeking = true
        pass++
        moveTo(toMs, crossing = false)
    }

    // onProgress ticks only while playing — where a seek lands also moves
    // the playhead, so a paused seek out of the break hides the chip too.
    override fun onSeekCompleted(positionMs: Long) {
        seeking = false
        moveTo(positionMs, crossing = false)
    }

    private fun announceBreak(cue: OGTimedMetadata) {
        val duration = cue.durationMs ?: return // no length, nothing to count down
        val start = cue.startMs
        val end = start + duration
        val known = breaks.firstOrNull { start < it.endMs && it.startMs < end }
        val label = if (cue.type == OGTimedMetadataType.DATERANGE) {
            cue.id ?: "ad break"
        } else {
            "SCTE-35 event ${cue.id ?: "?"}"
        }
        val brk = known ?: AdBreak(start, end, label).also { breaks += it }
        // Another carrier of a break already announced in this pass.
        if (known != null && known.pass == pass) return
        brk.pass = pass
        brk.fired.clear()
        // Crossing the start: the start beacon is due. Landing mid-break
        // (a seek, or playback starting inside it): only what is still ahead.
        brk.cursorMs = if (abs(positionMs - start) <= 1_000) start - 1 else positionMs
        fireCrossed(brk, positionMs)
    }

    private fun moveTo(pos: Long, crossing: Boolean) {
        positionMs = pos
        breaks.forEach { brk ->
            if (crossing) fireCrossed(brk, pos)
            brk.cursorMs = pos
        }
    }

    private fun fireCrossed(brk: AdBreak, pos: Long) {
        Beacon.entries.forEach { beacon ->
            val at = brk.startMs + ((brk.endMs - brk.startMs) * beacon.fraction).toLong()
            if (beacon !in brk.fired && brk.cursorMs < at && at <= pos) {
                brk.fired += beacon
                rows.add(
                    0,
                    CueRow(
                        seq = seq++,
                        atMs = at,
                        kind = "BEACON",
                        kindColor = Color(0xFF9CCC65),
                        durationMs = null,
                        details = "${beacon.label} — ${brk.label} (simulated tracker)",
                    ),
                )
                log.add("beacon: ${beacon.label} (${brk.label}, simulated)")
            }
        }
    }

    private fun OGTimedMetadata.isAdBreak(): Boolean =
        fields["CLASS"] == AD_BREAK_CLASS ||
            fields.containsKey("SCTE35-OUT") ||
            schemeIdUri?.startsWith("urn:scte:scte35") == true
}

/** The attributes worth reading first; the rest follow alphabetically. */
private val LEADING_FIELDS = listOf("ID", "CLASS", "X-TITLE", "TIT2")

/** Shown elsewhere in the row (position, duration). */
private val ROW_FIELDS = setOf("START-DATE", "DURATION", "PLANNED-DURATION")

private fun describe(cue: OGTimedMetadata): String {
    if (cue.type == OGTimedMetadataType.EMSG) {
        return listOfNotNull(
            cue.schemeIdUri?.let { "scheme $it" },
            cue.value?.let { "value “$it”" },
            cue.id?.let { "id “$it”" },
            cue.messageData?.let { "${it.size} bytes" },
        ).joinToString("  ·  ")
    }
    return cue.fields.keys
        .filter { it !in ROW_FIELDS }
        .sortedWith(compareBy({ LEADING_FIELDS.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it }))
        .joinToString("  ·  ") { key ->
            val value = cue.fields.getValue(key)
            if (value.startsWith("0x") && value.length > 20) {
                "$key ${value.take(10)}…${value.takeLast(4)}"
            } else {
                "$key “$value”"
            }
        }
}

/** 41.2 s → "0:41.2". */
internal fun formatPosition(ms: Long): String {
    val tenths = (ms.coerceAtLeast(0L) + 50) / 100
    return String.format(Locale.US, "%d:%02d.%d", tenths / 600, (tenths / 10) % 60, tenths % 10)
}
