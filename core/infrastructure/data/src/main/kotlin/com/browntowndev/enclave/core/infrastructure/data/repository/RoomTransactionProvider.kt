package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.room.withTransaction
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Room implementation of TransactionProviderPort.
 * Uses Room's withTransaction to ensure atomic execution of database operations.
 *
 * This implementation wraps the Room database's transaction mechanism,
 * providing a clean abstraction that the domain layer can use without
 * knowing about Room-specific APIs.
 */
@Singleton
class RoomTransactionProvider
    @Inject
    constructor(
        private val database: EnclaveDatabase,
    ) : TransactionProviderPort {
        /**
         * Executes the given suspend function within a Room transaction.
         * If any exception is thrown, the transaction will be rolled back automatically.
         *
         * @param T The return type of the block
         * @param block The suspend function to execute within the transaction
         * @return The result of the block
         */
        override suspend fun <T> runInTransaction(block: suspend () -> T): T =
            database.withTransaction {
                block()
            }
    }
