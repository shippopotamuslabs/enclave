package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CacSessionBannerReducerTest {
    private fun binding(
        sessionId: String = "session-1",
        status: CacSessionStatus,
        pendingStop: Boolean = false,
    ) = CacChatBinding(
        chatId = "chat-1",
        sessionId = sessionId,
        daemonUrl = "https://daemon.example.com/mcp",
        environment = "stratum",
        project = "cac-live-test",
        status = status,
        pendingStop = pendingStop,
    )

    @Test
    fun `running then stopped surfaces the stopped phase`() {
        val (runningBanner, runningState) = deriveCacBanner(binding(status = CacSessionStatus.RUNNING), CacBannerDerivation())
        assertEquals(CacSessionPhaseUi.RUNNING, runningBanner?.phase)
        assertEquals(true, runningState.wasActive)

        val (stoppedBanner, _) = deriveCacBanner(binding(status = CacSessionStatus.STOPPED), runningState)
        assertEquals(CacSessionPhaseUi.STOPPED, stoppedBanner?.phase)
    }

    @Test
    fun `stopped without prior activity shows nothing`() {
        val (banner, _) = deriveCacBanner(binding(status = CacSessionStatus.STOPPED), CacBannerDerivation())
        assertNull(banner)
    }

    @Test
    fun `done sticks as complete through the stopped recording, dismissed stays hidden`() {
        val (doneBanner, doneState) = deriveCacBanner(binding(status = CacSessionStatus.DONE), CacBannerDerivation())
        assertEquals(CacSessionPhaseUi.COMPLETE, doneBanner?.phase)

        val dismissed = doneState.copy(dismissedKey = cacBannerKey("session-1", CacSessionPhaseUi.COMPLETE))
        val (reEmitted, _) = deriveCacBanner(binding(status = CacSessionStatus.DONE), dismissed)
        assertNull(reEmitted)
        val (afterStop, _) = deriveCacBanner(binding(status = CacSessionStatus.STOPPED), dismissed)
        assertNull(afterStop)
    }

    @Test
    fun `pending stop from running derives a stopped banner from the binding`() {
        val (_, runningState) = deriveCacBanner(binding(status = CacSessionStatus.RUNNING), CacBannerDerivation())
        val (banner, next) = deriveCacBanner(binding(status = CacSessionStatus.RUNNING, pendingStop = true), runningState)
        assertEquals(CacSessionPhaseUi.STOPPED, banner?.phase)
        assertEquals(CacSessionPhaseUi.STOPPED, next.stickyTerminal?.phase)
    }

    @Test
    fun `sticky terminal from a previous session never leaks into a new one`() {
        val (_, doneState) = deriveCacBanner(binding(sessionId = "session-1", status = CacSessionStatus.DONE), CacBannerDerivation())
        val (banner, _) = deriveCacBanner(binding(sessionId = "session-2", status = CacSessionStatus.RUNNING), doneState)
        assertEquals(CacSessionPhaseUi.RUNNING, banner?.phase)
    }

    @Test
    fun `null binding resets derivation`() {
        val (_, doneState) = deriveCacBanner(binding(status = CacSessionStatus.DONE), CacBannerDerivation())
        val (banner, next) = deriveCacBanner(null, doneState)
        assertNull(banner)
        assertEquals(CacBannerDerivation(), next)
    }
}
