package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1029 — the production height-tracking helper must rebind when the
 * tracker instance is replaced.
 *
 * Mutation argument: if `heightTracker` is dropped from the `remember`
 * keys inside [rememberHeightTrackingModifier], the recomposition below
 * reuses the modifier that captures the first tracker. The taller layout
 * then records into the first tracker (the height jump clears the commit
 * threshold) and the second tracker stays unmeasured, so both assertions
 * after the swap fail. With the tracker keyed, the swap builds a fresh
 * modifier bound to the second tracker instead.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class MessageListHeightTrackerRebindTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `height tracking modifier rebinds to replacement tracker`() {
        val heightKey = "m1"
        val firstTracker = MessageListHeightTracker()
        val secondTracker = MessageListHeightTracker()
        var activeTracker by mutableStateOf(firstTracker)
        var contentHeight by mutableStateOf(40.dp)

        composeExtension.setContent {
            Box(
                modifier =
                    Modifier.then(
                        rememberHeightTrackingModifier(heightKey = heightKey, heightTracker = activeTracker),
                    ),
            ) {
                Spacer(modifier = Modifier.height(contentHeight))
            }
        }
        composeExtension.waitForIdle()

        val firstRecordedHeightPx = firstTracker.get(heightKey)
        assertNotNull(firstRecordedHeightPx, "first tracker should record the height on the first layout")
        assertNull(secondTracker.get(heightKey), "second tracker must stay unmeasured before the swap")

        composeExtension.runOnIdle {
            activeTracker = secondTracker
            contentHeight = 120.dp
        }
        composeExtension.waitForIdle()

        val secondRecordedHeightPx = secondTracker.get(heightKey)
        assertNotNull(secondRecordedHeightPx, "second tracker should record the height after the swap")
        assertTrue(
            firstRecordedHeightPx != null &&
                secondRecordedHeightPx != null &&
                secondRecordedHeightPx > firstRecordedHeightPx,
            "second tracker should record the taller post-swap height",
        )
        assertEquals(
            firstRecordedHeightPx,
            firstTracker.get(heightKey),
            "first tracker must not receive the post-swap recording",
        )
    }
}
