package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.core.ui.component.FULLSCREEN_MEDIA_ANIMATE_DISABLED_TOOLTIP
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionPlacement
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryDetailActionsTest {
    private fun actions(
        mediaType: AlbumMediaTypeUi = AlbumMediaTypeUi.IMAGE,
        hasImageToVideoModel: Boolean = true,
    ) = libraryDetailActions(
        asset =
            StudioMediaUi(
                id = "asset-1",
                localUri = "file:///preview.png",
                prompt = "Prompt",
                mediaType = mediaType,
                createdAt = 1L,
            ),
        hasImageToVideoModel = hasImageToVideoModel,
        studioActions = LibraryDetailStudioActions(onEdit = {}, onAnimate = {}, onQuickAnimate = {}),
        fileActions =
            LibraryDetailFileActions(onSave = {}, onShare = {}, onMove = {}, onDelete = {}),
    )

    @Test
    fun shareAndSave_arePrimaryBarActions() {
        val byLabel = actions().associateBy { it.label }

        assertEquals(
            FullscreenMediaActionPlacement.PrimaryBar,
            byLabel.getValue("Share").placement,
        )
        assertEquals(
            FullscreenMediaActionPlacement.PrimaryBar,
            byLabel.getValue("Save").placement,
        )
    }

    @Test
    fun moveAndDelete_areSheetOnlyAlbumContextActions() {
        val byLabel = actions().associateBy { it.label }

        assertEquals(
            FullscreenMediaActionPlacement.SheetOnly,
            byLabel.getValue("Move").placement,
        )
        assertFalse(byLabel.getValue("Move").isDestructive)
        assertEquals(
            FullscreenMediaActionPlacement.SheetOnly,
            byLabel.getValue("Delete").placement,
        )
        assertTrue(byLabel.getValue("Delete").isDestructive)
    }

    @Test
    fun animateActions_presentForImage_andGatedWithoutImageToVideoModel() {
        val withModel = actions(hasImageToVideoModel = true).associateBy { it.label }
        val withoutModel = actions(hasImageToVideoModel = false).associateBy { it.label }

        assertTrue(withModel.getValue("Animate").enabled)
        assertTrue(withModel.getValue("Quick Animate").enabled)
        assertFalse(withoutModel.getValue("Animate").enabled)
        assertEquals(
            FULLSCREEN_MEDIA_ANIMATE_DISABLED_TOOLTIP,
            withoutModel.getValue("Animate").disabledTooltip,
        )
        assertFalse(withoutModel.getValue("Quick Animate").enabled)
    }

    @Test
    fun animateActions_absentForVideo() {
        val labels = actions(mediaType = AlbumMediaTypeUi.VIDEO).map { it.label }

        assertFalse("Animate" in labels)
        assertFalse("Quick Animate" in labels)
        assertTrue("Move" in labels)
        assertTrue("Delete" in labels)
    }
}
