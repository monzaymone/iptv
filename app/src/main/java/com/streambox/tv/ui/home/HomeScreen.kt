package com.streambox.tv.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarViewDay
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.Text
import androidx.tv.material3.rememberDrawerState
import com.streambox.tv.Nav
import com.streambox.tv.appContainer
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.ui.components.StreamBoxLogo
import com.streambox.tv.ui.components.StreamBoxWordmark
import com.streambox.tv.ui.components.touchClickable
import com.streambox.tv.ui.guide.GuideScreen
import com.streambox.tv.ui.library.FavoritesScreen
import com.streambox.tv.ui.library.SearchScreen
import com.streambox.tv.ui.live.LiveScreen
import com.streambox.tv.ui.settings.SettingsScreen
import com.streambox.tv.ui.theme.SbColors
import com.streambox.tv.ui.vod.MoviesScreen
import com.streambox.tv.ui.vod.SeriesScreen
import kotlinx.coroutines.launch

enum class Section(val label: String, val icon: ImageVector) {
    SEARCH("Search", Icons.Default.Search),
    LIVE("Live TV", Icons.Default.LiveTv),
    GUIDE("TV Guide", Icons.Default.CalendarViewDay),
    MOVIES("Movies", Icons.Default.Movie),
    SERIES("Series", Icons.Default.VideoLibrary),
    FAVORITES("My List", Icons.Default.Star),
    SETTINGS("Settings", Icons.Default.Settings),
}

@Composable
fun HomeScreen(nav: Nav, profileId: String) {
    val container = LocalContext.current.appContainer
    val profile by container.profiles.observe(profileId).collectAsState(initial = null)
    var section by rememberSaveable { mutableStateOf(Section.LIVE) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val selectedItemFocus = remember { FocusRequester() }
    val inputModeManager = LocalInputModeManager.current

    // Keep the TV guide fresh: reload in the background when it is older than 12 hours.
    LaunchedEffect(profile?.id) {
        val p = profile ?: return@LaunchedEffect
        container.settings.setLastProfile(p.id)
        if (container.epg.isStale(p)) container.appScope.launch { container.epg.refresh(p) }
    }

    // In D-pad mode, BACK moves focus to the menu; in touch mode, let BACK exit cleanly.
    BackHandler(enabled = drawerState.currentValue == DrawerValue.Closed && inputModeManager.inputMode == InputMode.Keyboard) {
        runCatching { selectedItemFocus.requestFocus() }
    }
    BackHandler(enabled = drawerState.currentValue == DrawerValue.Open) {
        drawerState.setValue(DrawerValue.Closed)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimBrush = Brush.horizontalGradient(listOf(Color(0xEE05070B), Color.Transparent)),
        drawerContent = { value ->
            Column(
                Modifier
                    .fillMaxHeight()
                    .background(SbColors.Background.copy(alpha = if (value == DrawerValue.Open) 0.96f else 0.82f))
                    .border(width = 1.dp, color = SbColors.BorderSubtle.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp, vertical = 24.dp)
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                if (value == DrawerValue.Open) {
                    StreamBoxWordmark(
                        subtitle = profile?.name.orEmpty(),
                        logoSize = 36.dp,
                        modifier = Modifier.padding(start = 6.dp, bottom = 18.dp),
                    )
                } else {
                    Box(Modifier.padding(bottom = 18.dp).align(Alignment.CenterHorizontally)) {
                        StreamBoxLogo(size = 32.dp)
                    }
                }
                Section.entries.forEach { s ->
                    NavigationDrawerItem(
                        selected = section == s,
                        onClick = { section = s },
                        leadingContent = { Icon(s.icon, contentDescription = null) },
                        modifier = (if (section == s) Modifier.focusRequester(selectedItemFocus) else Modifier)
                            .touchClickable {
                                section = s
                                drawerState.setValue(DrawerValue.Closed)
                            },
                    ) { Text(s.label) }
                }
            }
        },
    ) {
        Box(Modifier.fillMaxSize().padding(start = 80.dp)) {
            val p = profile
            if (p != null) SectionContent(nav, p, section) { section = it }
        }
    }
}

@Composable
private fun SectionContent(nav: Nav, profile: ProfileEntity, section: Section, onNavigate: (Section) -> Unit) {
    when (section) {
        Section.SEARCH -> SearchScreen(nav, profile)
        Section.LIVE -> LiveScreen(nav, profile, onOpenSettings = { onNavigate(Section.SETTINGS) })
        Section.GUIDE -> GuideScreen(nav, profile, onOpenSettings = { onNavigate(Section.SETTINGS) })
        Section.MOVIES -> MoviesScreen(nav, profile)
        Section.SERIES -> SeriesScreen(nav, profile)
        Section.FAVORITES -> FavoritesScreen(nav, profile)
        Section.SETTINGS -> SettingsScreen(nav, profile)
    }
}
