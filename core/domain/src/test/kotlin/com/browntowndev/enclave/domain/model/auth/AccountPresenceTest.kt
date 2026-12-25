package com.browntowndev.enclave.domain.model.auth

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AccountPresenceTest {
    @Test
    fun `authenticated derives signed in`() {
        assertEquals(AccountPresence.SignedIn, deriveAccountPresence(true, AccountPresenceChoice.NoAccount))
        assertEquals(AccountPresence.SignedIn, deriveAccountPresence(true, AccountPresenceChoice.SignedIn))
        assertEquals(AccountPresence.SignedIn, deriveAccountPresence(true, null))
    }

    @Test
    fun `unauthenticated derives no account`() {
        assertEquals(AccountPresence.NoAccount, deriveAccountPresence(false, AccountPresenceChoice.SignedIn))
        assertEquals(AccountPresence.NoAccount, deriveAccountPresence(false, AccountPresenceChoice.NoAccount))
        assertEquals(AccountPresence.NoAccount, deriveAccountPresence(false, null))
    }

    @Test
    fun `loading with no-account choice derives no account`() {
        assertEquals(AccountPresence.NoAccount, deriveAccountPresence(null, AccountPresenceChoice.NoAccount))
    }

    @Test
    fun `loading with signed-in choice derives signed in`() {
        assertEquals(AccountPresence.SignedIn, deriveAccountPresence(null, AccountPresenceChoice.SignedIn))
    }

    @Test
    fun `loading without a choice fails closed to no account`() {
        assertEquals(AccountPresence.NoAccount, deriveAccountPresence(null, null))
    }
}
