package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.component.EnclaveSkeletonBox
import com.browntowndev.enclave.core.ui.component.rememberEnclaveShimmer
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun CapabilitiesLoadingShimmer(rowCount: Int) {
    SettingsCard {
        StudioSettingsShimmerBlock(
            rowCount = rowCount,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun StudioSettingsShimmerBar(
    shimmer: EnclaveShimmer,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 40.dp,
) {
    EnclaveSkeletonBox(
        shimmer = shimmer,
        modifier =
            modifier
                .fillMaxWidth()
                .height(height),
        shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner),
    )
}

@Composable
private fun StudioSettingsShimmerBlock(
    rowCount: Int,
    modifier: Modifier = Modifier,
) {
    val shimmer = rememberEnclaveShimmer(label = "studioSettingsShimmer")
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        repeat(rowCount) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioSettingsShimmerBar(
                    shimmer = shimmer,
                    height = 16.dp,
                    modifier = Modifier.fillMaxWidth(0.35f),
                )
                StudioSettingsShimmerBar(shimmer = shimmer)
            }
        }
    }
}

@Composable
internal fun StudioAspectRatioShimmer(modifier: Modifier = Modifier) {
    val shimmer = rememberEnclaveShimmer(label = "studioAspectShimmer")
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(5, key = { index -> "template-skeleton-$index" }, contentType = { "aspect_ratio_skeleton" }) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EnclaveSkeletonBox(
                    shimmer = shimmer,
                    modifier =
                        Modifier
                            .size(width = 48.dp, height = 64.dp),
                    shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner),
                )
                EnclaveSkeletonBox(
                    shimmer = shimmer,
                    modifier =
                        Modifier
                            .width(32.dp)
                            .height(12.dp),
                    shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner),
                )
            }
        }
    }
}
