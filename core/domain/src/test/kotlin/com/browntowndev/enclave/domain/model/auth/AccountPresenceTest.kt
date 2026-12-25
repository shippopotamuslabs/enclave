package com.browntowndev.enclave.domain.model.auth

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AccountPresenceTest {
    @Test
    fun `authenticated derives signed in for every choice`() {
        assertEquals(AccountPresence.SignedIn, deriveAccountPresence(true, null))
        assertEquals(AccountPresence.SignedIn, deriveAccountPresence(true, AccountPresenceChoice.NoAccount))
        assertEquals(AccountPresence.SignedIn, deriveAccountPresence(true, AccountPresenceChoice.SignedIn))
    }

    @Test
    fun `unauthenticated derives no account for every choice`() {
        assertEquals(AccountPresence.NoAccount, deriveAccountPresence(false, null))
        assertEquals(AccountPresence.NoAccount, deriveAccountPresence(false, AccountPresenceChoice.NoAccount))
        assertEquals(AccountPresence.NoAccount, deriveAccountPresence(false, AccountPresenceChoice.SignedIn))
    }

    @Test
    fun `loading window follows the persisted choice`() {
        assertEquals(AccountPresence.NoAccount, deriveAccountPresence(null, AccountPresenceChoice.NoAccount))
        assertEquals(AccountPresence.SignedIn, deriveAccountPresence(null, AccountPresenceChoice.SignedIn))
        assertEquals(AccountPresence.SignedIn, deriveAccountPresence(null, null))
    }
}
