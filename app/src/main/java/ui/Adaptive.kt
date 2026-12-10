package com.movekaki.posecam.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** True when the phone is held upright (portrait). The screen redraws by itself when it turns. */
@Composable
fun isPortrait(): Boolean = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT

/**
 * Two halves of a screen.
 * Phone sideways (landscape): side by side, [first] on the left.
 * Phone upright (portrait): [first] on top, [second] below, sharing the height by
 * [firstShare] (0..1). Each half gets a Modifier with its size; pass it to its outer layout.
 * Halves with a lot in them should scroll by themselves (verticalScroll).
 */
@Composable
fun TwoPane(
    modifier: Modifier = Modifier,
    spacing: Dp = 16.dp,
    firstShare: Float = 0.5f,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    if (isPortrait()) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
            first(Modifier.weight(firstShare).fillMaxWidth())
            second(Modifier.weight(1f - firstShare).fillMaxWidth())
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(spacing)) {
            first(Modifier.weight(1f).fillMaxHeight())
            second(Modifier.weight(1f).fillMaxHeight())
        }
    }
}