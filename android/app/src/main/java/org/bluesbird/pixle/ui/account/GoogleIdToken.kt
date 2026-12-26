package org.bluesbird.pixle.ui.account

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import org.bluesbird.pixle.BuildConfig
import org.bluesbird.pixle.api.ApiError
import org.bluesbird.pixle.api.errorText

private const val TAG = "GoogleIdToken"

/**
 * Lets the player pick a Google account and returns an ID token with `nonce`, or null if the player cancelled.
 * `context` must be the activity, because Google's dialog opens above it.
 */
@SuppressLint("CredentialManagerMisuse") // Lint wants NoCredentialException caught, a GetCredentialException.
suspend fun googleIdToken(context: Context, nonce: String): String? {
    val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_CLIENT_ID).setNonce(nonce).build()
    try {
        val result = CredentialManager.create(context).getCredential(context, GetCredentialRequest(listOf(option)))
        // Any other type of credential fails to parse.
        return GoogleIdTokenCredential.createFrom(result.credential.data).idToken
    } catch (_: GetCredentialCancellationException) {
        return null
    } catch (error: GetCredentialException) {
        throw signInFailed(error)
    } catch (error: GoogleIdTokenParsingException) {
        throw signInFailed(error)
    }
}

/** Logs only the class, because the message could contain the token. */
private fun signInFailed(error: Exception): ApiError {
    Log.w(TAG, "Google sign-in failed with ${error.javaClass.simpleName}")
    return ApiError(0, errorText(0, "sign_in_failed"), "sign_in_failed")
}
