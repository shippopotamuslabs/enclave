package com.browntowndev.enclave.application.port.auth

import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.auth.deriveAccountPresence
import kotlinx.coroutines.flow.StateFlow

data class UserProfile(
    val uid: String,
    val displayName: String?,
    val email: String?,
    val photoUrl: String?,
)

sealed interface AuthState {
    data object Unauthenticated : AuthState

    data class Authenticated(
        val user: UserProfile,
    ) : AuthState

    data class Error(
        val message: String,
    ) : AuthState

    data object Loading : AuthState
}

val AccountPresence.isNoAccount: Boolean
    get() = this == AccountPresence.NoAccount

fun AuthState.toAccountPresence(choice: AccountPresenceChoice?): AccountPresence =
    deriveAccountPresence(
        authenticated =
            when (this) {
                is AuthState.Authenticated -> true
                AuthState.Unauthenticated -> false
                else -> null
            },
        choice = choice,
    )

interface AuthManagerPort {
    val authState: StateFlow<AuthState>

    suspend fun signInWithGoogle(): Result<UserProfile>

    suspend fun signOut(): Result<Unit>
}
