package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await

/**
 * Supplies the signed-in user's Firebase ID token for authenticated requests.
 * Returns null when nobody is signed in; callers must not invent a token.
 */
fun interface FirebaseIdTokenProvider {
    suspend fun idToken(): String?

    /** Force-refreshed token for the 401 retry path (ENC-1312); defaults to the cached read. */
    suspend fun freshIdToken(): String? = idToken()
}

class FirebaseAuthIdTokenProvider(
    private val firebaseAuth: FirebaseAuth,
) : FirebaseIdTokenProvider {
    override suspend fun idToken(): String? {
        val user = firebaseAuth.currentUser ?: return null
        return user.getIdToken(false).await().token
    }

    override suspend fun freshIdToken(): String? {
        val user = firebaseAuth.currentUser ?: return null
        return user.getIdToken(true).await().token
    }
}
