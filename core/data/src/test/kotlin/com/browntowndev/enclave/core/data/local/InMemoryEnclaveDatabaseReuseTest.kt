package com.browntowndev.enclave.core.data.local

import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
import org.junit.jupiter.api.extension.ExtendWith
import tech.apter.junit.jupiter.robolectric.RobolectricExtension

/**
 * The class-scoped database is one instance, and the second test sees an
 * empty table after the first test wrote a row (ENC-400).
 */
@ExtendWith(RobolectricExtension::class, InMemoryEnclaveDatabaseExtension::class)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
@Tag("slow")
class InMemoryEnclaveDatabaseReuseTest : InMemoryEnclaveDatabaseTest() {
    @Test
    @Order(1)
    fun firstTestKeepsTheOpenDatabaseAndARow() =
        runTest {
            val database = currentInMemoryEnclaveDatabase()
            shared = database
            database.apiCredentialsDao().upsert(
                ApiCredentialsEntity(
                    id = ApiCredentialsId(ROW_ID),
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "shared",
                    displayName = "shared",
                ),
            )
        }

    @Test
    @Order(2)
    fun secondTestReusesThatDatabaseAndSeesItCleared() =
        runTest {
            val database = currentInMemoryEnclaveDatabase()
            assertSame(shared, database)
            assertNull(database.apiCredentialsDao().getById(ApiCredentialsId(ROW_ID)))
        }

    companion object {
        private const val ROW_ID = "enc-400-reuse"
        private var shared: EnclaveDatabase? = null
    }
}
