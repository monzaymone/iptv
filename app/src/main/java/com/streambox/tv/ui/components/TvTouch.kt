package com.streambox.tv.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.tv.material3.ButtonColors
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.CardBorder
import androidx.tv.material3.CardColors
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.CardScale
import androidx.tv.material3.CardShape
import androidx.tv.material3.ListItemColors
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.ListItemScale
import androidx.tv.material3.OutlinedButtonDefaults

/**
 * Adds touch/mouse tap (and optional long-press) handling without intercepting D-pad key events,
 * so Compose for TV widgets keep native remote focus/OK behavior while also responding to touch.
 */
@Composable
fun Modifier.touchClickable(
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    return this.pointerInput(onLongClick != null) {
        detectTapGestures(
            onLongPress = if (onLongClick != null) {
                { if (currentEnabled) currentOnLongClick?.invoke() }
            } else {
                null
            },
            onTap = { if (currentEnabled) currentOnClick() },
        )
    }
}

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.colors(),
    content: @Composable RowScope.() -> Unit,
) {
    androidx.tv.material3.Button(
        onClick = onClick,
        enabled = enabled,
        colors = colors,
        modifier = modifier.touchClickable(enabled = enabled, onClick = onClick),
        content = content,
    )
}

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = OutlinedButtonDefaults.colors(),
    content: @Composable RowScope.() -> Unit,
) {
    androidx.tv.material3.OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        colors = colors,
        modifier = modifier.touchClickable(enabled = enabled, onClick = onClick),
        content = content,
    )
}

@Composable
fun Card(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: CardShape = CardDefaults.shape(),
    colors: CardColors = CardDefaults.colors(),
    scale: CardScale = CardDefaults.scale(),
    border: CardBorder = CardDefaults.border(),
    content: @Composable ColumnScope.() -> Unit,
) {
    androidx.tv.material3.Card(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = shape,
        colors = colors,
        scale = scale,
        border = border,
        modifier = modifier.touchClickable(onLongClick = onLongClick, onClick = onClick),
        content = content,
    )
}

@Composable
fun ListItem(
    selected: Boolean,
    onClick: () -> Unit,
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    leadingContent: (@Composable BoxScope.() -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: ListItemColors = ListItemDefaults.colors(),
    scale: ListItemScale = ListItemDefaults.scale(),
) {
    androidx.tv.material3.ListItem(
        selected = selected,
        onClick = onClick,
        headlineContent = headlineContent,
        enabled = enabled,
        onLongClick = onLongClick,
        leadingContent = leadingContent,
        supportingContent = supportingContent,
        trailingContent = trailingContent,
        colors = colors,
        scale = scale,
        modifier = modifier.touchClickable(enabled = enabled, onLongClick = onLongClick, onClick = onClick),
    )
}

@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    androidx.tv.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.touchClickable(enabled = enabled, onClick = onClick),
        content = content,
    )
}
