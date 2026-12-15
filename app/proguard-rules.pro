# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# ENC-912: shrink and optimize release code, but do not obfuscate.
# Class and member names stay readable in the release build and in
# stack traces; no mapping file is needed to interpret them.
-dontobfuscate

# Retain source file names and line numbers for stack traces.
-keepattributes SourceFile,LineNumberTable

# Strip verbose, debug, and info Android log calls from release bytecode.
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Google GenAI SDK reflective access in GoogleVideoGenerationAdapter (video/uri/response/done/error).
-keep class com.google.genai.** { *; }
-dontwarn com.google.protobuf.**

# JNA & UniFFI native bindings for agent_core / docgen_core.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn java.awt.**
-keep class uniffi.** { *; }
-keep class com.browntowndev.enclave.core.agent.** { *; }
-keep class com.browntowndev.enclave.core.docgen.** { *; }

# JNI native library wrappers (llama-android, local-image-gen-android, whisper-android).
# JniLlamaEngine lives in core.infrastructure.inference.llama (ENC-276); its
# 11 private external fun native* bind to Java_..._JniLlamaEngine_* exports in
# llama-jni.cpp, and NativeTokenCallback methods are looked up by name from
# native code (GetMethodID), so neither class nor members may be renamed (ENC-643).
-keep class com.browntowndev.enclave.core.infrastructure.inference.llama.** { *; }
-keep class com.browntowndev.enclave.core.infrastructure.inference.llama.JniLlamaEngine { *; }
-keep class com.browntowndev.enclave.core.infrastructure.inference.llama.NativeTokenCallback { *; }
-keep class com.browntowndev.enclave.localimagegen.** { *; }
-keep class com.whispercpp.** { *; }

# ONNX Runtime JNI callbacks (ENC-870).
# onnxruntime-android's bundled proguard.txt only keeps telemetry classes,
# while libonnxruntime4j_jni.so resolves NodeInfo, TensorInfo, ValueInfo,
# OnnxTensor, MapInfo, SequenceInfo, OnnxValue, OrtException, etc. by
# exact class name and constructor descriptor via FindClass/GetMethodID.
# If R8 renames or shrinks them, Java_ai_onnxruntime_OrtSession_getInputInfo
# passes a null jclass to NewObjectArray and ART aborts with SIGABRT.
-keep class ai.onnxruntime.** { *; }
