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
import org.bluesbird.pixle.api.GameStatus
import org.bluesbird.pixle.api.PracticeKind
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.PracticeGameStorage
import org.bluesbird.pixle.game.practiceKind
import org.bluesbird.pixle.ui.error
import org.bluesbird.pixle.ui.game
import org.bluesbird.pixle.ui.guess
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `offers the choice of a kind until a practice game starts`() = runTest {
        val viewModel = startApp(startServer())
        assertTrue(viewModel.isChoosing.value)
        assertNull(viewModel.play.value.game)
        assertNull(viewModel.play.value.error)

        start(viewModel, PracticeKind.MOSAIC)
        assertFalse(viewModel.isChoosing.value)
        assertEquals(0, viewModel.game.guessesUsed)
        assertEquals(practice.catalogue, viewModel.people.value.map { it.name })
    }

    @Test
    fun `wins a pixelated practice game without a score`() = runTest {
        val viewModel = startApp(startServer())
        start(viewModel, PracticeKind.PIXELATED)
        assertEquals(PracticeKind.PIXELATED, viewModel.game.practiceKind)

        viewModel.skip()
        advanceUntilIdle()
        assertEquals(2, viewModel.game.level.level)
        guess(viewModel, "Albert Einstein")
        assertEquals(GameStatus.WON, viewModel.game.status)
        assertEquals("Albert Einstein", viewModel.game.targetName)
        assertNull(viewModel.game.score)
    }

    @Test
    fun `loses a mosaic practice game without a score`() = runTest {
        val viewModel = startApp(startServer())
        start(viewModel, PracticeKind.MOSAIC)
        assertEquals(PracticeKind.MOSAIC, viewModel.game.practiceKind)

        listOf("Adele", "Beyoncé", "Rihanna", "Taylor Swift", "Tom Hanks").forEach { guess(viewModel, it) }
        assertEquals(GameStatus.LOST, viewModel.game.status)
        assertEquals("Albert Einstein", viewModel.game.targetName)
        assertNull(viewModel.game.score)
    }

    @Test
    fun `plays the next game of the same kind`() = runTest {
        val viewModel = startApp(startServer())
        for (kind in PracticeKind.entries) {
            start(viewModel, kind)
            guess(viewModel, "Albert Einstein")
            val finished = viewModel.game

            start(viewModel, finished.practiceKind)
            assertNotEquals(finished.practiceId, viewModel.game.practiceId)
            assertEquals(kind, viewModel.game.practiceKind)
            assertEquals(GameStatus.PLAYING, viewModel.game.status)
        }
    }

    @Test
    fun `switches to the other kind in the middle of a game`() = runTest {
        val viewModel = startApp(startServer())
        start(viewModel, PracticeKind.PIXELATED)
        practice.losesNextAnswer = true
        guess(viewModel, "Adele")

        start(viewModel, PracticeKind.MOSAIC)
        assertEquals(PracticeKind.MOSAIC, viewModel.game.practiceKind)
        assertEquals("", viewModel.query.text.toString())
        assertNull(viewModel.play.value.pending)
    }

    @Test
    fun `restores the running game after a restart`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        start(viewModel, PracticeKind.PIXELATED)
        guess(viewModel, "Adele")

        val restarted = startApp(server)
        assertFalse(restarted.isChoosing.value)
        assertEquals(viewModel.game, restarted.game)
        assertEquals(listOf("Adele"), restarted.game.guesses.map { it.name })
    }

    @Test
    fun `offers the choice again when the game has expired after a restart`() = runTest {
        val server = startServer()
        start(startApp(server), PracticeKind.PIXELATED)
        practice.expire()

        val restarted = startApp(server)
        assertExpired(restarted)
        assertNull(startApp(server).play.value.error)

        start(restarted, PracticeKind.MOSAIC)
        assertNull(restarted.play.value.error)
        assertEquals(PracticeKind.MOSAIC, restarted.game.practiceKind)
    }

    @Test
    fun `offers the choice again when the game has expired before a guess`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        start(viewModel, PracticeKind.PIXELATED)
        practice.expire()
        guess(viewModel, "Adele")

        assertExpired(viewModel)
        assertNull(startApp(server).play.value.error)
    }

    @Test
    fun `drops an unconfirmed guess when its game has expired`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        start(viewModel, PracticeKind.PIXELATED)
        practice.losesNextAnswer = true
        guess(viewModel, "Adele")
        practice.expire()

        viewModel.load()
        advanceUntilIdle()
        assertExpired(viewModel)
        assertNull(viewModel.play.value.pending)
    }

    @Test
    fun `can restore the game after a failed start`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        start(viewModel, PracticeKind.PIXELATED)
        guess(viewModel, "Adele")
        practice.isOffline = true

        val restarted = startApp(server)
        assertTrue(restarted.error.contains("Connection interrupted"))
        assertNull(restarted.play.value.game)
        assertFalse(restarted.isChoosing.value)

        practice.isOffline = false
        restarted.load()
        advanceUntilIdle()
        assertEquals(viewModel.game, restarted.game)
    }

    @Test
    fun `retries a guess with the same request ID after a lost answer`() = runTest {
        val viewModel = startApp(startServer())
        start(viewModel, PracticeKind.PIXELATED)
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
            start(viewModel, PracticeKind.PIXELATED)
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
        start(viewModel, PracticeKind.PIXELATED)
        practice.losesNextAnswer = true
        guess(viewModel, "Adele")
        val running = viewModel.game
        practice.isOffline = true
        start(viewModel, PracticeKind.MOSAIC)

        assertTrue(viewModel.error.contains("Connection interrupted"))
        assertEquals(running, viewModel.game)
        assertEquals("Adele", viewModel.play.value.pending?.name)

        practice.isOffline = false
        val restarted = startApp(server)
        assertEquals(running.practiceId, restarted.game.practiceId)
        assertEquals("Adele", restarted.play.value.pending?.name)
    }

    @Test
    fun `keeps offering the choice when the first game cannot start`() = runTest {
        val viewModel = startApp(startServer())
        practice.isOffline = true
        start(viewModel, PracticeKind.PIXELATED)

        assertTrue(viewModel.error.contains("Connection interrupted"))
        assertTrue(viewModel.isChoosing.value)
    }

    private fun assertExpired(viewModel: PracticeViewModel) {
        assertTrue(viewModel.isChoosing.value)
        assertNull(viewModel.play.value.game)
        assertEquals("This practice game has expired. Start a new one.", viewModel.error)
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

    private fun TestScope.start(viewModel: PracticeViewModel, kind: PracticeKind) {
        viewModel.start(kind)
        advanceUntilIdle()
    }
}
