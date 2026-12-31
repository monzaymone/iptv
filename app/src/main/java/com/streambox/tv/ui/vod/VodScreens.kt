package com.streambox.tv.ui.vod

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VideoLibrary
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import com.streambox.tv.appContainer
import com.streambox.tv.appViewModel
import com.streambox.tv.data.db.EpisodeEntity
import com.streambox.tv.data.db.FavoriteKind
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.db.ProgressEntity
import com.streambox.tv.data.db.SeriesEntity
import com.streambox.tv.data.db.StreamEntity
import com.streambox.tv.data.db.StreamKind
import com.streambox.tv.player.toPlayItem
import com.streambox.tv.ui.components.Button
import com.streambox.tv.ui.components.EmptyState
import com.streambox.tv.ui.components.FilterChip
import com.streambox.tv.ui.components.GROUP_ALL
import com.streambox.tv.ui.components.GROUP_FAVORITES
import com.streambox.tv.ui.components.GroupItem
import com.streambox.tv.ui.components.GroupList
import com.streambox.tv.ui.components.ListItem
import com.streambox.tv.ui.components.NetImage
import com.streambox.tv.ui.components.OutlinedButton
import com.streambox.tv.ui.components.PosterCard
import com.streambox.tv.ui.components.ProgressLine
import com.streambox.tv.ui.components.formatDuration
import com.streambox.tv.ui.theme.SbColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// Generic poster browser (movies & series)
// ---------------------------------------------------------------------------------------------

data class PosterItem(val key: String, val title: String, val image: String?, val subtitle: String?)

abstract class PosterBrowserViewModel(protected val c: AppContainer, protected val profileId: String, favKind: FavoriteKind) : ViewModel() {
    abstract val groupsSource: Flow<List<GroupItem>>
    abstract fun itemsFor(group: String): Flow<List<PosterItem>>

    val favoriteKeys: StateFlow<Set<String>> = c.favorites.keys(profileId, favKind).map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val progress: StateFlow<Map<String, Float>> = c.progress.recent(profileId, 500)
        .map { list -> list.associate { it.itemKey to it.fraction } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val selectedGroup = MutableStateFlow<String?>(null)

    val groups: StateFlow<List<GroupItem>> by lazy {
        combine(groupsSource, favoriteKeys) { g, favs ->
            listOf(GroupItem(GROUP_FAVORITES, "★ Favorites", favs.size)) + g
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    }

    val items: StateFlow<List<PosterItem>?> by lazy {
        selectedGroup.debounce(150).flatMapLatest { g -> if (g == null) flowOf(null) else itemsFor(g) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    }

    protected fun initSelection() {
        viewModelScope.launch {
            val g = groups.first { it.size > 1 }
            if (selectedGroup.value == null) selectedGroup.value = g.getOrNull(2)?.id ?: g[1].id
        }
    }
}

class MoviesViewModel(c: AppContainer, profileId: String) : PosterBrowserViewModel(c, profileId, FavoriteKind.MOVIE) {
    private val streams = c.library.streams
    override val groupsSource = combine(
        streams.observeGroups(profileId, StreamKind.MOVIE),
        streams.observeCount(profileId, StreamKind.MOVIE),
    ) { g, total -> listOf(GroupItem(GROUP_ALL, "All movies", total)) + g.map { GroupItem(it.name, it.name, it.count) } }

    override fun itemsFor(group: String): Flow<List<PosterItem>> = when (group) {
        GROUP_FAVORITES -> streams.observeFavorites(profileId, StreamKind.MOVIE, FavoriteKind.MOVIE)
        GROUP_ALL -> streams.observeAll(profileId, StreamKind.MOVIE)
        else -> streams.observeByGroup(profileId, StreamKind.MOVIE, group)
    }.map { list -> list.map { PosterItem(it.streamKey, it.name, it.logo, it.year ?: it.rating?.let { r -> "★ $r" }) } }

    init { initSelection() }
}

class SeriesViewModel(c: AppContainer, profileId: String) : PosterBrowserViewModel(c, profileId, FavoriteKind.SERIES) {
    private val series = c.library.series
    override val groupsSource = combine(series.observeGroups(profileId), series.observeCount(profileId)) { g, total ->
        listOf(GroupItem(GROUP_ALL, "All series", total)) + g.map { GroupItem(it.name, it.name, it.count) }
    }

    override fun itemsFor(group: String): Flow<List<PosterItem>> = when (group) {
        GROUP_FAVORITES -> series.observeFavorites(profileId)
        GROUP_ALL -> series.observeAll(profileId)
        else -> series.observeByGroup(profileId, group)
    }.map { list -> list.map { PosterItem(it.seriesKey, it.name, it.cover, it.year ?: it.genre) } }

    init { initSelection() }
}

@Composable
fun MoviesScreen(nav: Nav, profile: ProfileEntity) {
    val vm = appViewModel(key = "movies-${profile.id}") { MoviesViewModel(it, profile.id) }
    PosterBrowser(
        title = "Movies",
        emptyIcon = Icons.Default.Movie,
        emptyText = "This playlist has no movies.",
        vm = vm,
        onOpen = { nav.movie(profile.id, it.key) },
        favKind = FavoriteKind.MOVIE,
        profileId = profile.id,
    )
}

@Composable
fun SeriesScreen(nav: Nav, profile: ProfileEntity) {
    val vm = appViewModel(key = "series-${profile.id}") { SeriesViewModel(it, profile.id) }
    PosterBrowser(
        title = "Series",
        emptyIcon = Icons.Default.VideoLibrary,
        emptyText = "This playlist has no series.",
        vm = vm,
        onOpen = { nav.series(profile.id, it.key) },
        favKind = FavoriteKind.SERIES,
        profileId = profile.id,
    )
}

@Composable
private fun PosterBrowser(
    title: String,
    emptyIcon: androidx.compose.ui.graphics.vector.ImageVector,
    emptyText: String,
    vm: PosterBrowserViewModel,
    onOpen: (PosterItem) -> Unit,
    favKind: FavoriteKind,
    profileId: String,
) {
    val container = LocalContext.current.appContainer
    val scope = rememberCoroutineScope()
    val groups by vm.groups.collectAsState()
    val selected by vm.selectedGroup.collectAsState()
    val items by vm.items.collectAsState()
    val favorites by vm.favoriteKeys.collectAsState()
    val progress by vm.progress.collectAsState()
    val focusManager = LocalFocusManager.current

    if (groups.size > 1 && (groups[1].count ?: 0) == 0) {
        EmptyState(emptyIcon, "Nothing here", emptyText)
        return
    }
    Row(Modifier.fillMaxSize().padding(top = 24.dp, end = 24.dp)) {
        GroupList(title, groups, selected, { vm.selectedGroup.value = it }, { focusManager.moveFocus(FocusDirection.Right) })
        Spacer(Modifier.width(20.dp))
        val list = items
        when {
            list == null -> Unit
            list.isEmpty() && selected == GROUP_FAVORITES -> EmptyState(Icons.Default.Star, "No favorites yet", "Long-press OK on a poster to add it here.")
            list.isEmpty() -> EmptyState(emptyIcon, "Empty category", "Nothing in this category.")
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                contentPadding = PaddingValues(top = 44.dp, bottom = 40.dp, start = 8.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(list, key = { it.key }) { item ->
                    PosterCard(
                        title = item.title,
                        image = item.image,
                        subtitle = item.subtitle,
                        favorite = item.key in favorites,
                        progress = progress[item.key],
                        onClick = { onOpen(item) },
                        onLongClick = { scope.launch { container.favorites.toggle(profileId, favKind, item.key) } },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Movie detail
// ---------------------------------------------------------------------------------------------

@Composable
fun MovieDetailScreen(nav: Nav, profileId: String, key: String) {
    val container = LocalContext.current.appContainer
    val scope = rememberCoroutineScope()
    var movie by remember { mutableStateOf<StreamEntity?>(null) }
    var progress by remember { mutableStateOf<ProgressEntity?>(null) }
    val isFavorite by container.favorites.isFavorite(profileId, FavoriteKind.MOVIE, key).collectAsState(initial = false)
    val playFocus = remember { FocusRequester() }

    LaunchedEffect(key) {
        val profile = container.profiles.get(profileId) ?: return@LaunchedEffect
        movie = container.library.streams.get(profileId, key)
        movie?.let { container.library.ensureMovieDetails(profile, it) }
        movie = container.library.streams.get(profileId, key)
    }
    // Reload progress whenever the screen is shown again (e.g. after watching).
    LaunchedEffect(Unit) { progress = container.progress.get(profileId, key) }

    val m = movie ?: return
    fun play(resume: Boolean) {
        container.playback.start(profileId, listOf(m.toPlayItem()), 0)
        if (!resume) scope.launch { progress?.let { container.progress.save(it.copy(positionMs = 0, updatedAt = System.currentTimeMillis())) } }
        nav.player()
    }

    DetailScaffold(backdrop = m.logo) {
        Row {
            Box(Modifier.width(220.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp))) {
                NetImage(m.logo, m.name, Modifier.fillMaxSize(), fallbackText = m.name)
            }
            Spacer(Modifier.width(32.dp))
            Column(Modifier.weight(1f)) {
                Text(m.name, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Text(
                    listOfNotNull(m.year, m.rating?.let { "★ $it" }, m.groupTitle).joinToString("  ·  "),
                    color = SbColors.TextDim,
                )
                Spacer(Modifier.height(16.dp))
                Text(m.plot ?: "", style = MaterialTheme.typography.bodyLarge, color = SbColors.Text, maxLines = 6, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(24.dp))
                val p = progress?.takeIf { it.positionMs > 30_000 && !it.isFinished }
                if (p != null) {
                    ProgressLine(p.fraction, Modifier.width(320.dp).clip(RoundedCornerShape(2.dp)))
                    Text("${formatDuration(p.positionMs)} of ${formatDuration(p.durationMs)}", color = SbColors.TextDim, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(12.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { play(resume = true) }, modifier = Modifier.focusRequester(playFocus)) {
                        Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text(if (p != null) "Resume" else "Play")
                    }
                    if (p != null) {
                        OutlinedButton(onClick = { play(resume = false) }) {
                            Icon(Icons.Default.Replay, null); Spacer(Modifier.width(8.dp)); Text("Start over")
                        }
                    }
                    OutlinedButton(onClick = { scope.launch { container.favorites.toggle(profileId, FavoriteKind.MOVIE, key) } }) {
                        Icon(if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder, null, tint = if (isFavorite) SbColors.Gold else androidx.tv.material3.LocalContentColor.current)
                        Spacer(Modifier.width(8.dp))
                        Text(if (isFavorite) "In My List" else "Add to My List")
                    }
                }
            }
        }
    }
    LaunchedEffect(m.streamKey) { runCatching { playFocus.requestFocus() } }
}

@Composable
private fun DetailScaffold(backdrop: String?, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        NetImage(backdrop, null, Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(listOf(SbColors.Background, SbColors.Background.copy(alpha = 0.92f), SbColors.Background.copy(alpha = 0.75f))),
            ),
        )
        Box(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 40.dp)) { content() }
    }
}

// ---------------------------------------------------------------------------------------------
// Series detail
// ---------------------------------------------------------------------------------------------

class SeriesDetailViewModel(private val c: AppContainer, private val profileId: String, private val key: String) : ViewModel() {
    val show: StateFlow<SeriesEntity?> = c.library.series.observe(profileId, key).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val episodes: StateFlow<List<EpisodeEntity>> = c.library.series.observeEpisodes(profileId, key)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val progress: StateFlow<Map<String, ProgressEntity>> = c.progress.forSeries(profileId, key)
        .map { list -> list.associateBy { it.itemKey } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val isFavorite = c.favorites.isFavorite(profileId, FavoriteKind.SERIES, key)
    var loading by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
    var season by mutableStateOf<Int?>(null)

    init { load() }

    fun load() {
        viewModelScope.launch {
            loading = true
            error = null
            val profile = c.profiles.get(profileId)
            val s = show.first { it != null }!!
            if (profile != null) c.library.ensureEpisodes(profile, s).onFailure { error = it.message ?: "Could not load episodes" }
            loading = false
        }
    }

    fun toggleFavorite() = viewModelScope.launch { c.favorites.toggle(profileId, FavoriteKind.SERIES, key) }

    fun play(episode: EpisodeEntity) {
        val s = show.value ?: return
        val season = episodes.value.filter { it.season == episode.season }
        c.playback.start(profileId, season.map { it.toPlayItem(s) }, season.indexOf(episode))
    }

    /** First episode that hasn't been finished, for the "Continue" button. */
    fun nextUp(): EpisodeEntity? {
        val eps = episodes.value
        val prog = progress.value
        val lastWatched = eps.filter { prog[it.episodeKey] != null }.maxByOrNull { prog[it.episodeKey]!!.updatedAt }
            ?: return eps.firstOrNull()
        return if (prog[lastWatched.episodeKey]!!.isFinished) eps.getOrNull(eps.indexOf(lastWatched) + 1) ?: lastWatched else lastWatched
    }
}

@Composable
fun SeriesDetailScreen(nav: Nav, profileId: String, key: String) {
    val vm = appViewModel(key = "series-$profileId-$key") { SeriesDetailViewModel(it, profileId, key) }
    val show by vm.show.collectAsState()
    val episodes by vm.episodes.collectAsState()
    val progress by vm.progress.collectAsState()
    val isFavorite by vm.isFavorite.collectAsState(initial = false)
    val playFocus = remember { FocusRequester() }
    val s = show ?: return
    val seasons = episodes.map { it.season }.distinct().sorted()
    val season = vm.season?.takeIf { it in seasons } ?: seasons.firstOrNull()

    DetailScaffold(backdrop = s.cover) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(300.dp)) {
                Box(Modifier.width(180.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp))) {
                    NetImage(s.cover, s.name, Modifier.fillMaxSize(), fallbackText = s.name)
                }
                Spacer(Modifier.height(16.dp))
                Text(s.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(s.year, s.genre, s.rating?.let { "★ $it" }).joinToString(" · "), color = SbColors.TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                Spacer(Modifier.height(10.dp))
                Text(s.plot.orEmpty(), color = SbColors.TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 6, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(16.dp))
                val next = if (episodes.isNotEmpty()) vm.nextUp() else null
                if (next != null) {
                    Button(onClick = { vm.play(next); nav.player() }, modifier = Modifier.focusRequester(playFocus)) {
                        Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(8.dp))
                        Text(if (progress.isEmpty()) "Play S${next.season} E${next.episode}" else "Continue S${next.season} E${next.episode}")
                    }
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedButton(onClick = { vm.toggleFavorite() }) {
                    Icon(if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder, null, tint = if (isFavorite) SbColors.Gold else androidx.tv.material3.LocalContentColor.current)
                    Spacer(Modifier.width(8.dp))
                    Text(if (isFavorite) "In My List" else "Add to My List")
                }
            }
            Spacer(Modifier.width(32.dp))
            Column(Modifier.weight(1f)) {
                when {
                    vm.loading && episodes.isEmpty() -> Text("Loading episodes…", color = SbColors.TextDim)
                    vm.error != null && episodes.isEmpty() -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(8.dp))
                            Text(vm.error!!, color = MaterialTheme.colorScheme.error)
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = vm::load, modifier = Modifier.focusRequester(playFocus)) { Text("Retry") }
                    }
                    episodes.isEmpty() -> Text("No episodes available.", color = SbColors.TextDim)
                    else -> {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                            items(seasons) { n ->
                                FilterChip(selected = n == season, onClick = { vm.season = n }) { Text("Season $n") }
                            }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
                            items(episodes.filter { it.season == season }, key = { it.episodeKey }) { ep ->
                                EpisodeRow(ep, progress[ep.episodeKey]) { vm.play(ep); nav.player() }
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(episodes.isNotEmpty(), vm.error) { runCatching { playFocus.requestFocus() } }
}

@Composable
private fun EpisodeRow(ep: EpisodeEntity, progress: ProgressEntity?, onClick: () -> Unit) {
    ListItem(
        selected = false,
        onClick = onClick,
        leadingContent = {
            Box(Modifier.width(128.dp).height(72.dp).clip(RoundedCornerShape(8.dp))) {
                NetImage(ep.cover, ep.title, Modifier.fillMaxSize(), fallbackText = "E${ep.episode}")
                if (progress != null) ProgressLine(progress.fraction, Modifier.align(Alignment.BottomCenter).fillMaxWidth())
            }
        },
        headlineContent = { Text("${ep.episode}. ${ep.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                val meta = listOfNotNull(
                    ep.durationSecs.takeIf { it > 0 }?.let { formatDuration(it * 1000L) },
                    progress?.let { if (it.isFinished) "Watched" else "${(it.fraction * 100).toInt()}% watched" },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelSmall, color = SbColors.Accent)
                ep.plot?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = SbColors.SurfaceHigh, focusedContentColor = SbColors.Text),
        scale = ListItemDefaults.scale(focusedScale = 1.01f),
        modifier = Modifier.fillMaxWidth(),
    )
}
