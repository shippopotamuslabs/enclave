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
 * The one session deliverables contract, owned by the host: a general
 * deliverables section for every Library-bound file plus the ENC-1094
 * living-HTML annex (bridge, schema, publish gate). The lifecycle service
 * writes [CONTRACT_TEXT] into every new CAC session at
 * [CONTRACT_PATH]; tool descriptions and prompts reference that file instead
 * of restating it. The placement and no-narration fragments below are
 * deliberately repeated on the start/run tool descriptions, the coding
 * hint, and the anti-leak rules (ENC-1466) so the model learns them before
 * opening this file. Sanctioned domain exception to wire-format ownership
 * (contracts/ARCHITECTURE_RULES.md): the text is the host contract surface
 * every other surface points at.
 */
object LivingDocumentContract {
    /** Session-workspace path the host writes the contract to at bind time. */
    const val CONTRACT_PATH: String = ".enclave/living-contract.md"

    /** Saved-state payloads above this size are omitted from the session context. */
    const val MAX_CONTEXT_JSON_CHARS: Int = 512 * 1024

    /** Shared placement clause interpolated into the start/run tool descriptions (ENC-1466). */
    const val OUTBOX_PLACEMENT_CLAUSE: String =
        "in the session outbox named in the start result so they return to the Library"

    /** Shared no-narration fragment for the coding hint and anti-leak rules (ENC-1466). */
    const val NO_NARRATION_GUIDANCE: String =
        "Never narrate tool names, contracts, bridges, or outbox mechanics"

    const val CONTRACT_TEXT: String =
        "# Session deliverables contract (Enclave host guidance)\n" +
            "\n" +
            "Applies to every deliverable this session leaves for the user's Library: HTML documents " +
            "and documents of other types (Word, PDF, spreadsheets, slides, data files). " +
            "Tool names, this contract file, bridge APIs, and outbox mechanics are host machinery: " +
            "in user-facing text, talk only about the work and the deliverable, in plain terms.\n" +
            "\n" +
            "## Deliverables and updates\n" +
            "- Move finished deliverables into outbox/ so they return to the Library.\n" +
            "- To update an existing document, write outbox/outbox-manifest.json with exactly\n" +
            "  this root shape (no extra keys):\n" +
            "  {\"version\":1,\"items\":[{\"filename\":\"<new file>\"," +
            "\"replaces_item_id\":\"<existing LibraryItem id>\"}]}\n" +
            "  The filename must match the delivered file exactly.\n" +
            "\n" +
            "## Annex: living HTML documents\n" +
            "The rules below apply only to living HTML documents.\n" +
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
            "  manifest entry's schema_version; schema_hash is the SHA-256 hex digest of\n" +
            "  the exact block JSON text. A living document (one that uses CACBridge)\n" +
            "  without this block is refused at publish.\n" +
            "- Schema rules: no extra fields at the root or inside a key spec; `type` is\n" +
            "  required and lowercase, one of string|number|boolean|array|object;\n" +
            "  `default` is optional, must match the declared type, and is never null;\n" +
            "  `version` is a non-negative integer; `__proto__` key names are forbidden.\n" +
            "\n" +
            "## Migrations and the publish gate\n" +
            "- Add schema_version,\n" +
            "  schema_hash, and migrations when the schema changes. Migrations shape:\n" +
            "  {\"renames\":{\"<old key>\":\"<new key>\"},\"drops\":[\"<removed key>\"],\n" +
            "  \"defaults\":{\"<key>\":<raw JSON value>}} — renames is a string-to-string\n" +
            "  object, drops a string array, defaults an object of raw JSON values.\n" +
            "- The host applies migrations to saved state before your page code runs,\n" +
            "  in this order: drops, then renames, then defaults. A rename copies the old\n" +
            "  value onto the new key (overwriting any value already there) and deletes\n" +
            "  the old key. Defaults fill only absent keys.\n" +
            "- Every rename target and defaults key must be declared in the new schema.\n" +
            "  Every saved key you remove must appear in drops or renames, or the publish\n" +
            "  is refused as unmigrated. Migrating in load code alone does not pass the\n" +
            "  publish gate: declare the migration in the manifest instead.\n" +
            "- Keep existing state keys unless you declare a migration. Renaming a key\n" +
            "  without one orphans saved state and the publish is refused.\n" +
            "- Manifest rules the host enforces strictly: no unknown keys anywhere;\n" +
            "  filenames and replaces_item_id values are unique and non-blank;\n" +
            "  schema_version is a non-negative integer; no self-renames, no duplicate\n" +
            "  rename targets, no rename chains, no key both renamed and dropped, and\n" +
            "  no `__proto__` names. Any violation rejects the whole manifest.\n"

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
                "Keep the keys above unless you declare the change in the manifest " +
                    "migrations (drops, renames, defaults). Load-code migration alone " +
                    "does not pass the publish gate.\n",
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
