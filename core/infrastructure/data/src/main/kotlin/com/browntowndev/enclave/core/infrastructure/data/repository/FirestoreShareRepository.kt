package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.SharePort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FirestoreShareRepository
    private constructor(
        private val delegate: FirestoreShareRepositoryDelegate,
    ) : SharePort {
        @Inject
        constructor(
            functions: FirebaseFunctions,
            studioRepository: StudioPort,
            tokenPort: ProvidedInferenceTokenPort,
            endpointsPort: ProvidedEndpointsPort,
            okHttpClient: OkHttpClient,
        ) : this(
            delegate =
                FirestoreShareRepositoryDelegate(
                    functions = functions,
                    studioRepository = studioRepository,
                    tokenPort = tokenPort,
                    endpointsPort = endpointsPort,
                    okHttpClient = okHttpClient,
                    snapshotFetcher = HttpShareSnapshotFetcher(endpointsPort),
                ),
        )

        /** Test seam (ENC-1379): injects a fake [ShareSnapshotFetcher] for the fetch path. */
        internal constructor(
            functions: FirebaseFunctions,
            studioRepository: StudioPort,
            tokenPort: ProvidedInferenceTokenPort,
            endpointsPort: ProvidedEndpointsPort,
            okHttpClient: OkHttpClient,
            snapshotFetcher: ShareSnapshotFetcher,
        ) : this(
            delegate =
                FirestoreShareRepositoryDelegate(
                    functions = functions,
                    studioRepository = studioRepository,
                    tokenPort = tokenPort,
                    endpointsPort = endpointsPort,
                    okHttpClient = okHttpClient,
                    snapshotFetcher = snapshotFetcher,
                ),
        )

        override suspend fun shareChat(
            messages: List<Message>,
            chatId: ChatId?,
        ): SharedChat =
            try {
                delegate.shareChatInternal(messages, chatId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw UpstreamProviderException(e.message, e)
            }

        override suspend fun getSharedChat(shareId: String): SharedChat? =
            try {
                delegate.getSharedChatInternal(shareId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw UpstreamProviderException(e.message, e)
            }
    }
