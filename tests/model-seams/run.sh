#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 17 -d "$classes" \
  contracts/src/main/java/org/glukopapa/v4/lite/contract/ResultStamp.java \
  modules/m04/research/java/SyntheticResidual.java \
  modules/m05/research/java/SyntheticIobContract.java \
  modules/m05/research/java/SyntheticHistoryAdmission.java \
  modules/m05/research/java/SyntheticHistory.java \
  modules/m06/research/java/SyntheticInputGate.java \
  modules/m06/research/java/SyntheticIobAvailability.java \
  tests/model-seams/ModelSeamsTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.calc.ModelSeamsTest
