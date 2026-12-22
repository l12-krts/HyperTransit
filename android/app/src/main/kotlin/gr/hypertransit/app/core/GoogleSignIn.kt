package gr.hypertransit.app.core

import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import gr.hypertransit.app.BuildConfig
import gr.hypertransit.app.R

/**
 * Google's own account sheet (Credential Manager). It returns an ID token whose audience is our
 * *web* client ID; the backend accepts it once GOOGLE_WEB_CLIENT_ID is set there. Google only answers
 * when the project also has an Android client with this package name and signing certificate.
 */
class GoogleSignIn(private val context: Context) {
    /** Already worded for the rider. */
    class Failure(message: String) : Exception(message)

    /** The ID token, or null when the rider closed the sheet. */
    suspend fun idToken(activity: Activity): String? {
        val clientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
        if (clientId.isEmpty()) throw Failure(context.getString(R.string.google_sign_in_isnt_configured))
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build())
            .build()
        val credential = try {
            // The wrapper keeps the library from holding on to a destroyed activity.
            CredentialManager.create(context).getCredential(MutableContextWrapper(activity), request).credential
        } catch (_: GetCredentialCancellationException) {
            return null
        } catch (e: GetCredentialException) {
            throw Failure(context.getString(R.string.google_error, "${e.message ?: ""} [${e.type.substringAfterLast('.')}]"))
        }
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw Failure(context.getString(R.string.google_didnt_return_an_identity))
        }
        return try {
            GoogleIdTokenCredential.createFrom(credential.data).idToken
        } catch (_: GoogleIdTokenParsingException) {
            throw Failure(context.getString(R.string.google_didnt_return_an_identity))
        }
    }

    /** Tells the credential providers that the rider signed out. */
    suspend fun clear() {
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (_: ClearCredentialException) {
            // Nothing to clear, or no provider on this phone.
        }
    }
}
