package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.markdown.StreamableMarkdownText
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/** ENC-422: markdown-rich sample pinning every markdown color slot, both families x modes. */

private val MarkdownSample =
    """
    # Heading One

    ## Heading Two

    ##### Heading Five

    Body with **bold**, `inline code`, a [link](https://example.com), ==highlighted text== and ~~struck text~~.

    Inline math ${'$'}x^2 + y^2 = z^2${'$'} in a sentence.

    $$
    \int_0^1 t^2 dt = \frac{1}{3}
    $$

    > A blockquote line.

    ```kotlin title="Main.kt"
    val answer = 42
    println(answer)
    ```

    | Name | Value |
    |------|-------|
    | alpha | 1 |

    - [x] Done task
    - [ ] Open task

    > [!TIP] Handy tip
    Use the spec colors.

    > [!DANGER] Careful
    This one errors.
    """.trimIndent()

@PreviewTest
@Preview(name = "Markdown Tonal Light", showBackground = true, widthDp = 320, heightDp = 1360)
@Composable
fun MarkdownTonalLightPreview() {
    ThemedSample(darkTheme = false) {
        MarkdownSample()
    }
}

@PreviewTest
@Preview(name = "Markdown Tonal Dark", showBackground = true, widthDp = 320, heightDp = 1360)
@Composable
fun MarkdownTonalDarkPreview() {
    ThemedSample(darkTheme = true) {
        MarkdownSample()
    }
}

@Composable
private fun MarkdownSample() {
    val spec = EnclaveThemeAccessor.spec
    Surface(color = spec.colors.surfaceBase) {
        Column(modifier = Modifier.width(320.dp).padding(16.dp)) {
            StreamableMarkdownText(
                markdown = MarkdownSample,
                enableScroll = false,
                isPreview = true,
            )
        }
    }
}
