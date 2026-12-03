#!/usr/bin/env bash
# Runs the GatewayClient integration test against the local mock gateway.
# Needs: python3 + `pip install websockets`, kotlinc, JDK 17, okhttp/okio/org.json jars in $LIBS.
set -euo pipefail
cd "$(dirname "$0")"
: "${KOTLIN_HOME:=$HOME/tools/kotlinc}"; : "${LIBS:=$HOME/tools/libs}"
CP="$LIBS/okhttp-4.12.0.jar:$LIBS/okio-jvm-3.6.0.jar:$LIBS/json-20240303.jar"
rm -rf out events.jsonl; mkdir out
"$KOTLIN_HOME/bin/kotlinc" -nowarn -jvm-target 11 -cp "$CP" -d out ../../app/src/main/java/app/zeta/gateway/*.kt ../../app/src/main/java/app/zeta/core/CustomRpc.kt GatewayTest.kt
python3 mock_gateway.py 8765 events.jsonl & SP=$!; trap 'kill $SP' EXIT; sleep 2
java -Dport=8765 -Devents=events.jsonl -cp "out:$CP:$KOTLIN_HOME/lib/kotlin-stdlib.jar" GatewayTestKt
