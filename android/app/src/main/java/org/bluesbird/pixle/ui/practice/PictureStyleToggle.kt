package org.bluesbird.pixle.ui.practice

import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.bluesbird.pixle.game.PictureStyle
import org.bluesbird.pixle.ui.components.ControlShape

private val PictureStyle.label
    get() = when (this) {
        PictureStyle.PIXELATED -> "Pixelated"
        PictureStyle.MOSAIC -> "Mosaic"
    }

/** Switches the picture style of the practice game. `style` is null until the saved one is read. */
@Composable
fun PictureStyleToggle(style: PictureStyle?, onChange: (PictureStyle) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier) {
        PictureStyle.entries.forEachIndexed { index, choice ->
            SegmentedButton(
                selected = choice == style,
                onClick = { onChange(choice) },
                shape = SegmentedButtonDefaults.itemShape(index, PictureStyle.entries.size, ControlShape),
                icon = {}, // A check mark would make the toggle too wide for the header.
            ) { Text(choice.label, maxLines = 1) }
        }
    }
}
