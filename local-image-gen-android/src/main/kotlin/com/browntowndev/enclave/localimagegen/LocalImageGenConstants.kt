package com.browntowndev.enclave.localimagegen

/** Public JNI mode and memory-policy tokens for callers outside this module. */
object LocalImageGenConstants {
    const val MODE_TXT2IMG = 0
    const val MODE_IMG2IMG = 1

    const val MEMORY_POLICY_FULL = 0
    const val MEMORY_POLICY_LOW_RAM = 1

    /**
     * Native generate result codes, mirroring `enclave_diffusion.h`
     * (ENC-946). [RESULT_INIT_FAILED] means a model component (tokenizer,
     * CLIP, UNet, VAE) could not be loaded or initialized for the pack;
     * backends surface it as an exceptional engine-unavailable failure,
     * distinct from a mid-generation [RESULT_FAILED].
     */
    const val RESULT_OK = 0
    const val RESULT_FAILED = -1
    const val RESULT_INIT_FAILED = -2
}
