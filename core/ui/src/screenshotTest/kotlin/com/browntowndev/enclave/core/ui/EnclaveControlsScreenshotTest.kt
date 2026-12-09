package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveActionRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionMark
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveStepper
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveThemeChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family baseline goldens for ENC-36 controls (ENC-40/ENC-41 rendering-path tickets). */

@Composable
private fun ThemedSample(
    darkTheme: Boolean,
    themeFamily: EnclaveThemeId,
    content: @Composable () -> Unit,
) {
    EnclaveTheme(darkTheme = darkTheme, themeFamily = themeFamily) {
        content()
    }
}

@PreviewTest
@Preview(name = "FilterChip Tonal Light", showBackground = true)
@Composable
fun FilterChipTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        FilterChipSample()
    }
}

@PreviewTest
@Preview(name = "FilterChip Tonal Dark", showBackground = true)
@Composable
fun FilterChipTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        FilterChipSample()
    }
}

@PreviewTest
@Preview(name = "FilterChip Neo Light", showBackground = true)
@Composable
fun FilterChipNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        FilterChipSample()
    }
}

@PreviewTest
@Preview(name = "FilterChip Neo Dark", showBackground = true)
@Composable
fun FilterChipNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        FilterChipSample()
    }
}

@PreviewTest
@Preview(name = "SegmentedControl Tonal Light", showBackground = true)
@Composable
fun SegmentedControlTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SegmentedControlSample()
    }
}

@PreviewTest
@Preview(name = "SegmentedControl Tonal Dark", showBackground = true)
@Composable
fun SegmentedControlTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SegmentedControlSample()
    }
}

@PreviewTest
@Preview(name = "SegmentedControl Neo Light", showBackground = true)
@Composable
fun SegmentedControlNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SegmentedControlSample()
    }
}

@PreviewTest
@Preview(name = "SegmentedControl Neo Dark", showBackground = true)
@Composable
fun SegmentedControlNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SegmentedControlSample()
    }
}

@PreviewTest
@Preview(name = "SearchField Tonal Light", showBackground = true)
@Composable
fun SearchFieldTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SearchFieldSample()
    }
}

@PreviewTest
@Preview(name = "SearchField Tonal Dark", showBackground = true)
@Composable
fun SearchFieldTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SearchFieldSample()
    }
}

@PreviewTest
@Preview(name = "SearchField Neo Light", showBackground = true)
@Composable
fun SearchFieldNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SearchFieldSample()
    }
}

@PreviewTest
@Preview(name = "SearchField Neo Dark", showBackground = true)
@Composable
fun SearchFieldNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SearchFieldSample()
    }
}

@PreviewTest
@Preview(name = "OutlinedTextField Tonal Light", showBackground = true)
@Composable
fun OutlinedTextFieldTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OutlinedTextFieldSample()
    }
}

@PreviewTest
@Preview(name = "OutlinedTextField Tonal Dark", showBackground = true)
@Composable
fun OutlinedTextFieldTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OutlinedTextFieldSample()
    }
}

@PreviewTest
@Preview(name = "OutlinedTextField Neo Light", showBackground = true)
@Composable
fun OutlinedTextFieldNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OutlinedTextFieldSample()
    }
}

@PreviewTest
@Preview(name = "OutlinedTextField Neo Dark", showBackground = true)
@Composable
fun OutlinedTextFieldNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OutlinedTextFieldSample()
    }
}

@PreviewTest
@Preview(name = "SecondaryIconButton Tonal Light", showBackground = true)
@Composable
fun SecondaryIconButtonTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SecondaryIconButtonSample()
    }
}

@PreviewTest
@Preview(name = "SecondaryIconButton Tonal Dark", showBackground = true)
@Composable
fun SecondaryIconButtonTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SecondaryIconButtonSample()
    }
}

@PreviewTest
@Preview(name = "SecondaryIconButton Neo Light", showBackground = true)
@Composable
fun SecondaryIconButtonNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SecondaryIconButtonSample()
    }
}

@PreviewTest
@Preview(name = "SecondaryIconButton Neo Dark", showBackground = true)
@Composable
fun SecondaryIconButtonNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SecondaryIconButtonSample()
    }
}

@PreviewTest
@Preview(name = "ToggleRow Tonal Light", showBackground = true)
@Composable
fun ToggleRowTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ToggleRowSample()
    }
}

@PreviewTest
@Preview(name = "ToggleRow Tonal Dark", showBackground = true)
@Composable
fun ToggleRowTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ToggleRowSample()
    }
}

@PreviewTest
@Preview(name = "ToggleRow Neo Light", showBackground = true)
@Composable
fun ToggleRowNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ToggleRowSample()
    }
}

@PreviewTest
@Preview(name = "ToggleRow Neo Dark", showBackground = true)
@Composable
fun ToggleRowNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ToggleRowSample()
    }
}

@PreviewTest
@Preview(name = "TextButton Tonal Light", showBackground = true)
@Composable
fun TextButtonTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        TextButtonSample()
    }
}

@PreviewTest
@Preview(name = "TextButton Tonal Dark", showBackground = true)
@Composable
fun TextButtonTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        TextButtonSample()
    }
}

@PreviewTest
@Preview(name = "TextButton Neo Light", showBackground = true)
@Composable
fun TextButtonNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        TextButtonSample()
    }
}

@PreviewTest
@Preview(name = "TextButton Neo Dark", showBackground = true)
@Composable
fun TextButtonNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        TextButtonSample()
    }
}

@PreviewTest
@Preview(name = "IconButton Tonal Light", showBackground = true)
@Composable
fun IconButtonTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        IconButtonSample()
    }
}

@PreviewTest
@Preview(name = "IconButton Tonal Dark", showBackground = true)
@Composable
fun IconButtonTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        IconButtonSample()
    }
}

@PreviewTest
@Preview(name = "IconButton Neo Light", showBackground = true)
@Composable
fun IconButtonNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        IconButtonSample()
    }
}

@PreviewTest
@Preview(name = "IconButton Neo Dark", showBackground = true)
@Composable
fun IconButtonNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        IconButtonSample()
    }
}

@PreviewTest
@Preview(name = "ProgressDeterminate Tonal Light", showBackground = true)
@Composable
fun ProgressDeterminateTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ProgressDeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressDeterminate Tonal Dark", showBackground = true)
@Composable
fun ProgressDeterminateTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ProgressDeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressDeterminate Neo Light", showBackground = true)
@Composable
fun ProgressDeterminateNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProgressDeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressDeterminate Neo Dark", showBackground = true)
@Composable
fun ProgressDeterminateNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProgressDeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressIndeterminate Tonal Light", showBackground = true)
@Composable
fun ProgressIndeterminateTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ProgressIndeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressIndeterminate Tonal Dark", showBackground = true)
@Composable
fun ProgressIndeterminateTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ProgressIndeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressIndeterminate Neo Light", showBackground = true)
@Composable
fun ProgressIndeterminateNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ProgressIndeterminateSample()
    }
}

@PreviewTest
@Preview(name = "ProgressIndeterminate Neo Dark", showBackground = true)
@Composable
fun ProgressIndeterminateNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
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

@PreviewTest
@Preview(name = "ApiKeyField Tonal Light", showBackground = true)
@Composable
fun ApiKeyFieldTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ApiKeyFieldSample() }
}

@PreviewTest
@Preview(name = "ApiKeyField Tonal Dark", showBackground = true)
@Composable
fun ApiKeyFieldTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ApiKeyFieldSample() }
}

@PreviewTest
@Preview(name = "ApiKeyField Neo Light", showBackground = true)
@Composable
fun ApiKeyFieldNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ApiKeyFieldSample() }
}

@PreviewTest
@Preview(name = "ApiKeyField Neo Dark", showBackground = true)
@Composable
fun ApiKeyFieldNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ApiKeyFieldSample() }
}

@PreviewTest
@Preview(name = "ThemeChip Tonal Light", showBackground = true)
@Composable
fun ThemeChipTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ThemeChipSample() }
}

@PreviewTest
@Preview(name = "ThemeChip Tonal Dark", showBackground = true)
@Composable
fun ThemeChipTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ThemeChipSample() }
}

@PreviewTest
@Preview(name = "ThemeChip Neo Light", showBackground = true)
@Composable
fun ThemeChipNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ThemeChipSample() }
}

@PreviewTest
@Preview(name = "ThemeChip Neo Dark", showBackground = true)
@Composable
fun ThemeChipNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ThemeChipSample() }
}

@PreviewTest
@Preview(name = "SelectionCard Tonal Light", showBackground = true)
@Composable
fun SelectionCardTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { SelectionCardSample() }
}

@PreviewTest
@Preview(name = "SelectionCard Tonal Dark", showBackground = true)
@Composable
fun SelectionCardTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { SelectionCardSample() }
}

@PreviewTest
@Preview(name = "SelectionCard Neo Light", showBackground = true)
@Composable
fun SelectionCardNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { SelectionCardSample() }
}

@PreviewTest
@Preview(name = "SelectionCard Neo Dark", showBackground = true)
@Composable
fun SelectionCardNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { SelectionCardSample() }
}

@PreviewTest
@Preview(name = "SelectionMark Tonal Light", showBackground = true)
@Composable
fun SelectionMarkTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { SelectionMarkSample() }
}

@PreviewTest
@Preview(name = "SelectionMark Tonal Dark", showBackground = true)
@Composable
fun SelectionMarkTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { SelectionMarkSample() }
}

@PreviewTest
@Preview(name = "SelectionMark Neo Light", showBackground = true)
@Composable
fun SelectionMarkNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { SelectionMarkSample() }
}

@PreviewTest
@Preview(name = "SelectionMark Neo Dark", showBackground = true)
@Composable
fun SelectionMarkNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { SelectionMarkSample() }
}

@PreviewTest
@Preview(name = "ChevronCard Tonal Light", showBackground = true)
@Composable
fun ChevronCardTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ChevronCardSample() }
}

@PreviewTest
@Preview(name = "ChevronCard Tonal Dark", showBackground = true)
@Composable
fun ChevronCardTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ChevronCardSample() }
}

@PreviewTest
@Preview(name = "ChevronCard Neo Light", showBackground = true)
@Composable
fun ChevronCardNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ChevronCardSample() }
}

@PreviewTest
@Preview(name = "ChevronCard Neo Dark", showBackground = true)
@Composable
fun ChevronCardNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ChevronCardSample() }
}

@PreviewTest
@Preview(name = "ActionRow Tonal Light", showBackground = true)
@Composable
fun ActionRowTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ActionRowSample() }
}

@PreviewTest
@Preview(name = "ActionRow Tonal Dark", showBackground = true)
@Composable
fun ActionRowTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ActionRowSample() }
}

@PreviewTest
@Preview(name = "ActionRow Neo Light", showBackground = true)
@Composable
fun ActionRowNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ActionRowSample() }
}

@PreviewTest
@Preview(name = "ActionRow Neo Dark", showBackground = true)
@Composable
fun ActionRowNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ActionRowSample() }
}

@PreviewTest
@Preview(name = "NavRow Tonal Light", showBackground = true)
@Composable
fun NavRowTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { NavRowSample() }
}

@PreviewTest
@Preview(name = "NavRow Tonal Dark", showBackground = true)
@Composable
fun NavRowTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { NavRowSample() }
}

@PreviewTest
@Preview(name = "NavRow Neo Light", showBackground = true)
@Composable
fun NavRowNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { NavRowSample() }
}

@PreviewTest
@Preview(name = "NavRow Neo Dark", showBackground = true)
@Composable
fun NavRowNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { NavRowSample() }
}

@PreviewTest
@Preview(name = "Stepper Tonal Light", showBackground = true)
@Composable
fun StepperTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { StepperSample() }
}

@PreviewTest
@Preview(name = "Stepper Tonal Dark", showBackground = true)
@Composable
fun StepperTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { StepperSample() }
}

@PreviewTest
@Preview(name = "Stepper Neo Light", showBackground = true)
@Composable
fun StepperNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { StepperSample() }
}

@PreviewTest
@Preview(name = "Stepper Neo Dark", showBackground = true)
@Composable
fun StepperNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { StepperSample() }
}

@Composable
private fun ApiKeyFieldSample() {
    EnclaveApiKeyField(
        label = "OpenAI API Key",
        value = "sk-testkey1234",
        onValueChange = {},
        keyPresent = true,
        onClearKey = {},
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}

@Composable
private fun ThemeChipSample() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.width(280.dp).padding(16.dp),
    ) {
        EnclaveThemeChip(text = "System", selected = true, onClick = {}, modifier = Modifier.width(120.dp))
        EnclaveThemeChip(text = "Light", selected = false, onClick = {}, modifier = Modifier.width(120.dp))
    }
}

@Composable
private fun SelectionCardSample() {
    Column(
        modifier = Modifier.width(280.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EnclaveSelectionCard(
            title = "On-device model",
            subtitle = "Runs locally on this device",
            onClick = {},
            isSelected = true,
        )
        EnclaveSelectionCard(title = "Cloud model", onClick = {}, isSelected = false)
    }
}

@Composable
private fun SelectionMarkSample() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(16.dp),
    ) {
        EnclaveSelectionMark(selected = true)
        EnclaveSelectionMark(selected = false)
    }
}

@Composable
private fun ChevronCardSample() {
    EnclaveChevronCard(
        title = "GPT-4o",
        onClick = {},
        subtitle = "Vision capable",
        footer = "Cloud provider",
        isMultimodal = true,
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}

@Composable
private fun ActionRowSample() {
    EnclaveActionRow(
        title = "Attach File",
        icon = Icons.Default.AttachFile,
        onClick = {},
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}

@Composable
private fun NavRowSample() {
    EnclaveNavRow(
        title = "Local Models",
        subtitle = "Manage on-device models",
        icon = Icons.Default.Memory,
        onClick = {},
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}

@Composable
private fun StepperSample() {
    EnclaveStepper(
        value = 3,
        onValueChange = {},
        modifier = Modifier.padding(16.dp),
    )
}
