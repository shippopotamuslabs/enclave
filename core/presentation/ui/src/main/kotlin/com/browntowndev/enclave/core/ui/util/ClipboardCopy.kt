package com.browntowndev.enclave.core.ui.util

import android.content.ClipData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.launch

/** Plain-text [ClipData] with an explicit label for the system clipboard UI (ENC-774). */
fun plainTextClipData(
    label: String,
    content: String,
): ClipData = ClipData.newPlainText(label, content)

/**
 * Shared copy-to-clipboard action (ENC-774): remembers the clipboard and
 * coroutine scope once and returns a `(String) -> Unit` that writes
 * plain text under [label]. Replaces per-screen scope/launch/clip blocks.
 */
@Composable
fun rememberCopyToClipboard(label: String): (String) -> Unit {
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    return remember(label, clipboard, coroutineScope) {
        { content: String ->
            coroutineScope.launch {
                clipboard.setClipEntry(ClipEntry(plainTextClipData(label, content)))
            }
        }
    }
}
