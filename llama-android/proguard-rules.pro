# Proguard rules for the llama-android library itself.
# This module has no Kotlin/Java classes of its own.
# The ENC-912 never-rename policy is in config/proguard/dont-obfuscate.pro,
# referenced from build.gradle.kts. Keeps for JniLlamaEngine (which lives in
# :core:infrastructure:inference, ENC-276/ENC-643) ship via that module's
# consumer-rules.pro.
