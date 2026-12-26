package org.bluesbird.pixle.ui.daily

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import kotlinx.coroutines.delay
import org.bluesbird.pixle.game.formatCountdown
import org.bluesbird.pixle.ui.components.Centered
import org.bluesbird.pixle.ui.components.GameView
import org.bluesbird.pixle.ui.components.LoadFailure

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
        game != null -> GameView(
            viewModel, play, game, isTyping, onTypingChange,
            resultTitle = "Meet today's face.",
            belowTargetName = { Text("${game.score} points / ${game.maxGuesses * 100}") },
            belowHistory = {
                val dailyRecord by viewModel.dailyRecord.collectAsStateWithLifecycle()
                DailyRecordCard(dailyRecord, onRetry = viewModel::reloadDailyRecord, Modifier.padding(top = 8.dp))
                Countdown()
            },
        )
        error != null -> LoadFailure(error.message, onRetry = viewModel::load)
        else -> Centered { CircularProgressIndicator() }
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
