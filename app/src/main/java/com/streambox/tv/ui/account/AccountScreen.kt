package com.streambox.tv.ui.account

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.streambox.tv.BuildConfig
import com.streambox.tv.Nav
import com.streambox.tv.appContainer
import com.streambox.tv.data.sync.CloudAccount
import com.streambox.tv.data.sync.PairingPollResult
import com.streambox.tv.data.sync.PairingSession
import com.streambox.tv.data.sync.SyncStatus
import com.streambox.tv.ui.components.Button
import com.streambox.tv.ui.components.OutlinedButton
import com.streambox.tv.ui.components.formatAgo
import com.streambox.tv.ui.theme.SbColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AccountScreen(nav: Nav) {
    val c = LocalContext.current.appContainer
    val account by c.cloudAuth.account.collectAsState(initial = null)
    val syncState by c.cloudSync.syncState.collectAsState()

    if (!c.cloudAuth.isConfigured) {
        Box(Modifier.fillMaxSize().padding(48.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.CloudOff, null, tint = SbColors.TextDim, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(16.dp))
                Text("Cloud Sync Not Configured", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text("This build does not include a cloud sync server URL.", color = SbColors.TextDim)
                Spacer(Modifier.height(24.dp))
                Button(onClick = { nav.back() }) { Text("Back") }
            }
        }
        return
    }

    val acct = account
    if (acct == null) {
        SignedOutQrView(nav)
    } else {
        SignedInView(nav, acct, syncState)
    }
}

@Composable
private fun SignedOutQrView(nav: Nav) {
    val c = LocalContext.current.appContainer
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<PairingSession?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var statusText by remember { mutableStateOf("Generating pairing code…") }
    var remainingSec by remember { mutableIntStateOf(0) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTick) {
        session = null
        error = null
        statusText = "Requesting pairing code…"
        val started = c.cloudAuth.startPairing()
        started.onFailure {
            error = it.message ?: "Could not reach pairing server"
            return@LaunchedEffect
        }
        val active = started.getOrThrow()
        session = active
        remainingSec = active.expiresInSec
        statusText = "Waiting for confirmation from your phone…"

        while (remainingSec > 0) {
            delay(3_000L)
            remainingSec = (remainingSec - 3).coerceAtLeast(0)
            when (val res = c.cloudAuth.pollPairing(active)) {
                PairingPollResult.Pending -> Unit
                PairingPollResult.Expired -> {
                    error = "Pairing code expired. Press New code to try again."
                    return@LaunchedEffect
                }
                is PairingPollResult.Failed -> {
                    statusText = res.message
                }
                is PairingPollResult.Approved -> {
                    statusText = "Signed in as ${res.account.email}! Syncing…"
                    scope.launch {
                        val hadProfiles = c.profiles.getAll().isNotEmpty()
                        c.cloudSync.syncNow()
                        if (!hadProfiles && c.profiles.getAll().isNotEmpty()) {
                            nav.profiles()
                        }
                    }
                    return@LaunchedEffect
                }
            }
        }
        error = "Pairing code expired. Press New code to try again."
    }

    val companionBase = BuildConfig.COMPANION_URL.trimEnd('/')
    val activeCode = session?.code
    val qrUrl = if (activeCode != null) "$companionBase/?code=$activeCode" else companionBase

    Row(
        Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left side: crisp vector QR code.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (activeCode != null && error == null) {
                QrCodeBox(qrUrl, size = 250.dp)
                Spacer(Modifier.height(14.dp))
                val formatted = if (activeCode.length == 6) "${activeCode.take(3)}-${activeCode.drop(3)}" else activeCode
                Text(
                    formatted,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 4.sp,
                    color = SbColors.Accent,
                )
                Text(
                    "Expires in ${remainingSec / 60}:${(remainingSec % 60).toString().padStart(2, '0')}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SbColors.TextDim,
                )
            } else {
                Box(
                    Modifier
                        .size(250.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SbColors.Surface),
                    contentAlignment = Alignment.Center,
                ) {
                    if (error != null) {
                        Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                    } else {
                        Text("Loading…", color = SbColors.TextDim)
                    }
                }
            }
        }

        Spacer(Modifier.width(56.dp))

        // Right side: clear TV instructions.
        Column(Modifier.weight(1f)) {
            Text("Sign in with your phone", style = MaterialTheme.typography.headlineMedium, color = SbColors.Text)
            Spacer(Modifier.height(12.dp))
            Text("1. Scan the QR code with your phone camera, or open:", color = SbColors.Text, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(4.dp))
            Text(companionBase, color = SbColors.Accent, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Text("2. Sign in with Google and confirm the code shown on screen.", color = SbColors.Text, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(16.dp))
            Text(
                "Syncs your playlists, favorites and watch progress across TVs. Xtream passwords stay on each TV and are never uploaded.",
                color = SbColors.TextDim,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(16.dp))
            if (error != null) {
                Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(statusText, color = SbColors.TextDim, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { refreshTick++ }) {
                    Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(8.dp))
                    Text("New code")
                }
                OutlinedButton(onClick = { nav.back() }) { Text("Back") }
            }
        }
    }
}

@Composable
private fun SignedInView(nav: Nav, account: CloudAccount, syncState: SyncStatus) {
    val c = LocalContext.current.appContainer
    val scope = rememberCoroutineScope()
    var showPhoneQr by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CloudDone, null, tint = SbColors.Success, modifier = Modifier.size(36.dp))
                Spacer(Modifier.width(12.dp))
                Text("Cloud Sync Active", style = MaterialTheme.typography.headlineMedium, color = SbColors.Text)
            }
            Spacer(Modifier.height(16.dp))
            if (account.displayName.isNotBlank()) {
                Text(account.displayName, style = MaterialTheme.typography.titleLarge, color = SbColors.Text)
            }
            Text(account.email, style = MaterialTheme.typography.bodyLarge, color = SbColors.TextDim)
            Spacer(Modifier.height(12.dp))
            val syncLabel = when (syncState) {
                SyncStatus.Syncing -> "Syncing now…"
                is SyncStatus.Error -> "Sync error: ${syncState.message}"
                is SyncStatus.Synced -> "Synced ${formatAgo(syncState.timestamp)}"
                SyncStatus.Idle -> "Last synced ${formatAgo(account.lastSyncAt)}"
            }
            Text(
                syncLabel,
                color = if (syncState is SyncStatus.Error) MaterialTheme.colorScheme.error else SbColors.Accent,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Your playlists, favorites, and watch progress sync across linked TVs. Xtream passwords remain stored only on this device.",
                color = SbColors.TextDim,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    enabled = syncState !is SyncStatus.Syncing,
                    onClick = { scope.launch { c.cloudSync.syncNow() } },
                ) {
                    Icon(Icons.Default.Sync, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (syncState is SyncStatus.Syncing) "Syncing…" else "Sync now")
                }
                OutlinedButton(onClick = { showPhoneQr = !showPhoneQr }) {
                    Text(if (showPhoneQr) "Hide phone QR" else "Manage playlists on phone")
                }
                OutlinedButton(onClick = {
                    scope.launch { c.cloudAuth.signOut() }
                }) { Text("Sign out") }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { nav.back() }) { Text("Back") }
        }

        if (showPhoneQr) {
            Spacer(Modifier.width(40.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                QrCodeBox(BuildConfig.COMPANION_URL, size = 210.dp)
                Spacer(Modifier.height(10.dp))
                Text("Scan to manage playlists", color = SbColors.TextDim, style = MaterialTheme.typography.bodySmall)
                Text(BuildConfig.COMPANION_URL, color = SbColors.Accent, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun QrCodeBox(content: String, size: Dp) {
    val matrix = remember(content) {
        runCatching { QrCode.encode(content) }.getOrNull()
    }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .padding(14.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (matrix != null) {
            Canvas(Modifier.fillMaxSize()) {
                val cellW = this.size.width / matrix.size
                val cellH = this.size.height / matrix.size
                val fg = Color(0xFF0B0F17)
                for (y in 0 until matrix.size) {
                    for (x in 0 until matrix.size) {
                        if (matrix.get(x, y)) {
                            drawRect(
                                color = fg,
                                topLeft = Offset(x * cellW, y * cellH),
                                size = Size(cellW + 0.5f, cellH + 0.5f),
                            )
                        }
                    }
                }
            }
        } else {
            Text("QR unavailable", color = Color.Black, style = MaterialTheme.typography.bodySmall)
        }
    }
}
