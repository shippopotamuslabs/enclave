package com.browntowndev.enclave.core.infrastructure.data.local

import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDaoPersist

fun EnclaveDatabase.messageDao(): MessageDao {
    val commands = messageCommandDao()
    val syncCommands = messageSyncCommandDao()
    return MessageDao(
        query = messageQueryDao(),
        command = commands,
        syncCommand = syncCommands,
        persist = MessageDaoPersist(database = this, commands, syncCommands),
    )
}
