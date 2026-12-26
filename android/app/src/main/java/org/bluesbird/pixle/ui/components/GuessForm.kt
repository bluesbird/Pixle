package org.bluesbird.pixle.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import org.bluesbird.pixle.api.Person
import org.bluesbird.pixle.game.GameState
import org.bluesbird.pixle.game.matchPeople
import org.bluesbird.pixle.game.normalize

private val ControlShape = RoundedCornerShape(8.dp)
private val SuggestionHeight = 48.dp

/** Below this window height, the keyboard would leave hardly any room for the mosaic. */
private val ShortWindowHeight = 700.dp

/**
 * The guess field. While the player types, a Guess button is inside the field and the suggestions are below it;
 * otherwise Skip and "Make a guess" are. The player types from when the field gets the focus until the keyboard closes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuessForm(
    play: GameState,
    query: TextFieldState,
    people: List<Person>,
    isTyping: Boolean,
    onTypingChange: (Boolean) -> Unit,
    onGuess: () -> Unit,
    onSkip: () -> Unit,
    onRetry: () -> Unit,
) {
    // Takes the focus from the field. If it were only cleared, Android would give it back to the field while the player
    // uses a hardware keyboard.
    val form = remember { FocusRequester() }
    val isImeVisible = WindowInsets.isImeVisible
    val isLocked = play.isBusy || play.pending != null
    val canGuess = !isLocked && normalize(query.text.toString()).isNotEmpty()
    val guess = {
        form.requestFocus()
        onGuess()
    }

    // The keyboard can close without the field losing the focus.
    LaunchedEffect(isImeVisible) {
        if (!isImeVisible) form.requestFocus()
    }
    // Reached only with a hardware keyboard. Otherwise going back closes the keyboard.
    BackHandler(isTyping) { form.requestFocus() }

    Column(Modifier.focusRequester(form).focusTarget(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            state = query,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onTypingChange(it.isFocused) }
                .semantics { contentDescription = "Your guess" },
            enabled = !isLocked,
            placeholder = { Text("Who is it?") },
            trailingIcon = if (!isTyping) null else {
                {
                    Button(
                        onClick = guess,
                        modifier = Modifier.padding(horizontal = 8.dp),
                        enabled = canGuess,
                        shape = ControlShape,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) { Text("Guess") }
                }
            },
            inputTransformation = InputTransformation.maxLengthTrim(200),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Go,
            ),
            onKeyboardAction = { if (canGuess) guess() },
            lineLimits = TextFieldLineLimits.SingleLine,
            shape = ControlShape,
        )
        if (isTyping) {
            // Room is reserved from the first character on, not per match, so that the mosaic above does not change its
            // size with every letter. It stays after a suggestion is tapped: otherwise the Guess button would move under
            // the finger, and a double tap would submit. Half a row shows that there are more.
            val rows = if (LocalWindowInfo.current.containerDpSize.height < ShortWindowHeight) 1.5f else 2.5f
            val height by animateDpAsState(if (query.text.isBlank()) 0.dp else SuggestionHeight * rows, tween(150))
            Box(Modifier.height(height)) { Suggestions(query, people, play) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onSkip,
                    modifier = Modifier.heightIn(min = 48.dp),
                    enabled = !isLocked,
                    shape = ControlShape,
                ) { Text("Skip") }
                val isRetry = play.pending != null && !play.isBusy
                Button(
                    onClick = if (isRetry) onRetry else guess,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    enabled = isRetry || canGuess,
                    shape = ControlShape,
                ) {
                    Text(
                        when {
                            play.pending == null -> "Make a guess"
                            play.isBusy -> "Checking..."
                            play.pending.name == null -> "Retry pending skip"
                            else -> "Retry pending guess"
                        }
                    )
                }
            }
        }
    }
}

/** The people who match the typed name. Tapping one fills the field; it does not submit the guess. */
@Composable
private fun Suggestions(query: TextFieldState, people: List<Person>, play: GameState) {
    var chosen by remember { mutableStateOf("") }
    val typed = query.text.toString()
    if (typed.isBlank() || typed == chosen) return

    val matches = remember(typed, people, play.game) { matchPeople(typed, people, play.game?.guesses.orEmpty()) }
    Surface(
        Modifier.fillMaxWidth(),
        shape = ControlShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        LazyColumn(state = remember(matches) { LazyListState() }) {
            if (matches.isEmpty()) {
                item { SuggestionRow("No matching people. Try another name.") }
            }
            items(matches) { person ->
                SuggestionRow(person.name, Modifier.clickable {
                    chosen = person.name
                    query.setTextAndPlaceCursorAtEnd(person.name)
                })
                if (person != matches.last()) HorizontalDivider()
            }
        }
    }
}

@Composable
private fun SuggestionRow(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().heightIn(min = SuggestionHeight).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text) }
}
