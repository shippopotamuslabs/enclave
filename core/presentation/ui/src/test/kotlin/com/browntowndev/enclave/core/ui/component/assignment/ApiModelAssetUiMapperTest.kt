package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DeepSeekEndpoint
import com.browntowndev.enclave.domain.model.inference.ZaiEndpoint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ApiModelAssetUiMapperTest {
    private val mapper = ApiModelAssetUiMapper()

    @Test
    fun `legacy deepseek url migrates to official endpoint when mapped`() {
        val mapped = mapper.map(asset(ApiProvider.DEEPSEEK, "https://proxy.example/v1"))

        assertEquals(DeepSeekEndpoint.OFFICIAL.baseUrl, mapped.baseUrl)
    }

    @Test
    fun `legacy zai url migrates to public endpoint when mapped`() {
        val mapped = mapper.map(asset(ApiProvider.ZAI, ZaiEndpoint.LEGACY_ANTHROPIC_COMPAT_BASE_URL))

        assertEquals(ZaiEndpoint.PUBLIC.baseUrl, mapped.baseUrl)
    }

    @Test
    fun `zai coding preset survives mapping and missing url falls back to provider default`() {
        assertEquals(
            ZaiEndpoint.CODING.baseUrl,
            mapper.map(asset(ApiProvider.ZAI, ZaiEndpoint.CODING.baseUrl)).baseUrl,
        )
        assertEquals(
            ApiProvider.OPENAI.defaultBaseUrl(),
            mapper.map(asset(ApiProvider.OPENAI, null)).baseUrl,
        )
    }

    private fun asset(
        provider: ApiProvider,
        baseUrl: String?,
    ): ApiModelAsset =
        ApiModelAsset(
            credentials =
                ApiCredentials(
                    id = ApiCredentialsId("cred-1"),
                    displayName = provider.displayName,
                    provider = provider,
                    baseUrl = baseUrl,
                    credentialAlias = "alias",
                ),
            configurations = emptyList(),
        )
}
