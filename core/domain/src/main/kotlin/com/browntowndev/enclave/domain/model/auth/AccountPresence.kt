package com.browntowndev.enclave.domain.model.auth

enum class AccountPresence {
    NoAccount,
    SignedIn,
}

enum class AccountPresenceChoice {
    NoAccount,
    SignedIn,
}

/** Settled auth wins; [choice] only breaks the loading/error window ([authenticated] null). */
fun deriveAccountPresence(
    authenticated: Boolean?,
    choice: AccountPresenceChoice?,
): AccountPresence =
    when (authenticated) {
        true -> AccountPresence.SignedIn
        false -> AccountPresence.NoAccount
        null ->
            if (choice == AccountPresenceChoice.NoAccount) {
                AccountPresence.NoAccount
            } else {
                AccountPresence.SignedIn
            }
    }
