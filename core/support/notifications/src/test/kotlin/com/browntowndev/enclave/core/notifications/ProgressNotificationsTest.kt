package com.browntowndev.enclave.core.notifications

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * ENC-1046: the framework (API 36+) branch of [ProgressNotifications]
 * honors [ProgressNotifications.Spec.progressMax] by rescaling onto
 * its fixed 0..100 scale, matching the compat branch's fraction for
 * any caller scale.
 */
class ProgressNotificationsTest {
    @Test
    fun `the default 100 scale passes through unchanged`() {
        assertEquals(0, ProgressNotifications.frameworkProgress(progress = 0, progressMax = 100))
        assertEquals(37, ProgressNotifications.frameworkProgress(progress = 37, progressMax = 100))
        assertEquals(100, ProgressNotifications.frameworkProgress(progress = 100, progressMax = 100))
    }

    @Test
    fun `a non-100 max rescales to the same fraction`() {
        assertEquals(50, ProgressNotifications.frameworkProgress(progress = 1, progressMax = 2))
        assertEquals(25, ProgressNotifications.frameworkProgress(progress = 5, progressMax = 20))
        assertEquals(33, ProgressNotifications.frameworkProgress(progress = 1, progressMax = 3))
        assertEquals(100, ProgressNotifications.frameworkProgress(progress = 20, progressMax = 20))
        assertEquals(50, ProgressNotifications.frameworkProgress(progress = 500, progressMax = 1000))
    }

    @Test
    fun `out-of-range progress clamps to the framework scale`() {
        assertEquals(100, ProgressNotifications.frameworkProgress(progress = 250, progressMax = 100))
        assertEquals(0, ProgressNotifications.frameworkProgress(progress = -5, progressMax = 100))
    }

    @Test
    fun `a non-positive max cannot define a scale`() {
        assertEquals(100, ProgressNotifications.frameworkProgress(progress = 0, progressMax = 0))
        assertEquals(0, ProgressNotifications.frameworkProgress(progress = -1, progressMax = 0))
    }
}
