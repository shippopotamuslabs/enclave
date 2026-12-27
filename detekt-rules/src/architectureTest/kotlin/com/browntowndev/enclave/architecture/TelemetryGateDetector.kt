package com.browntowndev.enclave.architecture

/**
 * Pure textual detector for the telemetry-gate ratchet
 * (`TelemetryGateKonsistTest`, ENC-1173 slice 3): whether a property
 * declares a `TelemetryEventPort` dependency. Kept separate from
 * `TelemetryGateKonsistTest`, which owns Konsist scope loading, the
 * census, and the pinned holder set; this object owns only the
 * property-text resolution over plain values, so synthetic sources
 * can exercise it directly (mirrors [DaoDispatcherDetector]).
 *
 * A property counts when its declared type resolves to the port
 * (nullability and annotations ignored; every type token inspected,
 * generic arguments included; expansion via
 * [ArchitectureTestSupport.tokenResolvesToAnyTarget]). A property
 * with no declared type is checked by token-inspecting its
 * initializer/delegate/getter texts through the same resolution. A
 * declared-type property whose initializer, getter, or delegate
 * holds an anonymous object expression token-inspecting as the port
 * counts too, because the inner object properties are not Konsist
 * declarations of the containing holder.
 *
 * Extension properties never count through their receiver type: only
 * the declared-type segment after the receiver and property name is
 * inspected, and an extension with no declared type falls back to the
 * initializer scan over the same after-name region (delegate text
 * only), so the receiver type itself can never false-positive.
 */

/**
 * Per-file resolution inputs for [TelemetryGateDetector]: the file's
 * package and imports plus the scope-wide declared-name and
 * typealias sets. Built once per file/class by the caller (mirrors
 * [DaoResolutionContext]) and threaded through every detector call
 * for that file.
 */
internal data class TelemetryResolutionContext(
    val packageName: String,
    val imports: ArchitectureTestSupport.FileImports,
    val declaredFqNames: Set<String>,
    val aliasTargets: Map<String, ArchitectureTestSupport.TypeAliasTarget>,
)

internal object TelemetryGateDetector {

    internal const val PORT_FQ_NAME =
        "com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort"

    internal const val PORT_SIMPLE_NAME = "TelemetryEventPort"

    /** Anonymous object expression opener (`object :`, `object {`). */
    private val ANONYMOUS_OBJECT_PATTERN = Regex("""\bobject\s*(?::|\{)""")

    /** Keywords that end an extension property's declared-type segment. */
    private val EXTENSION_SEGMENT_TERMINATORS = listOf("by", "get", "set")

    /**
     * Plain-value texts of one property declaration, extracted by the
     * Konsist test from its `KoPropertyDeclaration`. [declaredTypeText]
     * is ignored for extension properties (Konsist reports the receiver
     * type there); the detector cuts the real declared segment from
     * [fullText] instead.
     */
    internal data class PropertyTexts(
        val propertyName: String,
        val isExtension: Boolean,
        val fullText: String,
        val valueText: String?,
        val getterText: String?,
        val hasDelegate: Boolean,
        val receiverText: String?,
        val declaredTypeText: String?,
    )

    /**
     * True when any token of [typeText] resolves to
     * `TelemetryEventPort`, expanding typealiases transitively.
     */
    fun typeResolvesToPort(
        typeText: String,
        context: TelemetryResolutionContext,
    ): Boolean =
        ArchitectureTestSupport.typeTextResolvesToAnyTarget(
            typeText,
            context.packageName,
            context.imports,
            context.declaredFqNames,
            context.aliasTargets,
            setOf(PORT_FQ_NAME),
        )

    /**
     * [typeResolvesToPort] for a type text already stripped by
     * [propertyResolvesToPort]: tokenizes the normalized text
     * directly so the strip pass runs once per property text.
     */
    private fun typeResolvesToPortStripped(
        strippedTypeText: String,
        context: TelemetryResolutionContext,
    ): Boolean =
        ArchitectureTestSupport
            .typeTokens(ArchitectureTestSupport.normalizeTypeText(strippedTypeText))
            .any { token ->
                ArchitectureTestSupport.tokenResolvesToAnyTarget(
                    token,
                    context.packageName,
                    context.imports,
                    context.declaredFqNames,
                    context.aliasTargets,
                    setOf(PORT_FQ_NAME),
                )
            }

    /**
     * Declared-type text of an extension property in [propertyText],
     * or null when it declares no type. In Konsist 0.18.1
     * `property.type` is the first `KtTypeReference` child, which for
     * an extension property is the receiver type — so the declared
     * type is cut from the text instead: the segment after the
     * receiver and the property name, stopping at the initializer
     * (`=`), delegate (`by`), or accessor (`get`/`set`) at nesting
     * depth zero (parentheses, brackets, and braces nest). Comments
     * and strings are blanked first (offsets preserved) so their
     * contents cannot fake a terminator or a type token.
     */
    fun extensionDeclaredTypeText(
        propertyText: String,
        receiverText: String?,
        propertyName: String,
    ): String? =
        extensionDeclaredTypeTextStripped(
            ArchitectureTestSupport.stripCommentsAndStrings(propertyText),
            receiverText,
            propertyName,
        )

    /** [extensionDeclaredTypeText] for an already-stripped [stripped] text. */
    private fun extensionDeclaredTypeTextStripped(
        stripped: String,
        receiverText: String?,
        propertyName: String,
    ): String? {
        val afterName =
            indexAfterReceiverAndPropertyName(stripped, receiverText, propertyName) ?: return null
        var index = afterName
        while (index < stripped.length && stripped[index].isWhitespace()) index++
        if (index >= stripped.length || stripped[index] != ':') return null
        val segmentStart = index + 1
        var parenDepth = 0
        var bracketDepth = 0
        var braceDepth = 0
        fun segment(until: Int): String? = stripped.substring(segmentStart, until).trim().ifEmpty { null }
        var cursor = segmentStart
        while (cursor < stripped.length) {
            val char = stripped[cursor]
            when (char) {
                '(' -> parenDepth++
                ')' -> parenDepth--
                '[' -> bracketDepth++
                ']' -> bracketDepth--
                '{' -> braceDepth++
                '}' -> braceDepth--
            }
            if (parenDepth == 0 && bracketDepth == 0 && braceDepth == 0) {
                if (char == '=') return segment(cursor)
                val atWordStart = cursor == segmentStart || stripped[cursor - 1].isWhitespace()
                if (atWordStart) {
                    for (keyword in EXTENSION_SEGMENT_TERMINATORS) {
                        val after = cursor + keyword.length
                        if (
                            stripped.startsWith(keyword, cursor) &&
                            (after >= stripped.length || !(stripped[after].isLetterOrDigit() || stripped[after] == '_'))
                        ) {
                            return segment(cursor)
                        }
                    }
                }
            }
            cursor++
        }
        return segment(stripped.length)
    }

    /**
     * Index just past `.propertyName` in [strippedText], searching
     * after the receiver text first. [strippedText] must come from
     * [ArchitectureTestSupport.stripCommentsAndStrings], which
     * preserves offsets, so the index is valid in the original text
     * too. Null when the name appears nowhere.
     */
    private fun indexAfterReceiverAndPropertyName(
        strippedText: String,
        receiverText: String?,
        propertyName: String,
    ): Int? {
        val receiverEnd =
            receiverText
                ?.let { text -> strippedText.indexOf(text) }
                ?.takeIf { index -> index >= 0 }
                ?.let { index -> index + receiverText.length }
                ?: 0
        val namePattern = Regex("""\.\s*${Regex.escape(propertyName)}(?![A-Za-z0-9_])""")
        val nameMatch = namePattern.find(strippedText, receiverEnd) ?: namePattern.find(strippedText) ?: return null
        return nameMatch.range.last + 1
    }

    /**
     * Initializer-shaped candidate texts of already-stripped [texts], in scan order:
     * the initializer value, the full declaration text for a
     * delegated property (`by lazy { ... }` carries no plain
     * initializer value), and the getter text for a getter-only
     * property. For an extension property the delegate text is cut
     * to the region after the receiver and property name, so the
     * receiver type can never count as a holder token.
     */
    private fun candidateTexts(texts: PropertyTexts): List<String> {
        val delegateText =
            if (texts.isExtension) {
                val start =
                    indexAfterReceiverAndPropertyName(texts.fullText, texts.receiverText, texts.propertyName)
                        ?: texts.fullText.length
                texts.fullText.substring(start.coerceIn(0, texts.fullText.length))
            } else {
                texts.fullText
            }
        return buildList {
            texts.valueText?.let { add(it) }
            if (texts.hasDelegate) add(delegateText)
            texts.getterText?.let { add(it) }
        }
    }

    /**
     * Token scan over already-stripped initializer-shaped [texts]:
     * a token counts when it resolves to the port (alias
     * expansion included), or when it is dotted, its trailing segment
     * is the port's simple name, and the file imports the port — the
     * import makes that trailing-segment match unambiguous. The
     * property's own name token never counts. This one helper backs
     * both the inferred-property fallback and the anonymous-object
     * check.
     */
    private fun initializerTextResolvesToPort(
        texts: List<String>,
        propertyName: String,
        context: TelemetryResolutionContext,
    ): Boolean {
        val fileImportsPort = PORT_FQ_NAME in context.imports.localNameToFqName.values
        return texts.any { text ->
            ArchitectureTestSupport.typeTokens(text).any { token ->
                if (token == propertyName) {
                    false
                } else if (
                    ArchitectureTestSupport.tokenResolvesToAnyTarget(
                        token,
                        context.packageName,
                        context.imports,
                        context.declaredFqNames,
                        context.aliasTargets,
                        setOf(PORT_FQ_NAME),
                    )
                ) {
                    true
                } else {
                    fileImportsPort &&
                        '.' in token &&
                        token.substringAfterLast('.') == PORT_SIMPLE_NAME
                }
            }
        }
    }

    /**
     * True when any already-stripped text in [texts] holds an
     * anonymous object expression whose text token-inspects as the
     * port. The pattern gate runs per text, and only a matched text
     * is token-scanned, so a declared-type property whose getter or
     * delegate merely mentions the port without an anonymous object
     * does not count here.
     */
    private fun anonymousObjectResolvesToPort(
        texts: List<String>,
        propertyName: String,
        context: TelemetryResolutionContext,
    ): Boolean =
        texts
            .filter { text -> ANONYMOUS_OBJECT_PATTERN.containsMatchIn(text) }
            .any { text -> initializerTextResolvesToPort(listOf(text), propertyName, context) }

    /**
     * True when [texts] declares the port as its type, or (with no
     * declared type) token-inspects as the port. An extension
     * property never counts through its receiver type: its
     * declared-type segment is cut from the full text, and with no
     * declared segment the inferred scan runs over the candidate
     * texts (delegate text already cut to after receiver+name). A
     * declared-type property whose initializer, getter, or delegate
     * holds an anonymous object containing the port counts too; the
     * anonymous-object check runs once, after the declared-type
     * check, and only for declared-type properties (inferred
     * properties already scan every candidate text).
     */
    fun propertyResolvesToPort(
        texts: PropertyTexts,
        context: TelemetryResolutionContext,
    ): Boolean {
        // Strip each property text once here; the private stages
        // below tokenize the stripped texts directly and never
        // re-strip on this path.
        val strippedTexts =
            texts.copy(
                fullText = ArchitectureTestSupport.stripCommentsAndStrings(texts.fullText),
                valueText =
                    texts.valueText?.let { ArchitectureTestSupport.stripCommentsAndStrings(it) },
                getterText =
                    texts.getterText?.let { ArchitectureTestSupport.stripCommentsAndStrings(it) },
                declaredTypeText =
                    texts.declaredTypeText?.let { ArchitectureTestSupport.stripCommentsAndStrings(it) },
            )
        val declaredType =
            if (strippedTexts.isExtension) {
                extensionDeclaredTypeTextStripped(
                    strippedTexts.fullText,
                    strippedTexts.receiverText,
                    strippedTexts.propertyName,
                )
            } else {
                strippedTexts.declaredTypeText
            }
        if (declaredType != null && typeResolvesToPortStripped(declaredType, context)) {
            return true
        }
        val candidates = candidateTexts(strippedTexts)
        return if (declaredType != null) {
            anonymousObjectResolvesToPort(candidates, strippedTexts.propertyName, context)
        } else {
            initializerTextResolvesToPort(candidates, strippedTexts.propertyName, context)
        }
    }
}
