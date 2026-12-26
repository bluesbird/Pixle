package org.bluesbird.pixle.ui.account

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.bluesbird.pixle.FakePlayers
import org.bluesbird.pixle.FakeServer
import org.bluesbird.pixle.TOKEN
import org.bluesbird.pixle.api.ApiError
import org.bluesbird.pixle.api.PracticeKind
import org.bluesbird.pixle.api.Session
import org.bluesbird.pixle.api.errorText
import org.bluesbird.pixle.cookie
import org.bluesbird.pixle.fakeIdToken
import org.bluesbird.pixle.game.FinishedDailyGameStorage
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.PracticeGameStorage
import org.bluesbird.pixle.ui.SessionState
import org.bluesbird.pixle.ui.SessionViewModel
import org.bluesbird.pixle.ui.daily.DailyViewModel
import org.bluesbird.pixle.ui.game
import org.bluesbird.pixle.ui.guess
import org.bluesbird.pixle.ui.practice.PracticeViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val ADA = "ada@example.com"

/** The SHA-256 of `TOKEN`, the first session cookie. */
private const val TOKEN_HASH = "71dfeaf6f884c676c602e90989e146707c54722b5916aaff54fb727de4466f41"
private val ANONYMOUS = Session(signedIn = false, username = null)
private val SIGNED_IN = Session(signedIn = true, username = "Quiet Otter 42")

@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModelTest {
    private val players = FakePlayers()

    @Before
    fun setMainDispatcher() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @Test
    fun `a first sign-in keeps the games and shows the new username`() = runTest {
        val app = startApp(startServer())
        guess(app.daily, "Adele")
        val requestsBefore = app.server.requests.size
        var nonce: String? = null
        signIn(app) {
            nonce = it
            fakeIdToken(ADA, it)
        }

        assertEquals(TOKEN_HASH, nonce)
        assertEquals(SIGNED_IN, app.session)
        assertEquals(AccountState(AccountDialog.WELCOME), app.account.state.value)
        assertEquals(listOf("Adele"), app.guessedNames)

        val cookies = app.server.requests.drop(requestsBefore).map { it.cookie() }
        assertEquals("pixle_session=$TOKEN", cookies.first())
        assertNotEquals("pixle_session=$TOKEN", cookies.last())
        assertEquals(1, cookies.drop(1).toSet().size)
    }

    @Test
    fun `a later sign-in shows that player's games`() = runTest {
        val app = startApp(startServer())
        guess(app.daily, "Adele")
        signIn(app)
        app.account.closeDialog()
        signOut(app)
        guess(app.daily, "Rihanna")
        assertEquals(listOf("Rihanna"), app.guessedNames)

        signIn(app)
        assertEquals(SIGNED_IN, app.session)
        assertEquals(AccountState(), app.account.state.value)
        assertEquals(listOf("Adele"), app.guessedNames)
    }

    @Test
    fun `a cancelled sign-in changes nothing`() = runTest {
        val app = startApp(startServer())
        leaveUnfinishedGames(app)
        val (daily, practice) = app.daily to app.practice
        val requestsBefore = app.server.requests.size
        signIn(app) { null }

        assertEquals(AccountState(), app.account.state.value)
        assertEquals(requestsBefore, app.server.requests.size)
        assertSame(daily, app.daily)
        assertSame(practice, app.practice)
        for (current in listOf(app, startApp(app.server))) {
            assertEquals("Adele", current.daily.play.value.pending?.name)
            assertEquals("Rihanna", current.practice.play.value.pending?.name)
        }
    }

    @Test
    fun `a sign-in that fails at Google shows the error and keeps the tabs`() = runTest {
        val app = startApp(startServer())
        leaveUnfinishedGames(app)
        val daily = app.daily
        signIn(app) { throw ApiError(0, errorText(0, "sign_in_failed"), "sign_in_failed") }

        assertError("Signing in with Google did not work", app)
        assertSame(daily, app.daily)
        assertEquals("Adele", app.daily.play.value.pending?.name)
    }

    @Test
    fun `a sign-in that the server refuses shows the error`() = runTest {
        val app = startApp(startServer())
        guess(app.daily, "Adele")
        players.refusal = 503 to "sign_in_unavailable"
        signIn(app)

        assertError("Signing in is unavailable", app)
        assertEquals(ANONYMOUS, app.session)
        assertEquals(listOf("Adele"), app.guessedNames)
    }

    @Test
    fun `a sign-in whose answer is lost can be tried again`() = runTest {
        val app = startApp(startServer())
        guess(app.daily, "Adele")
        players.losesAnswers = true
        signIn(app)
        players.losesAnswers = false
        assertError("Connection interrupted", app)
        assertEquals(ANONYMOUS, app.session)
        assertEquals(emptyList<String>(), app.guessedNames)

        signIn(app)
        assertEquals(SIGNED_IN, app.session)
        assertNull(app.account.state.value.error)
        assertEquals(listOf("Adele"), app.guessedNames)
    }

    @Test
    fun `signing out leaves nothing of the signed-in player's games`() = runTest {
        val app = startApp(startServer())
        signIn(app)
        leaveUnfinishedGames(app)
        val guessesBefore = app.server.sentGuesses
        app.account.signOut()
        advanceUntilIdle()
        assertEquals(ANONYMOUS, app.session)
        assertNull(app.account.state.value.error)
        assertEquals(listOf("pixle_session"), app.server.sessionStore.data.value.asMap().keys.map { it.name })

        openTabs(app)
        for (current in listOf(app, startApp(app.server))) {
            assertEquals(emptyList<String>(), current.guessedNames)
            assertNull(current.daily.play.value.pending)
            assertTrue(current.practice.isChoosing.value)
            assertNull(current.practice.play.value.error)
        }
        assertEquals(guessesBefore, app.server.sentGuesses)
    }

    @Test
    fun `a guess on its way during a sign-out does not count for the anonymous player`() = runTest {
        val app = startApp(startServer())
        signIn(app)
        guessSlowly(app)
        signOut(app)

        assertEquals(ANONYMOUS, app.session)
        assertEquals(emptyList<String>(), app.guessedNames)
        assertNull(app.daily.play.value.pending)
        assertEquals(1, app.server.sentGuesses)
    }

    @Test
    fun `a guess on its way when the app closes is offered for retry`() = runTest {
        val app = startApp(startServer())
        guessSlowly(app)
        app.activity.viewModelStore.clear()
        advanceUntilIdle()

        val restarted = startApp(app.server)
        assertEquals("Adele", restarted.daily.play.value.pending?.name)
        assertEquals(emptyList<String>(), restarted.guessedNames)
    }

    @Test
    fun `a refused sign-out shows the error and stays signed in`() = runTest {
        val app = startApp(startServer())
        guess(app.daily, "Adele")
        signIn(app)
        players.refusal = 503 to "database_unavailable"
        signOut(app)

        assertError("temporarily unavailable", app)
        assertEquals(SIGNED_IN, app.session)
        assertEquals(listOf("Adele"), app.guessedNames)
    }

    @Test
    fun `a sign-out without a connection can be tried again`() = runTest {
        val app = startApp(startServer())
        signIn(app)
        players.isOffline = true
        signOut(app)
        val failed = app.sessionViewModel.state.value as SessionState.Failed
        assertTrue(failed.message.contains("Connection interrupted"))

        players.isOffline = false
        app.sessionViewModel.start()
        advanceUntilIdle()
        assertEquals(SIGNED_IN, app.session)
        assertNull(app.account.state.value.error)

        signOut(app)
        assertEquals(ANONYMOUS, app.session)
    }

    @Test
    fun `runs one action at a time`() = runTest {
        val app = startApp(startServer())
        var timesAsked = 0
        repeat(2) {
            app.account.signIn {
                timesAsked++
                delay(1_000)
                null
            }
        }
        runCurrent()
        assertTrue(app.account.state.value.isBusy)
        advanceUntilIdle()

        assertEquals(1, timesAsked)
        assertFalse(app.account.state.value.isBusy)
    }

    @Test
    fun `deleting the account goes back to the anonymous player`() = runTest {
        val app = startApp(startServer())
        guess(app.daily, "Adele")
        signIn(app)
        deleteAccount(app)
        assertEquals(ANONYMOUS, app.session)
        assertEquals(AccountState(), app.account.state.value)
        assertEquals(emptyList<String>(), app.guessedNames)

        signIn(app)
        assertEquals(AccountDialog.WELCOME, app.account.state.value.dialog)
    }

    @Test
    fun `a deletion whose answer is lost is no error`() = runTest {
        val app = startApp(startServer())
        signIn(app)
        players.losesAnswers = true
        deleteAccount(app)

        assertEquals(ANONYMOUS, app.session)
        assertEquals(AccountState(), app.account.state.value)
    }

    @Test
    fun `a new username keeps the tabs`() = runTest {
        val app = startApp(startServer())
        signIn(app)
        val daily = app.daily
        app.account.openDialog(AccountDialog.RENAME)
        app.account.changeUsername("Ada")
        advanceUntilIdle()

        assertEquals(Session(signedIn = true, username = "Ada"), app.session)
        assertEquals(AccountState(), app.account.state.value)
        assertSame(daily, app.daily)
    }

    @Test
    fun `the daily reminder goes by the daily game of whoever plays`() = runTest {
        val app = startApp(startServer())
        guess(app.daily, "Albert Einstein")
        signIn(app)
        assertTrue(app.isTodayFinished())

        signOut(app)
        openTabs(app)
        assertFalse(app.isTodayFinished())

        signIn(app)
        assertTrue(app.isTodayFinished())
    }

    @Test
    fun `a refused username keeps the dialog open and says why`() = runTest {
        val app = startApp(startServer())
        signIn(app)
        app.account.openDialog(AccountDialog.RENAME)
        app.account.changeUsername("A")
        advanceUntilIdle()

        assertError("Use 3 to 20 letters or digits", app)
        assertEquals(AccountDialog.RENAME, app.account.state.value.dialog)
        assertEquals(SIGNED_IN, app.session)

        app.account.closeDialog()
        assertEquals(AccountState(), app.account.state.value)
    }

    /** The session, the Account tab and the tabs of whoever plays, put together as in `MainActivity`. */
    private class App(val server: FakeServer) {
        private val api = server.startApp()
        private val pendingDailyGuess = PendingGuessStorage(server.sessionStore, "pending_guess")
        private val pendingPracticeGuess = PendingGuessStorage(server.sessionStore, "pending_practice_guess")
        private val practiceGame = PracticeGameStorage(server.sessionStore)
        private val finishedDailyGame = FinishedDailyGameStorage(server.sessionStore)
        private val clock = Clock.fixed(Instant.parse("2026-10-28T20:00:00Z"), ZoneOffset.UTC)

        val activity = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        val sessionViewModel = viewModel(activity) {
            SessionViewModel(api, pendingDailyGuess, pendingPracticeGuess, practiceGame)
        }
        val account = viewModel(activity) { AccountViewModel(api, sessionViewModel) }

        private val ready get() = sessionViewModel.state.value as SessionState.Ready
        val session get() = ready.session
        val daily get() = viewModel(ready.tabs) { DailyViewModel(api, pendingDailyGuess, finishedDailyGame, clock) }
        val practice get() = viewModel(ready.tabs) { PracticeViewModel(api, pendingPracticeGuess, practiceGame) }
        val guessedNames get() = daily.game.guesses.map { it.name }

        suspend fun isTodayFinished() = finishedDailyGame.isTodayFinished(clock.instant())

        private inline fun <reified T : ViewModel> viewModel(owner: ViewModelStoreOwner, noinline create: () -> T) =
            ViewModelProvider.create(owner, viewModelFactory { initializer { create() } })[T::class]
    }

    private val FakeServer.sentGuesses get() = requests.count { it.url.encodedPath.endsWith("/guesses") }

    private fun TestScope.startServer() = FakeServer(this) { request -> players.answer(this, request) }

    /** Starts the app, or starts it again with what it saved before, and opens the Daily and Practice tabs. */
    private fun TestScope.startApp(server: FakeServer): App {
        val app = App(server)
        advanceUntilIdle()
        openTabs(app)
        return app
    }

    private fun TestScope.openTabs(app: App) {
        if (app.sessionViewModel.state.value !is SessionState.Ready) return
        app.daily.loadIfNewDay()
        app.practice
        advanceUntilIdle()
    }

    /** Signs in and opens the tabs again. `getIdToken` stands in for Google. */
    private fun TestScope.signIn(app: App, getIdToken: suspend (String) -> String? = { fakeIdToken(ADA, it) }) {
        app.account.signIn(getIdToken)
        advanceUntilIdle()
        openTabs(app)
    }

    private fun TestScope.signOut(app: App) {
        app.account.signOut()
        advanceUntilIdle()
        openTabs(app)
    }

    private fun TestScope.deleteAccount(app: App) {
        app.account.openDialog(AccountDialog.DELETE)
        app.account.deleteAccount()
        advanceUntilIdle()
        openTabs(app)
    }

    /** Sends a guess that has not reached the server yet. */
    private fun TestScope.guessSlowly(app: App) {
        players.guessDelayMs = 1_000
        app.daily.query.setTextAndPlaceCursorAtEnd("Adele")
        app.daily.guess()
        runCurrent()
        assertEquals(1, app.server.sentGuesses)
    }

    /** Leaves a running practice game, and one unconfirmed guess in each tab. */
    private fun TestScope.leaveUnfinishedGames(app: App) {
        app.practice.start(PracticeKind.PIXELATED)
        advanceUntilIdle()
        players.losesAnswers = true
        guess(app.daily, "Adele")
        guess(app.practice, "Rihanna")
        players.losesAnswers = false
        assertEquals("Adele", app.daily.play.value.pending?.name)
        assertEquals("Rihanna", app.practice.play.value.pending?.name)
    }

    private fun assertError(expected: String, app: App) {
        val error = app.account.state.value.error.orEmpty()
        assertTrue("\"$error\" does not contain \"$expected\"", error.contains(expected))
    }
}
