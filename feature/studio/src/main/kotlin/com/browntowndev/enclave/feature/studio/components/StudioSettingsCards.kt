package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSurface
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun GroupedSettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    SettingsCard(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
internal fun SettingsGroupDivider() {
    EnclaveDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = EnclaveThemeAccessor.spec.surfacePolicy.outlinedBorderWidth,
        color = enclaveBorderColor(),
    )
}

@Composable
internal fun SettingsCard(
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    EnclaveSurface(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape),
        color = EnclaveThemeAccessor.colors.surfaceRaised,
        shape = shape,
    ) {
        content()
    }
}
