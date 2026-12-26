package org.bluesbird.pixle

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {
    @Test
    fun `shows how to play only on the first start`() = runTest {
        val dataStore = InMemoryDataStore()

        assertTrue(Settings(dataStore).markHowToSeen())
        assertFalse(Settings(dataStore).markHowToSeen())
    }
}
