# Shared native dependency pins (ENC-716). Sourced by
# scripts/fetch-native-deps.sh, scripts/setup-enclave-diffusion-deps.sh,
# and scripts/provision-qairt-sdk.sh (ENC-824) so each pin lives in
# exactly one place; bump pins here only. release.yml derives its QAIRT
# cache key from QAIRT_VERSION below -- there is no second copy to bump.
STB_COMMIT="003501f6d7a8668ce8b6d875e34dd97ad0d5d5b5"

# tokenizers-cpp (mlc-ai) for the diffusion engine's CLIP tokenizer
# (ENC-946). Pinned like MNN: the release build links the real tokenizer,
# so the exact upstream revision is part of the shipped artifact's
# provenance.
TOKENIZERS_CPP_COMMIT="c586c52f93f7b060753bd2388eb96a105cb7374d"

# Qualcomm AI Runtime (QAIRT) SDK pin for release provisioning (ENC-824).
# Bump VERSION and SHA256 together (SHA256 is the published Community zip
# digest). The version matches the local pin used by the CMake
# QNN_DEFAULT_ROOT fallbacks and the diffusion harness scripts.
QAIRT_VERSION="2.47.0.260601"
QAIRT_SHA256="d3497e110eae82c35a9152a93c0a18bbede402aaf9faa7a97c8079eb0f522b01"
