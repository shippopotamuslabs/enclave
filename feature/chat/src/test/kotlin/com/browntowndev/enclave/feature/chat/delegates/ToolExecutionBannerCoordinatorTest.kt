package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.feature.chat.ToolCallBannerKind
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * The narrowed banner coordinator is the LiveVoice overlay feed only
 * (ENC-1197): it derives banner data from ToolVisuals and holds no chat
 * event feed, artifact attach, or web-search parsing duty.
 */
class ToolExecutionBannerCoordinatorTest {
    private val coordinator = ToolExecutionBannerCoordinator()

    @Test
    fun showStarted_derivesBannerFromToolVisuals() =
        runTest {
            coordinator.showStarted(ToolDefinition.WEB_SEARCH.name)
            val banner = coordinator.activeToolCallBanner.value
            assertEquals(ToolCallBannerKind.SEARCH, banner?.kind)
            assertEquals("Web search", banner?.label)
        }

    @Test
    fun showStarted_unknownToolFallsBackToGeneric() =
        runTest {
            coordinator.showStarted("not_a_real_tool")
            val banner = coordinator.activeToolCallBanner.value
            assertEquals(ToolCallBannerKind.GENERIC, banner?.kind)
            assertEquals("Not A Real Tool", banner?.label)
        }

    @Test
    fun showExtracting_showsReadingUrlAndClearRemoves() =
        runTest {
            coordinator.showExtracting("https://example.com/page")
            assertEquals(ToolCallBannerKind.EXTRACT, coordinator.activeToolCallBanner.value?.kind)
            assertEquals("Reading https://example.com/page", coordinator.activeToolCallBanner.value?.label)
            coordinator.clearBanner()
            assertNull(coordinator.activeToolCallBanner.value)
        }
}
