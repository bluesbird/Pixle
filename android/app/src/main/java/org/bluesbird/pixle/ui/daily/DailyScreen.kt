package org.bluesbird.pixle.ui.daily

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import kotlinx.coroutines.delay
import org.bluesbird.pixle.api.Game
import org.bluesbird.pixle.game.GameState
import org.bluesbird.pixle.game.formatCountdown
import org.bluesbird.pixle.game.isFinished
import org.bluesbird.pixle.ui.components.Centered
import org.bluesbird.pixle.ui.components.GuessForm
import org.bluesbird.pixle.ui.components.GuessHistory
import org.bluesbird.pixle.ui.components.LevelPicker
import org.bluesbird.pixle.ui.components.LevelProgress
import org.bluesbird.pixle.ui.components.LoadFailure
import org.bluesbird.pixle.ui.components.MosaicCard

/** The Daily tab. While `isTyping`, it needs the whole height above the keyboard. */
@Composable
fun DailyScreen(viewModel: DailyViewModel, isTyping: Boolean, onTypingChange: (Boolean) -> Unit) {
    val play by viewModel.play.collectAsStateWithLifecycle()

    LifecycleStartEffect(viewModel) {
        viewModel.loadIfNewDay()
        onStopOrDispose {}
    }

    val game = play.game
    val error = play.error
    when {
        game != null -> DailyGame(viewModel, play, game, isTyping, onTypingChange)
        error != null -> LoadFailure(error.message, onRetry = viewModel::load)
        else -> Centered { CircularProgressIndicator() }
    }
}

/** One column for both layouts, so that the guess field keeps the focus when the layout changes. */
@Composable
private fun DailyGame(
    viewModel: DailyViewModel,
    play: GameState,
    game: Game,
    isTyping: Boolean,
    onTypingChange: (Boolean) -> Unit,
) {
    val people by viewModel.people.collectAsStateWithLifecycle()
    val dailyRecord by viewModel.dailyRecord.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    // The detail level a player picked after the game; null shows the original portrait.
    var pickedLevel by rememberSaveable(game.date) { mutableStateOf<Int?>(null) }

    LaunchedEffect(isTyping, game.guessesUsed) { scrollState.scrollTo(0) }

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
                GameResult(game)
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
                DailyRecordCard(dailyRecord, onRetry = viewModel::reloadDailyRecord, Modifier.padding(top = 8.dp))
                Countdown()
            }
        }
    }
}

@Composable
private fun Messages(play: GameState, onRefresh: () -> Unit) {
    if (play.error != null) {
        Surface(
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(play.error.message, style = MaterialTheme.typography.bodyMedium)
                if (play.pending == null) {
                    TextButton(onClick = onRefresh) {
                        Text("Refresh progress", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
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

@Composable
private fun GameResult(game: Game) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Meet today's face.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(game.targetName.orEmpty(), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text("${game.score} points / ${game.maxGuesses * 100}")
    }
}

/** Time until the next daily puzzle. Ticks on its own, so that the rest of the screen is not redrawn every second. */
@Composable
private fun Countdown() {
    val lifecycleOwner = LocalLifecycleOwner.current
    var now by remember { mutableStateOf(Instant.now()) }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = Instant.now()
                delay(1000)
            }
        }
    }

    Text(
        "Next in ${formatCountdown(now)}",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
    )
}
