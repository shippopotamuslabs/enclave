# Consumer rules for the local image generation JNI wrapper.
# Ships to the consuming app, where the release R8 run happens: native
# entry points are looked up by name, so they must survive shrinking.
-keep class com.browntowndev.enclave.localimagegen.** { *; }
