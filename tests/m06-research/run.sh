#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 17 -d "$classes" \
    contracts/src/main/java/org/glukopapa/v4/lite/contract/ResultStamp.java \
    modules/m06/research/java/{SyntheticInputGate,SyntheticCalcContract}.java \
    tests/m06-research/{SyntheticInputGateTest,SyntheticCalcContractTest}.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.calc.SyntheticInputGateTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.calc.SyntheticCalcContractTest
