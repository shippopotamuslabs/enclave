package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.VisualTransformation.Companion.None
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Neo-brutalist outlined field: Material outlined label-on-border with a single neo border.
 * [supportingText] is rendered below the field, not inside it.
 *
 * Line-count precedence (ENC-977): multiline intent always wins. A caller
 * asking for multiple lines via `singleLine = false`, `minLines > 1`, or
 * `maxLines > 1` gets a multiline field even when another argument still
 * carries its single-line default — previously the default `singleLine =
 * true` silently collapsed multiline call sites (e.g. `minLines = 4,
 * maxLines = 4` with no `singleLine` argument) to one truncated line.
 * Callers with no line arguments keep the historic single-line rendering.
 *
 * [isError] and [keyboardActions] are passthroughs to the Material field
 * (defaults preserve the historic no-error / default-actions behavior);
 * [supportingText] still renders below the field via the wrapper below.
 *
 * When a caller explicitly passes `singleLine = false`, their `maxLines`
 * is authoritative — including an explicit `maxLines = 1` cap, which
 * renders as one line rather than becoming uncapped. A requested
 * `minLines > maxLines` is clamped so `effectiveMaxLines >= effectiveMinLines`;
 * Material never receives `minLines > maxLines`.
 */
@Suppress("LongParameterList")
@Composable
fun EnclaveOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    visualTransformation: VisualTransformation = None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    colors: TextFieldColors = enclaveOutlinedTextFieldColors(),
    isError: Boolean = false,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    // Multiline intent (see KDoc) overrides any single-line default:
    // effective values are derived once here so Material never receives a
    // contradictory mix such as singleLine=true with minLines=4.
    val multilineRequested = !singleLine || minLines > 1 || maxLines > 1
    val effectiveSingleLine = !multilineRequested
    val effectiveMinLines = if (effectiveSingleLine) 1 else minLines.coerceAtLeast(1)
    val requestedMaxLines =
        when {
            effectiveSingleLine -> 1
            // Explicit opt-out: caller's maxLines is authoritative, incl. a =1 cap.
            !singleLine -> maxLines
            maxLines > 1 -> maxLines
            // minLines-only intent; maxLines==1 here is the singleLine-derived default.
            else -> Int.MAX_VALUE
        }
    val effectiveMaxLines = maxOf(requestedMaxLines, effectiveMinLines)
    val field: @Composable () -> Unit = {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            readOnly = readOnly,
            label = label,
            placeholder = placeholder,
            supportingText = null,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            singleLine = effectiveSingleLine,
            minLines = effectiveMinLines,
            maxLines = effectiveMaxLines,
            shape = MaterialTheme.shapes.extraSmall,
            textStyle = MaterialTheme.typography.bodyMedium,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            isError = isError,
            colors = colors,
        )
    }
    // Stable structure: the caller [modifier] always applies to the Column root
    // (e.g. RowScope.weight still splits a Row's width between fields), and the
    // field itself always fillMaxWidth()s inside it. Rendering the field at the
    // root when [supportingText] is null recreated it (lost focus/cursor/IME)
    // whenever supporting text toggled on error.
    Column(modifier = modifier) {
        field()
        if (supportingText != null) {
            ProvideTextStyle(
                value =
                    MaterialTheme.typography.bodySmall.copy(
                        color =
                            if (isError) {
                                EnclaveThemeAccessor.colors.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                    ),
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 4.dp, end = 16.dp),
                ) {
                    supportingText()
                }
            }
        }
    }
}

/**
 * Spec-fed field colors (ENC-439 follow-up): reads `EnclaveThemeAccessor.spec`
 * directly instead of the Material bridge, so spec changes cannot silently
 * miss fields (e.g. the vault password field). The role mapping mirrors the
 * bridge in both families (`surface`=`surfaceRaised`, `onSurface`=
 * `textPrimary`, `onSurfaceVariant`=`textMuted`, `primary`=`accent` in
 * `TonalColorScheme` and `ColorSchemeResolver`), so rendering is unchanged
 * in non-dynamic mode (dynamic color is forced off in `EnclaveApp`).
 */
@Composable
fun enclaveOutlinedTextFieldColors(
    borderColor: Color = enclaveBorderColor(),
    backgroundColor: Color = EnclaveThemeAccessor.colors.surfaceRaised,
): TextFieldColors {
    val colors = EnclaveThemeAccessor.colors
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = backgroundColor,
        unfocusedContainerColor = backgroundColor,
        disabledContainerColor = backgroundColor,
        errorContainerColor = backgroundColor,
        focusedBorderColor = borderColor,
        unfocusedBorderColor = borderColor,
        disabledBorderColor = borderColor,
        errorBorderColor = colors.error,
        errorLabelColor = colors.error,
        errorSupportingTextColor = colors.error,
        focusedTextColor = colors.textPrimary,
        unfocusedTextColor = colors.textPrimary,
        disabledTextColor = colors.textPrimary,
        focusedLabelColor = colors.textMuted,
        unfocusedLabelColor = colors.textMuted,
        disabledLabelColor = colors.textMuted,
        cursorColor = colors.accent,
        focusedSupportingTextColor = colors.textMuted,
        unfocusedSupportingTextColor = colors.textMuted,
        disabledSupportingTextColor = colors.textMuted,
    )
}
