package org.bluesbird.pixle.api

const val CONNECTION_LOST = "Connection interrupted. Your progress is safe. Please try again."
const val UNEXPECTED_DATA = "The game service returned unexpected data. Please try again."
private const val UNAVAILABLE = "The game service is temporarily unavailable. Please try again."

/** Messages for the codes in API error responses; see backend/app/errors.py. */
private val MESSAGES_BY_CODE = mapOf(
    "session_required" to "Your session is unavailable. Close Pixle and open it again.",
    "invalid_request" to "Choose a name from the suggestions and try again.",
    "unknown_person" to "Choose a name from the suggestions and try again.",
    "puzzle_not_found" to "No puzzle is available for today yet. Please check back soon.",
    "not_todays_puzzle" to "A new daily puzzle has started. Refresh your progress to play it.",
    "practice_not_found" to "This practice game has expired. Start a new one.",
    "practice_unavailable" to "Practice is unavailable right now. Please try again later.",
    "game_finished" to "This game is already finished. Refresh your progress to see the result.",
    "already_guessed" to "You have already guessed this person. Try another name.",
    "request_id_reused" to "This guess conflicts with your saved game. Refresh your progress before continuing.",
    "image_not_found" to "A picture for this game is missing. Please try again later.",
    "database_unavailable" to UNAVAILABLE,
    "sign_in_failed" to "Signing in with Google did not work. Please try again.",
    "sign_in_unavailable" to "Signing in is unavailable right now. You can keep playing without signing in.",
    "sign_in_required" to "Sign in first, then try again.",
    "username_invalid" to "Use 3 to 20 letters or digits, with single spaces between words.",
    "username_not_allowed" to "This username is not allowed. Please choose another one.",
    "username_taken" to "Another player already has this username. Try a different one.",
    "app_outdated" to "This version of Pixle is too old. Please update the app.",
)

/** Fallbacks for responses without a known code, such as from a proxy. */
private val MESSAGES_BY_STATUS = mapOf(
    401 to MESSAGES_BY_CODE["session_required"],
    404 to "The requested game could not be found. Refresh your progress.",
    409 to MESSAGES_BY_CODE["request_id_reused"],
    422 to MESSAGES_BY_CODE["invalid_request"],
)

fun errorText(status: Int, code: String? = null): String =
    MESSAGES_BY_CODE[code] ?: MESSAGES_BY_STATUS[status] ?: UNAVAILABLE
