package org.bluesbird.pixle.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// What the API answers; see backend/app/schemas.py.

@Serializable
data class Session(
    @SerialName("signed_in") val signedIn: Boolean,
    /** The signed-in player's username; null while not signed in. */
    val username: String?,
)

@Serializable
data class Person(val id: String, val name: String)

@Serializable
data class ErrorResponse(val code: String? = null)
