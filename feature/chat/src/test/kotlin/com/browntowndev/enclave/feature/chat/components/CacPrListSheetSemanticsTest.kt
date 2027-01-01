package com.browntowndev.enclave.feature.chat.components

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.CacPrRowUi
import com.browntowndev.enclave.feature.chat.CacPrSheetUiState
import com.browntowndev.enclave.feature.chat.CacPrStateKindUi
import com.browntowndev.enclave.feature.chat.CacPrTabUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** PR sheet tab and row taps fire their callbacks with the right values (ENC-1428 correction). */
@ExtendWith(RobolectricExtension::class)
@Config(instrumentedPackages = ["androidx.loader.content"])
@Tag("slow")
class CacPrListSheetSemanticsTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private val rows =
        listOf(
            CacPrRowUi(
                number = 586,
                title = "feat(chat): add the pull-request list sheet",
                stateKind = CacPrStateKindUi.OPEN,
                additions = 409,
                deletions = 111,
            ),
            CacPrRowUi(
                number = 579,
                title = "feat(chat): gate the working-diff screen on session state",
                stateKind = CacPrStateKindUi.MERGED,
                additions = 124,
                deletions = 1613,
            ),
        )

    @Test
    fun `tab tap fires onTabSelected with that tab`() {
        var selected: CacPrTabUi? = null
        composeExtension.setContent {
            EnclaveTheme {
                CacPrListSheetContent(
                    prSheet = CacPrSheetUiState(visible = true, rows = rows),
                    onTabSelected = { selected = it },
                )
            }
        }

        composeExtension.onNodeWithText("Merged").performClick()

        assertEquals(CacPrTabUi.MERGED, selected)
    }

    @Test
    fun `row tap fires onRowClick with the PR number`() {
        var clickedNumber: Int? = null
        composeExtension.setContent {
            EnclaveTheme {
                CacPrListSheetContent(
                    prSheet = CacPrSheetUiState(visible = true, rows = rows),
                    onRowClick = { clickedNumber = it },
                )
            }
        }

        composeExtension.onNodeWithText("feat(chat): gate the working-diff screen on session state").performClick()

        assertEquals(579, clickedNumber)
    }

    @Test
    fun `zero counts row renders no counts line`() {
        val zeroRows =
            listOf(
                CacPrRowUi(
                    number = 42,
                    title = "feat: counts omitted upstream",
                    stateKind = CacPrStateKindUi.OPEN,
                    additions = 0,
                    deletions = 0,
                ),
            )
        composeExtension.setContent {
            EnclaveTheme {
                CacPrListSheetContent(prSheet = CacPrSheetUiState(visible = true, rows = zeroRows))
            }
        }

        composeExtension.onNodeWithText("+0", substring = true).assertDoesNotExist()
        composeExtension.onNodeWithText("feat: counts omitted upstream").performClick()
    }
}
