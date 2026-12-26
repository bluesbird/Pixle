package org.bluesbird.pixle.ui.practice

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.bluesbird.pixle.api.PracticeKind
import org.bluesbird.pixle.game.practiceKind
import org.bluesbird.pixle.ui.components.Centered
import org.bluesbird.pixle.ui.components.ControlShape
import org.bluesbird.pixle.ui.components.ErrorBox
import org.bluesbird.pixle.ui.components.GameView
import org.bluesbird.pixle.ui.components.LoadFailure

private val PracticeKind.label
    get() = when (this) {
        PracticeKind.PIXELATED -> "Pixelated"
        PracticeKind.MOSAIC -> "Mosaic"
    }

/** The Practice tab. While `isTyping`, it needs the whole height above the keyboard. */
@Composable
fun PracticeScreen(viewModel: PracticeViewModel, isTyping: Boolean, onTypingChange: (Boolean) -> Unit) {
    val play by viewModel.play.collectAsStateWithLifecycle()
    val isChoosing by viewModel.isChoosing.collectAsStateWithLifecycle()

    val game = play.game
    val error = play.error
    when {
        game != null -> GameView(
            viewModel, play, game, isTyping, onTypingChange,
            resultTitle = "Meet this face.",
            belowTargetName = {
                Button(
                    onClick = { viewModel.start(game.practiceKind) },
                    modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
                    enabled = !play.isBusy,
                    shape = ControlShape,
                ) { Text("Play next") }
            },
            belowHistory = {
                val otherKind = PracticeKind.entries.first { it != game.practiceKind }
                TextButton(
                    onClick = { viewModel.start(otherKind) },
                    enabled = !play.isBusy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) { Text("Switch to ${otherKind.label}") }
            },
        )
        isChoosing && !play.isBusy -> KindChoice(error?.message, onStart = viewModel::start)
        error != null -> LoadFailure(error.message, onRetry = viewModel::load)
        else -> Centered { CircularProgressIndicator() }
    }
}

@Composable
private fun KindChoice(error: String?, onStart: (PracticeKind) -> Unit) {
    Centered {
        if (error != null) ErrorBox(error)
        Text("Practice", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Play as many practice games as you like, without a score.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        PracticeKind.entries.forEach { kind ->
            Button(
                onClick = { onStart(kind) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = ControlShape,
            ) { Text(kind.label) }
        }
    }
}
