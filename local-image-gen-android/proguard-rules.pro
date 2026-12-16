# Module-specific release rules for local image generation.
# Standalone release AAR: keep the JNI entry points reachable from native
# code and host modules. The ENC-912 never-rename policy is in
# config/proguard/dont-obfuscate.pro, referenced from build.gradle.kts.
-keep class com.browntowndev.enclave.localimagegen.** { *; }
