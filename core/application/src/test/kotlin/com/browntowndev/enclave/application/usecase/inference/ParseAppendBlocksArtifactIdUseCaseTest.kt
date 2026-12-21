package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.util.ParseOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ParseAppendBlocksArtifactIdUseCaseTest {
    private val useCase = ParseAppendBlocksArtifactIdUseCase()

    @Test
    fun `execute returns Parsed for a present artifactId`() {
        val outcome = useCase.execute("""{"artifactId":"artifact-42","status":"success"}""")

        assertEquals(ParseOutcome.Parsed("artifact-42"), outcome)
    }

    @Test
    fun `execute returns NotThisFormat when no usable artifactId is present`() {
        assertEquals(ParseOutcome.NotThisFormat, useCase.execute(null))
        assertEquals(ParseOutcome.NotThisFormat, useCase.execute("""{"status":"success"}"""))
        assertEquals(ParseOutcome.NotThisFormat, useCase.execute("""{"artifactId":"  "}"""))
        assertEquals(ParseOutcome.NotThisFormat, useCase.execute("not json"))
    }
}
