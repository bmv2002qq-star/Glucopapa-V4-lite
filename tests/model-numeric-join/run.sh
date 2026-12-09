#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
artifact=org/apache/commons/commons-math3/3.6.1/commons-math3-3.6.1.jar
checksum=1e56d7b058d28b65abd256b8458e3885b674c1d588fa43cd7d1cbb9c7ef2b308
if [[ $# == 1 ]]; then
  math="$(realpath -- "$1")"
  printf '%s  %s\n' "$checksum" "$math" | sha256sum -c -
elif [[ $# == 0 ]]; then
  for base in https://repo.maven.apache.org/maven2 https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2; do
    if curl --proto '=https' --fail --silent --show-error --connect-timeout 10 --max-time 30 "$base/$artifact" -o "$out/candidate.jar" &&
       printf '%s  %s\n' "$checksum" "$out/candidate.jar" | sha256sum -c -; then
       mv "$out/candidate.jar" "$out/commons.jar"
       break
    fi
  done
  test -s "$out/commons.jar"
  math="$out/commons.jar"
else
  exit 2
fi
mkdir -p "$out/classes"
java --module jdk.compiler/com.sun.tools.javac.Main -cp "$math" -d "$out/classes" \
  contracts/src/main/java/org/glukopapa/v4/lite/contract/{ResultStamp,FactIntent,FactCodec}.java \
  core/logic/src/main/java/org/glukopapa/v4/lite/security/AccessPolicy.java \
  core/domain/src/main/java/org/glukopapa/v4/lite/core/FactService.java \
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
java -cp "$out/classes:$math" org.glukopapa.v4.lite.research.join.JoinedFixtureTest

java -cp "$out/classes:$math" org.glukopapa.v4.lite.research.join.CoreFactToModelTest
