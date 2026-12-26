package org.bluesbird.pixle.api

import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorMessagesTest {
    @Test
    fun `picks the message by error code`() {
        assertMessage("practice game has expired", errorText(404, "practice_not_found"))
        assertMessage("No puzzle is available", errorText(404, "puzzle_not_found"))
        assertMessage("already guessed this person", errorText(409, "already_guessed"))
        assertMessage("picture for this game is missing", errorText(404, "image_not_found"))
    }

    @Test
    fun `falls back to the status for missing or unknown codes`() {
        assertMessage("session is unavailable", errorText(401))
        assertMessage("Choose a name", errorText(422, "something_new"))
        assertMessage("could not be found", errorText(404))
    }

    @Test
    fun `treats anything else as a temporary outage`() {
        assertMessage("temporarily unavailable", errorText(500))
        assertMessage("temporarily unavailable", errorText(503, "database_unavailable"))
    }

    private fun assertMessage(expected: String, actual: String) =
        assertTrue("\"$actual\" does not contain \"$expected\"", actual.contains(expected))
}
