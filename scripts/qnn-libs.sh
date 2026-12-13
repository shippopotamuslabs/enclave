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

# SDK-relative headers the native build compiles against (ENC-824 review):
# every #include of an SDK header under local-image-gen-android/src/main/cpp
# (engine/qnn/) plus the MNN QNN backend sources fetched for release
# builds. Provisioning verifies these exist so a partial SDK fails closed
# in the provision step instead of at compile time.
QNN_REQUIRED_HEADERS=(
  include/QNN/QnnInterface.h
  include/QNN/QnnTypes.h
  include/QNN/QnnTensor.h
  include/QNN/QnnCommon.h
  include/QNN/System/QnnSystemInterface.h
  include/QNN/HTP/QnnHtpDevice.h
  include/QNN/HTP/QnnHtpGraph.h
)

# Emit every runtime library's path relative to the SDK root, one per
# line. This is the single definition of the SDK layout: provisioning
# (verify + zip extraction patterns) and sync-qnn-jniLibs.sh (copy)
# all consume it, so the three traversals cannot drift apart.
qnn_sdk_lib_rel_paths() {
  local name pair folder lib1 lib2
  for name in "${QNN_CORE_LIBS[@]}" "${QNN_STUB_LIBS[@]}"; do
    echo "lib/aarch64-android/$name"
  done
  for pair in "${QNN_HEXAGON_PAIRS[@]}"; do
    IFS=: read -r folder lib1 lib2 <<< "$pair"
    echo "lib/$folder/unsigned/$lib1"
    echo "lib/$folder/unsigned/$lib2"
  done
}

# Emit QAIRT SDK location candidates as "<source>\t<dir>" lines, in
# precedence order. Single home for SDK discovery (ENC-824 review):
# both provision-qairt-sdk.sh and sync-qnn-jniLibs.sh consume this list
# and apply their own failure semantics per source. Expects the caller
# to have set ROOT to the repo root (both scripts do before sourcing).
# Arguments (all optional, explicit parameters -- not env dialect):
#   $1 preset dir (e.g. release.yml's vars.QNN_SDK_ROOT, provision only)
#   $2 previously-extracted SDK destination (provision only)
#   $3 local Qualcomm Software Center install dir (provision only)
qnn_sdk_candidates() {
  local preset="${1:-}" dest="${2:-}" local_install="${3:-}"
  if [[ -n "${QNN_SDK_ROOT:-}" ]]; then
    printf 'env\t%s\n' "$QNN_SDK_ROOT"
  fi
  if [[ -n "$preset" ]]; then
    printf 'preset\t%s\n' "$preset"
  fi
  local prop_dir=""
  if [[ -f "$ROOT/local.properties" ]]; then
    prop_dir="$(grep -E '^qnn\.sdk\.dir=' "$ROOT/local.properties" | head -1 | cut -d= -f2- | tr -d '\r')"
  fi
  if [[ -n "$prop_dir" ]]; then
    printf 'local-properties\t%s\n' "$prop_dir"
  fi
  if [[ -n "$dest" ]]; then
    printf 'dest\t%s\n' "$dest"
  fi
  if [[ -n "$local_install" ]]; then
    printf 'local-install\t%s\n' "$local_install"
  fi
}