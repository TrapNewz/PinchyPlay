// The player: one for the whole app. It goes on while someone looks for the next video, in
// the background and in PiP.

package com.trapnewz.rusttube

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player as MediaPlayer
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@androidx.annotation.OptIn(UnstableApi::class)
object Playing {
    lateinit var player: ExoPlayer
        private set
    private lateinit var context: Context
    private val scope = MainScope()
    private var session: ListenableFuture<MediaController>? = null

    // What is shown
    var item by mutableStateOf<Item?>(null)
        private set
    var page by mutableStateOf<Watch?>(null)
        private set
    var pageProblem by mutableStateOf<String?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** What the button says. For a moment another app can have the sound, and it still wants to. */
    var wantsToPlay by mutableStateOf(false)
        private set
    var hasComments by mutableStateOf(false)
    /** A comment that isn't sent yet. */
    var draft by mutableStateOf("")
    /** Large, and not in the small bar. */
    var isOpen by mutableStateOf(false)
    var isFull by mutableStateOf(false)
    var isInPip by mutableStateOf(false)
    var isPlaying by mutableStateOf(false)
        private set
    var isWaiting by mutableStateOf(false)
        private set
    var hasEnded by mutableStateOf(false)
        private set
    var hasPicture by mutableStateOf(false)
        private set
    var ratio by mutableFloatStateOf(16f / 9f)
        private set
    var seconds by mutableDoubleStateOf(0.0)
        private set
    var length by mutableDoubleStateOf(0.0)
        private set
    var isLive by mutableStateOf(false)
        private set
    var queue by mutableStateOf<List<Item>>(emptyList())
        private set
    var standing by mutableStateOf<Standing?>(null)
        private set
    var votes by mutableStateOf<Votes?>(null)
        private set

    // What someone chose for this video
    var speed by mutableFloatStateOf(1f)
        private set
    var isHeld by mutableStateOf(false)
        private set
    var loops by mutableStateOf(false)
    var heights by mutableStateOf<List<Int>>(emptyList())
        private set
    var limit by mutableIntStateOf(0)
        private set
    var captions by mutableStateOf<List<Caption>>(emptyList())
        private set
    var caption by mutableStateOf<Caption?>(null)
        private set
    private var lines by mutableStateOf<List<Line>>(emptyList())
    val line: Line? get() = lines.lastOrNull { it.start <= seconds }?.takeIf { seconds < it.end }

    /** What is on the screen now, 0 while nobody knows. */
    var shownHeight by mutableIntStateOf(0)
        private set
    /** Someone tapped twice to like it. Grows each time. */
    var liked by mutableIntStateOf(0)
        private set

    /** The minutes someone chose for the sleep timer. */
    var sleepsFor = 0
        private set
    /** When it stops by itself, 0 for never and -1 for the end of the video. */
    var sleepsAt by mutableStateOf(0L)
        private set

    private enum class Source { STREAMS, HLS, SIMPLE }

    private var ways = listOf<Source>()
    private var loaded: Loaded? = null
    private var loading: Job? = null
    private var lineLoading: Job? = null
    private var startAt: Double? = null
    private var recovery = Recovery()
    /** What is in the player got as far as playing. */
    private var wasReady = false
    /** When it jumped last or got another quality. It loads then, and that says nothing about the internet. */
    private var jumped = 0L
    /** Someone chose the place. Nothing may move it by itself anymore. */
    private var hasJumped = false
    /** One change at a time, so that the last tap also arrives last. */
    private val changes = Mutex()
    private var prepared: String? = null
    private var early: String? = null
    /** What played since the player was opened, so that two videos don't take turns. */
    private val played = mutableSetOf<String>()
    private var opened = 0L
    /** Keeps the phone awake between two videos, when there is no sound that does. */
    private lateinit var bridge: PowerManager.WakeLock
    private var savedAt = 0.0

    private class History(val addresses: HistoryAddresses, val play: String, var from: Double) {
        var last = System.currentTimeMillis()
    }

    private var asking: Deferred<HistoryAddresses?>? = null
    private var history: History? = null

    fun open(context: Context) {
        this.context = context.applicationContext
        player = ExoPlayer.Builder(this.context)
            .setTrackSelector(DefaultTrackSelector(this.context, Quality.Factory))
            .setBandwidthMeter(Quality.open(this.context))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        player.addListener(Ear)
        Trial.watch(player, ::time)
        bridge = this.context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PinchyPlay:next").apply { setReferenceCounted(false) }
        Sponsor.seek = ::jump
        // As tall as a video on a phone held upright, until one is open. The first one loads the right index early then.
        val screen = this.context.resources.displayMetrics
        fit(room = minOf(screen.widthPixels, screen.heightPixels) * 9 / 16)
        scope.launch {
            while (isActive) {
                delay(250)
                if (item != null && player.isPlaying) pass()
                // Also while it is paused: whoever plays on an hour later must not be stopped at once.
                if (sleepsAt > 0 && System.currentTimeMillis() > sleepsAt) {
                    sleepsAt = 0
                    player.pause()
                }
            }
        }
    }

    private object Ear : MediaPlayer.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            Playing.isPlaying = isPlaying
            if (isPlaying) {
                bridge.release()
                hasEnded = false
                startHistory()
            } else {
                keepPlace()
                // Whoever pauses here may go on in another app.
                report(isLast = true)
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == MediaPlayer.STATE_BUFFERING && isPlaying && SystemClock.elapsedRealtime() - jumped > 1000) Quality.stalls++
            // Idle is what `stop` leaves behind, while the next video loads already.
            if (state != MediaPlayer.STATE_IDLE) isWaiting = state == MediaPlayer.STATE_BUFFERING
            if (state == MediaPlayer.STATE_READY) {
                wasReady = true
                learnLength()
            }
            if (state == MediaPlayer.STATE_ENDED && item != null && problem == null) finish()
        }

        override fun onPlayWhenReadyChanged(plays: Boolean, reason: Int) {
            // The buttons of Android and of a headset are not behind the question.
            if (plays && ShortsBreak.isInTheWay) return player.pause()
            wantsToPlay = plays
        }

        override fun onVideoSizeChanged(size: VideoSize) {
            if (size.width <= 0 || size.height <= 0) return
            ratio = size.width * size.pixelWidthHeightRatio / size.height
            Trial.note { "shows ${size.width}x${size.height}, ${player.totalBufferedDuration / 1000} s are loaded" }
            // A film with black strips cut off has fewer lines than its name says.
            shownHeight = loaded?.player?.video?.firstOrNull { it.width == size.width && it.height == size.height }?.size ?: minOf(size.width, size.height)
        }

        override fun onPlaybackParametersChanged(new: PlaybackParameters) {
            Quality.speed = new.speed
        }

        override fun onRenderedFirstFrame() {
            if (!hasPicture) time("first picture")
            hasPicture = true
        }

        override fun onPositionDiscontinuity(old: MediaPlayer.PositionInfo, new: MediaPlayer.PositionInfo, reason: Int) {
            if (reason == MediaPlayer.DISCONTINUITY_REASON_SEEK) jumped = SystemClock.elapsedRealtime()
            if (startAt == null) seconds = new.positionMs / 1000.0
        }

        override fun onPlayerError(error: PlaybackException) = tryAgain(error)
    }

    // Opening and closing

    /** `from` is the second a link names. */
    fun open(new: Item, then: List<Item> = emptyList(), isLarge: Boolean = true, from: Double? = null) {
        // A link can come from outside during a break, or after one that ended while the app was closed.
        ShortsBreak.look()
        if (ShortsBreak.isInTheWay) return
        if (new.id == item?.id) {
            isOpen = isLarge || isOpen
            queue = then.ifEmpty { queue.filter { it.id != new.id } }
            if (from != null) seek(from)
            if (problem != null) retry() else if (hasEnded) toggle()
            return
        }
        leave()
        item = new
        played += new.id
        opened = System.currentTimeMillis()
        if (new.kind == Kind.SHORT) ShortsBreak.watched()
        // Behind the question nothing plays.
        wantsToPlay = !ShortsBreak.asks
        // Nothing plays before it is loaded. But whoever pauses meanwhile, from outside the app, too, is heard.
        player.playWhenReady = wantsToPlay
        queue = then.ifEmpty { queue.filter { it.id != new.id } }
        if (isLarge) isOpen = true
        startAt = from ?: Places.start(new)
        hasJumped = from != null
        seconds = startAt ?: 0.0
        // Shorts are chosen for all at once, see `choose`.
        limit = if (new.kind == Kind.SHORT) Settings.shortsHeight else Settings.height
        speed = Settings.usualSpeed
        player.setPlaybackSpeed(speed)
        connect()
        askHistory(new)
        Sponsor.open(if (new.live) null else new.id)
        load(new)
        // Also with another color: someone can choose this one while the video plays.
        scope.launch {
            val picture = picture(new) ?: return@launch
            Colors.follow(picture)
            Ambient.begin(picture)
        }
        if (Settings.showsDislikes) {
            scope.launch {
                val found = YouTube.votes(new.id)
                if (item?.id == new.id) votes = found
            }
        }
    }

    private fun load(new: Item) {
        loading?.cancel()
        problem = null
        isWaiting = true
        stayAwake()
        loading = scope.launch {
            // Both at once, and each shows up as soon as it is there.
            launch { loadPage(new.id) }
            launch { loadVideo(new.id) }
        }
    }

    /** Without sound nothing keeps the phone awake, and then it would never be loaded. */
    private fun stayAwake() {
        if (wantsToPlay) bridge.acquire(30_000)
    }

    /** The player itself may hold the video before this one meanwhile. */
    val isLoading get() = loading?.isActive == true

    private suspend fun loadPage(video: String) {
        if (page != null) return
        pageProblem = null
        try {
            val new = YouTube.page(video)
            // Another video was opened meanwhile.
            if (item?.id != video || page != null) return
            page = new
            fill(new)
        } catch (stop: CancellationException) {
            throw stop
        } catch (failed: Exception) {
            if (item?.id == video && page == null) pageProblem = failed.message
        }
    }

    fun retryPage() {
        val item = item ?: return
        scope.launch { loadPage(item.id) }
    }

    /** A link brings no title, and the lists of an account no channel. The page knows both. */
    private fun fill(page: Watch) {
        val old = item ?: return
        val hasChannel = old.channel?.id != null && old.channel.avatar != null
        val new = old.copy(title = old.title.ifEmpty { page.title.orEmpty() }, channel = if (hasChannel) old.channel else page.channel ?: old.channel)
        item = new
        // Android's own buttons say it, too. The video plays on meanwhile.
        player.currentMediaItem?.takeIf { it.mediaId == new.id }?.let { now ->
            val about = now.mediaMetadata.buildUpon().setArtist(new.channel?.name)
            if (new.title.isNotEmpty()) about.setTitle(new.title)
            player.replaceMediaItem(0, now.buildUpon().setMediaMetadata(about.build()).build())
        }
        askStanding()
    }

    private suspend fun picture(of: Item): Bitmap? {
        val request = ImageRequest.Builder(context).data(of.thumbnail ?: return null).size(320, 180).allowHardware(false).build()
        return context.imageLoader.execute(request).image?.toBitmap()?.takeIf { item?.id == of.id }
    }

    private suspend fun loadVideo(video: String) {
        try {
            val new = patiently { YouTube.player(video) }
            time("knows the video")
            loaded = new
            isLive = new.player.live
            length = new.player.seconds
            // A link can name a second that is not in the video. One that broke off goes on where it was.
            startAt = startAt?.takeIf { length <= 0 || it < length || recovery.isNeeded }
            heights = new.player.video.map { it.size }.distinct().sortedDescending()
            fit()
            captions = new.player.captions
            ways = buildList {
                if (!new.player.live && new.player.video.isNotEmpty() && new.player.audio != null) add(Source.STREAMS)
                if (new.player.hls != null) add(Source.HLS)
                if (new.player.simple != null) add(Source.SIMPLE)
                if (recovery.avoidsStreams && size > 1 && remove(Source.STREAMS)) add(Source.STREAMS)
            }
            applyLimit()
            tryNextWay()
        } catch (stop: CancellationException) {
            throw stop
        } catch (failed: Exception) {
            time("got no video")
            fail(failed.message)
        }
    }

    /** Since the tap, for measuring. See Trial.kt. */
    private fun time(words: String) = Trial.note { "+${System.currentTimeMillis() - opened} ms: $words" }

    /** A video that broke off waits for the internet. For a new one the message comes at once. */
    private suspend fun <T> patiently(work: suspend () -> T): T {
        repeat(5) {
            try {
                return work()
            } catch (gone: Problem.Offline) {
                if (!recovery.isNeeded) throw gone
                stayAwake()
                delay(2500)
            }
        }
        return work()
    }

    private fun fail(words: String?) {
        isWaiting = false
        problem = words
        // Otherwise the buttons of Android would start the video before this one.
        player.stop()
        player.clearMediaItems()
        bridge.release()
    }

    private fun tryNextWay() {
        val item = item ?: return
        val loaded = loaded ?: return
        val way = ways.firstOrNull()
        if (way == null) {
            fail(said("This video can't be played right now."))
            return
        }
        ways = ways.drop(1)
        wasReady = false
        Quality.begin(if (way == Source.STREAMS) loaded.player else null)
        player.setMediaSource(source(way, item, loaded), startAt?.takeIf { !isLive }?.let { (it * 1000).toLong() } ?: C.TIME_UNSET)
        startAt = null
        player.prepare()
        player.playWhenReady = wantsToPlay
    }

    private fun source(way: Source, item: Item, loaded: Loaded): MediaSource {
        val web = Trial.breaking(DefaultHttpDataSource.Factory().setUserAgent(YouTube.AGENT).setAllowCrossProtocolRedirects(true))
        Trial.note { "loads $way from ${startAt ?: 0.0}" }
        val about = MediaMetadata.Builder()
            .setTitle(item.title.ifEmpty { loaded.player.title.orEmpty() })
            .setArtist(item.channel?.name)
            .setArtworkUri(item.thumbnail?.let(Uri::parse))
            .setIsPlayable(true)
            .build()
        val media = MediaItem.Builder().setMediaId(item.id).setMediaMetadata(about)
        return when (way) {
            Source.STREAMS -> HlsMediaSource.Factory(DataSource.Factory { CoreSource(web.createDataSource(), loaded) }).setLoadErrorHandlingPolicy(Refusals)
                .createMediaSource(media.setUri("rusttube://stream/master.m3u8").setMimeType(MimeTypes.APPLICATION_M3U8).build())
            Source.HLS -> HlsMediaSource.Factory(web)
                .createMediaSource(media.setUri(loaded.player.hls).setMimeType(MimeTypes.APPLICATION_M3U8).build())
            Source.SIMPLE -> ProgressiveMediaSource.Factory(web).createMediaSource(media.setUri(loaded.player.simple).build())
        }
    }

    private fun tryAgain(error: PlaybackException) {
        val item = item ?: return
        // A live video was paused for longer than YouTube keeps it.
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        // Where it really is: `seconds` can be a moment behind.
        if (startAt == null && !isLive) startAt = (player.currentPosition / 1000.0).takeIf { it > 1 }
        startAt?.let { seconds = it }
        Trial.note { "broke off at $startAt: ${error.errorCodeName}" }
        val causes = generateSequence<Throwable>(error) { it.cause }
        // What the core's playlists need comes through `YouTube`, which says it in its own way.
        val isOffline = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT || causes.any { it is Problem.Offline }
        val isRefused = causes.any {
            it is HttpDataSource.InvalidResponseCodeException && it.responseCode in 400..499 || it is Problem.Refused && it.status in 400..499
        }
        // It never played, and the same again would be just as bad.
        if (!isOffline && !isRefused && !wasReady) return tryNextWay()
        when {
            !recovery.again(isOffline, SystemClock.elapsedRealtime()) ->
                fail(said(if (isOffline) "No connection to YouTube. Check your internet and try again." else "This video can't be played right now."))
            // The same visitor would only be refused again.
            isRefused -> {
                YouTube.changeVisitor()
                load(item)
            }
            // Something else, like another app that took the decoder. The same addresses still do.
            !isOffline -> load(item)
            // Often it is back a moment later. No other way would help, and the good one must not be used up.
            else -> {
                isWaiting = true
                stayAwake()
                loading?.cancel()
                loading = scope.launch {
                    delay(2000L * recovery.lost.coerceAtMost(3))
                    // Someone can have jumped meanwhile.
                    startAt?.let { player.seekTo((it * 1000).toLong()) }
                    startAt = null
                    player.prepare()
                    player.playWhenReady = wantsToPlay
                }
            }
        }
    }

    fun retry() {
        val item = item ?: return
        if (startAt == null && seconds > 0 && !isLive) startAt = seconds
        wantsToPlay = true
        player.playWhenReady = true
        recovery = Recovery()
        YouTube.askAgain(item.id)
        load(item)
    }

    /**
     * The phone is on another network, and there YouTube may answer. Only for a video that shows a problem while someone
     * looks: one that plays stays as it is, and nothing starts in a pocket.
     */
    fun networkChanged() {
        scope.launch {
            // A VPN needs a moment until something gets through.
            delay(1500)
            if (problem != null && isOpen && isSeen) retry()
        }
    }

    /** Another profile is open. The queue and what is loaded ahead were the last one's. */
    fun leaveProfile() {
        close()
        prepared = null
        early = null
        Ambient.end()
    }

    fun close() {
        leave(closes = true)
        item = null
        played.clear()
        bridge.release()
        isOpen = false
        isFull = false
        queue = emptyList()
        sleepsAt = 0
        session?.let(MediaController::releaseFuture)
        session = null
    }

    /** The old video stays in the player until the next one is there. Without any Android would take the app out of the background. */
    private fun leave(closes: Boolean = false) {
        keepPlace()
        report(isLast = true)
        loading?.cancel()
        lineLoading?.cancel()
        Sponsor.open(null)
        Quality.remember()
        player.stop()
        if (closes) player.clearMediaItems()
        page = null
        pageProblem = null
        problem = null
        loaded = null
        ways = emptyList()
        seconds = 0.0
        length = 0.0
        savedAt = 0.0
        startAt = null
        ratio = 16f / 9f
        isLive = false
        isWaiting = false
        hasEnded = false
        hasPicture = false
        shownHeight = 0
        recovery = Recovery()
        wasReady = false
        hasJumped = false
        hasComments = false
        draft = ""
        isHeld = false
        loops = false
        heights = emptyList()
        captions = emptyList()
        caption = null
        lines = emptyList()
        standing = null
        votes = null
        asking = null
        history = null
        if (sleepsAt == -1L) sleepsAt = 0
    }

    /** Keeps the sound going and shows the buttons of Android while the app is in the background. */
    private fun connect() {
        if (session == null) {
            session = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlayingService::class.java))).buildAsync()
        }
    }

    // While it plays

    private fun pass() {
        seconds = player.currentPosition / 1000.0
        learnLength()
        Sponsor.pass(seconds)
        if (abs(seconds - savedAt) > 10) {
            savedAt = seconds
            keepPlace()
        }
        report(isLast = false)
        prepareNext()
    }

    /**
     * Asked for shortly before the end, so that it starts without a wait. And once somebody stays with a video:
     * the first one below it is what they most likely tap.
     */
    private fun prepareNext() {
        if (hasPicture && isOpen && System.currentTimeMillis() - opened > 3000 && Ahead.isAllowed) {
            next?.takeIf { it.id != early && !it.live }?.let {
                early = it.id
                if (Ahead.mayAsk(it.id)) YouTube.prepare(it.id, withPage = false)
            }
        }
        if (length < 40 || length - seconds > 25 || loops || sleepsAt == -1L) return
        val next = next?.takeIf { it.id != prepared && (queue.isNotEmpty() || Settings.autoplays) } ?: return
        prepared = next.id
        YouTube.prepare(next.id)
    }

    private fun learnLength() {
        if (!isLive && player.duration != C.TIME_UNSET && player.duration > 0) length = player.duration / 1000.0
    }

    private fun keepPlace() {
        val item = item ?: return
        if (!isLive && loaded != null && startAt == null) Places.keep(item, if (hasEnded) length else seconds, length)
    }

    private fun finish() {
        if (loops && sleepsAt != -1L) {
            jump(0.0)
            player.play()
            return
        }
        hasEnded = true
        seconds = length
        keepPlace()
        if (sleepsAt == -1L) {
            sleepsAt = 0
            return
        }
        // Whoever is writing a comment would lose it.
        if (hasComments && draft.isNotBlank()) return
        val next = next ?: return
        if (queue.isNotEmpty() || Settings.autoplays) {
            bridge.acquire(30_000)
            open(next, queue.drop(1), isLarge = false)
        }
    }

    val next: Item? get() = queue.firstOrNull() ?: page?.next?.items?.firstOrNull { it.kind == Kind.VIDEO && it.id !in played }

    fun playNext() {
        next?.let { open(it, queue.drop(1), isLarge = false) }
    }

    fun add(new: Item, isFirst: Boolean) {
        if (new.id == item?.id) return
        if (item == null) return open(new, isLarge = false)
        val others = queue.filter { it.id != new.id }
        queue = if (isFirst) listOf(new) + others else others + new
    }

    fun remove(old: Item) {
        queue = queue.filter { it.id != old.id }
    }

    // Controls

    fun toggle() {
        when {
            problem != null -> retry()
            hasEnded -> {
                seek(0.0)
                player.play()
            }
            // Still loading
            player.playbackState == MediaPlayer.STATE_IDLE -> {
                wantsToPlay = !wantsToPlay
                player.playWhenReady = wantsToPlay
            }
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
    }

    fun chapterAt(seconds: Double): Chapter? = page?.chapters?.lastOrNull { it.start <= seconds + 0.5 }

    fun seek(to: Double) {
        hasJumped = true
        jump(to)
    }

    private fun jump(to: Double) {
        if (isLive || item == null) return
        // While it loads nobody knows how long it is.
        val time = if (length > 0) to.coerceIn(0.0, (length - 0.2).coerceAtLeast(0.0)) else to.coerceAtLeast(0.0)
        hasEnded = false
        seconds = time
        if (loaded == null || startAt != null || player.playbackState == MediaPlayer.STATE_IDLE) startAt = time else player.seekTo((time * 1000).toLong())
    }

    fun choose(speed: Float) {
        this.speed = speed
        player.setPlaybackSpeed(speed)
    }

    /** Faster while a finger rests on the video, and never slower. */
    fun hold(isHeld: Boolean) {
        if (isHeld == this.isHeld || isHeld && !isPlaying) return
        this.isHeld = isHeld
        player.setPlaybackSpeed(if (isHeld) heldSpeed else speed)
    }

    val heldSpeed get() = maxOf(Settings.holdSpeed, speed)

    /** The tallest picture that may be loaded, 0 for automatic. */
    fun choose(height: Int) {
        limit = height
        // Whoever watches one Short after the other doesn't want to choose again each time.
        if (item?.kind == Kind.SHORT) Settings.shortsHeight = height
        // The player loads what comes next again, and that is no fault of the internet.
        jumped = SystemClock.elapsedRealtime()
        applyLimit()
    }

    private fun applyLimit() {
        val streams = loaded?.player?.video.orEmpty()
        val best = if (limit == 0) null else streams.filter { it.size <= limit }.maxByOrNull { it.size } ?: streams.minByOrNull { it.size }
        val wish = player.trackSelectionParameters.buildUpon()
        when {
            limit == 0 -> wish.clearVideoSizeConstraints().setMinVideoSize(0, 0).setViewportSizeToPhysicalDisplaySize(true)
            // Whoever chose a height wants to see it, also when the screen has fewer lines.
            best != null -> wish.setMaxVideoSize(best.width, best.height).setMinVideoSize(best.width, best.height).clearViewportSizeConstraints()
            else -> wish.setMaxVideoSize(limit * 16 / 9, limit * 16 / 9).setMinVideoSize(0, 0)
        }
        player.trackSelectionParameters = wish.build()
    }

    /** Megabytes for a minute, with the sound, and pictures a second. */
    fun cost(height: Int): Pair<Long, Int>? {
        val player = loaded?.player ?: return null
        val stream = player.video.firstOrNull { it.size == height && it.bitrate > 0 } ?: return null
        return ((stream.bitrate + (player.audio?.bitrate ?: 0)) * 60 / 8_000_000).coerceAtLeast(1) to stream.fps
    }

    /** How many lines the place on the screen has, and whether anyone can see it. */
    private var room = 0
    private var isSeen = true

    fun fit(room: Int = this.room, isSeen: Boolean = this.isSeen) {
        this.room = room
        this.isSeen = isSeen
        Quality.most = when {
            !Settings.savesInternet -> Int.MAX_VALUE
            // YouTube's own playlist doesn't say before which ones it has: up to the next one, which is half as large again.
            heights.isEmpty() -> if (room == 0) Int.MAX_VALUE else if (isSeen) (room * 1.6).toInt() else 480
            // Only the sound counts then. Not the very smallest, for the moment someone comes back.
            !isSeen -> heights.firstOrNull { it <= 480 } ?: heights.last()
            // A tenth less is still not to be seen.
            else -> heights.lastOrNull { it >= room * 0.9 } ?: heights.first()
        }
    }

    fun choose(new: Caption?) {
        caption = new
        lines = emptyList()
        lineLoading?.cancel()
        if (new != null) lineLoading = scope.launch { lines = YouTube.lines(new) }
    }

    fun sleep(minutes: Int) {
        sleepsFor = minutes
        sleepsAt = if (minutes <= 0) minutes.toLong() else System.currentTimeMillis() + minutes * 60_000L
    }

    // The account

    /** Only with a history: without one YouTube doesn't get to know what is open. */
    private fun askHistory(new: Item) {
        if (!Account.isSignedIn || !Settings.keepsHistory) return
        val session = Account.session
        val asking = scope.async { session.keyOrNull()?.let { YouTube.historyAddresses(new.id, it) } }
        this.asking = asking
        scope.launch {
            // It knows to the second where the account stopped, maybe in another app.
            val place = asking.await()?.start ?: return@launch
            val here = maxOf(startAt ?: 0.0, seconds)
            // Later it would only be a surprise.
            val isEarly = System.currentTimeMillis() - opened < 10_000
            if (session !== Account.session || item?.id != new.id || hasJumped || !Settings.goesOn || isLive || !isEarly || place <= 15 || abs(place - here) <= 10) return@launch
            if (place > here || !Places.isFresh(new.id)) if (length <= 0 || place < length * 0.95) jump(place)
        }
    }

    /** Not a matter of the page below the video: closed meanwhile, it would look unsent and be sent twice. */
    fun send(words: String, done: (String?) -> Unit) {
        val item = item ?: return
        val session = Account.session
        scope.launch {
            try {
                YouTube.comment(item.id, words, session.key())
                if (session === Account.session && this@Playing.item?.id == item.id && draft.trim() == words) draft = ""
                done(null)
            } catch (failed: Problem) {
                done(failed.message.orEmpty())
            }
        }
    }

    private fun askStanding() {
        val asked = item ?: return
        if (!Account.isSignedIn || standing?.subscribed != null) return
        val (session, round) = Account.session to Account.round
        scope.launch {
            val key = session.keyOrNull() ?: return@launch
            val found = YouTube.standing(if (Settings.keepsHistory) asked.id else null, asked.channel?.id, key)
            // No answer must not lock the buttons.
            if (item?.id != asked.id || round != Account.round) return@launch
            // Two taps can have liked it meanwhile.
            standing = Standing(standing?.subscribed ?: found?.subscribed, standing?.opinion ?: found?.opinion)
        }
    }

    private var round = -1

    /** Someone signed in or out while a video is open. */
    fun accountChanged() {
        val isFirst = round == -1
        if (round == Account.round) return
        round = Account.round
        if (isFirst) return
        standing = null
        history = null
        asking = null
        val item = item ?: return
        askHistory(item)
        if (page != null) askStanding()
        if (isPlaying) startHistory()
    }

    private suspend fun Session.keyOrNull(): String? = try {
        key()
    } catch (_: Problem) {
        null
    }

    /** Two taps like it, and never take that back. */
    fun likeByTap() {
        liked++
        if (standing?.opinion != "like") think("like")
    }

    fun think(opinion: String) = change(Standing(standing?.subscribed, opinion)) { item, key -> YouTube.like(item.id, opinion, key) }

    fun subscribe(isOn: Boolean) {
        val channel = item?.channel ?: return
        val id = channel.id ?: return
        val session = Account.session
        change(Standing(isOn, standing?.opinion)) { _, key ->
            YouTube.subscribe(id, isOn, key)
            if (session === Account.session) Subscribed.changed(channel, isOn)
        }
    }

    private fun change(new: Standing, work: suspend (Item, String) -> Unit) {
        val item = item ?: return
        val before = standing
        standing = new
        val session = Account.session
        scope.launch {
            try {
                changes.withLock { work(item, session.key()) }
            } catch (_: Problem) {
                // Whoever tapped again meanwhile sees that, and not what was before.
                val now = standing
                if (session !== Account.session || this@Playing.item?.id != item.id || now == null) return@launch
                standing = Standing(
                    if (new.subscribed != before?.subscribed && now.subscribed == new.subscribed) before?.subscribed else now.subscribed,
                    if (new.opinion != before?.opinion && now.opinion == new.opinion) before?.opinion else now.opinion,
                )
            }
        }
    }

    /** The channel page changed it. */
    fun heard(channel: String, isSubscribed: Boolean) {
        if (item?.channel?.id == channel) standing = standing?.copy(subscribed = isSubscribed)
    }

    private fun startHistory() {
        val item = item ?: return
        if (history != null) return
        // With an account YouTube keeps that, if it is wanted.
        if (!Account.isSignedIn) return Watched.add(item.id)
        val asking = asking ?: return
        val play = List(16) { "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_".random() }.joinToString("")
        val session = Account.session
        scope.launch {
            val addresses = asking.await() ?: return@launch
            val key = session.keyOrNull() ?: return@launch
            if (session !== Account.session || this@Playing.item?.id != item.id || history != null || !Settings.keepsHistory) return@launch
            val new = History(addresses, play, seconds)
            history = new
            YouTube.report(addresses.started, play, new.from, new.from, started = true, key)
        }
    }

    /** Once a minute is enough for YouTube to know where to go on. */
    private fun report(isLast: Boolean) {
        val history = history ?: return
        if (!Settings.keepsHistory || !isLast && System.currentTimeMillis() - history.last < 60_000) return
        val (from, now) = history.from to seconds
        if (now <= 1 || abs(now - from) <= 1) return
        history.last = System.currentTimeMillis()
        history.from = now
        // The last one is on its way when another profile is open already.
        val session = Account.session
        scope.launch { session.keyOrNull()?.let { YouTube.report(history.addresses.progress, history.play, from, now, started = false, it) } }
    }
}

/**
 * All addresses of a video belong to one visitor, so the other qualities are refused just the same. New ones are asked
 * for at once, and the picture doesn't get worse one by one before that.
 */
@androidx.annotation.OptIn(UnstableApi::class)
private object Refusals : DefaultLoadErrorHandlingPolicy() {
    private fun isRefusal(info: LoadErrorHandlingPolicy.LoadErrorInfo) = generateSequence<Throwable>(info.exception) { it.cause }.any {
        it is HttpDataSource.InvalidResponseCodeException && it.responseCode == 403 || it is Problem.Refused && it.status == 403
    }

    override fun getFallbackSelectionFor(options: LoadErrorHandlingPolicy.FallbackOptions, info: LoadErrorHandlingPolicy.LoadErrorInfo) =
        if (isRefusal(info)) null else super.getFallbackSelectionFor(options, info)

    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo) = if (isRefusal(info)) C.TIME_UNSET else super.getRetryDelayMsFor(info)
}

/** Answers for the playlists the core makes, and gets everything else from the web. */
@androidx.annotation.OptIn(UnstableApi::class)
private class CoreSource(private val web: DataSource, private val loaded: Loaded) : DataSource {
    private var list: ByteArray? = null
    private var at = 0
    private var address: Uri? = null

    /** The player measures the connection with this, to choose the quality. */
    override fun addTransferListener(listener: TransferListener) = web.addTransferListener(listener)

    override fun open(spec: DataSpec): Long {
        address = spec.uri
        if (spec.uri.scheme != "rusttube") return web.open(spec)
        val name = spec.uri.lastPathSegment.orEmpty().removeSuffix(".m3u8")
        // The player asks from a thread of its own that may wait.
        val new = try {
            runBlocking { YouTube.playlist(name, loaded) }
        } catch (failed: Exception) {
            throw IOException(failed)
        } ?: throw IOException("The core made no playlist of $name")
        list = new
        at = spec.position.toInt()
        return new.size - spec.position
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val list = list ?: return web.read(buffer, offset, length)
        if (length == 0) return 0
        if (at >= list.size) return C.RESULT_END_OF_INPUT
        val count = minOf(length, list.size - at)
        list.copyInto(buffer, offset, at, at + count)
        at += count
        return count
    }

    override fun getUri(): Uri? = if (list != null) address else web.uri

    override fun getResponseHeaders(): Map<String, List<String>> = if (list != null) emptyMap() else web.responseHeaders

    override fun close() {
        if (list == null) web.close()
        list = null
    }
}

/** The player itself only knows one video. This is what the buttons of Android and of headphones press. */
@androidx.annotation.OptIn(UnstableApi::class)
private class WithNext(player: MediaPlayer) : ForwardingPlayer(player) {
    override fun getAvailableCommands(): MediaPlayer.Commands =
        super.getAvailableCommands().buildUpon().addAll(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM).build()

    override fun isCommandAvailable(command: Int) = command in availableCommandsForNext || super.isCommandAvailable(command)

    override fun hasNextMediaItem() = Playing.next != null

    /** Android does this before it plays. While the next video loads it would start the old one again. */
    override fun prepare() {
        if (!Playing.isLoading) super.prepare()
    }

    override fun seekToNext() = Playing.playNext()

    override fun seekToNextMediaItem() = Playing.playNext()

    override fun play() = if (Playing.problem != null || Playing.hasEnded) Playing.toggle() else super.play()

    private companion object {
        val availableCommandsForNext = setOf(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
    }
}

/** Android shows its buttons for this, and lets the sound go on without the app. */
@androidx.annotation.OptIn(UnstableApi::class)
class PlayingService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.icon_small) })
        val open = PendingIntent.getActivity(this, 0, Intent(this, AppWindow::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, WithNext(Playing.player)).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Someone swiped the app away. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Playing.close()
        stopSelf()
    }

    override fun onDestroy() {
        // The player belongs to the app and stays.
        session?.release()
        session = null
        super.onDestroy()
    }
}
