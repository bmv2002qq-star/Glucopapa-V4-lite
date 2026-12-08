#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 17 -d "$classes" \
    contracts/src/main/java/org/glukopapa/v4/lite/contract/ResultStamp.java \
    modules/m05/research/java/{SyntheticHistory,SyntheticHistoryAdmission,SyntheticIobContract}.java \
    tests/m05-research/{SyntheticHistoryTest,SyntheticIobContractTest}.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.iob.SyntheticHistoryTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.iob.SyntheticIobContractTest
