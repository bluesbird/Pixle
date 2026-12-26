package org.bluesbird.pixle.ui

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.bluesbird.pixle.ANONYMOUS_SESSION
import org.bluesbird.pixle.FakeServer
import org.bluesbird.pixle.api.Session
import org.bluesbird.pixle.json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionViewModelTest {
    @Before
    fun setMainDispatcher() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @Test
    fun `shows a failed start and can try again`() = runTest {
        var online = false
        val server = FakeServer(this) {
            if (online) json(ANONYMOUS_SESSION) else throw IOException("offline")
        }
        val viewModel = SessionViewModel(server.startApp())
        val failed = viewModel.state.first { it != SessionState.Loading } as SessionState.Failed
        assertTrue(failed.message.contains("Connection interrupted"))

        online = true
        viewModel.start()
        assertEquals(SessionState.Loading, viewModel.state.value)
        assertEquals(
            SessionState.Ready(Session(signedIn = false, username = null)),
            viewModel.state.first { it != SessionState.Loading },
        )
    }
}
