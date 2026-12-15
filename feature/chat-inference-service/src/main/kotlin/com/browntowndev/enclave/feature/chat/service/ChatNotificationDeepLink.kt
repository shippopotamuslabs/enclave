package com.browntowndev.enclave.feature.chat.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs

object ChatNotificationDeepLink {
    const val URI_PATTERN = "enclave://chat/{" + ChatNavArgs.CHAT_ID + "}"

    fun uriStringFor(chatId: ChatId): String = "enclave://chat/${chatId.value}"

    /**
     * PendingIntent opening [chatId] in chat (ENC-390 review): the single
     * construction shared by every chat foreground service in this module,
     * so flags/request-code policy cannot drift between copies.
     */
    fun pendingIntent(
        context: Context,
        chatId: ChatId,
    ): PendingIntent {
        val intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(uriStringFor(chatId))).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                setPackage(context.packageName)
            }
        return PendingIntent.getActivity(
            context,
            chatId.value.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
