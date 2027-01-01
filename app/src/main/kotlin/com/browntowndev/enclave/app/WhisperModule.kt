package com.browntowndev.enclave.app

import android.os.Build
import com.browntowndev.enclave.application.port.inference.WhisperInferencePort
import com.browntowndev.enclave.core.crashboundary.BoundarySite
import com.browntowndev.enclave.core.crashboundary.CrashBoundary
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.inference.UtilityOnnxRuntimeRequirements
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.shippopotamus.whisper.JniWhisperInference
import com.shippopotamus.whisper.WhisperEngine
import com.shippopotamus.whisper.WhisperParams
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module for on-device speech-to-text. Replaces the module that used to live
 * in the in-repo `:whisper-android` module before the engine was extracted to its
 * own repo (ENC-53); the port is now provided via [WhisperInferenceAdapter].
 */
@Module
@InstallIn(SingletonComponent::class)
object WhisperModule {
    @Provides
    @Singleton
    fun provideWhisperEngine(crashBoundary: CrashBoundary): WhisperEngine =
        try {
            JniWhisperInference()
        } catch (e: LinkageError) {
            // libwhisper-jni.so is arm64-only; on x86_64 (emulator) its clinit
            // UnsatisfiedLinkError must not kill startup, which resolves this
            // singleton eagerly. Voice input fails on use instead. On a
            // supported ABI (arm64) a missing lib is a packaging failure, so
            // it is recorded as unexpected (TELEMETRY_POLICY: DebugLog alone
            // is local Logcat only, never a substitute for a recorded
            // outcome). On unsupported ABIs (expected x86_64 emulator) the
            // absence is known and stays a local log line only.
            DebugLog.e(TAG, "Whisper native engine unavailable on this device", e)
            if (UtilityOnnxRuntimeRequirements.isSupportedAbi(Build.SUPPORTED_ABIS.toList())) {
                crashBoundary.recordUnexpected(
                    UnexpectedFailure(
                        site = BoundarySite.APP_SHELL,
                        operation = OperationName("whisper.engine_unavailable"),
                        reason = OperationErrorType.UNEXPECTED_FAILURE,
                        throwable = e,
                    ),
                )
            }
            UnavailableWhisperEngine
        }

    @Provides
    @Singleton
    fun provideWhisperInferencePort(engine: WhisperEngine): WhisperInferencePort = WhisperInferenceAdapter(engine)

    private const val TAG = "WhisperModule"
}

/** Stand-in used when the whisper.cpp JNI library is not built for this ABI. */
private object UnavailableWhisperEngine : WhisperEngine {
    override suspend fun load(
        modelPath: String,
        params: WhisperParams,
    ): Unit = throw IllegalStateException("On-device speech-to-text unavailable on this device")

    override suspend fun transcribe(samples: FloatArray): String =
        throw IllegalStateException("On-device speech-to-text unavailable on this device")

    override fun isLoaded(): Boolean = false

    override suspend fun close() = Unit
}
