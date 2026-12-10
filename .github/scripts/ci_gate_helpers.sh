# Shared required/optional job-result checks for ci.yml aggregator
# jobs (static-analysis, land-gate). Sourced by both steps so the
# required/optional semantics cannot drift between aggregators
# (ENC-553 Chomp Medium). Usage: source this file, call
# gate_required NAME RESULT / gate_optional NAME RESULT, then
# exit "$gate_fail" at the end of the step.
gate_fail=0
gate_required() { if [ "$2" != "success" ]; then echo "::error::$1 must succeed, was $2"; gate_fail=1; fi; }
gate_optional() { if [ "$2" != "success" ] && [ "$2" != "skipped" ]; then echo "::error::$1 must succeed or skip, was $2"; gate_fail=1; fi; }
