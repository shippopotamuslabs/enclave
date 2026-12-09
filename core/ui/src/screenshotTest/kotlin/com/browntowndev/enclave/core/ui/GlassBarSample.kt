package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Shared colored-bands sample for the glass screenshot tests (ENC-421 Chomp
 * F5): a 280.dp x 180.dp box of three 64.dp bands. [modifier] applies to the
 * bands column, so a caller can register it as a haze source where the
 * golden needs one.
 */
@Composable
internal fun GlassBarBands(modifier: Modifier = Modifier) {
    Box(modifier = Modifier.width(280.dp).height(180.dp)) {
        Column(modifier = modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFFE5484D)))
            Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF3E63DD)))
            Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF30A46C)))
        }
    }
}
