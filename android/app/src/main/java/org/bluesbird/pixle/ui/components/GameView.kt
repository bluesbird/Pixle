package org.bluesbird.pixle.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.bluesbird.pixle.api.Game
import org.bluesbird.pixle.game.GameState
import org.bluesbird.pixle.game.isFinished
import org.bluesbird.pixle.game.key
import org.bluesbird.pixle.ui.GameViewModel

/**
 * A game in the Daily or Practice tab. One column for both layouts, so that the guess field keeps the focus when the
 * layout changes.
 */
@Composable
fun GameView(
    viewModel: GameViewModel,
    play: GameState,
    game: Game,
    isTyping: Boolean,
    onTypingChange: (Boolean) -> Unit,
    resultTitle: String,
    belowTargetName: @Composable () -> Unit,
    belowHistory: @Composable () -> Unit,
) {
    val people by viewModel.people.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    // The detail level a player picked after the game; null shows the original portrait.
    var pickedLevel by rememberSaveable(game.key) { mutableStateOf<Int?>(null) }

    LaunchedEffect(isTyping, game.key, game.guessesUsed) { scrollState.scrollTo(0) }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 550.dp)
                .then(if (isTyping) Modifier.fillMaxHeight() else Modifier.verticalScroll(scrollState))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MosaicCard(
                game,
                level = if (game.isFinished) game.levels.find { it.level == pickedLevel } else game.level,
                showCaption = !isTyping,
                modifier = if (isTyping) Modifier.weight(1f, fill = false) else Modifier,
            )
            if (!isTyping) Messages(play, onRefresh = viewModel::load)
            if (game.isFinished) {
                LevelPicker(game, pickedLevel, onPick = { pickedLevel = it })
                GameResult(
                    game, resultTitle, belowTargetName,
                    onShowPortrait = if (pickedLevel == null) null else ({ pickedLevel = null }),
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LevelProgress(game, Modifier.weight(1f).padding(vertical = 4.dp))
                    if (isTyping) Text("${game.level.level} / ${game.maxGuesses}", Modifier.padding(start = 12.dp))
                }
                GuessForm(
                    play, viewModel.query, people, isTyping,
                    onTypingChange = {
                        if (it) viewModel.clearError()
                        onTypingChange(it)
                    },
                    onGuess = viewModel::guess,
                    onSkip = viewModel::skip,
                    onRetry = viewModel::retry,
                )
            }
            if (!isTyping) {
                GuessHistory(game.guesses)
                belowHistory()
            }
        }
    }
}

@Composable
private fun Messages(play: GameState, onRefresh: () -> Unit) {
    if (play.error != null) {
        ErrorBox(play.error.message) {
            if (play.pending == null) {
                TextButton(onClick = onRefresh) {
                    Text("Refresh progress", color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
    }
    if (play.notice != null) {
        Text(
            play.notice,
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** While a detail level is shown, `onShowPortrait` is set, and tapping the target's name returns to the portrait. */
@Composable
private fun GameResult(
    game: Game,
    title: String,
    belowTargetName: @Composable () -> Unit,
    onShowPortrait: (() -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            if (onShowPortrait == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onShowPortrait),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (onShowPortrait == null) Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Text("Show original portrait", textDecoration = TextDecoration.Underline)
            Text(game.targetName.orEmpty(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        }
        belowTargetName()
    }
}
