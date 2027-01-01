package com.streambox.tv.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.streambox.tv.AppContainer
import com.streambox.tv.Nav
import com.streambox.tv.appViewModel
import com.streambox.tv.data.db.EpgProgramEntity
import com.streambox.tv.data.db.FavoriteKind
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.db.StreamEntity
import com.streambox.tv.data.db.StreamKind
import com.streambox.tv.player.toPlayItem
import com.streambox.tv.ui.components.ChannelLogo
import com.streambox.tv.ui.components.EmptyState
import com.streambox.tv.ui.components.GROUP_ALL
import com.streambox.tv.ui.components.GROUP_FAVORITES
import com.streambox.tv.ui.components.GroupItem
import com.streambox.tv.ui.components.GroupList
import com.streambox.tv.ui.components.ListItem
import com.streambox.tv.ui.components.ProgressLine
import com.streambox.tv.ui.components.formatClock
import com.streambox.tv.ui.components.withTicker
import com.streambox.tv.ui.theme.SbBrushes
import com.streambox.tv.ui.theme.SbColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

typealias NowNext = Map<String, Pair<EpgProgramEntity?, EpgProgramEntity?>>

class LiveViewModel(private val c: AppContainer, private val profileId: String) : ViewModel() {
    private val streams = c.library.streams

    val favoriteKeys: StateFlow<Set<String>> = c.favorites.keys(profileId, FavoriteKind.LIVE)
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val groups: StateFlow<List<GroupItem>> = combine(
        streams.observeGroups(profileId, StreamKind.LIVE),
        favoriteKeys,
        streams.observeCount(profileId, StreamKind.LIVE),
    ) { groups, favs, total ->
        listOf(GroupItem(GROUP_FAVORITES, "★ Favorites", favs.size), GroupItem(GROUP_ALL, "All channels", total)) +
            groups.map { GroupItem(it.name, it.name, it.count) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selectedGroup = MutableStateFlow<String?>(null)

    val channels: StateFlow<List<StreamEntity>?> = selectedGroup
        .debounce(150)
        .flatMapLatest { g ->
            when (g) {
                null -> kotlinx.coroutines.flow.flowOf(null)
                GROUP_FAVORITES -> streams.observeFavorites(profileId, StreamKind.LIVE, FavoriteKind.LIVE)
                GROUP_ALL -> streams.observeAll(profileId, StreamKind.LIVE)
                else -> streams.observeByGroup(profileId, StreamKind.LIVE, g)
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val nowNext: StateFlow<NowNext> = combine(channels, c.db.epg().observeCount(profileId)) { ch, _ -> ch }
        .withTicker(60_000)
        .mapLatest { ch -> if (ch.isNullOrEmpty()) emptyMap() else c.epg.nowNext(profileId, ch.mapNotNull { it.tvgId }) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        viewModelScope.launch {
            // Default to Favorites when there are any, otherwise the first real group.
            val initial = groups.first { it.isNotEmpty() }
            if (selectedGroup.value == null) {
                selectedGroup.value = if ((initial.first().count ?: 0) > 0) GROUP_FAVORITES
                else initial.getOrNull(2)?.id ?: GROUP_ALL
            }
        }
    }

    fun select(group: String) {
        selectedGroup.value = group
    }

    fun toggleFavorite(key: String) {
        viewModelScope.launch { c.favorites.toggle(profileId, FavoriteKind.LIVE, key) }
    }

    fun play(list: List<StreamEntity>, index: Int) {
        c.playback.start(profileId, list.map { it.toPlayItem() }, index)
    }
}

@Composable
fun LiveScreen(nav: Nav, profile: ProfileEntity, onOpenSettings: () -> Unit) {
    val vm = appViewModel(key = "live-${profile.id}") { LiveViewModel(it, profile.id) }
    val groups by vm.groups.collectAsState()
    val selected by vm.selectedGroup.collectAsState()
    val channels by vm.channels.collectAsState()
    val favorites by vm.favoriteKeys.collectAsState()
    val nowNext by vm.nowNext.collectAsState()
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf<StreamEntity?>(null) }

    if (groups.size <= 2 && (groups.getOrNull(1)?.count ?: 0) == 0) {
        EmptyState(
            Icons.Default.LiveTv,
            "No live channels",
            "This playlist has no live channels yet. Try refreshing it in Settings.",
            actionLabel = "Open settings",
            onAction = onOpenSettings,
        )
        return
    }

    Row(Modifier.fillMaxSize().padding(top = 24.dp, end = 24.dp)) {
        GroupList(
            title = "Live TV",
            groups = groups,
            selected = selected,
            onSelect = vm::select,
            onEnter = { focusManager.moveFocus(FocusDirection.Right) },
        )
        Spacer(Modifier.width(16.dp))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val list = channels
            when {
                list == null -> Unit
                list.isEmpty() && selected == GROUP_FAVORITES -> EmptyState(
                    Icons.Default.Star, "No favorites yet", "Long-press OK on any channel to add it to your favorites.",
                )
                list.isEmpty() -> EmptyState(Icons.Default.LiveTv, "Empty group", "There are no channels in this group.")
                else -> LazyColumn(
                    contentPadding = PaddingValues(top = 44.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(list, key = { _, s -> s.streamKey }) { index, ch ->
                        val (now, _) = nowNext[ch.tvgId?.lowercase()] ?: (null to null)
                        ChannelRow(
                            channel = ch,
                            now = now,
                            isFavorite = ch.streamKey in favorites,
                            onFocus = { focused = ch },
                            onClick = { vm.play(list, index); nav.player() },
                            onLongClick = { vm.toggleFavorite(ch.streamKey) },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        ChannelInfoPanel(focused, nowNext[focused?.tvgId?.lowercase()], focused?.streamKey in favorites)
    }
}

@Composable
private fun ChannelRow(
    channel: StreamEntity,
    now: EpgProgramEntity?,
    isFavorite: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    ListItem(
        selected = false,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.onFocusChanged { if (it.isFocused) onFocus() },
        leadingContent = { ChannelLogo(channel.logo, channel.name, 40.dp) },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${channel.number}",
                    style = MaterialTheme.typography.labelLarge,
                    color = SbColors.TextDim,
                    modifier = Modifier.width(44.dp),
                )
                Text(channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        supportingContent = {
            if (now != null) {
                Column(Modifier.padding(start = 44.dp)) {
                    Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(3.dp))
                    ProgressLine(programFraction(now), Modifier.width(160.dp).clip(RoundedCornerShape(2.dp)), height = 3.dp)
                }
            }
        },
        trailingContent = {
            if (isFavorite) Icon(Icons.Default.Star, "Favorite", tint = SbColors.Gold, modifier = Modifier.size(20.dp))
        },
        colors = ListItemDefaults.colors(focusedContainerColor = SbColors.SurfaceHigh, focusedContentColor = SbColors.Text),
        scale = ListItemDefaults.scale(focusedScale = 1.01f),
    )
}

fun programFraction(p: EpgProgramEntity, now: Long = System.currentTimeMillis()): Float =
    if (p.stop <= p.start) 0f else ((now - p.start).toFloat() / (p.stop - p.start)).coerceIn(0f, 1f)

@Composable
private fun ChannelInfoPanel(channel: StreamEntity?, nowNext: Pair<EpgProgramEntity?, EpgProgramEntity?>?, isFavorite: Boolean) {
    Column(
        Modifier
            .width(300.dp)
            .fillMaxHeight()
            .padding(top = 44.dp, bottom = 24.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(SbColors.Surface)
            .border(1.dp, SbBrushes.AuroraGlassBorder, RoundedCornerShape(16.dp))
            .padding(20.dp),
    ) {
        if (channel == null) {
            Text("Select a channel", color = SbColors.TextDim)
            return@Column
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ChannelLogo(channel.logo, channel.name, 72.dp) }
        Spacer(Modifier.height(16.dp))
        Text(channel.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("${channel.number} · ${channel.groupTitle}", color = SbColors.TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        Spacer(Modifier.height(16.dp))
        val (now, next) = nowNext ?: (null to null)
        if (now != null) {
            Text("NOW · ${formatClock(now.start)} – ${formatClock(now.stop)}", style = MaterialTheme.typography.labelMedium, color = SbColors.Accent)
            Text(now.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            ProgressLine(programFraction(now), Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)))
            now.description?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = SbColors.TextDim, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Text(
                if (channel.tvgId.isNullOrBlank()) "No guide data for this channel" else "No programme information",
                color = SbColors.TextDim,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (next != null) {
            Spacer(Modifier.height(14.dp))
            Text("NEXT · ${formatClock(next.start)}", style = MaterialTheme.typography.labelMedium, color = SbColors.TextDim)
            Text(next.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.weight(1f))
        Text(
            "OK: watch  ·  Hold OK: ${if (isFavorite) "remove from" else "add to"} favorites",
            style = MaterialTheme.typography.bodySmall,
            color = SbColors.TextDim,
        )
    }
}
