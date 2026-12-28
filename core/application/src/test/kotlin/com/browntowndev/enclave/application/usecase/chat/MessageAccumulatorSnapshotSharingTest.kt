package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class MessageAccumulatorSnapshotSharingTest {
    @Test
    fun `toSnapshot reuses list references when accumulator collections are unchanged`() {
        val accumulator = populatedAccumulator()

        val first = accumulator.toSnapshot()
        val second = accumulator.toSnapshot()

        assertSame(first.webSearchSources, second.webSearchSources)
        assertSame(first.artifacts, second.artifacts)
        assertSame(first.generatedMediaUris, second.generatedMediaUris)
        assertSame(first.generatedMediaAssetIds, second.generatedMediaAssetIds)
        assertSame(first.generatedMediaTypes, second.generatedMediaTypes)
        assertSame(first.generatedMediaPrompts, second.generatedMediaPrompts)
        assertSame(first.transcriptSegments, second.transcriptSegments)
    }

    @Test
    fun `mutating artifacts reallocates artifacts list and reuses unchanged list references`() {
        val accumulator = populatedAccumulator()
        val first = accumulator.toSnapshot()

        accumulator.artifacts.add(artifact(id = "artifact-2", title = "Second"))
        val second = accumulator.toSnapshot()

        assertNotSame(first.artifacts, second.artifacts)
        assertSame(first.webSearchSources, second.webSearchSources)
        assertSame(first.generatedMediaUris, second.generatedMediaUris)
        assertSame(first.generatedMediaAssetIds, second.generatedMediaAssetIds)
        assertSame(first.generatedMediaTypes, second.generatedMediaTypes)
        assertSame(first.generatedMediaPrompts, second.generatedMediaPrompts)
        assertSame(first.transcriptSegments, second.transcriptSegments)
    }

    @Test
    fun `appendUserSteer opens a new segment and restore round-trips it (ENC-1210)`() {
        val accumulator =
            MessageAccumulator(
                messageId = MessageId("assistant"),
                modelType = ModelType.DEFAULT,
                clock = SystemClock(),
            )
        accumulator.appendContent("first")
        accumulator.appendUserSteer("steer verbatim")
        accumulator.appendContent("second")
        val segments = accumulator.toTranscriptSegments()
        assertEquals(
            listOf(
                MessageTranscriptSegment.AssistantText(ordinal = 0, text = "first"),
                MessageTranscriptSegment.UserSteer(ordinal = 1, verbatim = "steer verbatim"),
                MessageTranscriptSegment.AssistantText(ordinal = 2, text = "second"),
            ),
            segments,
        )

        val restored =
            MessageAccumulator(
                messageId = MessageId("assistant"),
                modelType = ModelType.DEFAULT,
                clock = SystemClock(),
            )
        restored.restoreTranscriptSegments(segments)
        assertEquals(segments, restored.toTranscriptSegments())
    }

    private fun populatedAccumulator(): MessageAccumulator =
        MessageAccumulator(
            messageId = MessageId("assistant"),
            modelType = ModelType.DEFAULT,
            clock = SystemClock(),
        ).apply {
            webSearchSources.add(
                WebSearchSource(
                    messageId = MessageId("assistant"),
                    title = "Source",
                    url = "https://example.com/source",
                    content = "source content",
                ),
            )
            artifacts.add(artifact(id = "artifact-1", title = "First"))
            generatedMediaUris.add("content://media/1")
            generatedMediaAssetIds.add("media-1")
            generatedMediaTypes.add("image")
            generatedMediaPrompts.add("draw it")
            appendContent("answer")
        }

    private fun artifact(
        id: String,
        title: String,
    ): ArtifactGenerationRequest =
        ArtifactGenerationRequest(
            artifactId = id,
            title = title,
            targetFormat = MimeType.PDF,
            content = "content",
        )
}
