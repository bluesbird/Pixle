package org.bluesbird.pixle.game

import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import org.bluesbird.pixle.api.Game
import org.bluesbird.pixle.api.GameStatus
import org.bluesbird.pixle.api.Guess
import org.bluesbird.pixle.api.Person

// The same rules as in frontend/src/game.ts.

const val MAX_SUGGESTIONS = 7
private val NOT_IN_NAMES = Regex("[^\\p{L}\\p{N}]+")

val Game.isFinished get() = status != GameStatus.PLAYING

/** Identifies one game: the daily game of a date, or one practice game. */
val Game.key get() = practiceId ?: date

/** How a practice game shows its target. */
enum class PictureStyle { PIXELATED, MOSAIC }

/** The same practice game with its levels in `style`. The server sends it with mosaic levels. */
fun Game.inStyle(style: PictureStyle): Game {
    if (style == PictureStyle.MOSAIC || pixelatedLevels == null) return this
    return copy(level = pixelatedLevels.first { it.level == level.level }, levels = pixelatedLevels)
}

/** Drops case, accents, punctuation and spacing. */
fun normalize(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKD).lowercase().replace(NOT_IN_NAMES, "")

fun hasGuessed(guesses: List<Guess>, name: String): Boolean =
    guesses.any { it.name != null && normalize(it.name) == normalize(name) }

/**
 * Suggests people whose name parts start with the typed parts, in order.
 * "albert e" matches "Albert Einstein", "han" matches "Tom Hanks", "ank" matches nobody.
 */
fun matchPeople(query: String, people: List<Person>, guesses: List<Guess>): List<Person> {
    val queryParts = nameParts(query)
    if (queryParts.isEmpty()) return emptyList()
    return people.asSequence().filter { person ->
        val parts = nameParts(person.name)
        val nameMatches = parts.indices.any { start ->
            queryParts.withIndex().all { (index, part) -> parts.getOrNull(start + index)?.startsWith(part) == true }
        }
        nameMatches && !hasGuessed(guesses, person.name)
    }.take(MAX_SUGGESTIONS).toList()
}

private fun nameParts(name: String) = name.split(NOT_IN_NAMES).map(::normalize).filter { it.isNotEmpty() }

/** Time left until the next daily puzzle at UTC midnight, e.g. "3h 07m 05s". */
fun formatCountdown(now: Instant): String {
    val nextUtcMidnight = now.atZone(ZoneOffset.UTC).toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC)
    val remaining = Duration.between(now, nextUtcMidnight.toInstant()).seconds
    return String.format(Locale.ROOT, "%dh %02dm %02ds", remaining / 3600, remaining % 3600 / 60, remaining % 60)
}
