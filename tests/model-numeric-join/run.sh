#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
curl --proto '=https' --fail --silent --show-error --retry 2 https://repo.maven.apache.org/maven2/org/apache/commons/commons-math3/3.6.1/commons-math3-3.6.1.jar -o "$out/commons.jar"
printf '1e56d7b058d28b65abd256b8458e3885b674c1d588fa43cd7d1cbb9c7ef2b308  %s\n' "$out/commons.jar" | sha256sum -c -
mkdir -p "$out/classes"
java --module jdk.compiler/com.sun.tools.javac.Main -cp "$out/commons.jar" -d "$out/classes" \
  contracts/src/main/java/org/glukopapa/v4/lite/contract/{ResultStamp,FactIntent,FactCodec}.java \
  core/cgm/src/main/java/org/glukopapa/v4/lite/cgm/CgmIntake.java \
  modules/m02/domain/src/main/java/org/glukopapa/v4/lite/plate/PortionLedger.java \
  modules/m04/research/numeric/{CobCurves,FixtureCob}.java \
  modules/m05/research/java/{SyntheticHistory,SyntheticHistoryAdmission}.java \
  modules/m05/research/numeric/{IobCurve,FixtureIob}.java \
  modules/m06/research/java/{SyntheticInputGate,SyntheticCalcContract,SyntheticCgmInput,SyntheticMealInput,SyntheticMealNutrition,SyntheticSettingsInput}.java \
  tests/model-numeric-join/*.java
python3 - "$out/classes" <<'PY'
from pathlib import Path
import sys
for f in Path(sys.argv[1]).rglob('*.class'):
    assert not any(s in f.read_bytes() for s in (b'android/',b'java/net/',b'java/sql/',b'GFForecast',b'glukopapa/v4/lite/working/')),f
print('PASS numeric join remains a stand-alone JVM host test')
PY
java -cp "$out/classes:$out/commons.jar" org.glukopapa.v4.lite.research.join.JoinedFixtureTest
