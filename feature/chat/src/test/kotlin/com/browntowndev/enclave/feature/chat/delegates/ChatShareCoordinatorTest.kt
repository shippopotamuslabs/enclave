package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.share.ShareFailureException
import com.browntowndev.enclave.application.usecase.share.ShareFailureKind
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.share.ShareOption
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.feature.chat.FakeImportSharedChatUseCase
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.feature.chat.FakeShareChatUseCase
import app.cash.turbine.test
import com.browntowndev.enclave.feature.chat.ShareState
import com.browntowndev.enclave.feature.chat.ShareUiEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatShareCoordinatorTest {
    private val errorHandler = FakeViewModelErrorHandler()

    @Test
    fun onActiveChatChanged_clearsStaleShareUrlCache() =
        runTest {
            val shareChatUseCase =
                FakeShareChatUseCase().apply {
                    result =
                        Result.success(
                            SharedChat(
                                id = "share-1",
                                messages = emptyList(),
                                createdAt = 0,
                                expiresAt = 0,
                                shareUrl = "https://share.example/1",
                            ),
                        )
                }
            val coordinator = ChatShareCoordinator(shareChatUseCase, FakeImportSharedChatUseCase(), errorHandler)
            val chatA = ChatId("chat-a")
            val messageId = MessageId("msg-1")
            val option = ShareOption.SingleTurn(chatA, messageId)

            coordinator.onShareClick(messageId, chatA)
            coordinator.onShareTurn(this, chatA)
            advanceUntilIdle()
            assertTrue(coordinator.shareState.value is ShareState.Success)
            assertEquals(listOf(option), shareChatUseCase.calls)

            coordinator.onActiveChatChanged(ChatId("chat-b"))
            coordinator.onShareClick(messageId, chatA)

            assertEquals(ShareState.ShowingSheet, coordinator.shareState.value)
        }

    private fun sharedChat(messageCount: Int = 2) =
        SharedChat(
            id = "share-1",
            messages =
                List(messageCount) { index ->
                    com.browntowndev.enclave.domain.model.share.SharedMessage("user", "Message $index", index.toLong())
                },
            createdAt = 0,
            expiresAt = 0,
            shareUrl = "",
            sourceChatId = "victim-chat",
        )

    @Test
    fun onLoadSharedChat_stagesPendingImportWithoutImporting() =
        runTest {
            val shareChatUseCase = FakeShareChatUseCase().apply { getSharedChatResult = Result.success(sharedChat()) }
            val importUseCase = FakeImportSharedChatUseCase()
            val coordinator = ChatShareCoordinator(shareChatUseCase, importUseCase, errorHandler)

            coordinator.onLoadSharedChat(this, "share-1", "key")
            advanceUntilIdle()

            assertEquals(ShareState.PendingImportConfirmation(messageCount = 2), coordinator.shareState.value)
            assertTrue(importUseCase.calls.isEmpty())
        }

    @Test
    fun onConfirmSharedChatImport_importsPendingChatAndEmitsImportedChat() =
        runTest {
            val shareChatUseCase = FakeShareChatUseCase().apply { getSharedChatResult = Result.success(sharedChat()) }
            val importUseCase =
                FakeImportSharedChatUseCase().apply { result = ChatId("imported-chat") }
            val coordinator = ChatShareCoordinator(shareChatUseCase, importUseCase, errorHandler)

            coordinator.shareUiEvents.test {
                coordinator.onLoadSharedChat(this, "share-1", "key")
                advanceUntilIdle()

                coordinator.onConfirmSharedChatImport(this)
                advanceUntilIdle()

                assertEquals(ShareUiEvent.ImportedChat("imported-chat"), awaitItem())
                assertEquals(ShareState.Idle, coordinator.shareState.value)
            }
            assertEquals(listOf("share-1"), importUseCase.calls.map { it.id })
        }

    @Test
    fun onCancelSharedChatImport_persistsNothing() =
        runTest {
            val shareChatUseCase = FakeShareChatUseCase().apply { getSharedChatResult = Result.success(sharedChat()) }
            val importUseCase = FakeImportSharedChatUseCase()
            val coordinator = ChatShareCoordinator(shareChatUseCase, importUseCase, errorHandler)

            coordinator.onLoadSharedChat(this, "share-1", "key")
            advanceUntilIdle()
            coordinator.onCancelSharedChatImport()
            coordinator.onConfirmSharedChatImport(this)
            advanceUntilIdle()

            assertEquals(ShareState.Idle, coordinator.shareState.value)
            assertTrue(importUseCase.calls.isEmpty())
        }

    @Test
    fun onConfirmSharedChatImport_doubleConfirm_importsExactlyOnce() =
        runTest {
            val shareChatUseCase = FakeShareChatUseCase().apply { getSharedChatResult = Result.success(sharedChat()) }
            val gate = CompletableDeferred<Unit>()
            val importUseCase =
                FakeImportSharedChatUseCase().apply {
                    result = ChatId("imported-chat")
                    this.gate = gate
                }
            val coordinator = ChatShareCoordinator(shareChatUseCase, importUseCase, errorHandler)

            coordinator.shareUiEvents.test {
                coordinator.onLoadSharedChat(this, "share-1", "key")
                advanceUntilIdle()

                coordinator.onConfirmSharedChatImport(this)
                coordinator.onConfirmSharedChatImport(this)
                runCurrent()
                assertEquals(
                    ShareState.PendingImportConfirmation(messageCount = 2, isImporting = true),
                    coordinator.shareState.value,
                )

                gate.complete(Unit)
                advanceUntilIdle()

                assertEquals(ShareUiEvent.ImportedChat("imported-chat"), awaitItem())
                expectNoEvents()
                assertEquals(ShareState.Idle, coordinator.shareState.value)
            }
            assertEquals(listOf("share-1"), importUseCase.calls.map { it.id })
        }

    @Test
    fun onCancelSharedChatImport_duringInFlightImport_emitsNoImportedChat() =
        runTest {
            val shareChatUseCase = FakeShareChatUseCase().apply { getSharedChatResult = Result.success(sharedChat()) }
            val gate = CompletableDeferred<Unit>()
            val importUseCase =
                FakeImportSharedChatUseCase().apply {
                    result = ChatId("imported-chat")
                    this.gate = gate
                }
            val coordinator = ChatShareCoordinator(shareChatUseCase, importUseCase, errorHandler)

            coordinator.shareUiEvents.test {
                coordinator.onLoadSharedChat(this, "share-1", "key")
                advanceUntilIdle()

                coordinator.onConfirmSharedChatImport(this)
                runCurrent()

                coordinator.onCancelSharedChatImport()
                gate.complete(Unit)
                advanceUntilIdle()

                expectNoEvents()
                assertEquals(ShareState.Idle, coordinator.shareState.value)
            }
            assertTrue(importUseCase.calls.isEmpty())
        }

    @Test
    fun onLoadSharedChat_duringInFlightImport_doesNotClobberImport() =
        runTest {
            val shareChatUseCase = FakeShareChatUseCase().apply { getSharedChatResult = Result.success(sharedChat()) }
            val gate = CompletableDeferred<Unit>()
            val importUseCase =
                FakeImportSharedChatUseCase().apply {
                    result = ChatId("imported-chat")
                    this.gate = gate
                }
            val coordinator = ChatShareCoordinator(shareChatUseCase, importUseCase, errorHandler)

            coordinator.shareUiEvents.test {
                coordinator.onLoadSharedChat(this, "share-1", "key")
                advanceUntilIdle()

                coordinator.onConfirmSharedChatImport(this)
                runCurrent()
                assertEquals(
                    ShareState.PendingImportConfirmation(messageCount = 2, isImporting = true),
                    coordinator.shareState.value,
                )

                // A second load while the import is gated must be ignored:
                // no pending/state clobber, and the first job handle survives.
                coordinator.onLoadSharedChat(this, "share-2", "key")
                advanceUntilIdle()
                assertEquals(
                    ShareState.PendingImportConfirmation(messageCount = 2, isImporting = true),
                    coordinator.shareState.value,
                )

                gate.complete(Unit)
                advanceUntilIdle()

                assertEquals(ShareUiEvent.ImportedChat("imported-chat"), awaitItem())
                expectNoEvents()
                assertEquals(ShareState.Idle, coordinator.shareState.value)

                // The ignored load left no pending import behind to re-confirm.
                coordinator.onConfirmSharedChatImport(this)
                advanceUntilIdle()
                expectNoEvents()
            }
            assertEquals(listOf("share-1"), importUseCase.calls.map { it.id })
        }

    @Test
    fun onConfirmSharedChatImport_importFails_showsErrorAndLeavesNoStrandedPending() =
        runTest {
            val shareChatUseCase = FakeShareChatUseCase().apply { getSharedChatResult = Result.success(sharedChat()) }
            val importUseCase =
                FakeImportSharedChatUseCase().apply {
                    failure = IllegalStateException("persist failed")
                }
            val coordinator = ChatShareCoordinator(shareChatUseCase, importUseCase, errorHandler)

            coordinator.shareUiEvents.test {
                coordinator.onLoadSharedChat(this, "share-1", "key")
                advanceUntilIdle()

                coordinator.onConfirmSharedChatImport(this)
                advanceUntilIdle()

                // Genuine failure stays visible as Error...
                assertEquals(ShareState.Error("persist failed"), coordinator.shareState.value)
                expectNoEvents()

                // ...and no pending import is stranded behind it: a further
                // confirm is a no-op and cannot re-run the failed import.
                coordinator.onConfirmSharedChatImport(this)
                advanceUntilIdle()
                assertEquals(ShareState.Error("persist failed"), coordinator.shareState.value)
                expectNoEvents()
            }
            assertEquals(listOf("share-1"), importUseCase.calls.map { it.id })
        }

    @Test
    fun onLoadSharedChat_staleLoadCompletingAfterImportSettles_doesNotResurrectConfirmation() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val shareChatUseCase =
                FakeShareChatUseCase().apply {
                    // The "slow" load stays in flight until the gate opens;
                    // any other load completes immediately.
                    getSharedChatBehavior = { shareId, _ ->
                        if (shareId == "slow") gate.await()
                        Result.success(sharedChat())
                    }
                }
            val importUseCase =
                FakeImportSharedChatUseCase().apply { result = ChatId("imported-chat") }
            val coordinator = ChatShareCoordinator(shareChatUseCase, importUseCase, errorHandler)

            coordinator.shareUiEvents.test {
                // Slow load launched first, still in flight...
                coordinator.onLoadSharedChat(this, "slow", "key")
                runCurrent()
                // ...a second load completes and stages the confirmation...
                coordinator.onLoadSharedChat(this, "share-1", "key")
                advanceUntilIdle()
                assertEquals(ShareState.PendingImportConfirmation(messageCount = 2), coordinator.shareState.value)

                // ...the user confirms and the import settles.
                coordinator.onConfirmSharedChatImport(this)
                advanceUntilIdle()
                assertEquals(ShareUiEvent.ImportedChat("imported-chat"), awaitItem())
                assertEquals(ShareState.Idle, coordinator.shareState.value)

                // The stale pre-confirm load now completes. It must not
                // resurrect the confirmation dialog or a pending import.
                gate.complete(Unit)
                advanceUntilIdle()
                assertEquals(ShareState.Idle, coordinator.shareState.value)
                expectNoEvents()

                coordinator.onConfirmSharedChatImport(this)
                advanceUntilIdle()
                assertEquals(ShareState.Idle, coordinator.shareState.value)
                expectNoEvents()
            }
            assertEquals(listOf("share-1"), importUseCase.calls.map { it.id })
        }

    @Test
    fun onLoadSharedChat_nullResult_showsErrorAndImportsNothing() =
        runTest {
            val shareChatUseCase = FakeShareChatUseCase().apply { getSharedChatResult = Result.success(null) }
            val importUseCase = FakeImportSharedChatUseCase()
            val coordinator = ChatShareCoordinator(shareChatUseCase, importUseCase, errorHandler)

            coordinator.onLoadSharedChat(this, "share-1", "bad-key")
            advanceUntilIdle()

            assertTrue(coordinator.shareState.value is ShareState.Error)
            assertTrue(importUseCase.calls.isEmpty())
        }

    @Test
    fun onShareFullChat_typedNetworkFailure_mapsCopyAndReportsExpected() =
        runTest {
            val cause = RuntimeException("timeout")
            val shareChatUseCase =
                FakeShareChatUseCase().apply {
                    result =
                        Result.failure(
                            ShareFailureException(
                                ShareFailureKind.NETWORK,
                                cause,
                            ),
                        )
                }
            val coordinator = ChatShareCoordinator(shareChatUseCase, FakeImportSharedChatUseCase(), errorHandler)
            val chatId = ChatId("chat-a")

            coordinator.onShareClick(MessageId("msg-1"), chatId)
            coordinator.onShareFullChat(this, chatId)
            advanceUntilIdle()

            assertEquals(
                ShareState.Error("Check your internet connection and try again."),
                coordinator.shareState.value,
            )
            assertEquals(1, errorHandler.handledRequests.size)
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.share.create", request.operationName)
            assertEquals(
                FailureClassification.EXPECTED,
                request.classification,
            )
            assertEquals("Check your internet connection and try again.", request.userMessage)
            assertEquals(OperationErrorType.NETWORK_OFFLINE, request.errorType)
            assertEquals(cause, request.cause)
        }

    @Test
    fun onLoadSharedChat_untypedFailure_mapsGenericCopy() =
        runTest {
            val shareChatUseCase =
                FakeShareChatUseCase().apply {
                    getSharedChatResult = Result.failure(IllegalStateException("boom NET-1"))
                }
            val coordinator = ChatShareCoordinator(shareChatUseCase, FakeImportSharedChatUseCase(), errorHandler)

            coordinator.onLoadSharedChat(this, "share-1", "key")
            advanceUntilIdle()

            assertEquals(
                ShareState.Error("Couldn't share this conversation. Please try again."),
                coordinator.shareState.value,
            )
            assertEquals("chat.share.load", errorHandler.handledRequests.single().operationName)
        }
}
