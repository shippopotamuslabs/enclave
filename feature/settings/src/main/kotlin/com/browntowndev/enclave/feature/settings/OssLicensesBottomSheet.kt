package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OssLicensesBottomSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        OssLicensesContent(onDismiss = onDismiss, modifier = Modifier.weight(1f, fill = false))
    }
}

/**
 * Inner content of [OssLicensesBottomSheet], split out so screenshot tests
 * can stage it inside the exact ENC-443 spec sheet chrome (the live
 * `EnclaveModalBottomSheet` records blank in the preview harness). Callers
 * in a ColumnScope pass the weighted height modifier so the list carries
 * the sheet column's weighted height in both the live sheet and the
 * staged harness. Behavior is otherwise identical.
 */
@Composable
internal fun OssLicensesContent(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveSheetHeader(
        title = "Licenses & Attributions",
        subtitle =
            "Open-source libraries, bundled AI model terms, and third-party runtime notices " +
                "used by Enclave.",
        onDismiss = onDismiss,
    )
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
    ) {
        items(
            items = OssLicenses.entries,
            key = { it.name },
            contentType = { "oss_license" },
        ) { entry ->
            OssLicenseCard(entry = entry)
        }
    }
}

@Composable
private fun OssLicenseCard(
    entry: OssLicenseEntry,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ).clickable { expanded = !expanded }
                .padding(ShippopotamusSpacing.s16),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (entry.version.startsWith("BOM")) entry.version else "v${entry.version}",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
            Text(
                text = entry.licenseType,
                style = EnclaveThemeAccessor.spec.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.accent,
                modifier =
                    Modifier
                        .enclaveSurface(
                            backgroundColor = EnclaveThemeAccessor.colors.surfaceSunken,
                            borderColor = enclaveBorderColor(),
                            withShadow = false,
                        ).padding(horizontal = ShippopotamusSpacing.s8, vertical = ShippopotamusSpacing.s4),
            )
        }
        if (expanded) {
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            Text(
                text = entry.licenseText,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

@Preview(showBackground = true, name = "OSS Licenses Sheet — Light")
@Composable
fun PreviewOssLicensesBottomSheetLight() {
    EnclaveTheme(darkTheme = false) {
        OssLicensesBottomSheet(onDismiss = {})
    }
}

@Preview(showBackground = true, name = "OSS Licenses Sheet — Dark")
@Composable
fun PreviewOssLicensesBottomSheetDark() {
    EnclaveTheme(darkTheme = true) {
        OssLicensesBottomSheet(onDismiss = {})
    }
}
