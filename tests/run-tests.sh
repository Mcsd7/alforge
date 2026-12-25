#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; TOOLS="$HOME/workspace/tools"; K="$TOOLS/kotlin/kotlinc"
export JAVA_HOME="$TOOLS/jdk17"; export PATH="$JAVA_HOME/bin:$PATH"; export LANG=C.UTF-8 LC_ALL=C.UTF-8
"$K/bin/kotlinc" -J-Xmx512m -jvm-target 1.8 -classpath "$K/lib/kotlin-stdlib.jar" -include-runtime -d "$ROOT/build/tests.jar" "$ROOT/app/src/main/java/com/offtec/claudeterminal/core/ProviderCore.kt" "$ROOT/app/src/main/java/com/offtec/claudeterminal/core/SetupCore.kt" "$ROOT/app/src/main/java/com/offtec/claudeterminal/core/UiCore.kt" "$ROOT/tests/CoreTest.kt"
java -jar "$ROOT/build/tests.jar"
