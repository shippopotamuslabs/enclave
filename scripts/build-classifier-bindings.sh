#!/bin/bash
set -e

# Thin wrapper: shared build logic lives in rust-bindings-shared.sh.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/rust-bindings-shared.sh
source "$SCRIPT_DIR/rust-bindings-shared.sh"

build_rust_bindings \
    "$RUST_BINDINGS_PROJECT_ROOT/third_party/classifier_core" \
    "classifier_core" \
    "$RUST_BINDINGS_PROJECT_ROOT/third_party/classifier_core/uniffi.toml" \
    "Classifier"
