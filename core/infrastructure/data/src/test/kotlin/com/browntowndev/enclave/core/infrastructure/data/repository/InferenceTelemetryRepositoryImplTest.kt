package com.browntowndev.enclave.core.infrastructure.data.repository

import app.cash.turbine.test
import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.telemetry.TelemetryTestFixtures
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.Date

class InferenceTelemetryRepositoryImplTest {
    private lateinit var database: FakeEnclaveDatabase
    private lateinit var repository: InferenceTelemetryRepositoryImpl

    @BeforeEach
    fun setup() {
        database = FakeEnclaveDatabase()
        repository =
            InferenceTelemetryRepositoryImpl(
                dao = database.messageInferenceTelemetryDao(),
                messageDao = database.messageDao(),
                clock = Clock.fixed(Instant.parse("2026-05-25T12:00:00Z"), ZoneId.of("UTC")),
                zoneId = ZoneId.of("America/New_York"),
            )
        runBlocking {
            database.chatDao().upsert(
                ChatEntity(
                    id = TelemetryTestFixtures.chat1,
                    name = "Chat",
                    created = Date(),
                    lastModified = Date(),
                    pinned = false,
                ),
            )
            val messageDao = database.messageDao()
            listOf(
                TelemetryTestFixtures.mOpenAi1,
                TelemetryTestFixtures.mAnthropic1,
                TelemetryTestFixtures.mLitert1,
            ).forEach { messageId ->
                messageDao.upsert(
                    MessageEntity(
                        id = messageId,
                        chatId = TelemetryTestFixtures.chat1,
                        content = "Hi",
                        role = com.browntowndev.enclave.domain.model.chat.Role.ASSISTANT,
                    ),
                )
            }
            database.messageInferenceTelemetryDao().insertAll(
                TelemetryTestFixtures.chat1Rows.map { it.toEntity() },
            )
        }
    }

    @Test
    fun `TEL_012 missing cost rows do not get coerced to zero in totals and are counted explicitly`() =
        runTest {
            repository.observeUsageSpendSummary(UsagePeriod.CURRENT_MONTH).test {
                val summary = awaitItem()
                assertEquals(java.math.BigDecimal("0.005500"), summary.totalCostUsd)
                assertEquals(1, summary.missingCostTurnCount)
                val liteRtRow =
                    summary.providerBreakdown.single { it.providerLabel == "LiteRT" }
                assertEquals(null, liteRtRow.totalCostUsd)
                assertEquals(1, liteRtRow.turnCount)
                cancelAndIgnoreRemainingEvents()
            }
        }
}
