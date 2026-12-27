package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.TypeConverter
import com.browntowndev.enclave.domain.model.chat.MessageState

/**
 * Type converters for Room to convert MessageState enum to/from String.
 */
class MessageStateConverters {
    @TypeConverter
    fun fromMessageState(messageState: MessageState): String = messageState.name

    @TypeConverter
    fun toMessageState(value: String): MessageState =
        MessageState.entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
            ?: MessageState.PROCESSING
}
