package com.browntowndev.enclave.localimagegen

import com.browntowndev.enclave.core.support.debuglog.DebugLog

/**
 * JNI surface for the Enclave in-process diffusion engine (QNN + MNN CLIP).
 *
 * Probe return codes: 0 = not packaged, 1 = partial, 2 = ready.
 * Generate return codes: 0 = success, negative = failure (see logcat).
 */
internal object LocalImageGenNative {
    private const val TAG = "LocalImageGenNative"

    /** True only when `liblocal_image_gen_jni.so` loaded; false on ABIs it is not built for (e.g. x86_64 emulator). */
    var isLoaded: Boolean = false
        private set

    init {
        // Vendor lib only — do not bundle libcdsprpc.so in jniLibs (HIDL deps live in vendor ns).
        try {
            System.loadLibrary("cdsprpc")
        } catch (e: UnsatisfiedLinkError) {
            DebugLog.e(TAG, "Failed to load vendor libcdsprpc.so", e)
        }
        try {
            System.loadLibrary("local_image_gen_jni")
            isLoaded = true
        } catch (e: UnsatisfiedLinkError) {
            DebugLog.e(TAG, "Failed to load liblocal_image_gen_jni.so", e)
        }
    }

    external fun nativeInit(
        nativeLibraryDir: String,
        qnnRuntimeDir: String,
    )

    external fun nativeProbeQnn(): Int

    external fun nativeProbeMnn(): Int

    // ENC-1431: JNI external signature mirrors the native C generation interface; grouping would change the JNI ABI.
    @Suppress("LongParameterList")
    external fun nativeGenerateQnn(
        modelDir: String,
        prompt: String,
        negativePrompt: String?,
        width: Int,
        height: Int,
        steps: Int,
        cfgScale: Float,
        scheduler: String,
        seed: Long,
        outputPath: String,
        mode: Int,
        denoiseStrength: Float,
        initImagePath: String?,
        memoryPolicy: Int,
    ): Int

    // ENC-1431: JNI external signature mirrors the native C generation interface; grouping would change the JNI ABI.
    @Suppress("LongParameterList")
    external fun nativeGenerateMnn(
        modelDir: String,
        prompt: String,
        negativePrompt: String?,
        width: Int,
        height: Int,
        steps: Int,
        cfgScale: Float,
        scheduler: String,
        seed: Long,
        outputPath: String,
        mode: Int,
        denoiseStrength: Float,
        initImagePath: String?,
        memoryPolicy: Int,
    ): Int

    external fun nativeCancel()

    /** Error text from the most recent failed generate call, or null after success. */
    external fun nativeGetLastGenerationError(): String?

    external fun nativeGetGenerationProgress(): IntArray?

    external fun nativeOnTrimMemory(level: Int)
}
