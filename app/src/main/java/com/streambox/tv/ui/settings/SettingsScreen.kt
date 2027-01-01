package com.streambox.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarViewDay
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.streambox.tv.BuildConfig
import com.streambox.tv.Nav
import com.streambox.tv.appContainer
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.db.SourceType
import com.streambox.tv.data.db.StreamKind
import com.streambox.tv.data.repo.RefreshState
import com.streambox.tv.data.repo.StreamFormat
import com.streambox.tv.ui.components.KeyValueRow
import com.streambox.tv.ui.components.ListItem
import com.streambox.tv.ui.components.formatAgo
import com.streambox.tv.ui.theme.SbBrushes
import com.streambox.tv.ui.theme.SbColors
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(nav: Nav, profile: ProfileEntity) {
    val c = LocalContext.current.appContainer
    val scope = rememberCoroutineScope()
    val pid = profile.id
    val live by c.library.streams.observeCount(pid, StreamKind.LIVE).collectAsState(initial = 0)
    val movies by c.library.streams.observeCount(pid, StreamKind.MOVIE).collectAsState(initial = 0)
    val series by c.library.series.observeCount(pid).collectAsState(initial = 0)
    val epgCount by c.db.epg().observeCount(pid).collectAsState(initial = 0)
    val epgState by c.epg.state.collectAsState()
    val format by c.settings.streamFormat.collectAsState(initial = StreamFormat.TS)
    val account by c.cloudAuth.account.collectAsState(initial = null)

    Row(Modifier.fillMaxSize().padding(top = 28.dp, end = 32.dp)) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            item { Text("Settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 12.dp)) }
            item {
                val sub = account?.let { "Signed in as ${it.email} · Synced ${formatAgo(it.lastSyncAt)}" }
                    ?: "Sign in with your phone (QR code) to sync across TVs"
                SettingItem(Icons.Default.Cloud, "Cloud Sync & Account", sub) { nav.account() }
            }
            item {
                SettingItem(Icons.Default.Refresh, "Refresh playlist", "Updated ${formatAgo(profile.lastRefreshed)}") { nav.loading(pid) }
            }
            item {
                val running = (epgState as? RefreshState.Running)?.takeIf { it.profileId == pid }
                val failed = (epgState as? RefreshState.Failed)?.takeIf { it.profileId == pid }
                SettingItem(
                    Icons.Default.CalendarViewDay,
                    "Refresh TV guide",
                    when {
                        running != null -> running.message + if (running.count > 0) " ${"%,d".format(running.count)}" else ""
                        failed != null -> "Failed: ${failed.message}"
                        profile.effectiveEpgUrl.isBlank() -> "No EPG URL — add one via Edit playlist"
                        else -> "Updated ${formatAgo(profile.lastEpgRefreshed)}"
                    },
                ) {
                    if (running == null) c.appScope.launch { c.profiles.get(pid)?.let { c.epg.refresh(it) } }
                }
            }
            item { SettingItem(Icons.Default.Edit, "Edit playlist", "Name, login, URL and EPG source") { nav.editProfile(pid) } }
            item { SettingItem(Icons.Default.SwapHoriz, "Switch playlist", "Manage or add playlists") { nav.profiles() } }
            if (profile.type == SourceType.XTREAM) item {
                SettingItem(Icons.Default.Tune, "Live stream format", "${format.label} — press to switch, then refresh the playlist") {
                    scope.launch {
                        c.settings.setStreamFormat(if (format == StreamFormat.TS) StreamFormat.HLS else StreamFormat.TS)
                    }
                }
            }
            item { SettingItem(Icons.Default.Info, "About", "StreamBox ${BuildConfig.VERSION_NAME}. A player only: it comes with no channels or content.") {} }
        }
        Spacer(Modifier.width(32.dp))
        Column(
            Modifier
                .width(340.dp)
                .padding(top = 48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(SbColors.Surface)
                .border(1.dp, SbBrushes.AuroraGlassBorder, RoundedCornerShape(16.dp))
                .padding(24.dp),
        ) {
            Text(profile.name, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                when (profile.type) {
                    SourceType.XTREAM -> "Xtream Codes · ${profile.username}"
                    SourceType.M3U_URL -> "M3U playlist"
                    SourceType.M3U_FILE -> "M3U file"
                },
                color = SbColors.TextDim,
            )
            Spacer(Modifier.height(16.dp))
            KeyValueRow("Live channels", "%,d".format(live))
            KeyValueRow("Movies", "%,d".format(movies))
            KeyValueRow("Series", "%,d".format(series))
            KeyValueRow("Guide entries", "%,d".format(epgCount))
            KeyValueRow("Last update", formatAgo(profile.lastRefreshed))
        }
    }
}

@Composable
private fun SettingItem(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        selected = false,
        onClick = onClick,
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle, maxLines = 2) },
        colors = ListItemDefaults.colors(containerColor = SbColors.Surface, focusedContainerColor = SbColors.SurfaceHigh, focusedContentColor = SbColors.Text),
        scale = ListItemDefaults.scale(focusedScale = 1.01f),
    )
}
