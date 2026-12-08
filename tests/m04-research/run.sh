#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 17 -d "$classes" \
    modules/m04/research/java/{SyntheticResidual,SyntheticSnapshotResidual,SyntheticCobContract,SyntheticParameterBinding}.java \
    tests/m04-research/{SyntheticResidualTest,SyntheticCobContractTest,SyntheticParameterBindingTest}.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.cob.SyntheticResidualTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.cob.SyntheticCobContractTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.cob.SyntheticParameterBindingTest
