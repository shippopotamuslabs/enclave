#!/usr/bin/env bash
# Post-deploy smoke check for the cacGateway management GET routes (ENC-1309).
#
# Production returned 405 for every management GET from 2026-12-26 because
# the serving cacGateway revision predated the ENC-1102 management routes
# (merged 2026-12-26T03:06Z; serving revision built 2026-12-25T18:57Z) and
# nothing redeployed it. This probe makes a 405 for a registered route fail
# the deploy instead of shipping silently.
#
# Usage:
#   ./scripts/smoke-cac-gateway.sh
#   CAC_GATEWAY_SMOKE_TOKEN=<firebase-id-token> ./scripts/smoke-cac-gateway.sh
#
# Environment:
#   CAC_GATEWAY_URL           Gateway base URL
#                             (default: https://cacgateway-mggumrdxxq-uc.a.run.app)
#   CAC_GATEWAY_SMOKE_TOKEN   Optional Firebase ID token of an entitled user.
#                             When set, an authenticated GET must return 200
#                             (403 entitlement and 502 daemon-upstream also
#                             pass with a warning: both prove the route is
#                             mounted; 405 and 401 always fail).
#   CAC_GATEWAY_SMOKE_TIMEOUT Per-request curl timeout in seconds (default 30).
#
# The unauthenticated probe always runs and must return 401: an unmounted
# or stale gateway answers 405 (pre-ENC-1102 handler) or 404, never 401.
# Auth behavior is unchanged — this script only observes.
#
# Requires: curl. Exit code is non-zero when any probe fails.
set -uo pipefail

BASE_URL="${CAC_GATEWAY_URL:-https://cacgateway-mggumrdxxq-uc.a.run.app}"
TOKEN="${CAC_GATEWAY_SMOKE_TOKEN:-}"
TIMEOUT="${CAC_GATEWAY_SMOKE_TIMEOUT:-30}"
ROUTES=("/api/account/github-installation" "/api/environments")

if ! command -v curl >/dev/null 2>&1; then
    echo "ERROR: curl not found on PATH; cannot run cacGateway smoke check." >&2
    exit 1
fi

echo "==> cacGateway smoke check against $BASE_URL"

failures=0

probe() {
    # $1 = path, $2 = optional bearer token (empty = unauthenticated)
    local path="$1" token="$2"
    local -a args=(-s -o /dev/null -w '%{http_code}' --max-time "$TIMEOUT")
    if [[ -n "$token" ]]; then
        args+=(-H "Authorization: Bearer $token")
    fi
    curl "${args[@]}" "$BASE_URL$path" || echo "000"
}

# Unauthenticated probes: 401 proves the route is mounted behind the gate.
for route in "${ROUTES[@]}"; do
    code="$(probe "$route" "")"
    if [[ "$code" == "401" ]]; then
        echo "PASS unauthenticated GET $route -> 401"
    elif [[ "$code" == "405" ]]; then
        echo "FAIL unauthenticated GET $route -> 405 (registered route not mounted; stale cacGateway deployment?)" >&2
        failures=$((failures + 1))
    else
        echo "FAIL unauthenticated GET $route -> $code (expected 401)" >&2
        failures=$((failures + 1))
    fi
done

# Authenticated probes (token supplied): 200 expected; 405/401 fail.
if [[ -n "$TOKEN" ]]; then
    for route in "${ROUTES[@]}"; do
        code="$(probe "$route" "$TOKEN")"
        case "$code" in
            200)
                echo "PASS authenticated GET $route -> 200"
                ;;
            405)
                echo "FAIL authenticated GET $route -> 405 (registered route not mounted; stale cacGateway deployment?)" >&2
                failures=$((failures + 1))
                ;;
            401)
                echo "FAIL authenticated GET $route -> 401 (smoke token rejected; refresh CAC_GATEWAY_SMOKE_TOKEN)" >&2
                failures=$((failures + 1))
                ;;
            403)
                echo "WARN authenticated GET $route -> 403 (route mounted; smoke user is not entitled)"
                ;;
            502)
                echo "WARN authenticated GET $route -> 502 (route mounted; CAC daemon upstream unreachable)"
                ;;
            *)
                echo "FAIL authenticated GET $route -> $code (expected 200)" >&2
                failures=$((failures + 1))
                ;;
        esac
    done
else
    echo "NOTE CAC_GATEWAY_SMOKE_TOKEN not set; authenticated probes skipped (unauthenticated 401 probes still run)."
fi

if [[ "$failures" -gt 0 ]]; then
    echo "ERROR: cacGateway smoke check failed with $failures failure(s)." >&2
    exit 1
fi

echo "==> cacGateway smoke check passed."
