package com.browntowndev.enclave.feature.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

// ENC-943 (LongParameterList, 13 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun ChatTopBar(
    selectedMode: ChatModeUi = ChatModeUi.FAST,
    selectedModeModelName: String? = null,
    selectedModeSource: ChatModelSourceUi? = null,
    modeModelNames: Map<ChatModeUi, String?> = emptyMap(),
    onModeChange: (ChatModeUi) -> Unit = {},
    onOtherClick: () -> Unit = {},
    onMenuClick: () -> Unit,
    onNewChatClick: () -> Unit,
    onViewChatStatsClick: () -> Unit = {},
    codingEnvironmentMenu: CodingEnvironmentMenuUi? = null,
    onCodingEnvironmentClick: () -> Unit = {},
    onWorkbenchClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var modeExpanded by remember { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }

    EnclaveAppBarChrome(modifier = modifier) {
        EnclaveIconButton(
            onClick = onMenuClick,
            icon = Icons.Default.Menu,
            contentDescription = "Open history",
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            val chevronRotationState = animateFloatAsState(
                targetValue = if (modeExpanded) 180f else 0f,
                label = "topBarModeChevron",
            )
            ChatTopBarModeTitle(
                titleState =
                    ChatTopBarModeTitleState(
                        selectedMode = selectedMode,
                        selectedModeModelName = selectedModeModelName,
                        selectedModeSource = selectedModeSource,
                    ),
                chevronRotationState = chevronRotationState,
                onTitleClick = { modeExpanded = true },
                onModelClick = onOtherClick,
            )
            ChatTopBarModeMenu(
                expanded = modeExpanded,
                onDismiss = { modeExpanded = false },
                menuState =
                    ChatTopBarModeMenuState(
                        selectedMode = selectedMode,
                        modeModelNames = modeModelNames,
                    ),
                onModeChange = onModeChange,
                onOtherClick = onOtherClick,
            )
        }
        ChatTopBarOverflowBox(
            expanded = overflowExpanded,
            onExpandedChange = { overflowExpanded = it },
            codingEnvironmentMenu = codingEnvironmentMenu,
            callbacks =
                ChatTopBarOverflowCallbacks(
                    onNewChatClick = onNewChatClick,
                    onViewChatStatsClick = onViewChatStatsClick,
                    onCodingEnvironmentClick = onCodingEnvironmentClick,
                    onWorkbenchClick = onWorkbenchClick,
                ),
        )
    }
}

@Composable
private fun ChatTopBarModeTitle(
    titleState: ChatTopBarModeTitleState,
    chevronRotationState: androidx.compose.runtime.State<Float>,
    onTitleClick: () -> Unit,
    onModelClick: () -> Unit,
) {
    val selectedMode = titleState.selectedMode
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.clickable { onTitleClick() },
        ) {
            Text(
                text = stringResource(selectedMode.displayNameRes),
                style = EnclaveThemeAccessor.spec.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = "Change mode",
                tint = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.graphicsLayer { rotationZ = chevronRotationState.value },
            )
        }
        // Direct picker entry (ENC-639 item 1): tapping the current model name
        // opens the model picker without expanding the mode menu. The source
        // badge (ENC-593) rides in the same row, so name + badge share the tap.
        titleState.selectedModeModelName?.takeIf { it.isNotBlank() }?.let { modelName ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.clickable { onModelClick() },
            ) {
                Text(
                    text = modelName,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
                ChatTopBarSourceIndicator(source = titleState.selectedModeSource)
            }
        }
    }
}

private class ChatTopBarModeTitleState(
    val selectedMode: ChatModeUi,
    val selectedModeModelName: String?,
    val selectedModeSource: ChatModelSourceUi?,
)

private class ChatTopBarModeMenuState(
    val selectedMode: ChatModeUi,
    val modeModelNames: Map<ChatModeUi, String?>,
)

@Composable
private fun ChatTopBarModeMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    menuState: ChatTopBarModeMenuState,
    onModeChange: (ChatModeUi) -> Unit,
    onOtherClick: () -> Unit,
) {
    val selectedMode = menuState.selectedMode
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false),
        modifier =
            Modifier
                .width(272.dp)
                .enclaveMenuSurface(),
    ) {
        ChatModeUi.entries.filter { it != ChatModeUi.OTHER }.forEach { mode ->
            ChatTopBarModeMenuItem(
                mode = mode,
                menuState = menuState,
                onModeChange = onModeChange,
                onDismiss = onDismiss,
            )
        }
        ChatTopBarOtherMenuItem(
            onOtherClick = onOtherClick,
            onDismiss = onDismiss,
            isSelected = selectedMode == ChatModeUi.OTHER,
        )
    }
}

@Composable
private fun ChatTopBarModeMenuItem(
    mode: ChatModeUi,
    menuState: ChatTopBarModeMenuState,
    onModeChange: (ChatModeUi) -> Unit,
    onDismiss: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Column {
                Text(
                    stringResource(mode.displayNameRes),
                    style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
                OptionalMutedSubtitle(
                    text = menuState.modeModelNames[mode],
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                )
            }
        },
        onClick = {
            onModeChange(mode)
            onDismiss()
        },
        leadingIcon = {
            Icon(
                painter = painterResource(mode.iconRes),
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textMuted,
            )
        },
        trailingIcon =
            if (mode == menuState.selectedMode) {
                {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected mode",
                        tint = EnclaveThemeAccessor.colors.textPrimary,
                    )
                }
            } else {
                null
            },
    )
}

@Composable
private fun ChatTopBarOtherMenuItem(
    onOtherClick: () -> Unit,
    onDismiss: () -> Unit,
    isSelected: Boolean = false,
) {
    DropdownMenuItem(
        text = {
            Text(
                text = stringResource(R.string.mode_other),
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        },
        onClick = {
            onOtherClick()
            onDismiss()
        },
        leadingIcon = {
            Icon(
                painter = painterResource(R.drawable.network_intelligence),
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textMuted,
            )
        },
        trailingIcon = {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Selected mode",
                    tint = EnclaveThemeAccessor.colors.textPrimary,
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        },
    )
}

private class ChatTopBarOverflowCallbacks(
    val onNewChatClick: () -> Unit,
    val onViewChatStatsClick: () -> Unit,
    val onCodingEnvironmentClick: () -> Unit,
    val onWorkbenchClick: () -> Unit,
)

@Composable
private fun ChatTopBarOverflowBox(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    codingEnvironmentMenu: CodingEnvironmentMenuUi?,
    callbacks: ChatTopBarOverflowCallbacks,
) {
    Box {
        EnclaveIconButton(
            onClick = { onExpandedChange(true) },
            icon = Icons.Default.MoreVert,
            contentDescription = "Chat options",
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.enclaveMenuSurface(),
        ) {
            ChatTopBarOverflowMenuContent(
                onNewChatClick = {
                    onExpandedChange(false)
                    callbacks.onNewChatClick()
                },
                onViewChatStatsClick = {
                    onExpandedChange(false)
                    callbacks.onViewChatStatsClick()
                },
                codingEnvironmentMenu = codingEnvironmentMenu,
                onCodingEnvironmentClick = {
                    onExpandedChange(false)
                    callbacks.onCodingEnvironmentClick()
                },
                onWorkbenchClick = {
                    onExpandedChange(false)
                    callbacks.onWorkbenchClick()
                },
            )
        }
    }
}

/**
 * Overflow-menu item content for [ChatTopBar] (ENC-444): the single
 * definition of the items, shared by the production `DropdownMenu` and
 * the screenshot staging so the goldens pin production content.
 */
@Composable
internal fun ChatTopBarOverflowMenuContent(
    onNewChatClick: () -> Unit,
    onViewChatStatsClick: () -> Unit,
    codingEnvironmentMenu: CodingEnvironmentMenuUi? = null,
    onCodingEnvironmentClick: () -> Unit = {},
    onWorkbenchClick: () -> Unit = {},
) {
    DropdownMenuItem(
        text = {
            Text(
                text = "New chat",
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        },
        onClick = onNewChatClick,
    )
    DropdownMenuItem(
        text = {
            Text(
                text = "View chat stats",
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        },
        onClick = onViewChatStatsClick,
    )
    if (codingEnvironmentMenu != null) {
        DropdownMenuItem(
            text = {
                Text(
                    text = stringResource(R.string.workbench_overflow_item),
                    style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
            },
            onClick = onWorkbenchClick,
        )
    }
    codingEnvironmentMenu?.let { menu ->
        DropdownMenuItem(
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.cac_overflow_coding_environment),
                        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                        color =
                            if (menu.enabled) {
                                EnclaveThemeAccessor.colors.textPrimary
                            } else {
                                EnclaveThemeAccessor.colors.textMuted
                            },
                    )
                    OptionalMutedSubtitle(
                        text = menu.activeEnvironment,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    )
                }
            },
            enabled = menu.enabled,
            onClick = onCodingEnvironmentClick,
        )
    }
}

@Composable
private fun OptionalMutedSubtitle(
    text: String?,
    style: TextStyle,
) {
    text?.takeIf { it.isNotBlank() }?.let { subtitle ->
        Text(
            text = subtitle,
            style = style,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Preview(showBackground = true, name = "Chat Top Bar — collapsed")
@Composable
private fun ChatTopBarPreview() {
    EnclaveTheme {
        ChatTopBar(
            selectedMode = ChatModeUi.FAST,
            selectedModeModelName = "Gemma 4 E4B",
            selectedModeSource = ChatModelSourceUi.LOCAL,
            modeModelNames =
                mapOf(
                    ChatModeUi.FAST to "Gemma 4 E4B",
                    ChatModeUi.THINKING to "Qwen3 4B Thinking",
                    ChatModeUi.COUNCIL to "Council",
                ),
            onMenuClick = {},
            onNewChatClick = {},
        )
    }
}
