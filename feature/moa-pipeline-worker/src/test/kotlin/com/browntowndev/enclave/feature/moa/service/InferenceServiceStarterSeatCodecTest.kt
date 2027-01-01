package com.browntowndev.enclave.feature.moa.service

import android.content.Intent
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-623 R1 intent-codec round-trips: createStartIntent encodes seat
 * overrides, decodeSeatOverrides must reproduce Local/Api/Provided kinds
 * exactly and fail closed (drop + log) on missing/unknown kinds.
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
class InferenceServiceStarterSeatCodecTest {
    private val starter = InferenceServiceStarter(RuntimeEnvironment.getApplication())

    private fun roundTrip(overrides: Map<ModelType, ChatModelOverride>) =
        decodeSeatOverrides(
            starter.createStartIntent(
                chatId = "chat-1",
                userMessage = "hello",
                extras = InferenceServiceStartExtras(seatOverrides = overrides),
            ),
        )

    @Test
    fun localApiProvidedRoundTripThroughIntent() {
        val overrides =
            mapOf(
                ModelType.DRAFT_ONE to
                    ChatModelOverride.Local(LocalModelConfigurationId("local-1"), "Local One"),
                ModelType.DRAFT_TWO to
                    ChatModelOverride.Api(ApiModelConfigurationId("api-1"), "Api One"),
                ModelType.MAIN to
                    ChatModelOverride.Provided(ProvidedModelConfigurationId("prov-1"), "Prov One"),
                ModelType.FINAL_SYNTHESIS to
                    ChatModelOverride.Local(LocalModelConfigurationId("local-2"), "Local Two"),
            )

        assertEquals(overrides, roundTrip(overrides))
    }

    @Test
    fun missingKindWithConfigIdDropsSeatInsteadOfDecodingAsApi() {
        val intent =
            starter.createStartIntent(chatId = "chat-1", userMessage = "hello")
        intent.putExtra(seatExtraKey(ModelType.MAIN), "orphan-config")
        intent.putExtra(seatNameExtraKey(ModelType.MAIN), "Orphan")

        assertTrue(decodeSeatOverrides(intent).isEmpty())
    }

    @Test
    fun unknownKindWithConfigIdDropsSeatInsteadOfDecodingAsApi() {
        val intent =
            starter.createStartIntent(chatId = "chat-1", userMessage = "hello")
        intent.putExtra(seatExtraKey(ModelType.DRAFT_ONE), "orphan-config")
        intent.putExtra(seatKindExtraKey(ModelType.DRAFT_ONE), "carrier-pigeon")
        intent.putExtra(seatNameExtraKey(ModelType.DRAFT_ONE), "Orphan")

        assertTrue(decodeSeatOverrides(intent).isEmpty())
    }

    @Test
    fun droppedSeatIsLoggedAndValidSeatsStillDecode() =
        withRecordingDebugLog { logging ->
            val intent =
                starter.createStartIntent(
                    chatId = "chat-1",
                    userMessage = "hello",
                    extras =
                        InferenceServiceStartExtras(
                            seatOverrides =
                                mapOf(
                                    ModelType.FINAL_SYNTHESIS to
                                        ChatModelOverride.Api(ApiModelConfigurationId("api-9"), "Api Nine"),
                                ),
                        ),
                )
            intent.putExtra(seatExtraKey(ModelType.MAIN), "orphan-config")

            val decoded = decodeSeatOverrides(intent)

            assertEquals(
                mapOf(
                    ModelType.FINAL_SYNTHESIS to
                        ChatModelOverride.Api(ApiModelConfigurationId("api-9"), "Api Nine"),
                ),
                decoded,
            )
            assertTrue(
                logging.warningCalls.any { (_, message) -> "Dropping seat override" in message },
                "expected a drop warning, got ${logging.warningCalls}",
            )
        }

    @Test
    fun nonSeatKeysDoNotRoundTrip() {
        // Documented asymmetry: the encoder writes any ModelType key, the
        // decoder reads only the four seat slots.
        val overrides =
            mapOf(
                ModelType.DEFAULT to
                    ChatModelOverride.Local(LocalModelConfigurationId("local-x"), "Local X"),
            )

        assertTrue(roundTrip(overrides).isEmpty())
    }

    @Test
    fun emptyOverridesDecodeEmpty() {
        val intent: Intent = starter.createStartIntent(chatId = "chat-1", userMessage = "hello")

        assertTrue(decodeSeatOverrides(intent).isEmpty())
    }
}
