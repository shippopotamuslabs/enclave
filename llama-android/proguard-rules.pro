# Proguard rules for llama-android library
# Consumer rules: JniLlamaEngine actually lives in :core:infrastructure:inference
# (package ...core.infrastructure.inference.llama, ENC-276/ENC-643), not in this
# module's namespace. Keep that package, the engine, and NativeTokenCallback
# (its onToken/onComplete/onError are looked up by name via GetMethodID) by name.
-keep class com.browntowndev.enclave.core.infrastructure.inference.llama.** { *; }
-keep class com.browntowndev.enclave.core.infrastructure.inference.llama.JniLlamaEngine { *; }
-keep class com.browntowndev.enclave.core.infrastructure.inference.llama.NativeTokenCallback { *; }
