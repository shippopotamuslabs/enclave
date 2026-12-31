package com.browntowndev.enclave.feature.history

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.component.EnclaveSkeletonBox
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HistoryChatItem(
    chat: HistoryChat,
    onClick: () -> Unit,
    onShowOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = enclaveBorderColor()
    val backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised

    Row(
        modifier =
            modifier
                .enclaveSurface(
                    backgroundColor = backgroundColor,
                    borderColor = borderColor,
                    withShadow = false,
                ).combinedClickable(
                    onClick = onClick,
                    onLongClick = onShowOptions,
                ).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
        ) {
            Text(
                text = chat.name,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = chat.lastMessageDateTime,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }

        EnclaveIconButton(
            onClick = onShowOptions,
            icon = Icons.Default.MoreVert,
            contentDescription = "Options",
        )
    }
}

private const val HISTORY_SKELETON_TITLE_WIDTH_FRACTION = 0.7f
private const val HISTORY_SKELETON_SUBTITLE_WIDTH_FRACTION = 0.4f

@Composable
internal fun HistoryChatSkeletonItem(
    shimmer: EnclaveShimmer,
    modifier: Modifier = Modifier,
) {
    val borderColor = enclaveBorderColor()
    val backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised

    Row(
        modifier =
            modifier
                .enclaveSurface(
                    backgroundColor = backgroundColor,
                    borderColor = borderColor,
                    withShadow = false,
                ).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .padding(vertical = 4.dp),
        ) {
            EnclaveSkeletonBox(
                shimmer = shimmer,
                modifier =
                    Modifier
                        .fillMaxWidth(HISTORY_SKELETON_TITLE_WIDTH_FRACTION)
                        .height(20.dp),
                shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner),
            )
            Spacer(modifier = Modifier.height(8.dp))
            EnclaveSkeletonBox(
                shimmer = shimmer,
                modifier =
                    Modifier
                        .fillMaxWidth(HISTORY_SKELETON_SUBTITLE_WIDTH_FRACTION)
                        .height(14.dp),
                shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner),
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        Box(
            modifier =
                Modifier
                    .size(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            EnclaveSkeletonBox(
                shimmer = shimmer,
                modifier = Modifier.size(24.dp),
                shape = CircleShape,
            )
        }
    }
}
