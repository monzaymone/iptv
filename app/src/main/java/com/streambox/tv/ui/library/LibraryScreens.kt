package com.streambox.tv.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.streambox.tv.AppContainer
import com.streambox.tv.Nav
import com.streambox.tv.appContainer
import com.streambox.tv.appViewModel
import com.streambox.tv.data.db.FavoriteKind
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.db.ProgressEntity
import com.streambox.tv.data.db.ProgressKind
import com.streambox.tv.data.db.SeriesEntity
import com.streambox.tv.data.db.StreamEntity
import com.streambox.tv.data.db.StreamKind
import com.streambox.tv.player.toPlayItem
import com.streambox.tv.ui.components.Card
import com.streambox.tv.ui.components.ChannelLogo
import com.streambox.tv.ui.components.EmptyState
import com.streambox.tv.ui.components.PosterCard
import com.streambox.tv.ui.components.SectionTitle
import com.streambox.tv.ui.components.TvTextField
import com.streambox.tv.ui.theme.SbColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.items as lazyItems

@Composable
fun ChannelCard(channel: StreamEntity, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.width(170.dp).height(110.dp),
        shape = CardDefaults.shape(RoundedCornerShape(12.dp)),
        colors = CardDefaults.colors(containerColor = SbColors.Surface, focusedContainerColor = SbColors.SurfaceHigh),
        scale = CardDefaults.scale(focusedScale = 1.06f),
    ) {
        Column(Modifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ChannelLogo(channel.logo, channel.name, 48.dp)
            Spacer(Modifier.height(8.dp))
            Text(channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// My List: continue watching + favorites
// ---------------------------------------------------------------------------------------------

@Composable
fun FavoritesScreen(nav: Nav, profile: ProfileEntity) {
    val c = androidx.compose.ui.platform.LocalContext.current.appContainer
    val pid = profile.id
    val scope = rememberCoroutineScope()
    val recent by c.progress.recent(pid, 30).collectAsState(initial = emptyList())
    val channels by c.library.streams.observeFavorites(pid, StreamKind.LIVE, FavoriteKind.LIVE).collectAsState(initial = emptyList())
    val movies by c.library.streams.observeFavorites(pid, StreamKind.MOVIE, FavoriteKind.MOVIE).collectAsState(initial = emptyList())
    val series by c.library.series.observeFavorites(pid).collectAsState(initial = emptyList())
    val continueWatching = recent.filter { !it.isFinished && it.positionMs > 30_000 }

    if (continueWatching.isEmpty() && channels.isEmpty() && movies.isEmpty() && series.isEmpty()) {
        EmptyState(Icons.Default.Star, "Your list is empty", "Long-press OK on channels, movies or series to add them here. Things you watch will show up too.")
        return
    }

    LazyColumn(contentPadding = PaddingValues(top = 28.dp, bottom = 40.dp, end = 24.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        if (continueWatching.isNotEmpty()) item {
            Column {
                SectionTitle("Continue watching")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                    lazyItems(continueWatching, key = { it.itemKey }) { p ->
                        PosterCard(
                            title = p.title,
                            image = p.image,
                            progress = p.fraction,
                            aspect = 16f / 9f,
                            modifier = Modifier.width(240.dp),
                            onClick = { openProgress(nav, pid, p) },
                        )
                    }
                }
            }
        }
        if (channels.isNotEmpty()) item {
            Column {
                SectionTitle("Favorite channels")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                    itemsIndexed(channels, key = { _, ch -> ch.streamKey }) { i, ch ->
                        ChannelCard(ch, onClick = {
                            c.playback.start(pid, channels.map { it.toPlayItem() }, i)
                            nav.player()
                        }, onLongClick = { scope.launch { c.favorites.toggle(pid, FavoriteKind.LIVE, ch.streamKey) } })
                    }
                }
            }
        }
        if (movies.isNotEmpty()) item {
            PosterRow("Favorite movies", movies.map { Triple(it.streamKey, it.name, it.logo) }) { nav.movie(pid, it) }
        }
        if (series.isNotEmpty()) item {
            PosterRow("Favorite series", series.map { Triple(it.seriesKey, it.name, it.cover) }) { nav.series(pid, it) }
        }
    }
}

private fun openProgress(nav: Nav, pid: String, p: ProgressEntity) {
    when (p.kind) {
        ProgressKind.MOVIE -> nav.movie(pid, p.itemKey)
        ProgressKind.EPISODE -> p.seriesKey?.let { nav.series(pid, it) }
    }
}

@Composable
private fun PosterRow(title: String, items: List<Triple<String, String, String?>>, onClick: (String) -> Unit) {
    Column {
        SectionTitle(title)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
            lazyItems(items, key = { it.first }) { (key, name, image) ->
                PosterCard(title = name, image = image, modifier = Modifier.width(140.dp), onClick = { onClick(key) })
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Search
// ---------------------------------------------------------------------------------------------

data class SearchResults(
    val query: String = "",
    val channels: List<StreamEntity> = emptyList(),
    val movies: List<StreamEntity> = emptyList(),
    val series: List<SeriesEntity> = emptyList(),
) {
    val isEmpty get() = channels.isEmpty() && movies.isEmpty() && series.isEmpty()
}

class SearchViewModel(private val c: AppContainer, private val profileId: String) : ViewModel() {
    val query = MutableStateFlow("")
    val results: StateFlow<SearchResults> = query.debounce(300).mapLatest { q ->
        val term = q.trim()
        if (term.length < 2) SearchResults(term)
        else SearchResults(
            term,
            c.library.streams.search(profileId, StreamKind.LIVE, term, 60),
            c.library.streams.search(profileId, StreamKind.MOVIE, term, 60),
            c.library.series.search(profileId, term, 60),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SearchResults())
}

@Composable
fun SearchScreen(nav: Nav, profile: ProfileEntity) {
    val c = androidx.compose.ui.platform.LocalContext.current.appContainer
    val vm = appViewModel(key = "search-${profile.id}") { SearchViewModel(it, profile.id) }
    val query by vm.query.collectAsState()
    val results by vm.results.collectAsState()
    val fieldFocus = remember { FocusRequester() }
    val pid = profile.id

    Column(Modifier.fillMaxSize().padding(top = 28.dp, end = 24.dp)) {
        TvTextField(
            value = query,
            onValueChange = { vm.query.value = it },
            label = "Search channels, movies and series",
            placeholder = "Type at least 2 letters",
            imeAction = ImeAction.Search,
            modifier = Modifier.fillMaxWidth(0.7f).focusRequester(fieldFocus),
        )
        Spacer(Modifier.height(20.dp))
        when {
            results.query.length < 2 -> Box(Modifier.fillMaxSize()) {
                EmptyState(Icons.Default.Search, "Search", "Find anything in ${profile.name}.")
            }
            results.isEmpty -> EmptyState(Icons.Default.Search, "No results", "Nothing matches \"${results.query}\".")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(24.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
                if (results.channels.isNotEmpty()) item {
                    Column {
                        SectionTitle("Channels")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(8.dp)) {
                            itemsIndexed(results.channels, key = { _, ch -> ch.streamKey }) { i, ch ->
                                ChannelCard(ch, onClick = {
                                    c.playback.start(pid, results.channels.map { it.toPlayItem() }, i)
                                    nav.player()
                                })
                            }
                        }
                    }
                }
                if (results.movies.isNotEmpty()) item {
                    PosterRow("Movies", results.movies.map { Triple(it.streamKey, it.name, it.logo) }) { nav.movie(pid, it) }
                }
                if (results.series.isNotEmpty()) item {
                    PosterRow("Series", results.series.map { Triple(it.seriesKey, it.name, it.cover) }) { nav.series(pid, it) }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }
}
