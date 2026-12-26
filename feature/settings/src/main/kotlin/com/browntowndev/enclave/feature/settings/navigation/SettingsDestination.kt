package com.browntowndev.enclave.feature.settings.navigation

object SettingsDestination {
    const val GRAPH = "settings_graph"
    const val MAIN = "settings_main"
    const val BYOK_CONFIGURE = "byok_configure"
    const val TTS_CONFIGURE = "tts_configure"
    const val LIVE_VOICE_CONFIGURE = "live_voice_configure"
    const val MEDIA_CONFIGURE = "media_configure"
    const val LOCAL_MODEL_CONFIGURE = "local_model_configure"
    const val BYOK_CUSTOM_HEADERS = "byok_custom_headers"
    const val MODEL_CONFIGURE = "model_configure/{modelType}"
    const val ENABLED_MODELS = "enabled_models"
    const val PROVIDED_MODEL_CONFIGURE = "provided_model_configure/{modelId}"
    const val MODEL_DOWNLOAD = "model_download"
    const val CONNECTORS = "connectors"
    const val CONNECTOR_GITHUB = "connectors/github"
}
