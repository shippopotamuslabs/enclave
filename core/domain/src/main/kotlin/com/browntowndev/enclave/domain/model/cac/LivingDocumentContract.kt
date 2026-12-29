package com.browntowndev.enclave.domain.model.cac

/**
 * Replacement context for an edit session: the item being replaced plus its
 * last saved state and declared schema (ENC-1094). Rendered by
 * [LivingDocumentContract.sessionContextText] into the session contract file.
 */
data class LivingDocumentEditContext(
    val replacesItemId: String,
    val currentStateJson: String? = null,
    val schemaJson: String? = null,
    /** Title of the replaced document (ENC-1093), so guidance names what is edited. */
    val title: String = "",
)

/**
 * The one living-document authoring contract (ENC-1094), owned by the host.
 * The lifecycle service writes [CONTRACT_TEXT] into every new CAC session at
 * [CONTRACT_PATH]; tool descriptions and prompts reference that file instead
 * of restating it. Sanctioned domain exception to wire-format ownership
 * (contracts/ARCHITECTURE_RULES.md): the text is the host contract surface
 * every other surface points at.
 */
object LivingDocumentContract {
    /** Session-workspace path the host writes the contract to at bind time. */
    const val CONTRACT_PATH: String = ".enclave/living-contract.md"

    /** Saved-state payloads above this size are omitted from the session context. */
    const val MAX_CONTEXT_JSON_CHARS: Int = 512 * 1024

    const val CONTRACT_TEXT: String =
        "# Living document contract (Enclave host guidance)\n" +
            "\n" +
            "Applies to every HTML document this session delivers to the user's Library.\n" +
            "\n" +
            "## State bridge\n" +
            "- The viewer injects window.CACBridge. Call window.CACBridge.getState() on load:\n" +
            "  it synchronously returns the saved state object ({} the first time).\n" +
            "- Persist changes with await window.CACBridge.setState(state). State is one\n" +
            "  JSON object, at most 512KB; writes beyond that (or non-object state) are\n" +
            "  dropped. Call setState on every change; the host saves it debounced,\n" +
            "  last write wins.\n" +
            "- Never use localStorage, sessionStorage, indexedDB, openDatabase,\n" +
            "  document.cookie, or caches: nothing persists there. Never invent other\n" +
            "  persistence APIs. One-time previews do not persist state at all.\n" +
            "\n" +
            "## One self-contained file\n" +
            "- A living HTML document is one file: CSS and JS inline, images as data: URIs\n" +
            "  or generated in-page. No external or relative references; the Library item\n" +
            "  is the single file and sibling references render broken.\n" +
            "\n" +
            "## State schema\n" +
            "- Declare exactly one schema block:\n" +
            "  <script type=\"application/json\" data-cac-state-schema>" +
            "{\"version\":1,\"keys\":{\"<key>\":{\"type\":\"string|number|boolean|array|object\"," +
            "\"default\":<value>}}}</script>\n" +
            "  Declare it for the on-device publish validator. The block's version is the\n" +
            "  manifest entry's schema_version; schema_hash is the publisher-computed\n" +
            "  digest of the block (validator-defined).\n" +
            "\n" +
            "## Deliverables and updates\n" +
            "- Move finished deliverables into outbox/ so they return to the Library.\n" +
            "- To update an existing document, write outbox/outbox-manifest.json with exactly\n" +
            "  this root shape (no extra keys):\n" +
            "  {\"version\":1,\"items\":[{\"filename\":\"<new file>\"," +
            "\"replaces_item_id\":\"<existing LibraryItem id>\"}]}\n" +
            "  The filename must match the delivered file exactly. Add schema_version,\n" +
            "  schema_hash, and migrations {renames, drops, defaults} when the schema changes.\n" +
            "- Keep existing state keys, or migrate them in load code. Renaming a key\n" +
            "  orphans saved state.\n"

    /**
     * Session-specific section for an edit session (ENC-1094): the item being
     * replaced, its last saved state, and its declared schema, fenced so
     * page-authored JSON cannot become instruction-shaped markdown. Null when
     * the id is blank (a brand-new document).
     */
    fun sessionContextText(context: LivingDocumentEditContext?): String? {
        val itemId = context?.replacesItemId?.lineSequence()?.firstOrNull()?.trim().orEmpty()
        if (itemId.isEmpty()) return null
        return buildString {
            append("\n## This session replaces a document\n")
            append("- replaces_item_id: $itemId\n")
            val title = context?.title?.lineSequence()?.firstOrNull()?.trim().orEmpty()
            if (title.isNotEmpty()) append("- Document title: $title\n")
            appendFencedJson("- Current saved state", context?.currentStateJson)
            appendFencedJson("- Existing schema", context?.schemaJson)
            append(
                "Keep the keys above unless you migrate them in load code and declare " +
                    "the migrations in the manifest entry.\n",
            )
        }
    }

    private fun StringBuilder.appendFencedJson(
        label: String,
        json: String?,
    ) {
        if (json.isNullOrBlank()) return
        append("$label:\n")
        if (json.length > MAX_CONTEXT_JSON_CHARS) {
            append("(omitted: exceeds the 512KB guidance limit)\n")
            return
        }
        append("```json\n")
        append(json.trim())
        append("\n```\n")
    }

    /** Full file content for one session: base contract plus optional edit context. */
    fun fileContentFor(context: LivingDocumentEditContext?): String = CONTRACT_TEXT + (sessionContextText(context) ?: "")
}
