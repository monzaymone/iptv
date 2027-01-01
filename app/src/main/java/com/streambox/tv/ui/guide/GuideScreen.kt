package com.streambox.tv.ui.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarViewDay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.streambox.tv.AppContainer
import com.streambox.tv.Nav
import com.streambox.tv.appContainer
import com.streambox.tv.appViewModel
import com.streambox.tv.data.db.EpgProgramEntity
import com.streambox.tv.data.db.FavoriteKind
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.db.StreamEntity
import com.streambox.tv.data.db.StreamKind
import com.streambox.tv.data.repo.EpgRepository
import com.streambox.tv.data.repo.RefreshState
import com.streambox.tv.player.toPlayItem
import com.streambox.tv.ui.components.Button
import com.streambox.tv.ui.components.ChannelLogo
import com.streambox.tv.ui.components.EmptyState
import com.streambox.tv.ui.components.FilterChip
import com.streambox.tv.ui.components.GROUP_FAVORITES
import com.streambox.tv.ui.components.GroupItem
import com.streambox.tv.ui.components.OutlinedButton
import com.streambox.tv.ui.components.formatClock
import com.streambox.tv.ui.components.formatDateTime
import com.streambox.tv.ui.components.touchClickable
import com.streambox.tv.ui.theme.SbColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val WINDOW_MIN = 120
private const val STEP_MIN = 30
private val DP_PER_MIN = 5.dp
private val CHANNEL_COL = 200.dp
private const val MAX_ROWS = 300

private fun roundDown(t: Long, minutes: Int): Long = t - t % (minutes * 60_000L)

class GuideViewModel(private val c: AppContainer, private val profileId: String) : ViewModel() {
    private val streams = c.library.streams

    val groups: StateFlow<List<GroupItem>> = streams.observeGroups(profileId, StreamKind.LIVE)
        .map { list -> listOf(GroupItem(GROUP_FAVORITES, "★ Favorites", null)) + list.map { GroupItem(it.name, it.name, it.count) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selectedGroup = MutableStateFlow<String?>(null)
    val windowStart = MutableStateFlow(roundDown(System.currentTimeMillis(), STEP_MIN))

    val channels: StateFlow<List<StreamEntity>> = selectedGroup.debounce(100).flatMapLatest { g ->
        when (g) {
            null -> flowOf(emptyList())
            GROUP_FAVORITES -> streams.observeFavorites(profileId, StreamKind.LIVE, FavoriteKind.LIVE)
            else -> streams.observeByGroup(profileId, StreamKind.LIVE, g)
        }
    }.map { it.take(MAX_ROWS) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val programs: StateFlow<Map<String, List<EpgProgramEntity>>> =
        combine(channels, windowStart, c.db.epg().observeCount(profileId)) { ch, start, _ -> ch to start }
            .mapLatest { (ch, start) ->
                c.epg.programs(profileId, ch.mapNotNull { it.tvgId }, start, start + WINDOW_MIN * 60_000L).groupBy { it.channelId }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        viewModelScope.launch {
            val g = groups.first { it.size > 1 }
            if (selectedGroup.value == null) selectedGroup.value = g[1].id
        }
    }

    fun shift(minutes: Int) {
        val min = roundDown(System.currentTimeMillis() - EpgRepository.WINDOW_PAST_MS, STEP_MIN)
        val max = System.currentTimeMillis() + EpgRepository.WINDOW_FUTURE_MS - WINDOW_MIN * 60_000L
        windowStart.value = (windowStart.value + minutes * 60_000L).coerceIn(min, max)
    }

    fun resetToNow() {
        windowStart.value = roundDown(System.currentTimeMillis(), STEP_MIN)
    }

    fun play(channel: StreamEntity) {
        val list = channels.value
        c.playback.start(profileId, list.map { it.toPlayItem() }, list.indexOf(channel).coerceAtLeast(0))
    }
}

@Composable
fun GuideScreen(nav: Nav, profile: ProfileEntity, onOpenSettings: () -> Unit) {
    val container = LocalContext.current.appContainer
    val vm = appViewModel(key = "guide-${profile.id}") { GuideViewModel(it, profile.id) }
    val groups by vm.groups.collectAsState()
    val selected by vm.selectedGroup.collectAsState()
    val channels by vm.channels.collectAsState()
    val programs by vm.programs.collectAsState()
    val windowStart by vm.windowStart.collectAsState()
    val epgCount by container.db.epg().observeCount(profile.id).collectAsState(initial = -1)
    val epgState by container.epg.state.collectAsState()
    var focusedProgram by remember { mutableStateOf<Pair<StreamEntity, EpgProgramEntity?>?>(null) }

    if (epgCount == 0) {
        val running = (epgState as? RefreshState.Running)?.takeIf { it.profileId == profile.id }
        val failed = (epgState as? RefreshState.Failed)?.takeIf { it.profileId == profile.id }
        EmptyState(
            Icons.Default.CalendarViewDay,
            if (running != null) "Loading TV guide…" else "No TV guide data",
            when {
                running != null -> running.message + if (running.count > 0) " ${running.count}" else ""
                failed != null -> failed.message
                profile.effectiveEpgUrl.isBlank() -> "Add an EPG (XMLTV) URL to this playlist to see what's on."
                else -> "Refresh the TV guide from Settings."
            },
            actionLabel = if (running == null) "Open settings" else null,
            onAction = onOpenSettings,
        )
        return
    }

    val windowEnd = windowStart + WINDOW_MIN * 60_000L
    Column(Modifier.fillMaxSize().padding(top = 20.dp, end = 24.dp)) {
        // Header: title, details of the focused programme, and time navigation.
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).height(96.dp)) {
                val fp = focusedProgram
                if (fp?.second != null) {
                    val p = fp.second!!
                    Text(p.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${fp.first.name} · ${formatDateTime(p.start)} – ${formatClock(p.stop)}",
                        color = SbColors.Accent,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    p.description?.let { Text(it, color = SbColors.TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                } else {
                    Text("TV Guide", style = MaterialTheme.typography.headlineSmall)
                    Text(formatDateTime(windowStart), color = SbColors.TextDim)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.shift(-60) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Earlier") }
                Button(onClick = vm::resetToNow) { Text("Now") }
                OutlinedButton(onClick = { vm.shift(60) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Later") }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(groups, key = { it.id }) { g ->
                FilterChip(selected = g.id == selected, onClick = { vm.selectedGroup.value = g.id }) {
                    Text(g.label, maxLines = 1)
                }
            }
        }
        // Time ruler
        Row(Modifier.padding(vertical = 4.dp)) {
            Spacer(Modifier.width(CHANNEL_COL))
            Box(Modifier.width(DP_PER_MIN * WINDOW_MIN).height(20.dp)) {
                for (i in 0 until WINDOW_MIN / STEP_MIN) {
                    Text(
                        formatClock(windowStart + i * STEP_MIN * 60_000L),
                        color = SbColors.TextDim,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.offset(x = DP_PER_MIN * (i * STEP_MIN)),
                    )
                }
                val now = System.currentTimeMillis()
                if (now in windowStart until windowEnd) {
                    Box(
                        Modifier
                            .offset(x = DP_PER_MIN * ((now - windowStart) / 60_000f))
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(SbColors.Live),
                    )
                }
            }
        }
        if (channels.isEmpty()) {
            EmptyState(Icons.Default.CalendarViewDay, "No channels", "Pick another group above.")
            return@Column
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
            items(channels, key = { it.streamKey }) { ch ->
                GuideRow(
                    channel = ch,
                    programs = programs[ch.tvgId?.lowercase()].orEmpty(),
                    windowStart = windowStart,
                    windowEnd = windowEnd,
                    onFocus = { focusedProgram = ch to it },
                    onPlay = { vm.play(ch); nav.player() },
                    onShift = vm::shift,
                )
            }
        }
    }
}

@Composable
private fun GuideRow(
    channel: StreamEntity,
    programs: List<EpgProgramEntity>,
    windowStart: Long,
    windowEnd: Long,
    onFocus: (EpgProgramEntity?) -> Unit,
    onPlay: () -> Unit,
    onShift: (Int) -> Unit,
) {
    val now = System.currentTimeMillis()
    Row(Modifier.height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(CHANNEL_COL).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(channel.logo, channel.name, 32.dp)
            Spacer(Modifier.width(8.dp))
            Column {
                Text("${channel.number}", style = MaterialTheme.typography.labelSmall, color = SbColors.TextDim)
                Text(channel.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.width(DP_PER_MIN * WINDOW_MIN).fillMaxHeight()) {
            if (programs.isEmpty()) {
                GuideCell(
                    title = "No information",
                    subtitle = null,
                    airing = true,
                    modifier = Modifier.fillMaxWidth(),
                    onFocus = { onFocus(null) },
                    onClick = onPlay,
                    onEdgeKey = { dir -> onShift(dir * STEP_MIN) },
                )
            } else {
                programs.forEachIndexed { i, p ->
                    val start = maxOf(p.start, windowStart)
                    val end = minOf(p.stop, windowEnd)
                    if (end <= start) return@forEachIndexed
                    val offsetMin = (start - windowStart) / 60_000f
                    val widthMin = (end - start) / 60_000f
                    val airing = now in p.start until p.stop
                    GuideCell(
                        title = p.title,
                        subtitle = "${formatClock(p.start)} – ${formatClock(p.stop)}",
                        airing = airing,
                        modifier = Modifier.offset(x = DP_PER_MIN * offsetMin).width((DP_PER_MIN * widthMin - 3.dp).coerceAtLeast(6.dp)),
                        onFocus = { onFocus(p) },
                        onClick = { if (airing) onPlay() },
                        onEdgeKey = { dir ->
                            when {
                                dir > 0 && i == programs.lastIndex && p.stop >= windowEnd -> onShift(STEP_MIN)
                                dir < 0 && i == 0 && p.start <= windowStart -> onShift(-STEP_MIN)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideCell(
    title: String,
    subtitle: String?,
    airing: Boolean,
    modifier: Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onEdgeKey: (Int) -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxHeight()
            .onFocusChanged { if (it.isFocused) onFocus() }
            .touchClickable { onFocus(); onClick() }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) {
                    when (e.key) {
                        Key.DirectionRight -> onEdgeKey(1)
                        Key.DirectionLeft -> onEdgeKey(-1)
                    }
                }
                false
            },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (airing) SbColors.SurfaceHigh else SbColors.Surface,
            focusedContainerColor = SbColors.Accent,
            contentColor = SbColors.Text,
            focusedContentColor = SbColors.OnAccent,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).clip(RoundedCornerShape(4.dp))) {
            Text(title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    color = LocalContentColor.current.copy(alpha = 0.75f),
                )
            }
        }
    }
}
