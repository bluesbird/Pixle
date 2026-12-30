package org.bluesbird.pixle.ui.practice

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.bluesbird.pixle.game.PictureStyle
import org.bluesbird.pixle.game.inStyle
import org.bluesbird.pixle.ui.components.Centered
import org.bluesbird.pixle.ui.components.ControlShape
import org.bluesbird.pixle.ui.components.GameView
import org.bluesbird.pixle.ui.components.LoadFailure
import org.bluesbird.pixle.ui.components.PreloadImages

/**
 * The Practice tab. While `isTyping`, it needs the whole height above the keyboard. `style` is null until the saved one
 * is read.
 */
@Composable
fun PracticeScreen(
    viewModel: PracticeViewModel,
    style: PictureStyle?,
    isTyping: Boolean,
    onTypingChange: (Boolean) -> Unit,
) {
    val play by viewModel.play.collectAsStateWithLifecycle()

    val game = play.game
    val error = play.error
    // So that switching the picture style shows the other image without a delay.
    if (game != null) PreloadImages(PictureStyle.entries.map { game.inStyle(it).level.url })
    when {
        game != null && style != null -> GameView(
            viewModel, play, game.inStyle(style), isTyping, onTypingChange,
            resultTitle = "Meet this face.",
            belowTargetName = {
                Button(
                    onClick = viewModel::start,
                    modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
                    enabled = !play.isBusy,
                    shape = ControlShape,
                ) { Text("Play next") }
            },
            belowHistory = {
                Text(
                    "Just for fun. No points here.",
                    Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
        )
        error != null -> LoadFailure(error.message, onRetry = viewModel::load)
        else -> Centered { CircularProgressIndicator() }
    }
}
