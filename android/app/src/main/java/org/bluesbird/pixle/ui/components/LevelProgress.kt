package org.bluesbird.pixle.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.bluesbird.pixle.api.Game
import org.bluesbird.pixle.ui.theme.LocalPixleColors

/** One segment per guess. */
@Composable
fun LevelProgress(game: Game, modifier: Modifier = Modifier) {
    Row(
        modifier.semantics { contentDescription = "${game.guessesUsed} of ${game.maxGuesses} guesses used" },
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        repeat(game.maxGuesses) { index ->
            Box(Modifier.weight(1f).height(6.dp).background(segmentColor(game, index), RoundedCornerShape(3.dp)))
        }
    }
}

/** Chooses what the mosaic card shows after the game: a detail level, or the original portrait, which is null. */
@Composable
fun LevelPicker(game: Game, pickedLevel: Int?, onPick: (Int?) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        TextButton(
            onClick = { onPick(null) },
            enabled = pickedLevel != null,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        ) { Text("The big picture") }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            repeat(game.maxGuesses) { index ->
                val level = index + 1
                Segment(
                    segmentColor(game, index),
                    isPicked = level == pickedLevel,
                    Modifier.weight(1f)
                        .selectable(level == pickedLevel, role = Role.Button) { onPick(level) }
                        .semantics { contentDescription = "Show detail level $level" },
                )
            }
        }
    }
}

/** A segment to tap, in an area that is higher than the segment itself. */
@Composable
private fun Segment(color: Color, isPicked: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(6.dp)
    val border = if (isPicked) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface)
    else BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    Box(modifier.height(48.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(18.dp).background(color, shape).border(border, shape))
    }
}

@Composable
private fun segmentColor(game: Game, index: Int): Color {
    val guess = game.guesses.getOrNull(index) ?: return MaterialTheme.colorScheme.outlineVariant
    return if (guess.correct) LocalPixleColors.current.correct else LocalPixleColors.current.usedGuess
}
