package com.browntowndev.enclave.application.usecase
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import org.junit.jupiter.api.Assertions

/**
 * Fake implementation of TransactionProviderPort for testing.
 * Allows verifying transaction boundaries and simulating transaction failures.
 */
class FakeTransactionProvider : TransactionProviderPort {
    private var transactionCount = 0
    private var shouldThrowInTransaction = false

    override suspend fun <T> runInTransaction(block: suspend () -> T): T {
        if (shouldThrowInTransaction) {
            throw RuntimeException("Simulated transaction failure")
        }
        transactionCount++
        return block()
    }

    fun getTransactionCount(): Int = transactionCount

    fun verifyTransactionCalled(times: Int) {
        Assertions.assertEquals(times, transactionCount)
    }

    fun setShouldThrowInTransaction(shouldThrow: Boolean) {
        shouldThrowInTransaction = shouldThrow
    }

    fun reset() {
        transactionCount = 0
        shouldThrowInTransaction = false
    }
}
