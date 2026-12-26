package org.bluesbird.pixle.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import org.bluesbird.pixle.R
import org.bluesbird.pixle.ui.theme.LocalPixleColors

/** The win streak as a number and a flame. Shows nothing without a win streak. */
@Composable
fun WinStreak(count: Int) {
    if (count == 0) return
    Row(
        Modifier.clearAndSetSemantics { contentDescription = "Win streak: $count" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            " · $count",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        Icon(painterResource(R.drawable.ic_win_streak), null, Modifier.size(16.dp), LocalPixleColors.current.winStreak)
    }
}
