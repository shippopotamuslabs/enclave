package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.markdownTheme
import com.hrm.markdown.parser.MarkdownParser
import com.hrm.markdown.renderer.Markdown

/** ENC-422: markdown-rich sample pinning every markdown color slot, both families x modes. */

private val MarkdownSample =
    """
    # Heading One

    ## Heading Two

    ##### Heading Five

    Body with **bold**, `inline code`, a [link](https://example.com) and ==highlighted text==.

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
@Preview(name = "Markdown Tonal Light", showBackground = true, widthDp = 320, heightDp = 840)
@Composable
fun MarkdownTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        MarkdownSample()
    }
}

@PreviewTest
@Preview(name = "Markdown Tonal Dark", showBackground = true, widthDp = 320, heightDp = 840)
@Composable
fun MarkdownTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        MarkdownSample()
    }
}

@PreviewTest
@Preview(name = "Markdown Neo Light", showBackground = true, widthDp = 320, heightDp = 840)
@Composable
fun MarkdownNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        MarkdownSample()
    }
}

@PreviewTest
@Preview(name = "Markdown Neo Dark", showBackground = true, widthDp = 320, heightDp = 840)
@Composable
fun MarkdownNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        MarkdownSample()
    }
}

@Composable
private fun MarkdownSample() {
    val spec = EnclaveThemeAccessor.spec
    val theme = remember(spec) { markdownTheme(spec) }
    val document = remember { MarkdownParser().parse(MarkdownSample) }
    Surface(color = spec.colors.surfaceBase) {
        Column(modifier = Modifier.width(320.dp).padding(16.dp)) {
            Markdown(
                document = document,
                colors = theme.colors,
                typography = theme.typography,
                layout = theme.layout,
                codeColors = theme.codeColors,
                codeTypography = theme.codeTypography,
                codeLayout = theme.codeLayout,
                latexConfig = theme.latexConfig,
                components = theme.components,
                enableScroll = false,
            )
        }
    }
}
