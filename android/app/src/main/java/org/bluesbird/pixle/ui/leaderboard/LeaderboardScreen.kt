package org.bluesbird.pixle.ui.leaderboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.bluesbird.pixle.api.Leaderboard
import org.bluesbird.pixle.api.LeaderboardRow
import org.bluesbird.pixle.ui.components.Centered
import org.bluesbird.pixle.ui.components.ErrorBox
import org.bluesbird.pixle.ui.components.LoadFailure
import org.bluesbird.pixle.ui.components.WinStreak

private val RankWidth = 40.dp

/** The Leaderboard tab. It reloads whenever it comes to the foreground, so that a daily game just finished counts. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaderboardScreen(viewModel: LeaderboardViewModel, signedIn: Boolean) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LifecycleStartEffect(viewModel) {
        viewModel.load()
        onStopOrDispose {}
    }

    val leaderboard = state.leaderboard
    val error = state.error
    when {
        leaderboard != null -> PullToRefreshBox(
            isRefreshing = state.isLoading,
            onRefresh = viewModel::load,
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) { LeaderboardList(leaderboard, signedIn, error) }
        error != null -> LoadFailure(error, onRetry = viewModel::load)
        else -> Centered { CircularProgressIndicator() }
    }
}

@Composable
private fun LeaderboardList(leaderboard: Leaderboard, signedIn: Boolean, error: String?) {
    val rows = leaderboard.rows
    LazyColumn(
        Modifier.widthIn(max = 550.dp).fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        item {
            Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (signedIn) {
                    Text(
                        "Signed-in players ranked by their total score from daily puzzles.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                rankHint(signedIn, leaderboard.ownRank)?.let { Text(it) }
                if (error != null) ErrorBox(error)
                if (rows.isEmpty()) Text("No one is on the leaderboard yet.")
            }
        }
        if (rows.isNotEmpty()) item { HeaderRow() }
        itemsIndexed(rows) { index, row ->
            if (hasGapBefore(rows, index)) GapRow()
            PlayerRow(row, isOwn = row.rank == leaderboard.ownRank)
        }
    }
}

@Composable
private fun HeaderRow() {
    ProvideTextStyle(MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Rank", Modifier.widthIn(min = RankWidth))
            Text("Player", Modifier.weight(1f))
            Text("Points")
        }
    }
    HorizontalDivider()
}

@Composable
private fun GapRow() {
    Text("…", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    HorizontalDivider()
}

/** A long username wraps instead of pushing out the win streak or the points. */
@Composable
private fun PlayerRow(row: LeaderboardRow, isOwn: Boolean) {
    val colors = MaterialTheme.colorScheme
    val numbers = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
    Surface(
        color = if (isOwn) colors.secondaryContainer else colors.surface,
        contentColor = if (isOwn) colors.onSecondaryContainer else colors.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${row.rank}",
                Modifier.widthIn(min = RankWidth).clearAndSetSemantics {
                    contentDescription = if (isOwn) "Your rank: ${row.rank}" else "Rank ${row.rank}"
                },
                style = numbers,
            )
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(row.username, Modifier.weight(1f, fill = false), fontWeight = FontWeight.SemiBold)
                WinStreak(row.winStreak)
            }
            Text(
                "${row.totalScore}",
                Modifier.clearAndSetSemantics { contentDescription = "${row.totalScore} points" },
                style = numbers,
            )
        }
    }
    HorizontalDivider()
}
