package com.streambox.tv.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.streambox.tv.ui.theme.SbColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

const val GROUP_FAVORITES = "\u0000favorites"
const val GROUP_ALL = "\u0000all"
const val GROUP_RECENT = "\u0000recent"

data class GroupItem(val id: String, val label: String, val count: Int?)

/** Groups list used by Live, Movies and Series: selection follows focus or tap, OK moves focus to the content. */
@Composable
fun GroupList(
    title: String,
    groups: List<GroupItem>,
    selected: String?,
    onSelect: (String) -> Unit,
    onEnter: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 250.dp,
) {
    val state = rememberLazyListState()
    Column(modifier.width(width).fillMaxHeight()) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = SbColors.Text, modifier = Modifier.padding(start = 12.dp, bottom = 12.dp))
        LazyColumn(state = state, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp)) {
            items(groups, key = { it.id }) { g ->
                ListItem(
                    selected = g.id == selected,
                    onClick = { onSelect(g.id); onEnter() },
                    modifier = Modifier.onFocusChanged { if (it.isFocused && g.id != selected) onSelect(g.id) },
                    headlineContent = { Text(g.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = {
                        g.count?.let {
                            Text(
                                "$it",
                                style = MaterialTheme.typography.labelMedium,
                                color = LocalContentColor.current.copy(alpha = 0.75f),
                            )
                        }
                    },
                    colors = ListItemDefaults.colors(
                        selectedContainerColor = SbColors.AccentSoft,
                        selectedContentColor = SbColors.Accent,
                        focusedContainerColor = SbColors.Accent,
                        focusedContentColor = SbColors.OnAccent,
                    ),
                    scale = ListItemDefaults.scale(focusedScale = 1.02f),
                )
            }
        }
    }
}

fun <T> Flow<T>.withTicker(periodMs: Long): Flow<T> =
    combine(this, kotlinx.coroutines.flow.flow {
        while (true) {
            emit(System.currentTimeMillis())
            kotlinx.coroutines.delay(periodMs)
        }
    }) { value, _ -> value }
