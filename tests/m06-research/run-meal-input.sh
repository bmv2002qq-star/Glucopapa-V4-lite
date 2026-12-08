#!/usr/bin/env bash
# Host-only test for the real synthetic M02 nutrition to M06 metadata bridge.
set -euo pipefail
cd "$(dirname "$0")/../.."
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 17 -d "$classes" \
    -sourcepath contracts/src/main/java:modules/m02/domain/src/main/java \
    modules/m06/research/java/SyntheticInputGate.java \
    modules/m06/research/java/SyntheticMealNutrition.java \
    modules/m06/research/java/SyntheticMealInput.java \
    tests/m06-research/{SyntheticMealInputTest,SyntheticMealNutritionTest}.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.calc.SyntheticMealInputTest

"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" org.glukopapa.v4.lite.research.calc.SyntheticMealNutritionTest
