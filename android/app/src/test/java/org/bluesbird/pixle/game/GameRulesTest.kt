package org.bluesbird.pixle.game

import java.time.Instant
import org.bluesbird.pixle.api.Guess
import org.bluesbird.pixle.api.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as in frontend/tests/game.unit.ts. */
class GameRulesTest {
    private val people = listOf(
        Person("adele", "Adele"),
        Person("albert-einstein", "Albert Einstein"),
        Person("beyonce", "Beyoncé"),
        Person("taylor-swift", "Taylor Swift"),
        Person("tom-hanks", "Tom Hanks"),
    )

    private fun names(query: String, guesses: List<Guess> = emptyList()) =
        matchPeople(query, people, guesses).map { it.name }

    @Test
    fun `normalize ignores case, accents and punctuation`() {
        assertEquals("beyonce", normalize("Beyoncé"))
        assertEquals("onealsmith", normalize("  O'Neal-Smith "))
    }

    @Test
    fun `matches the start of any name part`() {
        assertEquals(listOf("Taylor Swift", "Tom Hanks"), names("t"))
        assertEquals(listOf("Tom Hanks"), names("han"))
    }

    @Test
    fun `matches consecutive name parts in order`() {
        assertEquals(listOf("Albert Einstein"), names("albert e"))
        assertEquals(listOf("Albert Einstein"), names("albert einstein"))
        assertEquals(emptyList<String>(), names("albert z"))
        assertEquals(emptyList<String>(), names("einstein albert"))
    }

    @Test
    fun `does not match inside a name part`() {
        assertEquals(emptyList<String>(), names("o"))
        assertEquals(emptyList<String>(), names("ank"))
    }

    @Test
    fun `ignores accents and returns nothing for an empty query`() {
        assertEquals(listOf("Beyoncé"), names("beyonce"))
        assertEquals(emptyList<String>(), names("  "))
    }

    @Test
    fun `leaves out people who were already guessed`() {
        assertEquals(listOf("Taylor Swift"), names("t", listOf(Guess(1, "Tom Hanks", correct = false))))
    }

    @Test
    fun `limits the number of suggestions`() {
        val many = List(10) { Person("p$it", "Sam $it") }
        assertEquals(MAX_SUGGESTIONS, matchPeople("sam", many, emptyList()).size)
    }

    @Test
    fun `hasGuessed compares normalized names`() {
        assertTrue(hasGuessed(listOf(Guess(1, "Beyoncé", correct = false)), "beyonce"))
        assertFalse(hasGuessed(emptyList(), "Adele"))
    }

    @Test
    fun `counts down to the next UTC midnight`() {
        assertEquals("3h 07m 05s", formatCountdown(Instant.parse("2026-10-28T20:52:55Z")))
        assertEquals("24h 00m 00s", formatCountdown(Instant.parse("2026-10-28T00:00:00Z")))
        assertEquals("0h 00m 01s", formatCountdown(Instant.parse("2026-12-31T23:59:59Z")))
    }
}
