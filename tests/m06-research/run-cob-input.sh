#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 17 -d "$classes" \
    -sourcepath contracts/src/main/java \
    modules/m04/research/java/{SyntheticResidual,SyntheticSnapshotResidual,SyntheticCobContract,SyntheticParameterBinding}.java \
    modules/m06/research/java/{SyntheticInputGate,SyntheticCalcContract,SyntheticCobInput}.java \
    tests/m06-research/SyntheticCobInputTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.calc.SyntheticCobInputTest
