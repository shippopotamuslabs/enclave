package com.browntowndev.enclave.domain.model.inference

internal object LibraryToolDefinitions {
    val SEARCH_LIBRARY =
        ToolDefinition(
            name = "search_library",
            categories = listOf(ToolCategory.LIBRARY),
            description =
                "Search the user's saved Library documents by title and extracted text. " +
                    "Use when the user refers to a document saved earlier ('update my budget doc', " +
                    "'that report from last week') or asks what documents exist. Returns ranked " +
                    "candidates with item ids, titles, and scores. When the top candidates are " +
                    "close, the result says so: list the candidate titles for the user and ask " +
                    "which one they mean, or attach none yet. To open a document in this chat, " +
                    "call attach_library_document with the chosen item id.",
            parametersClass = SearchLibraryParams::class,
            displayName = "Searching library...",
            catalogAliases =
                listOf(
                    "find_library_document",
                    "search_saved_documents",
                    "find_saved_document",
                    "library_document_search",
                ),
        )

    val LIST_LIBRARY_DOCUMENTS =
        ToolDefinition(
            name = "list_library_documents",
            categories = listOf(ToolCategory.LIBRARY),
            description =
                "List the user's saved Library documents, newest update first, with item " +
                    "ids and titles. Use to browse saved documents or when a search returned " +
                    "nothing. To open a document in this chat, call attach_library_document with " +
                    "its item id.",
            parametersClass = ListLibraryDocumentsParams::class,
            displayName = "Listing documents...",
            catalogAliases =
                listOf(
                    "list_saved_documents",
                    "newest_documents",
                    "my_documents",
                    "browse_library",
                ),
        )

    val ATTACH_LIBRARY_DOCUMENT =
        ToolDefinition(
            name = "attach_library_document",
            categories = listOf(ToolCategory.LIBRARY),
            prerequisites = setOf("search_library", "list_library_documents"),
            description =
                "Attach a saved Library document to this chat by item id, from search_library or " +
                    "list_library_documents. Attach before generating a replacement: the document " +
                    "card appears in the chat and a bounded excerpt of its text (which may be " +
                    "empty) enters your context. Generating a replacement document in this chat " +
                    "updates the attached document in place. The result returns the picked title " +
                    "so you can name it for the user, e.g. 'Updating: <title>'.",
            parametersClass = AttachLibraryDocumentParams::class,
            displayName = "Attaching document...",
            catalogAliases =
                listOf(
                    "open_library_document",
                    "attach_document",
                    "load_library_document",
                ),
        )
}
