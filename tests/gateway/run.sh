#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
# Testes usam config por env; producao usa stdin (sem ALLOW_ENV, env e ignorado).
export OFFTEC_GATEWAY_ALLOW_ENV=1
node "$ROOT/tests/gateway/gateway.test.js"
node "$ROOT/tests/gateway/thought-signature.test.js"
node "$ROOT/tests/gateway/openai.test.js"
node "$ROOT/tests/gateway/rotation.test.js"
node "$ROOT/tests/gateway/secret-env.test.js"
node "$ROOT/tests/gateway/regression.test.js"
node "$ROOT/tests/gateway/required-validation.test.js"
node "$ROOT/tests/gateway/slim.test.js"
node "$ROOT/tests/gateway/audit.test.js"
node "$ROOT/tests/gateway/v205.test.js"
node "$ROOT/tests/gateway/v210.test.js"
node "$ROOT/tests/gateway/v212.test.js"
node "$ROOT/tests/gateway/v220.test.js"
node "$ROOT/tests/gateway/v221.test.js"
node "$ROOT/tests/gateway/v240.test.js"
node "$ROOT/tests/gateway/v264.test.js"
node "$ROOT/tests/gateway/v280.test.js"
node "$ROOT/tests/gateway/v281.test.js"
