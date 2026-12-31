package com.streambox.tv.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.streambox.tv.Nav
import com.streambox.tv.appContainer
import com.streambox.tv.data.db.EpgProgramEntity
import com.streambox.tv.data.db.FavoriteKind
import com.streambox.tv.data.db.ProgressEntity
import com.streambox.tv.data.db.ProgressKind
import com.streambox.tv.data.repo.DEFAULT_USER_AGENT
import com.streambox.tv.player.PlayItem
import com.streambox.tv.player.PlayKind
import com.streambox.tv.ui.components.Button
import com.streambox.tv.ui.components.ChannelLogo
import com.streambox.tv.ui.components.ListItem
import com.streambox.tv.ui.components.LiveBadge
import com.streambox.tv.ui.components.OutlinedButton
import com.streambox.tv.ui.components.ProgressLine
import com.streambox.tv.ui.components.formatClock
import com.streambox.tv.ui.components.formatDuration
import com.streambox.tv.ui.components.touchClickable
import com.streambox.tv.ui.live.programFraction
import com.streambox.tv.ui.theme.SbColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private val RESIZE_MODES = listOf(
    AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
    AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom",
    AspectRatioFrameLayout.RESIZE_MODE_FILL to "Stretch",
)

private const val OSD_TIMEOUT_MS = 5_000L
private const val MAX_LIVE_RETRIES = 3
private const val SEEK_STEP_MS = 15_000L

@Composable
fun PlayerScreen(nav: Nav) {
    val context = LocalContext.current
    val container = context.appContainer
    val session = container.playback
    val profileId = session.profileId
    val queue = session.queue

    var currentIndex by remember { mutableIntStateOf(session.index) }
    val currentItem = queue.getOrNull(currentIndex)

    if (currentItem == null) {
        LaunchedEffect(Unit) { nav.back() }
        return
    }

    val scope = rememberCoroutineScope()
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var liveRetryAttempt by remember { mutableIntStateOf(0) }
    var manualRetryTick by remember { mutableIntStateOf(0) }
    var resizeModeIdx by remember { mutableIntStateOf(0) }

    var overlayVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var showTracksDialog by remember { mutableStateOf(false) }
    var nowNext by remember { mutableStateOf<Pair<EpgProgramEntity?, EpgProgramEntity?>>(null to null) }

    val rootFocus = remember { FocusRequester() }
    val primaryControlFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    val isFavorite by if (currentItem.kind == PlayKind.LIVE) {
        container.favorites.isFavorite(profileId, FavoriteKind.LIVE, currentItem.key).collectAsState(initial = false)
    } else {
        remember { mutableStateOf(false) }
    }

    fun showOsd() {
        overlayVisible = true
        interactionTick++
    }

    suspend fun saveVodProgress(item: PlayItem, posMs: Long, durMs: Long) {
        if (item.kind == PlayKind.LIVE || durMs <= 0L) return
        container.progress.save(
            ProgressEntity(
                profileId = profileId,
                itemKey = item.key,
                kind = if (item.kind == PlayKind.MOVIE) ProgressKind.MOVIE else ProgressKind.EPISODE,
                title = item.title,
                image = item.image,
                seriesKey = item.seriesKey,
                positionMs = posMs.coerceIn(0L, durMs),
                durationMs = durMs,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    fun switchTo(newIndex: Int) {
        if (queue.isEmpty()) return
        val bounded = newIndex.coerceIn(0, queue.lastIndex)
        if (bounded == currentIndex) return
        val prev = currentItem
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(0L)
        scope.launch { saveVodProgress(prev, pos, dur) }
        session.index = bounded
        currentIndex = bounded
        errorMessage = null
        liveRetryAttempt = 0
        showOsd()
    }

    fun zapRelative(delta: Int) {
        if (queue.size <= 1) return
        val next = (currentIndex + delta + queue.size) % queue.size
        switchTo(next)
    }

    // Keep screen awake and hide system bars while playing.
    DisposableEffect(context) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Release player and flush VOD progress on exit.
    DisposableEffect(player) {
        onDispose {
            val item = queue.getOrNull(currentIndex)
            val pos = player.currentPosition.coerceAtLeast(0L)
            val dur = player.duration.coerceAtLeast(0L)
            if (item != null && item.kind != PlayKind.LIVE && dur > 0L) {
                container.appScope.launch { saveVodProgress(item, pos, dur) }
            }
            player.release()
        }
    }

    // Player listener for playback state, tracks, auto-advance, and Live retry recovery.
    DisposableEffect(player, currentItem.key) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing && currentItem.kind != PlayKind.LIVE) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.coerceAtLeast(0L)
                    scope.launch { saveVodProgress(currentItem, pos, dur) }
                }
            }

            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                    liveRetryAttempt = 0
                    durationMs = player.duration.coerceAtLeast(0L)
                }
                if (playbackState == Player.STATE_ENDED && currentItem.kind == PlayKind.EPISODE) {
                    val dur = player.duration.coerceAtLeast(0L)
                    scope.launch {
                        saveVodProgress(currentItem, dur, dur)
                        if (currentIndex + 1 < queue.size) {
                            switchTo(currentIndex + 1)
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (currentItem.kind == PlayKind.LIVE && liveRetryAttempt < MAX_LIVE_RETRIES) {
                    liveRetryAttempt++
                    isBuffering = true
                    scope.launch {
                        delay(2_500L)
                        player.prepare()
                        player.play()
                    }
                } else {
                    isBuffering = false
                    errorMessage = error.localizedMessage ?: "Playback error (${error.errorCodeName})"
                    overlayVisible = true
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // Load media whenever current item or manual retry changes.
    LaunchedEffect(currentItem.key, manualRetryTick) {
        errorMessage = null
        isBuffering = true
        positionMs = 0L
        durationMs = 0L
        val headers = buildMap {
            currentItem.referrer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
        }
        val dataSourceFactory = OkHttpDataSource.Factory(container.http)
            .setUserAgent(currentItem.userAgent?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_AGENT)
            .setDefaultRequestProperties(headers)
        val source = DefaultMediaSourceFactory(dataSourceFactory)
            .createMediaSource(MediaItem.fromUri(currentItem.url))

        if (currentItem.kind != PlayKind.LIVE) {
            val saved = container.progress.get(profileId, currentItem.key)
            val startMs = saved?.takeIf { it.positionMs > 5_000L && !it.isFinished }?.positionMs
            if (startMs != null) {
                player.setMediaSource(source, startMs)
            } else {
                player.setMediaSource(source)
            }
        } else {
            player.setMediaSource(source)
        }
        player.prepare()
        player.playWhenReady = true
    }

    // Fetch Now & Next EPG info for live channels.
    LaunchedEffect(currentItem.key, currentItem.tvgId) {
        nowNext = if (currentItem.kind == PlayKind.LIVE && !currentItem.tvgId.isNullOrBlank()) {
            container.epg.nowNext(profileId, listOf(currentItem.tvgId))[currentItem.tvgId.lowercase()] ?: (null to null)
        } else {
            null to null
        }
    }

    // Poll position for VOD seek bar and save progress every 10 seconds while playing.
    LaunchedEffect(currentItem.key, isPlaying) {
        var tick = 0
        while (isPlaying || overlayVisible) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.coerceAtLeast(0L)
            if (currentItem.kind != PlayKind.LIVE && isPlaying && durationMs > 0L && tick % 10 == 0 && tick > 0) {
                saveVodProgress(currentItem, positionMs, durationMs)
            }
            tick++
            delay(1_000L)
        }
    }

    // Auto-hide OSD when playing and no modal is open.
    LaunchedEffect(overlayVisible, interactionTick, isPlaying, showTracksDialog, errorMessage) {
        if (overlayVisible && isPlaying && !showTracksDialog && errorMessage == null) {
            delay(OSD_TIMEOUT_MS)
            overlayVisible = false
            runCatching { rootFocus.requestFocus() }
        }
    }

    // Focus management on overlay / dialog / error transitions.
    LaunchedEffect(overlayVisible, showTracksDialog, errorMessage) {
        when {
            errorMessage != null -> runCatching { retryFocus.requestFocus() }
            overlayVisible && !showTracksDialog -> runCatching { primaryControlFocus.requestFocus() }
            !overlayVisible && !showTracksDialog -> runCatching { rootFocus.requestFocus() }
        }
    }

    // Back dismisses modal first, then hides overlay, then exits player.
    BackHandler(enabled = showTracksDialog || overlayVisible) {
        if (showTracksDialog) {
            showTracksDialog = false
            interactionTick++
        } else {
            overlayVisible = false
            runCatching { rootFocus.requestFocus() }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (showTracksDialog) return@onPreviewKeyEvent false

                when (e.key) {
                    Key.MediaPlayPause -> {
                        if (player.isPlaying) player.pause() else player.play()
                        showOsd()
                        true
                    }
                    Key.MediaPlay -> {
                        player.play(); showOsd(); true
                    }
                    Key.MediaPause -> {
                        player.pause(); showOsd(); true
                    }
                    Key.ChannelUp, Key.PageUp -> {
                        if (currentItem.kind == PlayKind.LIVE) {
                            zapRelative(-1); true
                        } else false
                    }
                    Key.ChannelDown, Key.PageDown -> {
                        if (currentItem.kind == PlayKind.LIVE) {
                            zapRelative(1); true
                        } else false
                    }
                    Key.Menu, Key.Info -> {
                        showOsd(); true
                    }
                    Key.MediaRewind -> {
                        if (currentItem.kind != PlayKind.LIVE) {
                            player.seekTo((player.currentPosition - SEEK_STEP_MS).coerceAtLeast(0L))
                            positionMs = player.currentPosition.coerceAtLeast(0L)
                            showOsd()
                            true
                        } else false
                    }
                    Key.MediaFastForward -> {
                        if (currentItem.kind != PlayKind.LIVE) {
                            val target = (player.currentPosition + SEEK_STEP_MS).coerceAtMost(durationMs.coerceAtLeast(0L))
                            player.seekTo(target)
                            positionMs = player.currentPosition.coerceAtLeast(0L)
                            showOsd()
                            true
                        } else false
                    }
                    else -> {
                        if (!overlayVisible) {
                            when (e.key) {
                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                    showOsd(); true
                                }
                                Key.DirectionUp -> {
                                    if (currentItem.kind == PlayKind.LIVE) {
                                        zapRelative(-1)
                                    } else {
                                        showOsd()
                                    }
                                    true
                                }
                                Key.DirectionDown -> {
                                    if (currentItem.kind == PlayKind.LIVE) {
                                        zapRelative(1)
                                    } else {
                                        showOsd()
                                    }
                                    true
                                }
                                Key.DirectionLeft -> {
                                    if (currentItem.kind != PlayKind.LIVE) {
                                        player.seekTo((player.currentPosition - SEEK_STEP_MS).coerceAtLeast(0L))
                                        positionMs = player.currentPosition.coerceAtLeast(0L)
                                    }
                                    showOsd()
                                    true
                                }
                                Key.DirectionRight -> {
                                    if (currentItem.kind != PlayKind.LIVE) {
                                        val target = (player.currentPosition + SEEK_STEP_MS).coerceAtMost(durationMs.coerceAtLeast(0L))
                                        player.seekTo(target)
                                        positionMs = player.currentPosition.coerceAtLeast(0L)
                                    }
                                    showOsd()
                                    true
                                }
                                else -> false
                            }
                        } else {
                            interactionTick++
                            false
                        }
                    }
                }
            },
    ) {
        // Video surface (never steals focus from Compose).
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    keepScreenOn = true
                    resizeMode = RESIZE_MODES[resizeModeIdx].first
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                view.resizeMode = RESIZE_MODES[resizeModeIdx].first
            },
            modifier = Modifier.fillMaxSize().touchClickable {
                if (!showTracksDialog && errorMessage == null) {
                    if (overlayVisible) overlayVisible = false else showOsd()
                }
            },
        )

        // Buffering indicator.
        if (isBuffering && errorMessage == null) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xAA0B0F17))
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) {
                Text(
                    if (liveRetryAttempt > 0) "Reconnecting ($liveRetryAttempt/$MAX_LIVE_RETRIES)…" else "Buffering…",
                    style = MaterialTheme.typography.titleMedium,
                    color = SbColors.Text,
                )
            }
        }

        // Error overlay.
        errorMessage?.let { msg ->
            Column(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xE60B0F17))
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("Playback failed", style = MaterialTheme.typography.headlineSmall, color = SbColors.Text)
                Spacer(Modifier.height(6.dp))
                Text(msg, style = MaterialTheme.typography.bodyMedium, color = SbColors.TextDim)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            liveRetryAttempt = 0
                            manualRetryTick++
                            showOsd()
                        },
                        modifier = Modifier.focusRequester(retryFocus),
                    ) { Text("Retry") }
                    if (queue.size > 1) {
                        OutlinedButton(onClick = { zapRelative(1) }) {
                            Text(if (currentItem.kind == PlayKind.LIVE) "Next channel" else "Next episode")
                        }
                    }
                    OutlinedButton(onClick = { nav.back() }) { Text("Back") }
                }
            }
        }

        // OSD overlay.
        AnimatedVisibility(
            visible = overlayVisible && errorMessage == null && !showTracksDialog,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Top gradient bar.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color(0xDD05070B), Color.Transparent)))
                        .padding(horizontal = 40.dp, vertical = 28.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChannelLogo(currentItem.image, currentItem.title, 52.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (currentItem.kind == PlayKind.LIVE) LiveBadge()
                                currentItem.number?.let {
                                    Text("CH $it", style = MaterialTheme.typography.labelLarge, color = SbColors.Accent)
                                }
                                Text(
                                    currentItem.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = SbColors.Text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            currentItem.subtitle?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium, color = SbColors.TextDim, maxLines = 1)
                            }
                        }
                    }
                }

                // Bottom gradient controls.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE05070B))))
                        .padding(horizontal = 40.dp, vertical = 28.dp),
                ) {
                    if (currentItem.kind == PlayKind.LIVE) {
                        val (now, next) = nowNext
                        if (now != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "NOW · ${formatClock(now.start)} – ${formatClock(now.stop)}  ${now.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SbColors.Text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                next?.let {
                                    Spacer(Modifier.width(20.dp))
                                    Text(
                                        "NEXT · ${it.title}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SbColors.TextDim,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            ProgressLine(programFraction(now), Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)))
                            Spacer(Modifier.height(14.dp))
                        }
                    } else {
                        val frac = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                        ProgressLine(
                            frac,
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(3.dp))
                                .pointerInput(durationMs) {
                                    detectTapGestures { offset ->
                                        if (durationMs > 0L) {
                                            val target = ((offset.x / size.width).coerceIn(0f, 1f) * durationMs).toLong()
                                            player.seekTo(target)
                                            positionMs = target
                                            interactionTick++
                                        }
                                    }
                                },
                            height = 6.dp,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatDuration(positionMs), style = MaterialTheme.typography.labelMedium, color = SbColors.Text)
                            Text(formatDuration(durationMs), style = MaterialTheme.typography.labelMedium, color = SbColors.TextDim)
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (currentItem.kind == PlayKind.LIVE) {
                            if (queue.size > 1) {
                                OutlinedButton(onClick = { zapRelative(-1) }) {
                                    Icon(Icons.Default.SkipPrevious, null); Spacer(Modifier.width(6.dp)); Text("Prev")
                                }
                            }
                            Button(
                                onClick = { if (player.isPlaying) player.pause() else player.play(); interactionTick++ },
                                modifier = Modifier.focusRequester(primaryControlFocus),
                            ) {
                                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null)
                                Spacer(Modifier.width(6.dp))
                                Text(if (isPlaying) "Pause" else "Play")
                            }
                            if (queue.size > 1) {
                                OutlinedButton(onClick = { zapRelative(1) }) {
                                    Icon(Icons.Default.SkipNext, null); Spacer(Modifier.width(6.dp)); Text("Next")
                                }
                            }
                            OutlinedButton(onClick = {
                                scope.launch { container.favorites.toggle(profileId, FavoriteKind.LIVE, currentItem.key) }
                                interactionTick++
                            }) {
                                Icon(
                                    if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                    null,
                                    tint = if (isFavorite) SbColors.Gold else LocalContentColor.current,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (isFavorite) "Favorite" else "Add favorite")
                            }
                        } else {
                            OutlinedButton(onClick = {
                                player.seekTo((player.currentPosition - SEEK_STEP_MS).coerceAtLeast(0L))
                                positionMs = player.currentPosition.coerceAtLeast(0L)
                                interactionTick++
                            }) {
                                Icon(Icons.Default.FastRewind, null); Spacer(Modifier.width(6.dp)); Text("-15s")
                            }
                            Button(
                                onClick = { if (player.isPlaying) player.pause() else player.play(); interactionTick++ },
                                modifier = Modifier.focusRequester(primaryControlFocus),
                            ) {
                                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null)
                                Spacer(Modifier.width(6.dp))
                                Text(if (isPlaying) "Pause" else "Play")
                            }
                            OutlinedButton(onClick = {
                                val target = (player.currentPosition + SEEK_STEP_MS).coerceAtMost(durationMs.coerceAtLeast(0L))
                                player.seekTo(target)
                                positionMs = player.currentPosition.coerceAtLeast(0L)
                                interactionTick++
                            }) {
                                Icon(Icons.Default.FastForward, null); Spacer(Modifier.width(6.dp)); Text("+15s")
                            }
                            if (currentIndex + 1 < queue.size) {
                                OutlinedButton(onClick = { switchTo(currentIndex + 1) }) {
                                    Icon(Icons.Default.SkipNext, null); Spacer(Modifier.width(6.dp)); Text("Next ep")
                                }
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        OutlinedButton(onClick = { showTracksDialog = true }) {
                            Icon(Icons.Default.Subtitles, null); Spacer(Modifier.width(6.dp)); Text("Audio & Subs")
                        }
                        OutlinedButton(onClick = {
                            resizeModeIdx = (resizeModeIdx + 1) % RESIZE_MODES.size
                            interactionTick++
                        }) {
                            Icon(Icons.Default.AspectRatio, null)
                            Spacer(Modifier.width(6.dp))
                            Text(RESIZE_MODES[resizeModeIdx].second)
                        }
                    }
                }
            }
        }

        // Audio & Subtitles picker modal.
        if (showTracksDialog) {
            TracksDialog(
                player = player,
                tracks = tracks,
                onDismiss = {
                    showTracksDialog = false
                    interactionTick++
                },
            )
        }
    }
}

private data class TrackOption(
    val label: String,
    val selected: Boolean,
    val onSelect: () -> Unit,
)

@Composable
private fun TracksDialog(
    player: ExoPlayer,
    tracks: Tracks,
    onDismiss: () -> Unit,
) {
    val closeFocus = remember { FocusRequester() }

    val audioOptions = remember(tracks) {
        buildList {
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_AUDIO) continue
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    val fmt = group.getTrackFormat(i)
                    val lang = fmt.language?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.getDefault()) }?.takeIf { it.isNotBlank() }
                    val ch = fmt.channelCount.takeIf { it > 0 }?.let { "${it}ch" }
                    val label = listOfNotNull(fmt.label, lang, ch).distinct().joinToString(" · ").ifBlank { "Audio ${size + 1}" }
                    add(
                        TrackOption(
                            label = label,
                            selected = group.isTrackSelected(i),
                            onSelect = {
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                                    .build()
                                onDismiss()
                            },
                        ),
                    )
                }
            }
        }
    }

    val textDisabled = C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes
    val textOptions = remember(tracks, textDisabled) {
        buildList {
            var anySelected = false
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_TEXT) continue
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    val fmt = group.getTrackFormat(i)
                    val lang = fmt.language?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.getDefault()) }?.takeIf { it.isNotBlank() }
                    val label = listOfNotNull(fmt.label, lang).distinct().joinToString(" · ").ifBlank { "Subtitle ${size + 1}" }
                    val selected = !textDisabled && group.isTrackSelected(i)
                    if (selected) anySelected = true
                    add(
                        TrackOption(
                            label = label,
                            selected = selected,
                            onSelect = {
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                                    .build()
                                onDismiss()
                            },
                        ),
                    )
                }
            }
            add(
                0,
                TrackOption(
                    label = "Off",
                    selected = textDisabled || !anySelected,
                    onSelect = {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .build()
                        onDismiss()
                    },
                ),
            )
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC05070B)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(680.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(SbColors.Surface)
                .padding(28.dp),
        ) {
            Text("Audio & Subtitles", style = MaterialTheme.typography.headlineSmall, color = SbColors.Text)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Audio", style = MaterialTheme.typography.titleMedium, color = SbColors.Accent)
                    Spacer(Modifier.height(8.dp))
                    if (audioOptions.isEmpty()) {
                        Text("Default track", color = SbColors.TextDim, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        LazyColumn(Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(audioOptions) { opt ->
                                ListItem(
                                    selected = opt.selected,
                                    onClick = opt.onSelect,
                                    headlineContent = { Text(opt.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    trailingContent = { if (opt.selected) Icon(Icons.Default.Check, null, tint = SbColors.Accent) },
                                    colors = ListItemDefaults.colors(
                                        selectedContainerColor = SbColors.AccentSoft,
                                        focusedContainerColor = SbColors.Accent,
                                    ),
                                )
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("Subtitles", style = MaterialTheme.typography.titleMedium, color = SbColors.Accent)
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(textOptions) { opt ->
                            ListItem(
                                selected = opt.selected,
                                onClick = opt.onSelect,
                                headlineContent = { Text(opt.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingContent = { if (opt.selected) Icon(Icons.Default.Check, null, tint = SbColors.Accent) },
                                colors = ListItemDefaults.colors(
                                    selectedContainerColor = SbColors.AccentSoft,
                                    focusedContainerColor = SbColors.Accent,
                                ),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = onDismiss, modifier = Modifier.align(Alignment.End).focusRequester(closeFocus)) {
                Text("Close")
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
