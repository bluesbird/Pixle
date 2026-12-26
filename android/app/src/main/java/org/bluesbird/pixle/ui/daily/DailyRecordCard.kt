package org.bluesbird.pixle.ui.daily

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.bluesbird.pixle.R
import org.bluesbird.pixle.ui.theme.LocalPixleColors

@Composable
fun DailyRecordCard(state: DailyRecordState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Your daily record",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleSmall,
            )
            if (state.record != null) WinStreak(state.record.winStreak)
        }
        if (state.record != null) {
            Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                Total("Played", state.record.played)
                VerticalDivider()
                Total("Won", state.record.won)
                VerticalDivider()
                Total("Points", state.record.totalScore)
            }
        }
        if (state.error != null) {
            Text(state.error, textAlign = TextAlign.Center)
            TextButton(onClick = onRetry) { Text("Retry daily record", color = MaterialTheme.colorScheme.onSurface) }
        }
    }
}

@Composable
private fun Total(label: String, value: Int) {
    Column(
        Modifier.padding(horizontal = 20.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("$value", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
    }
}

/** The win streak as a number and a flame. Shows nothing without a win streak. */
@Composable
private fun WinStreak(count: Int) {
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
