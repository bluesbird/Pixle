package org.bluesbird.pixle.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun HowToPlayDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("How to play") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Guess the famous person in the picture. Each wrong guess reveals more detail but costs you points.")
                Text("Tip: Lean back and see the bigger picture", fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = { Button(onClick = onClose) { Text("Got it") } },
    )
}
