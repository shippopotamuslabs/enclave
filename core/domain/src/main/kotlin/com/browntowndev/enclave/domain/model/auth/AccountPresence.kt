package com.browntowndev.enclave.domain.model.auth

enum class AccountPresence {
    NoAccount,
    SignedIn,
}

enum class AccountPresenceChoice {
    NoAccount,
    SignedIn,
}

/** Settled auth wins; otherwise [choice] decides, and no choice fails closed to local-only. */
fun deriveAccountPresence(
    authenticated: Boolean?,
    choice: AccountPresenceChoice?,
): AccountPresence =
    when (authenticated) {
        true -> AccountPresence.SignedIn
        false -> AccountPresence.NoAccount
        null ->
            if (choice == AccountPresenceChoice.SignedIn) {
                AccountPresence.SignedIn
            } else {
                AccountPresence.NoAccount
            }
    }
