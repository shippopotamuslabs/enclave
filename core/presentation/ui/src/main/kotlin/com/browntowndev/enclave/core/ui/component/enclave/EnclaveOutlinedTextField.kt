package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.VisualTransformation.Companion.None
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Neo-brutalist outlined field: Material outlined label-on-border with a single neo border.
 * [supportingText] uses the Material supporting-text slot below the field.
 *
 * Line-count precedence (ENC-977): multiline intent always wins. A caller
 * asking for multiple lines via `singleLine = false`, `minLines > 1`, or
 * `maxLines > 1` gets a multiline field even when another argument still
 * carries its single-line default — previously the default `singleLine =
 * true` silently collapsed multiline call sites (e.g. `minLines = 4,
 * maxLines = 4` with no `singleLine` argument) to one truncated line.
 * Callers with no line arguments keep the historic single-line rendering.
 *
 * [isError], [keyboardActions], and [supportingText] are passthroughs to
 * the Material field (defaults preserve the historic no-error /
 * default-actions / no-supporting-text behavior). With [isError] set,
 * Material renders the supporting text and border in the error colors
 * from [enclaveOutlinedTextFieldColors] (spec error role).
 *
 * When a caller explicitly passes `singleLine = false`, their `maxLines`
 * is authoritative — including an explicit `maxLines = 1` cap, which
 * renders as one line rather than becoming uncapped. A requested
 * `minLines > maxLines` is clamped so `effectiveMaxLines >= effectiveMinLines`;
 * Material never receives `minLines > maxLines`.
 */
// ENC-1435 (LongParameterList): mirrors Material3 OutlinedTextField contract (value/onValueChange/label/supporting text)
@Suppress("LongParameterList")
@Composable
fun EnclaveOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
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
    modifier: Modifier = Modifier,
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
    // supportingText passes through to Material so the field is never
    // recreated when it toggles (e.g. on error); the caller [modifier]
    // stays on the field node so its testTag/semantics apply to the field.
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        readOnly = readOnly,
        label = label,
        placeholder = placeholder,
        supportingText = supportingText,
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
