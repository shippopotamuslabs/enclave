# Proguard rules for the llama-android library itself (ENC-912).
# This module has no Kotlin/Java classes of its own. Its release build
# still runs R8, so forbid renaming here as everywhere else.
# Keeps for JniLlamaEngine live in consumer-rules.pro: that class lives
# in :core:infrastructure:inference (ENC-276/ENC-643), so the keep only
# takes effect when shipped to the consuming app.
-dontobfuscate
