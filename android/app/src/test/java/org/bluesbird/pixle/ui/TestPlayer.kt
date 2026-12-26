package org.bluesbird.pixle.ui

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle

// What a player sees and does in both the Daily and the Practice tab.

val GameViewModel.game get() = checkNotNull(play.value.game)
val GameViewModel.error get() = checkNotNull(play.value.error).message

@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.guess(viewModel: GameViewModel, name: String) {
    viewModel.query.setTextAndPlaceCursorAtEnd(name)
    viewModel.guess()
    advanceUntilIdle()
}
