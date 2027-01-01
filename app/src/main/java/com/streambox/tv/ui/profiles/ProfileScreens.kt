package com.streambox.tv.ui.profiles

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Border
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.streambox.tv.AppContainer
import com.streambox.tv.Nav
import com.streambox.tv.appContainer
import com.streambox.tv.appViewModel
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.db.SourceType
import com.streambox.tv.data.repo.RefreshState
import com.streambox.tv.data.xtream.XtreamAccount
import com.streambox.tv.data.xtream.XtreamClient
import com.streambox.tv.ui.components.Button
import com.streambox.tv.ui.components.Card
import com.streambox.tv.ui.components.OutlinedButton
import com.streambox.tv.ui.components.StreamBoxLogo
import com.streambox.tv.ui.components.StreamBoxWordmark
import com.streambox.tv.ui.components.TvTextField
import com.streambox.tv.ui.components.formatAgo
import com.streambox.tv.ui.theme.SbBrushes
import com.streambox.tv.ui.theme.SbColors
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// Profile picker
// ---------------------------------------------------------------------------------------------

@Composable
fun ProfilesScreen(nav: Nav) {
    val container = LocalContext.current.appContainer
    val profiles by container.profiles.profiles.collectAsState(initial = emptyList())
    val account by container.cloudAuth.account.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val firstFocus = remember { FocusRequester() }

    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StreamBoxLogo(size = 42.dp)
            Spacer(Modifier.width(12.dp))
            Text("Who's watching?", style = MaterialTheme.typography.headlineMedium, color = SbColors.Text)
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { nav.account() }) {
                Icon(Icons.Default.Cloud, null)
                Spacer(Modifier.width(8.dp))
                Text(account?.email?.takeIf { it.isNotBlank() } ?: "Cloud Sync (QR)")
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Choose a playlist, or add a new one.", color = SbColors.TextDim)
        Spacer(Modifier.height(28.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            items(profiles, key = { it.id }) { profile ->
                val idx = profiles.indexOf(profile)
                ProfileCard(
                    profile = profile,
                    modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    onClick = {
                        scope.launch {
                            container.settings.setLastProfile(profile.id)
                            when {
                                profile.needsPassword -> nav.editProfile(profile.id)
                                profile.lastRefreshed == 0L -> nav.loading(profile.id)
                                else -> nav.home(profile.id)
                            }
                        }
                    },
                    onLongClick = { nav.editProfile(profile.id) },
                )
            }
            item(key = "add") {
                Card(
                    onClick = { nav.editProfile(null) },
                    modifier = Modifier.height(150.dp).let { if (profiles.isEmpty()) it.focusRequester(firstFocus) else it },
                    shape = CardDefaults.shape(RoundedCornerShape(14.dp)),
                    colors = CardDefaults.colors(containerColor = SbColors.Surface),
                    border = CardDefaults.border(
                        border = Border(BorderStroke(1.dp, SbBrushes.AuroraGlassBorder), shape = RoundedCornerShape(14.dp)),
                        focusedBorder = Border(BorderStroke(2.5.dp, SbBrushes.AuroraSpectrum), shape = RoundedCornerShape(14.dp)),
                    ),
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Default.Add, null, tint = SbColors.Accent, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Add playlist")
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("Tip: long-press a playlist to edit or delete it.", color = SbColors.TextDim, style = MaterialTheme.typography.bodySmall)
    }
    LaunchedEffect(profiles.isNotEmpty()) { runCatching { firstFocus.requestFocus() } }
}

@Composable
private fun ProfileCard(profile: ProfileEntity, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.height(150.dp),
        shape = CardDefaults.shape(RoundedCornerShape(14.dp)),
        colors = CardDefaults.colors(containerColor = SbColors.Surface, focusedContainerColor = SbColors.SurfaceHigh),
        border = CardDefaults.border(
            border = Border(BorderStroke(1.dp, SbBrushes.AuroraGlassBorder), shape = RoundedCornerShape(14.dp)),
            focusedBorder = Border(BorderStroke(2.5.dp, SbBrushes.AuroraSpectrum), shape = RoundedCornerShape(14.dp)),
        ),
        scale = CardDefaults.scale(focusedScale = 1.05f),
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(SbBrushes.AuroraRibbon))
            Column(Modifier.fillMaxSize().padding(18.dp)) {
                Icon(
                    when (profile.type) {
                        SourceType.XTREAM -> Icons.Default.Person
                        SourceType.M3U_URL -> Icons.Default.Link
                        SourceType.M3U_FILE -> Icons.Default.Folder
                    },
                    null,
                    tint = SbColors.Accent,
                )
                Spacer(Modifier.weight(1f))
                Text(profile.name, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                Text(
                    when (profile.type) {
                        SourceType.XTREAM -> "Xtream Codes"
                        SourceType.M3U_URL -> "M3U playlist"
                        SourceType.M3U_FILE -> "M3U file"
                    } + " · updated " + formatAgo(profile.lastRefreshed),
                    style = MaterialTheme.typography.bodySmall,
                    color = SbColors.TextDim,
                    maxLines = 1,
                )
                if (profile.needsPassword) {
                    Text("Password required", style = MaterialTheme.typography.bodySmall, color = SbColors.Gold)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Add / edit profile
// ---------------------------------------------------------------------------------------------

class EditProfileViewModel(private val container: AppContainer, private val profileId: String?) : ViewModel() {
    var loaded by mutableStateOf(profileId == null)
    var type by mutableStateOf(SourceType.XTREAM)
    var name by mutableStateOf("")
    var url by mutableStateOf("")
    var server by mutableStateOf("")
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var fileUri by mutableStateOf("")
    var fileLabel by mutableStateOf("")
    var epgUrl by mutableStateOf("")
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    val isEditing get() = profileId != null

    init {
        if (profileId != null) {
            viewModelScope.launch {
                container.profiles.get(profileId)?.let { p ->
                    type = p.type
                    name = p.name
                    when (p.type) {
                        SourceType.XTREAM -> { server = p.url; username = p.username; password = p.password }
                        SourceType.M3U_URL -> url = p.url
                        SourceType.M3U_FILE -> { fileUri = p.url; fileLabel = Uri.parse(p.url).lastPathSegment ?: p.url }
                    }
                    epgUrl = p.epgUrl
                }
                loaded = true
            }
        }
    }

    /** If the M3U URL is an Xtream get.php link, offer converting it to an Xtream login. */
    val detectedXtream: XtreamAccount? get() = if (type == SourceType.M3U_URL) XtreamClient.fromM3uUrl(url) else null

    fun convertToXtream() {
        val acc = detectedXtream ?: return
        type = SourceType.XTREAM
        server = acc.server
        username = acc.username
        password = acc.password
    }

    fun save(onSaved: (ProfileEntity, sourceChanged: Boolean) -> Unit) {
        error = null
        val finalName = name.trim().ifEmpty {
            when (type) {
                SourceType.XTREAM -> runCatching { Uri.parse(XtreamClient.normalizeServer(server)).host }.getOrNull() ?: "My IPTV"
                SourceType.M3U_URL -> runCatching { Uri.parse(url.trim()).host }.getOrNull() ?: "My playlist"
                SourceType.M3U_FILE -> fileLabel.ifEmpty { "My playlist" }
            }
        }
        when (type) {
            SourceType.XTREAM -> if (server.isBlank() || username.isBlank() || password.isEmpty()) {
                error = "Server, username and password are required"; return
            }
            SourceType.M3U_URL -> if (!url.trim().startsWith("http", ignoreCase = true)) {
                error = "Enter a valid http(s) playlist URL"; return
            }
            SourceType.M3U_FILE -> if (fileUri.isBlank()) {
                error = "Choose a playlist file"; return
            }
        }
        busy = true
        viewModelScope.launch {
            try {
                if (type == SourceType.XTREAM) {
                    container.xtream.authenticate(XtreamAccount(server, username.trim(), password))
                }
                val sourceUrl = when (type) {
                    SourceType.XTREAM -> server
                    SourceType.M3U_URL -> url
                    SourceType.M3U_FILE -> fileUri
                }
                val previous = profileId?.let { container.profiles.get(it) }
                val saved = container.profiles.save(profileId, finalName, type, sourceUrl, username, password, epgUrl)
                val changed = previous == null || previous.type != saved.type || previous.url != saved.url ||
                    previous.username != saved.username || previous.password != saved.password || previous.lastRefreshed == 0L
                container.settings.setLastProfile(saved.id)
                onSaved(saved, changed)
            } catch (e: Exception) {
                error = e.message ?: "Could not save playlist"
            } finally {
                busy = false
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val id = profileId ?: return
        viewModelScope.launch {
            container.profiles.delete(id)
            if (container.settings.lastProfileIdNow() == id) container.settings.setLastProfile(null)
            onDeleted()
        }
    }
}

@Composable
fun EditProfileScreen(nav: Nav, profileId: String?, canGoBack: Boolean) {
    val vm = appViewModel(key = "edit-$profileId") { EditProfileViewModel(it, profileId) }
    val context = LocalContext.current
    val container = context.appContainer
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val firstFocus = remember { FocusRequester() }
    var confirmDelete by remember { mutableStateOf(false) }

    fun triggerSave() {
        keyboard?.hide()
        focusManager.clearFocus()
        vm.save { saved, changed ->
            if (changed) nav.loading(saved.id) else nav.home(saved.id)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            vm.fileUri = uri.toString()
            vm.fileLabel = uri.lastPathSegment ?: "playlist.m3u"
        }
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
        Column(Modifier.width(270.dp).verticalScroll(rememberScrollState())) {
            StreamBoxWordmark(logoSize = 42.dp)
            Spacer(Modifier.height(14.dp))
            Text(if (vm.isEditing) "Edit playlist" else "Add a playlist", style = MaterialTheme.typography.headlineMedium, color = SbColors.Text)
            Spacer(Modifier.height(12.dp))
            Text(
                "StreamBox is a player. Add the playlist or Xtream Codes login from your IPTV provider.",
                color = SbColors.TextDim,
            )
            Spacer(Modifier.height(24.dp))
            TypeButton("Xtream Codes", Icons.Default.Person, vm.type == SourceType.XTREAM, Modifier.focusRequester(firstFocus)) { vm.type = SourceType.XTREAM }
            TypeButton("M3U URL", Icons.Default.Link, vm.type == SourceType.M3U_URL) { vm.type = SourceType.M3U_URL }
            TypeButton("M3U file", Icons.Default.Folder, vm.type == SourceType.M3U_FILE) { vm.type = SourceType.M3U_FILE }
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { nav.account() }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Cloud, null)
                Spacer(Modifier.width(8.dp))
                Text("Pair with phone (QR)")
            }
        }
        Spacer(Modifier.width(40.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            TvTextField(vm.name, { vm.name = it }, "Playlist name", placeholder = "e.g. Living room", modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            when (vm.type) {
                SourceType.XTREAM -> {
                    TvTextField(vm.server, { vm.server = it }, "Server URL", placeholder = "http://example.com:8080", keyboardType = KeyboardType.Uri, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(16.dp))
                    Row {
                        TvTextField(vm.username, { vm.username = it }, "Username", modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(16.dp))
                        TvTextField(vm.password, { vm.password = it }, "Password", isPassword = true, keyboardType = KeyboardType.Password, modifier = Modifier.weight(1f))
                    }
                    Text(
                        "Your password stays on this device. It is never uploaded to the cloud.",
                        color = SbColors.TextDim,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                SourceType.M3U_URL -> {
                    TvTextField(vm.url, { vm.url = it }, "Playlist URL", placeholder = "http://example.com/playlist.m3u", keyboardType = KeyboardType.Uri, modifier = Modifier.fillMaxWidth())
                    if (vm.detectedXtream != null) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = vm::convertToXtream) {
                            Text("This looks like an Xtream link — use Xtream login for movies & series")
                        }
                    }
                }
                SourceType.M3U_FILE -> {
                    Text("Playlist file", style = MaterialTheme.typography.labelLarge, color = SbColors.TextDim)
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = {
                        try {
                            picker.launch(arrayOf("*/*"))
                        } catch (e: ActivityNotFoundException) {
                            vm.error = "This device has no file picker. Use an M3U URL instead."
                        }
                    }) {
                        Icon(Icons.Default.Folder, null)
                        Spacer(Modifier.width(8.dp))
                        Text(vm.fileLabel.ifEmpty { "Choose file…" })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            TvTextField(
                vm.epgUrl, { vm.epgUrl = it }, "EPG / XMLTV URL (optional)",
                placeholder = "Leave empty to auto-detect", keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done,
                onImeAction = { triggerSave() },
                modifier = Modifier.fillMaxWidth(),
            )

            vm.error?.let {
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(enabled = !vm.busy, onClick = { triggerSave() }) {
                    Text(if (vm.busy) "Checking…" else "Save & load")
                }
                if (canGoBack) OutlinedButton(onClick = { nav.back() }) { Text("Cancel") }
                if (vm.isEditing) {
                    OutlinedButton(
                        onClick = {
                            if (confirmDelete) vm.delete { nav.profiles() } else confirmDelete = true
                        },
                        colors = ButtonDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.error),
                    ) { Text(if (confirmDelete) "Press again to delete" else "Delete playlist") }
                }
            }
        }
    }
    LaunchedEffect(vm.loaded) { if (vm.loaded) runCatching { firstFocus.requestFocus() } }
}

@Composable
private fun TypeButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = if (selected) ButtonDefaults.colors(containerColor = SbColors.Accent, contentColor = SbColors.OnAccent)
        else ButtonDefaults.colors(containerColor = SbColors.Surface, contentColor = SbColors.Text),
    ) {
        Icon(icon, null)
        Spacer(Modifier.width(12.dp))
        Text(label)
    }
}

// ---------------------------------------------------------------------------------------------
// Loading (playlist refresh) screen
// ---------------------------------------------------------------------------------------------

@Composable
fun LoadingScreen(nav: Nav, profileId: String) {
    val container = LocalContext.current.appContainer
    val state by container.playlists.state.collectAsState()
    var attempt by remember { mutableStateOf(0) }
    val retryFocus = remember { FocusRequester() }

    LaunchedEffect(attempt) {
        val profile = container.profiles.get(profileId) ?: return@LaunchedEffect nav.profiles()
        val result = container.playlists.refresh(profile)
        if (result.isSuccess) {
            // Load the TV guide in the background; the user can start browsing right away.
            container.profiles.get(profileId)?.let { fresh ->
                container.appScope.launch { container.epg.refresh(fresh) }
            }
            nav.home(profileId)
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(560.dp)) {
            when (val s = state) {
                is RefreshState.Failed -> {
                    Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(16.dp))
                    Text("Couldn't load the playlist", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    Text(s.message, color = SbColors.TextDim)
                    Spacer(Modifier.height(24.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { attempt++ }, modifier = Modifier.focusRequester(retryFocus)) { Text("Retry") }
                        OutlinedButton(onClick = { nav.editProfile(profileId) }) {
                            Icon(Icons.Default.Edit, null); Spacer(Modifier.width(8.dp)); Text("Edit playlist")
                        }
                        OutlinedButton(onClick = { nav.profiles() }) { Text("All playlists") }
                    }
                    LaunchedEffect(Unit) { runCatching { retryFocus.requestFocus() } }
                }
                else -> {
                    StreamBoxLogo(size = 76.dp, animated = true)
                    Spacer(Modifier.height(16.dp))
                    Text("Loading your playlist", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    val (msg, count) = (s as? RefreshState.Running)?.let { it.message to it.count } ?: ("Connecting…" to 0)
                    Text(if (count > 0) "$msg  ${"%,d".format(count)} items" else msg, color = SbColors.TextDim)
                    Spacer(Modifier.height(20.dp))
                    IndeterminateBar()
                }
            }
        }
    }
}

@Composable
private fun IndeterminateBar() {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "bar")
    val x by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1200),
        ),
        label = "x",
    )
    Box(Modifier.width(360.dp).height(5.dp).clip(RoundedCornerShape(3.dp))) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            drawRect(SbColors.SurfaceHigh)
            val w = size.width * 0.38f
            drawRect(
                brush = SbBrushes.AuroraSpectrum,
                topLeft = androidx.compose.ui.geometry.Offset((size.width + w) * x - w, 0f),
                size = androidx.compose.ui.geometry.Size(w, size.height),
            )
        }
    }
}
