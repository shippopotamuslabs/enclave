package com.browntowndev.enclave.feature.chat.mapping

/** User-facing recovery actions offered by the inline chat turn error surface. */
enum class ChatTurnErrorAction {
    OPEN_SETTINGS,
    PICK_ANOTHER_MODEL,
    RETRY,
    UPGRADE,
}
