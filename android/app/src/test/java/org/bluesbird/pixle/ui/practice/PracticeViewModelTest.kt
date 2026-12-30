package org.bluesbird.pixle.ui.practice

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.bluesbird.pixle.FakePractice
import org.bluesbird.pixle.FakeServer
import org.bluesbird.pixle.PUZZLE_PATH
import org.bluesbird.pixle.api.Game
import org.bluesbird.pixle.api.GameStatus
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.PictureStyle
import org.bluesbird.pixle.game.PracticeGameStorage
import org.bluesbird.pixle.game.inStyle
import org.bluesbird.pixle.ui.error
import org.bluesbird.pixle.ui.game
import org.bluesbird.pixle.ui.guess
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PracticeViewModelTest {
    private val practice = FakePractice()

    @Before
    fun setMainDispatcher() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @Test
    fun `opens straight into a practice game`() = runTest {
        val viewModel = startApp(startServer())
        assertEquals(0, viewModel.game.guessesUsed)
        assertNull(viewModel.play.value.error)
        assertNull(viewModel.play.value.notice)
        assertEquals(practice.catalogue, viewModel.people.value.map { it.name })
    }

    @Test
    fun `shows the same game in both picture styles`() = runTest {
        val viewModel = startApp(startServer())
        guess(viewModel, "Adele")
        val pixelated = viewModel.game.inStyle(PictureStyle.PIXELATED)
        val mosaic = viewModel.game.inStyle(PictureStyle.MOSAIC)

        assertEquals("/api/practice/${viewModel.game.practiceId}/level-02.jpg", pixelated.level.url)
        assertEquals("$PUZZLE_PATH/level-02.jpg", mosaic.level.url)
        for (game in listOf(pixelated, mosaic)) {
            assertEquals(viewModel.game.practiceId, game.practiceId)
            assertEquals(listOf("Adele"), game.guesses.map { it.name })
            assertEquals(listOf(1, 2, 3, 4, 5), game.levels.map { it.level })
            assertEquals(game.level, game.levels[1])
        }
    }

    @Test
    fun `wins a practice game without a score`() = runTest {
        val viewModel = startApp(startServer())
        viewModel.skip()
        advanceUntilIdle()
        assertEquals(2, viewModel.game.level.level)
        guess(viewModel, "Albert Einstein")
        assertEquals(GameStatus.WON, viewModel.game.status)
        assertEquals("Albert Einstein", viewModel.game.targetName)
        assertNull(viewModel.game.score)
    }

    @Test
    fun `loses a practice game without a score`() = runTest {
        val viewModel = startApp(startServer())
        listOf("Adele", "Beyoncé", "Rihanna", "Taylor Swift", "Tom Hanks").forEach { guess(viewModel, it) }
        assertEquals(GameStatus.LOST, viewModel.game.status)
        assertEquals("Albert Einstein", viewModel.game.targetName)
        assertNull(viewModel.game.score)
    }

    @Test
    fun `plays the next game after a finished one`() = runTest {
        val viewModel = startApp(startServer())
        guess(viewModel, "Albert Einstein")
        val finished = viewModel.game

        start(viewModel)
        assertNotEquals(finished.practiceId, viewModel.game.practiceId)
        assertEquals(GameStatus.PLAYING, viewModel.game.status)
        assertEquals("", viewModel.query.text.toString())
    }

    @Test
    fun `restores the running game after a restart`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        guess(viewModel, "Adele")

        val restarted = startApp(server)
        assertEquals(viewModel.game, restarted.game)
        assertEquals(listOf("Adele"), restarted.game.guesses.map { it.name })
    }

    @Test
    fun `starts a new game without a notice when the saved one has expired after a restart`() = runTest {
        val server = startServer()
        val expired = startApp(server).game
        practice.expire()

        val restarted = startApp(server)
        assertReplaced(expired, restarted)
        assertNull(restarted.play.value.notice)
        assertEquals(restarted.game, startApp(server).game)
    }

    @Test
    fun `starts a new game with a notice when the game expires during play`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        val expired = viewModel.game
        practice.expire()
        guess(viewModel, "Adele")

        assertReplaced(expired, viewModel)
        assertEquals("Your practice game expired. Here is a new one.", viewModel.play.value.notice)
        assertEquals("", viewModel.query.text.toString())
        assertEquals(viewModel.game, startApp(server).game)
    }

    @Test
    fun `drops an unconfirmed guess when its game has expired`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        val expired = viewModel.game
        practice.losesNextAnswer = true
        guess(viewModel, "Adele")
        practice.expire()

        viewModel.load()
        advanceUntilIdle()
        assertReplaced(expired, viewModel)
        assertNull(viewModel.play.value.pending)
        assertNull(startApp(server).play.value.pending)
    }

    @Test
    fun `can restore the game after a failed start`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        guess(viewModel, "Adele")
        practice.isOffline = true

        val restarted = startApp(server)
        assertTrue(restarted.error.contains("Connection interrupted"))
        assertNull(restarted.play.value.game)

        practice.isOffline = false
        restarted.load()
        advanceUntilIdle()
        assertEquals(viewModel.game, restarted.game)
    }

    @Test
    fun `retries a guess with the same request ID after a lost answer`() = runTest {
        val viewModel = startApp(startServer())
        practice.losesNextAnswer = true
        guess(viewModel, "Adele")
        assertTrue(viewModel.error.contains("Connection interrupted"))
        assertEquals("Adele", viewModel.play.value.pending?.name)

        viewModel.retry()
        advanceUntilIdle()
        assertNull(viewModel.play.value.pending)
        assertGuessedOnce(viewModel)
    }

    @Test
    fun `offers an unconfirmed guess for retry after a restart, also on the next UTC date`() = runTest {
        for (date in listOf("2026-10-28", "2026-10-29")) {
            val server = startServer()
            practice.date = "2026-10-28"
            practice.requestIds.clear()
            val viewModel = startApp(server)
            practice.losesNextAnswer = true
            guess(viewModel, "Adele")
            practice.date = date

            val restarted = startApp(server)
            assertEquals("Adele", restarted.play.value.pending?.name)
            assertEquals("Adele", restarted.query.text.toString())
            assertNotNull(restarted.play.value.notice)

            restarted.retry()
            advanceUntilIdle()
            assertGuessedOnce(restarted)
            assertNull(startApp(server).play.value.pending)
        }
    }

    @Test
    fun `keeps the running game when a new one cannot start`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        practice.losesNextAnswer = true
        guess(viewModel, "Adele")
        val running = viewModel.game
        practice.isOffline = true
        start(viewModel)

        assertTrue(viewModel.error.contains("Connection interrupted"))
        assertEquals(running, viewModel.game)
        assertEquals("Adele", viewModel.play.value.pending?.name)

        practice.isOffline = false
        val restarted = startApp(server)
        assertEquals(running.practiceId, restarted.game.practiceId)
        assertEquals("Adele", restarted.play.value.pending?.name)
    }

    @Test
    fun `can start the first game after a failed start`() = runTest {
        practice.isOffline = true
        val viewModel = startApp(startServer())
        assertTrue(viewModel.error.contains("Connection interrupted"))
        assertNull(viewModel.play.value.game)

        practice.isOffline = false
        viewModel.load()
        advanceUntilIdle()
        assertNull(viewModel.play.value.error)
        assertEquals(0, viewModel.game.guessesUsed)
    }

    /** `viewModel` shows a new game instead of `expired`. */
    private fun assertReplaced(expired: Game, viewModel: PracticeViewModel) {
        assertNotEquals(expired.practiceId, viewModel.game.practiceId)
        assertEquals(0, viewModel.game.guessesUsed)
        assertNull(viewModel.play.value.error)
    }

    private fun assertGuessedOnce(viewModel: PracticeViewModel) {
        assertEquals(listOf("Adele"), viewModel.game.guesses.map { it.name })
        assertEquals(2, practice.requestIds.size)
        assertEquals(1, practice.requestIds.toSet().size)
    }

    private fun TestScope.startServer() = FakeServer(this) { request -> practice.answer(this, request) }

    /** Starts the app, or starts it again with what it saved before, and shows the Practice tab. */
    private fun TestScope.startApp(server: FakeServer): PracticeViewModel {
        val viewModel = PracticeViewModel(
            server.startApp(),
            PendingGuessStorage(server.sessionStore, "pending_practice_guess"),
            PracticeGameStorage(server.sessionStore),
        )
        advanceUntilIdle()
        return viewModel
    }

    private fun TestScope.start(viewModel: PracticeViewModel) {
        viewModel.start()
        advanceUntilIdle()
    }
}
