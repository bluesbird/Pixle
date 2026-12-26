package org.bluesbird.pixle.ui.daily

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.bluesbird.pixle.FakeDailyGame
import org.bluesbird.pixle.FakeServer
import org.bluesbird.pixle.api.DailyRecord
import org.bluesbird.pixle.api.GameStatus
import org.bluesbird.pixle.game.FinishedDailyGameStorage
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.ui.error
import org.bluesbird.pixle.ui.game
import org.bluesbird.pixle.ui.guess
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DailyViewModelTest {
    private val daily = FakeDailyGame("2026-10-28")
    private val clock = object : Clock() {
        var now: Instant = Instant.parse("2026-10-28T20:00:00Z")
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId) = this
    }

    @Before
    fun setMainDispatcher() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @Test
    fun `wins the game`() = runTest {
        val viewModel = startApp(startServer())
        assertEquals(1, viewModel.game.level.level)
        assertEquals(DailyRecord(0, won = 0, totalScore = 0, winStreak = 0), viewModel.dailyRecord.value.record)

        guess(viewModel, "Adele")
        assertEquals(GameStatus.PLAYING, viewModel.game.status)
        assertEquals(2, viewModel.game.level.level)
        assertNull(viewModel.game.targetName)
        assertEquals("", viewModel.query.text.toString())

        guess(viewModel, " Albert Einstein ")
        assertEquals(GameStatus.WON, viewModel.game.status)
        assertEquals("Albert Einstein", viewModel.game.targetName)
        assertEquals(400, viewModel.game.score)
        assertEquals(DailyRecord(1, won = 1, totalScore = 400, winStreak = 0), viewModel.dailyRecord.value.record)
    }

    @Test
    fun `loses the game after five guesses`() = runTest {
        val viewModel = startApp(startServer())
        listOf("Adele", "Beyoncé", "Rihanna", "Taylor Swift", "Tom Hanks").forEach { guess(viewModel, it) }

        assertEquals(GameStatus.LOST, viewModel.game.status)
        assertEquals("Albert Einstein", viewModel.game.targetName)
        assertEquals(0, viewModel.game.score)
        assertEquals(1, viewModel.dailyRecord.value.record?.played)
    }

    @Test
    fun `skips to the next detail level`() = runTest {
        val viewModel = startApp(startServer())
        viewModel.skip()
        advanceUntilIdle()

        assertEquals(2, viewModel.game.level.level)
        assertNull(viewModel.game.guesses.single().name)
    }

    @Test
    fun `keeps the typed name when a guess is refused`() = runTest {
        val viewModel = startApp(startServer())
        guess(viewModel, "Nobody")
        assertTrue(viewModel.error.contains("Choose a name from the suggestions"))
        assertEquals("Nobody", viewModel.query.text.toString())
        assertNull(viewModel.play.value.pending)

        guess(viewModel, "Adele")
        guess(viewModel, "adele")
        assertTrue(viewModel.error.contains("already guessed this person"))
        assertEquals(1, viewModel.game.guessesUsed)
    }

    @Test
    fun `ignores a second guess while the first one is on its way`() = runTest {
        val viewModel = startApp(startServer())
        viewModel.query.setTextAndPlaceCursorAtEnd("Adele")
        viewModel.guess()
        viewModel.skip()
        advanceUntilIdle()

        assertEquals(listOf("Adele"), viewModel.game.guesses.map { it.name })
    }

    @Test
    fun `retries a guess with the same request ID after a lost answer`() = runTest {
        val viewModel = startApp(startServer())
        daily.losesNextAnswer = true
        guess(viewModel, "Adele")
        assertTrue(viewModel.error.contains("Connection interrupted"))
        assertEquals("Adele", viewModel.play.value.pending?.name)

        viewModel.retry()
        advanceUntilIdle()
        assertNull(viewModel.play.value.pending)
        assertNull(viewModel.play.value.error)
        assertEquals("", viewModel.query.text.toString())
        assertEquals(1, viewModel.game.guessesUsed)
        assertEquals(2, daily.requestIds.size)
        assertEquals(1, daily.requestIds.toSet().size)
    }

    @Test
    fun `offers an unconfirmed guess for retry after a restart`() = runTest {
        val server = startServer()
        daily.losesNextAnswer = true
        guess(startApp(server), "Adele")

        val restarted = startApp(server)
        assertEquals("Adele", restarted.play.value.pending?.name)
        assertEquals("Adele", restarted.query.text.toString())
        assertNotNull(restarted.play.value.notice)

        restarted.retry()
        advanceUntilIdle()
        assertEquals(1, restarted.game.guessesUsed)
        assertEquals(1, daily.requestIds.toSet().size)
        assertNull(startApp(server).play.value.pending)
    }

    @Test
    fun `offers an unconfirmed skip for retry after a restart`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        daily.isOffline = true
        viewModel.skip()
        advanceUntilIdle()
        daily.isOffline = false

        val restarted = startApp(server)
        assertNotNull(restarted.play.value.pending)
        assertEquals(0, restarted.game.guessesUsed)
        restarted.retry()
        advanceUntilIdle()
        assertNull(restarted.game.guesses.single().name)
    }

    @Test
    fun `drops an unconfirmed guess once the game is finished`() = runTest {
        val server = startServer()
        daily.losesNextAnswer = true
        guess(startApp(server), "Albert Einstein")

        val restarted = startApp(server)
        assertEquals(GameStatus.WON, restarted.game.status)
        assertNull(restarted.play.value.pending)
    }

    @Test
    fun `drops an unconfirmed guess of another day`() = runTest {
        val server = startServer()
        daily.losesNextAnswer = true
        guess(startApp(server), "Adele")
        daily.date = "2026-10-29"

        val restarted = startApp(server)
        assertEquals("2026-10-29", restarted.game.date)
        assertNull(restarted.play.value.pending)
        assertEquals("", restarted.query.text.toString())
    }

    @Test
    fun `loads the new daily puzzle when a guess comes after midnight`() = runTest {
        val viewModel = startApp(startServer())
        guess(viewModel, "Adele")
        daily.date = "2026-10-29"
        guess(viewModel, "Rihanna")

        assertEquals("2026-10-29", viewModel.game.date)
        assertEquals(0, viewModel.game.guessesUsed)
        assertEquals("", viewModel.query.text.toString())
        assertEquals("A new daily puzzle has started.", viewModel.play.value.notice)
        assertNull(viewModel.play.value.error)
    }

    @Test
    fun `loads the new daily puzzle on return to the foreground on a new UTC date`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        val requests = server.requests.size
        clock.now = Instant.parse("2026-10-28T23:59:59Z")
        viewModel.loadIfNewDay()
        advanceUntilIdle()
        assertEquals(requests, server.requests.size)

        daily.date = "2026-10-29"
        clock.now = Instant.parse("2026-10-29T00:00:00Z")
        viewModel.query.setTextAndPlaceCursorAtEnd("Ade")
        viewModel.loadIfNewDay()
        advanceUntilIdle()
        assertEquals("2026-10-29", viewModel.game.date)
        assertEquals("", viewModel.query.text.toString())
    }

    @Test
    fun `suggests people who were added since the app started`() = runTest {
        val viewModel = startApp(startServer())
        daily.catalogue += "Zendaya"
        daily.date = "2026-10-29"
        clock.now = Instant.parse("2026-10-29T08:00:00Z")
        viewModel.loadIfNewDay()
        advanceUntilIdle()

        assertEquals(daily.catalogue, viewModel.people.value.map { it.name })
    }

    @Test
    fun `keeps the game when a refresh fails`() = runTest {
        val viewModel = startApp(startServer())
        guess(viewModel, "Adele")
        daily.isOffline = true
        viewModel.load()
        advanceUntilIdle()

        assertTrue(viewModel.error.contains("Connection interrupted"))
        assertEquals(1, viewModel.game.guessesUsed)
    }

    @Test
    fun `can load the game after a failed start`() = runTest {
        val server = startServer()
        daily.isOffline = true
        val viewModel = startApp(server)
        assertNull(viewModel.play.value.game)
        assertTrue(viewModel.error.contains("Connection interrupted"))

        daily.isOffline = false
        viewModel.load()
        advanceUntilIdle()
        assertEquals("2026-10-28", viewModel.game.date)
        assertEquals(6, viewModel.people.value.size)
    }

    @Test
    fun `knows after a win that today's daily game is finished`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        assertFalse(isTodayFinished(server))
        guess(viewModel, "Adele")
        assertFalse(isTodayFinished(server))

        guess(viewModel, "Albert Einstein")
        assertTrue(isTodayFinished(server))
    }

    @Test
    fun `knows after a loss that today's daily game is finished`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        repeat(5) {
            assertFalse(isTodayFinished(server))
            viewModel.skip()
            advanceUntilIdle()
        }

        assertTrue(isTodayFinished(server))
    }

    @Test
    fun `knows after a retry that today's daily game is finished`() = runTest {
        val server = startServer()
        val viewModel = startApp(server)
        daily.losesNextAnswer = true
        guess(viewModel, "Albert Einstein")
        assertFalse(isTodayFinished(server))

        viewModel.retry()
        advanceUntilIdle()
        assertTrue(isTodayFinished(server))
    }

    @Test
    fun `a finished daily game counts only until the UTC date ends`() = runTest {
        val server = startServer()
        guess(startApp(server), "Albert Einstein")

        clock.now = Instant.parse("2026-10-28T23:59:59Z")
        assertTrue(isTodayFinished(server))
        clock.now = Instant.parse("2026-10-29T00:00:00Z")
        assertFalse(isTodayFinished(server))
    }

    @Test
    fun `learns from loading that today's daily game was finished elsewhere`() = runTest {
        guess(startApp(startServer()), "Albert Einstein")

        val server = startServer()
        assertFalse(isTodayFinished(server))
        startApp(server)
        assertTrue(isTodayFinished(server))
    }

    /** What the daily reminder goes by. */
    private suspend fun isTodayFinished(server: FakeServer) =
        FinishedDailyGameStorage(server.sessionStore).isTodayFinished(clock.now)

    private fun TestScope.startServer() = FakeServer(this) { request -> daily.answer(this, request) }

    /** Starts the app, or starts it again with what it saved before, and shows the Daily tab. */
    private fun TestScope.startApp(server: FakeServer): DailyViewModel {
        val pendingGuesses = PendingGuessStorage(server.sessionStore, "pending_guess")
        val finishedDailyGame = FinishedDailyGameStorage(server.sessionStore)
        val viewModel = DailyViewModel(server.startApp(), pendingGuesses, finishedDailyGame, clock)
        viewModel.loadIfNewDay()
        advanceUntilIdle()
        return viewModel
    }
}
