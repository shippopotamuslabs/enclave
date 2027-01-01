package com.browntowndev.enclave.domain.model.cac

/**
 * One todo entry in a CAC session's folded state. The daemon treats the
 * per-item status as a free-form string ("pending", "in_progress", "done", ...),
 * so no enum is imposed here.
 */
data class CacTodoItem(
    val text: String,
    val status: String = DEFAULT_STATUS,
) {
    val isDone: Boolean
        get() = status == STATUS_DONE

    val isInProgress: Boolean
        get() = status == STATUS_IN_PROGRESS

    companion object {
        const val DEFAULT_STATUS = "pending"
        const val STATUS_DONE = "done"
        const val STATUS_IN_PROGRESS = "in_progress"

        /**
         * Builds a todo the way the daemon fold normalizes raw entries:
         * a bare text entry (or a blank/missing status) becomes "pending".
         */
        fun normalized(
            text: String,
            status: String? = null,
        ): CacTodoItem = CacTodoItem(text = text, status = status?.takeIf { it.isNotBlank() } ?: DEFAULT_STATUS)
    }
}
