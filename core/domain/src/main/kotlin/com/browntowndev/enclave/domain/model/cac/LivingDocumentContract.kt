package com.browntowndev.enclave.domain.model.cac

/**
 * The one living-document authoring contract (ENC-1094), owned by the host.
 * The lifecycle service writes [CONTRACT_TEXT] into every new CAC session at
 * [CONTRACT_PATH]; tool descriptions and prompts reference that file instead
 * of restating it. Session-specific context (the item being replaced, its
 * saved state and schema) is appended by [sessionContextText] when an edit
 * session is started (ENC-1093/ENC-1096 callers).
 */
object LivingDocumentContract {
    /** Session-workspace path the host writes the contract to at bind time. */
    const val CONTRACT_PATH: String = ".enclave/living-contract.md"

    const val CONTRACT_TEXT: String =
        "# Living document contract (Enclave host guidance)\n" +
            "\n" +
            "Applies to every HTML document this session delivers to the user's Library.\n" +
            "\n" +
            "## State bridge\n" +
            "- The viewer injects window.CACBridge. Call window.CACBridge.getState() on load:\n" +
            "  it synchronously returns the saved state object ({} the first time).\n" +
            "- Persist changes with await window.CACBridge.setState(state). State is one\n" +
            "  JSON object. Call setState on every change; the host saves it debounced,\n" +
            "  last write wins.\n" +
            "- Never use localStorage, sessionStorage, indexedDB, openDatabase,\n" +
            "  document.cookie, or caches: nothing persists there. Never invent other\n" +
            "  persistence APIs.\n" +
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
            "  The on-device publish validator enforces it (ENC-1096).\n" +
            "\n" +
            "## Deliverables and updates\n" +
            "- Move finished deliverables into outbox/ so they return to the Library.\n" +
            "- To update an existing document, add an entry to outbox/outbox-manifest.json:\n" +
            "  {\"filename\":\"<new file>\",\"replaces_item_id\":\"<existing LibraryItem id>\"}\n" +
            "  (add schema_version, schema_hash, and migrations when the schema changes).\n" +
            "- Keep existing state keys, or migrate them in load code. Renaming a key\n" +
            "  orphans saved state.\n"

    /**
     * Session-specific section for an edit session: the item being replaced,
     * its last saved state, and its declared schema. Null when no replacement
     * context applies (a brand-new document).
     */
    fun sessionContextText(
        replacesItemId: String?,
        currentStateJson: String?,
        schemaJson: String?,
    ): String? {
        if (replacesItemId.isNullOrBlank()) return null
        return buildString {
            append("\n## This session replaces a document\n")
            append("- replaces_item_id: $replacesItemId\n")
            if (!currentStateJson.isNullOrBlank()) {
                append("- Current saved state: $currentStateJson\n")
            }
            if (!schemaJson.isNullOrBlank()) {
                append("- Existing schema: $schemaJson\n")
            }
            append(
                "Keep the keys above unless you migrate them in load code and declare " +
                    "the migrations in the manifest entry.\n",
            )
        }
    }

    /** Full file content for one session: base contract plus optional edit context. */
    fun fileContentFor(sessionContext: String?): String = CONTRACT_TEXT + (sessionContext ?: "")
}
