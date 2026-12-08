# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Retain line numbers for Crashlytics stack traces while hiding original source file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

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
-keep class com.browntowndev.enclave.llama.** { *; }
-keep class com.browntowndev.enclave.localimagegen.** { *; }
-keep class com.whispercpp.** { *; }
