package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family baseline goldens for ENC-36 controls (ENC-40/ENC-41 rendering-path tickets). */
@PreviewTest
@Preview(name = "FilterChip Tonal Light", showBackground = true)
@Composable
fun FilterChipTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        FilterChipSample()
    }
}

@PreviewTest
@Preview(name = "FilterChip Tonal Dark", showBackground = true)
@Composable
fun FilterChipTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        FilterChipSample()
    }
}

@PreviewTest
@Preview(name = "FilterChip Neo Light", showBackground = true)
@Composable
fun FilterChipNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        FilterChipSample()
    }
}

@PreviewTest
@Preview(name = "FilterChip Neo Dark", showBackground = true)
@Composable
fun FilterChipNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        FilterChipSample()
    }
}

@PreviewTest
@Preview(name = "SegmentedControl Tonal Light", showBackground = true)
@Composable
fun SegmentedControlTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SegmentedControlSample()
    }
}

@PreviewTest
@Preview(name = "SegmentedControl Tonal Dark", showBackground = true)
@Composable
fun SegmentedControlTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SegmentedControlSample()
    }
}

@PreviewTest
@Preview(name = "SegmentedControl Neo Light", showBackground = true)
@Composable
fun SegmentedControlNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SegmentedControlSample()
    }
}

@PreviewTest
@Preview(name = "SegmentedControl Neo Dark", showBackground = true)
@Composable
fun SegmentedControlNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SegmentedControlSample()
    }
}

@PreviewTest
@Preview(name = "SearchField Tonal Light", showBackground = true)
@Composable
fun SearchFieldTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SearchFieldSample()
    }
}

@PreviewTest
@Preview(name = "SearchField Tonal Dark", showBackground = true)
@Composable
fun SearchFieldTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SearchFieldSample()
    }
}

@PreviewTest
@Preview(name = "SearchField Neo Light", showBackground = true)
@Composable
fun SearchFieldNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SearchFieldSample()
    }
}

@PreviewTest
@Preview(name = "SearchField Neo Dark", showBackground = true)
@Composable
fun SearchFieldNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SearchFieldSample()
    }
}

@PreviewTest
@Preview(name = "OutlinedTextField Tonal Light", showBackground = true)
@Composable
fun OutlinedTextFieldTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OutlinedTextFieldSample()
    }
}

@PreviewTest
@Preview(name = "OutlinedTextField Tonal Dark", showBackground = true)
@Composable
fun OutlinedTextFieldTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OutlinedTextFieldSample()
    }
}

@PreviewTest
@Preview(name = "OutlinedTextField Neo Light", showBackground = true)
@Composable
fun OutlinedTextFieldNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OutlinedTextFieldSample()
    }
}

@PreviewTest
@Preview(name = "OutlinedTextField Neo Dark", showBackground = true)
@Composable
fun OutlinedTextFieldNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OutlinedTextFieldSample()
    }
}

@PreviewTest
@Preview(name = "SecondaryIconButton Tonal Light", showBackground = true)
@Composable
fun SecondaryIconButtonTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SecondaryIconButtonSample()
    }
}

@PreviewTest
@Preview(name = "SecondaryIconButton Tonal Dark", showBackground = true)
@Composable
fun SecondaryIconButtonTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SecondaryIconButtonSample()
    }
}

@PreviewTest
@Preview(name = "SecondaryIconButton Neo Light", showBackground = true)
@Composable
fun SecondaryIconButtonNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SecondaryIconButtonSample()
    }
}

@PreviewTest
@Preview(name = "SecondaryIconButton Neo Dark", showBackground = true)
@Composable
fun SecondaryIconButtonNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SecondaryIconButtonSample()
    }
}

@PreviewTest
@Preview(name = "ToggleRow Tonal Light", showBackground = true)
@Composable
fun ToggleRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ToggleRowSample()
    }
}

@PreviewTest
@Preview(name = "ToggleRow Tonal Dark", showBackground = true)
@Composable
fun ToggleRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ToggleRowSample()
    }
}

@PreviewTest
@Preview(name = "ToggleRow Neo Light", showBackground = true)
@Composable
fun ToggleRowNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ToggleRowSample()
    }
}

@PreviewTest
@Preview(name = "ToggleRow Neo Dark", showBackground = true)
@Composable
fun ToggleRowNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ToggleRowSample()
    }
}

@PreviewTest
@Preview(name = "TextButton Tonal Light", showBackground = true)
@Composable
fun TextButtonTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        TextButtonSample()
    }
}

@PreviewTest
@Preview(name = "TextButton Tonal Dark", showBackground = true)
@Composable
fun TextButtonTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        TextButtonSample()
    }
}

@PreviewTest
@Preview(name = "TextButton Neo Light", showBackground = true)
@Composable
fun TextButtonNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        TextButtonSample()
    }
}

@PreviewTest
@Preview(name = "TextButton Neo Dark", showBackground = true)
@Composable
fun TextButtonNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        TextButtonSample()
    }
}

@PreviewTest
@Preview(name = "IconButton Tonal Light", showBackground = true)
@Composable
fun IconButtonTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        IconButtonSample()
    }
}

@PreviewTest
@Preview(name = "IconButton Tonal Dark", showBackground = true)
@Composable
fun IconButtonTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        IconButtonSample()
    }
}

@PreviewTest
@Preview(name = "IconButton Neo Light", showBackground = true)
@Composable
fun IconButtonNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        IconButtonSample()
    }
}

@PreviewTest
@Preview(name = "IconButton Neo Dark", showBackground = true)
@Composable
fun IconButtonNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        IconButtonSample()
    }
}

@PreviewTest
@Preview(name = "ProgressDeterminate Tonal Light", showBackground = true)
@Composable
fun ProgressDeterminateTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ProgressDeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressDeterminate Tonal Dark", showBackground = true)
@Composable
fun ProgressDeterminateTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ProgressDeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressDeterminate Neo Light", showBackground = true)
@Composable
fun ProgressDeterminateNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProgressDeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressDeterminate Neo Dark", showBackground = true)
@Composable
fun ProgressDeterminateNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProgressDeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressIndeterminate Tonal Light", showBackground = true)
@Composable
fun ProgressIndeterminateTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ProgressIndeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressIndeterminate Tonal Dark", showBackground = true)
@Composable
fun ProgressIndeterminateTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ProgressIndeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressIndeterminate Neo Light", showBackground = true)
@Composable
fun ProgressIndeterminateNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProgressIndeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressIndeterminate Neo Dark", showBackground = true)
@Composable
fun ProgressIndeterminateNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProgressIndeterminateSample()
    }
}

@Composable
private fun FilterChipSample() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.width(280.dp).padding(16.dp),
    ) {
        EnclaveFilterChip(label = "A-Z", selected = true, onClick = {})
        EnclaveFilterChip(label = "Price", selected = false, onClick = {})
        EnclaveFilterChip(
            label = "Top K",
            selected = true,
            onClick = {},
            showClearIconWhenSelected = true,
        )
    }
}

@Composable
private fun SegmentedControlSample() {
    EnclaveSegmentedControl(
        options = listOf("Day", "Week", "Month"),
        selectedIndex = 1,
        onOptionSelected = {},
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}

@Composable
private fun SearchFieldSample() {
    EnclaveSearchField(
        value = "enclave",
        onValueChange = {},
        placeholder = "Search",
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}

@Composable
private fun OutlinedTextFieldSample() {
    EnclaveOutlinedTextField(
        value = "EnclaveOne",
        onValueChange = {},
        label = { Text("Model name") },
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}

@Composable
private fun SecondaryIconButtonSample() {
    EnclaveSecondaryIconButton(
        onClick = {},
        icon = Icons.Default.Search,
        contentDescription = "Search",
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun TextButtonSample() {
    EnclaveTextButton(
        text = "Cancel",
        onClick = {},
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun IconButtonSample() {
    EnclaveIconButton(
        onClick = {},
        icon = Icons.Default.Search,
        contentDescription = "Search",
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun ProgressDeterminateSample() {
    EnclaveCircularProgressIndicator(
        progress = { 0.6f },
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun ProgressIndeterminateSample() {
    EnclaveCircularProgressIndicator(
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun ToggleRowSample() {
    Column(
        modifier = Modifier.width(280.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EnclaveToggleRow(title = "Haptic Response", checked = true, onCheckedChange = {})
        EnclaveToggleRow(title = "Sounds", checked = false, onCheckedChange = {})
    }
}
