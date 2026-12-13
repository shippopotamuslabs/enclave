# Shared QNN runtime library lists for the trim/sync/verify scripts.
# Sourced, not executed. This is the single shell-side home for the shipped-set
# definition; keep it in sync with QnnRuntimeLibraryCatalog (Kotlin), whose
# coreLibraries are the same trio. The core trio must ship in every APK: the
# native QNN probe only reports a usable NPU when all three are present.

QNN_CORE_LIBS=(
  libQnnHtp.so
  libQnnSystem.so
  libQnnHtpPrepare.so
)

QNN_STUB_LIBS=(
  libQnnHtpV68Stub.so
  libQnnHtpV69Stub.so
  libQnnHtpV73Stub.so
  libQnnHtpV75Stub.so
  libQnnHtpV79Stub.so
  libQnnHtpV81Stub.so
)

# "<sdk hexagon folder>:<android lib>:<skel lib>" per Hexagon generation.
QNN_HEXAGON_PAIRS=(
  "hexagon-v68:libQnnHtpV68.so:libQnnHtpV68Skel.so"
  "hexagon-v69:libQnnHtpV69.so:libQnnHtpV69Skel.so"
  "hexagon-v73:libQnnHtpV73.so:libQnnHtpV73Skel.so"
  "hexagon-v75:libQnnHtpV75.so:libQnnHtpV75Skel.so"
  "hexagon-v79:libQnnHtpV79.so:libQnnHtpV79Skel.so"
  "hexagon-v81:libQnnHtpV81.so:libQnnHtpV81Skel.so"
)

# Libraries a release APK must contain (see scripts/verify-qnn-assets.sh):
# the core trio plus the Gen3+ Hexagon triplets — V73 for SD 1.5, V79 for
# SDXL/Juggernaut, V81 for 8 Elite Gen 5-class devices.
QNN_REQUIRED_APK_LIBS=(
  "${QNN_CORE_LIBS[@]}"
  libQnnHtpV73Stub.so libQnnHtpV73.so libQnnHtpV73Skel.so
  libQnnHtpV79Stub.so libQnnHtpV79.so libQnnHtpV79Skel.so
  libQnnHtpV81Stub.so libQnnHtpV81.so libQnnHtpV81Skel.so
)