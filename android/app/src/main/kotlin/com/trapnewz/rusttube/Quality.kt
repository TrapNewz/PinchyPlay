// How sharp a video gets by itself. The core decides, see core/src/quality.rs, and the player
// asks before each piece it loads. So nothing has to start anew.

package com.trapnewz.rusttube

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.chunk.MediaChunk
import androidx.media3.exoplayer.source.chunk.MediaChunkIterator
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.google.common.collect.ImmutableList
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

@Serializable
private class Answer(val size: Int, val memory: JsonElement)

/** The player asks from a thread of its own. */
@androidx.annotation.OptIn(UnstableApi::class)
object Quality {
    /** The most lines worth loading. */
    @Volatile var most = Int.MAX_VALUE
    @Volatile var speed = 1f
    /** How often the video stopped because nothing was left. */
    @Volatile var stalls = 0

    /** One video. Without pictures the player chooses alone: YouTube's own playlists have others. */
    private class Now(val pictures: JsonArray, val length: Double) {
        var memory: JsonElement? = null
        var size = Int.MAX_VALUE
        var asked = 0L
        var stalls = Quality.stalls
    }

    @Volatile private var now: Now? = null

    private lateinit var meter: DefaultBandwidthMeter
    private lateinit var network: ConnectivityManager

    fun open(context: Context): BandwidthMeter {
        network = context.getSystemService(ConnectivityManager::class.java)
        // As fast as the last time, so that the first video starts with a picture that fits.
        meter = DefaultBandwidthMeter.Builder(context).apply {
            if (!Settings.leadsQuality) return@apply
            if (Settings.wifiSpeed > 0) setInitialBitrateEstimate(C.NETWORK_TYPE_WIFI, Settings.wifiSpeed.toLong())
            if (Settings.mobileSpeed > 0) {
                for (type in listOf(C.NETWORK_TYPE_4G, C.NETWORK_TYPE_5G_NSA, C.NETWORK_TYPE_5G_SA)) setInitialBitrateEstimate(type, Settings.mobileSpeed.toLong())
            }
        }.build()
        return meter
    }

    /** After a video. The first second of one says nothing yet. */
    fun remember() {
        if (now?.memory == null) return
        val speed = meter.bitrateEstimate.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        when {
            // Counts as metered, too.
            network.activeNetwork == null -> {}
            network.isActiveNetworkMetered -> Settings.mobileSpeed = speed
            else -> Settings.wifiSpeed = speed
        }
        now = null
    }

    private fun pictures(player: Player) = JsonArray(player.video.map { fields("size" to it.size, "bitrate" to it.bitrate + (player.audio?.bitrate ?: 0)) })

    fun begin(player: Player?) {
        now = if (Settings.leadsQuality && player != null) Now(pictures(player), player.seconds) else null
    }

    /** The one a video starts with, to load its index early. */
    fun first(player: Player): Stream? {
        val size = if (Settings.leadsQuality) ask(fields("pictures" to pictures(player), "most" to lines(most), "speed" to meter.bitrateEstimate))?.size else null
        return player.video.firstOrNull { it.size <= (size ?: 480) } ?: player.video.lastOrNull()
    }

    private fun lines(most: Int) = if (most == Int.MAX_VALUE) 0 else most

    private fun ask(facts: JsonElement): Answer? = Core.value("quality", facts.toString().encodeToByteArray())

    /**
     * Chooses the quality by the connection and leaves out what nobody could see. Asked anew for
     * each piece, so a larger picture gets sharp without a stop.
     */
    object Factory : AdaptiveTrackSelection.Factory() {
        override fun createAdaptiveTrackSelection(
            group: TrackGroup, tracks: IntArray, type: Int, meter: BandwidthMeter, checkpoints: ImmutableList<AdaptiveTrackSelection.AdaptationCheckpoint>,
        ): AdaptiveTrackSelection = Selection(group, tracks, type, meter, checkpoints, now)
    }

    private class Selection(
        group: TrackGroup, tracks: IntArray, type: Int, private val meter: BandwidthMeter,
        checkpoints: ImmutableList<AdaptiveTrackSelection.AdaptationCheckpoint>, private val now: Now?,
    ) : AdaptiveTrackSelection(
        group, tracks, type, meter,
        // The core has its own patience.
        if (now != null) 0L else DEFAULT_MIN_DURATION_FOR_QUALITY_INCREASE_MS.toLong(),
        if (now != null) Int.MAX_VALUE.toLong() else DEFAULT_MAX_DURATION_FOR_QUALITY_DECREASE_MS.toLong(),
        // Full screen gets sharp after these seconds, and not only once everything small has played.
        if (now != null) 8_000L else 12_000L, DEFAULT_MAX_WIDTH_TO_DISCARD, DEFAULT_MAX_HEIGHT_TO_DISCARD, DEFAULT_BANDWIDTH_FRACTION,
        DEFAULT_BUFFERED_FRACTION_TO_LIVE_EDGE_FOR_QUALITY_INCREASE, checkpoints, Clock.DEFAULT,
    ) {
        override fun updateSelectedTrack(
            playbackPositionUs: Long, bufferedDurationUs: Long, availableDurationUs: Long, queue: List<MediaChunk>, mediaChunkIterators: Array<out MediaChunkIterator>,
        ) {
            now?.let { choose(it, playbackPositionUs, bufferedDurationUs) }
            super.updateSelectedTrack(playbackPositionUs, bufferedDurationUs, availableDurationUs, queue, mediaChunkIterators)
        }

        /** Asked also when everything is loaded, and nothing new would be. After PiP the rest of a video gets sharp here. */
        override fun evaluateQueueSize(playbackPositionUs: Long, queue: List<MediaChunk>): Int {
            val end = queue.lastOrNull()?.endTimeUs
            if (now != null && end != null) choose(now, playbackPositionUs, (end - playbackPositionUs).coerceAtLeast(0))
            return super.evaluateQueueSize(playbackPositionUs, queue)
        }

        private var best = 0

        private fun choose(now: Now, atUs: Long, bufferedUs: Long) {
            decide(now, atUs / 1e6, bufferedUs / 1e6)
            // Not every one has to be here: a phone can't play all of them, and one that failed is left out for a while.
            val time = SystemClock.elapsedRealtime()
            val all = (0 until length()).filterNot { isTrackExcluded(it, time) }.ifEmpty { (0 until length()).toList() }.map { lines(getFormat(it)) }
            best = all.filter { it <= minOf(most, now.size) }.maxOrNull() ?: all.min()
        }

        private fun lines(format: Format) = if (format.width > 0) minOf(format.width, format.height) else 0

        // The super class takes the first that may be, sorted by what they need. A smaller one can need more than a larger one.
        override fun canSelectFormat(format: Format, trackBitrate: Int, effectiveBitrate: Long): Boolean =
            if (now != null) lines(format) == best else lines(format) <= most && super.canSelectFormat(format, trackBitrate, effectiveBitrate)

        private fun decide(now: Now, at: Double, buffered: Double) {
            val time = SystemClock.elapsedRealtime()
            // It asks many times a second.
            if (now.asked > 0 && time - now.asked < 250) return
            val new = ask(
                fields(
                    "pictures" to now.pictures, "most" to lines(most), "buffered" to buffered, "left" to (now.length - at).coerceAtLeast(0.0),
                    "rate" to Quality.speed, "passed" to if (now.asked > 0) (time - now.asked) / 1000.0 else 0, "stalls" to stalls - now.stalls,
                    "speed" to meter.bitrateEstimate, "memory" to now.memory,
                ),
            ) ?: return
            if (new.size != now.size) Trial.note { "loads at most ${new.size}p, $buffered s are loaded, ${meter.bitrateEstimate / 1000} kbit/s" }
            now.memory = new.memory
            now.size = new.size
            now.asked = time
            now.stalls = stalls
        }
    }
}
