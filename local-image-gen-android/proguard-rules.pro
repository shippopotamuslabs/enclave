# Module-specific release rules for local image generation (ENC-912).
# Standalone release AAR: shrink and optimize without renaming, and keep
# the JNI entry points reachable from native code and host modules.
-dontobfuscate
-keep class com.browntowndev.enclave.localimagegen.** { *; }
