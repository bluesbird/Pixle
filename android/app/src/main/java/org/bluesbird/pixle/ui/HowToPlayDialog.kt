package org.bluesbird.pixle.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import org.bluesbird.pixle.ui.components.absoluteUrl

// The example of frontend/src/components/HowToModal.tsx.
private const val EXAMPLE_PUZZLE_ID = "bbde88819742bd384112a358"
private val EXAMPLE_LEVELS = listOf(1, 3, 5)

@Composable
fun HowToPlayDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("How to play") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Guess the famous person in the picture. Each wrong guess reveals more detail but costs you points.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EXAMPLE_LEVELS.forEach { level -> ExampleLevel(level, Modifier.weight(1f)) }
                }
                Text("Tip: Hold your phone further away to see the bigger picture", fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = { Button(onClick = onClose) { Text("Got it") } },
    )
}

@Composable
private fun ExampleLevel(level: Int, modifier: Modifier) {
    Column(modifier, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        AsyncImage(
            absoluteUrl("/puzzles/$EXAMPLE_PUZZLE_ID/level-0$level.jpg"),
            contentDescription = "Einstein example, detail level $level",
            Modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        )
        // The image's description already says it.
        Text("Detail $level", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium)
    }
}
