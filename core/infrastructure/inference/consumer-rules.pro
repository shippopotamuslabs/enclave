# JNI entry points owned by this module (ENC-643).
# JniLlamaEngine's 11 private external fun native* bind to the Java_..._JniLlamaEngine_*
# exports in llama-jni.cpp, and NativeTokenCallback's onToken/onComplete/onError
# are looked up by name from native code (GetMethodID). The whole package must
# survive shrinking, so the wildcard keep alone carries the contract.
-keep class com.browntowndev.enclave.core.infrastructure.inference.llama.** { *; }
