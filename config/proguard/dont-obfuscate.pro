# ENC-912: R8 shrinks and optimizes release code, but must never rename
# classes or members. Class and member names stay readable in release
# builds and stack traces. Referenced from the proguardFiles lists of
# :app, :llama-android, and :local-image-gen-android.
-dontobfuscate
