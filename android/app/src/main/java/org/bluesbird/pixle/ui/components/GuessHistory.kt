package org.bluesbird.pixle.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.bluesbird.pixle.api.Guess
import org.bluesbird.pixle.ui.theme.LocalPixleColors

@Composable
fun GuessHistory(guesses: List<Guess>) {
    if (guesses.isEmpty()) return
    Column {
        Text(
            "Your guesses",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        guesses.forEach { guess ->
            val color = if (guess.correct) LocalPixleColors.current.correct else MaterialTheme.colorScheme.error
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    guess.number.toString().padStart(2, '0'),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(guess.name ?: "Skipped", Modifier.weight(1f), color, fontWeight = FontWeight.SemiBold)
                if (guess.name != null) {
                    Text(
                        if (guess.correct) "Correct" else "Not quite",
                        color = color,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            HorizontalDivider()
        }
    }
}
