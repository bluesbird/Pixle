package org.bluesbird.pixle.ui.leaderboard

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.bluesbird.pixle.FakeServer
import org.bluesbird.pixle.api.Leaderboard
import org.bluesbird.pixle.api.LeaderboardRow
import org.bluesbird.pixle.json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LeaderboardViewModelTest {
    private var ranks = listOf(1, 2)
    private var ownRank: Int? = null
    private var isOffline = false

    @Before
    fun setMainDispatcher() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @Test
    fun `shows the leaderboard to an anonymous player and asks them to sign in`() = runTest {
        val leaderboard = load(LeaderboardViewModel(startServer().startApp()))

        assertEquals(LeaderboardRow(1, "Player 1", totalScore = 9900, winStreak = 1), leaderboard.rows.first())
        assertEquals(listOf(1, 2), leaderboard.rows.map { it.rank })
        assertEquals(
            "Sign in to put your daily games on the leaderboard.",
            rankHint(signedIn = false, leaderboard.ownRank),
        )
    }

    @Test
    fun `tells a signed-in player without a rank how to get ranked`() = runTest {
        val leaderboard = load(LeaderboardViewModel(startServer().startApp()))

        assertEquals("Play a daily puzzle to get ranked.", rankHint(signedIn = true, leaderboard.ownRank))
    }

    @Test
    fun `shows a gap before an own row below the top 50`() = runTest {
        ranks = (1..50) + 73
        ownRank = 73
        val leaderboard = load(LeaderboardViewModel(startServer().startApp()))

        assertEquals(73, leaderboard.ownRank)
        assertEquals(listOf(50), gaps(leaderboard))
        assertNull(rankHint(signedIn = true, leaderboard.ownRank))
    }

    @Test
    fun `shows no gap before an own row right after the top 50`() = runTest {
        ranks = (1..51).toList()
        ownRank = 51
        val leaderboard = load(LeaderboardViewModel(startServer().startApp()))

        assertEquals(51, leaderboard.rows.size)
        assertEquals(emptyList<Int>(), gaps(leaderboard))
    }

    @Test
    fun `shows new rows after another load`() = runTest {
        val viewModel = LeaderboardViewModel(startServer().startApp())
        load(viewModel)
        ranks = listOf(1, 2, 3)
        ownRank = 3

        val leaderboard = load(viewModel)
        assertEquals(listOf(1, 2, 3), leaderboard.rows.map { it.rank })
        assertEquals(3, leaderboard.ownRank)
    }

    @Test
    fun `keeps the rows when a refresh fails`() = runTest {
        val viewModel = LeaderboardViewModel(startServer().startApp())
        val before = load(viewModel)
        isOffline = true
        assertEquals(before, load(viewModel))
        assertTrue(viewModel.state.value.error.orEmpty().contains("Connection interrupted"))
        assertFalse(viewModel.state.value.isLoading)

        isOffline = false
        load(viewModel)
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun `can load the leaderboard after a failed start`() = runTest {
        val viewModel = LeaderboardViewModel(startServer().startApp())
        isOffline = true
        viewModel.load()
        advanceUntilIdle()
        assertNull(viewModel.state.value.leaderboard)
        assertTrue(viewModel.state.value.error.orEmpty().contains("Connection interrupted"))

        isOffline = false
        assertEquals(2, load(viewModel).rows.size)
    }

    @Test
    fun `ignores a second load while the first one is on its way`() = runTest {
        val server = startServer()
        val viewModel = LeaderboardViewModel(server.startApp())
        viewModel.load()
        viewModel.load()
        assertTrue(viewModel.state.value.isLoading)
        advanceUntilIdle()

        assertEquals(1, server.requests.size)
        assertFalse(viewModel.state.value.isLoading)
    }

    private fun gaps(leaderboard: Leaderboard) = leaderboard.rows.indices.filter { hasGapBefore(leaderboard.rows, it) }

    private fun TestScope.startServer() = FakeServer(this) {
        if (isOffline) throw IOException("offline")
        val rows = ranks.joinToString(",") {
            val totalScore = 10_000 - it * 100
            """{"rank":$it,"username":"Player $it","played":100,"won":99,"total_score":$totalScore,"win_streak":1}"""
        }
        json("""{"rows":[$rows],"own_rank":$ownRank}""")
    }

    private fun TestScope.load(viewModel: LeaderboardViewModel): Leaderboard {
        viewModel.load()
        advanceUntilIdle()
        return checkNotNull(viewModel.state.value.leaderboard)
    }
}
