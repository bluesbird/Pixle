package org.bluesbird.pixle.ui

import java.time.Clock
import java.time.Instant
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
import org.bluesbird.pixle.FakePractice
import org.bluesbird.pixle.FakeServer
import org.bluesbird.pixle.api.GameStatus
import org.bluesbird.pixle.api.PracticeKind
import org.bluesbird.pixle.game.FinishedDailyGameStorage
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.PracticeGameStorage
import org.bluesbird.pixle.ui.daily.DailyViewModel
import org.bluesbird.pixle.ui.practice.PracticeViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The Daily and the Practice tab in one app, with one server and one player session. */
@OptIn(ExperimentalCoroutinesApi::class)
class TabsTest {
    private val daily = FakeDailyGame("2026-10-28")
    private val practice = FakePractice()

    private class Tabs(val daily: DailyViewModel, val practice: PracticeViewModel)

    @Before
    fun setMainDispatcher() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @Test
    fun `switching tabs keeps both games`() = runTest {
        val server = startServer()
        val tabs = startApp(server)
        guess(tabs.daily, "Adele")
        startPractice(tabs)
        guess(tabs.practice, "Rihanna")
        guess(tabs.daily, "Tom Hanks")
        guess(tabs.practice, "Albert Einstein")

        for (current in listOf(tabs, startApp(server))) {
            assertEquals(listOf("Adele", "Tom Hanks"), current.daily.game.guesses.map { it.name })
            assertEquals(GameStatus.PLAYING, current.daily.game.status)
            assertEquals(listOf("Rihanna", "Albert Einstein"), current.practice.game.guesses.map { it.name })
            assertEquals(GameStatus.WON, current.practice.game.status)
        }
    }

    @Test
    fun `keeps an unconfirmed guess in each tab while the other one loads`() = runTest {
        val server = startServer()
        val tabs = startApp(server)
        startPractice(tabs)
        loseAnswers(tabs)
        tabs.daily.load()
        advanceUntilIdle()
        tabs.practice.load()
        advanceUntilIdle()

        val restarted = startApp(server)
        for (current in listOf(tabs, restarted)) {
            assertEquals("Adele", current.daily.play.value.pending?.name)
            assertEquals("Rihanna", current.practice.play.value.pending?.name)
        }

        restarted.practice.retry()
        restarted.daily.retry()
        advanceUntilIdle()
        assertEquals(listOf("Adele"), restarted.daily.game.guesses.map { it.name })
        assertEquals(listOf("Rihanna"), restarted.practice.game.guesses.map { it.name })
        assertEquals(1, daily.requestIds.toSet().size)
        assertEquals(1, practice.requestIds.toSet().size)
    }

    @Test
    fun `keeps the daily game's unconfirmed guess when a new practice game starts`() = runTest {
        val server = startServer()
        val tabs = startApp(server)
        startPractice(tabs)
        loseAnswers(tabs)
        startPractice(tabs)

        val restarted = startApp(server)
        assertEquals("Adele", restarted.daily.play.value.pending?.name)
        assertNull(restarted.practice.play.value.pending)
    }

    private fun TestScope.startServer() = FakeServer(this) { request ->
        if (request.url.encodedPath.startsWith("/api/practice/")) practice.answer(this, request)
        else daily.answer(this, request)
    }

    /** Starts the app, or starts it again with what it saved before, and opens both tabs. */
    private fun TestScope.startApp(server: FakeServer): Tabs {
        val api = server.startApp()
        val tabs = Tabs(
            DailyViewModel(
                api,
                PendingGuessStorage(server.sessionStore, "pending_guess"),
                FinishedDailyGameStorage(server.sessionStore),
                Clock.fixed(Instant.parse("2026-10-28T20:00:00Z"), ZoneOffset.UTC),
            ),
            PracticeViewModel(
                api,
                PendingGuessStorage(server.sessionStore, "pending_practice_guess"),
                PracticeGameStorage(server.sessionStore),
            ),
        )
        tabs.daily.loadIfNewDay()
        advanceUntilIdle()
        return tabs
    }

    private fun TestScope.startPractice(tabs: Tabs) {
        tabs.practice.start(PracticeKind.PIXELATED)
        advanceUntilIdle()
    }

    /** Leaves one unconfirmed guess in each tab. */
    private fun TestScope.loseAnswers(tabs: Tabs) {
        daily.losesNextAnswer = true
        guess(tabs.daily, "Adele")
        practice.losesNextAnswer = true
        guess(tabs.practice, "Rihanna")
    }
}
