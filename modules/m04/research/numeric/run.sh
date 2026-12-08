#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../../.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
mkdir -p "$out/classes"
if [[ $# == 0 ]]; then
  curl --proto '=https' --fail --silent --show-error --retry 2 https://repo.maven.apache.org/maven2/org/apache/commons/commons-math3/3.6.1/commons-math3-3.6.1.jar -o "$out/commons.jar"
  math="$out/commons.jar"
else
  math="$(realpath "$1")"
fi
printf '1e56d7b058d28b65abd256b8458e3885b674c1d588fa43cd7d1cbb9c7ef2b308  %s\n' "$math" | sha256sum -c -
java --module jdk.compiler/com.sun.tools.javac.Main -cp "$math" -d "$out/classes" modules/m04/research/numeric/*.java
python3 - "$out/classes" <<'PY'
import pathlib,sys
c=pathlib.Path(sys.argv[1])
blocked=(b'android/',b'java/net/',b'java/sql/',b'GFForecast',b'glukopapa/v4/lite/working/',b'java/nio/file/')
for f in c.rglob('*.class'):
    if f.name in ('FixtureCobTest.class','CobBatchReferenceTest.class'):continue
    assert not any(s in f.read_bytes() for s in blocked),f
print('PASS numerical COB dependency fence')
PY
java -cp "$out/classes:$math" org.glukopapa.v4.lite.research.cobnumeric.FixtureCobTest

python3 modules/m04/research/numeric/aggregate_oracle.py "$out/oracle"
java -cp "$out/classes:$math" org.glukopapa.v4.lite.research.cobnumeric.CobBatchReferenceTest "$out/oracle/inputs.tsv" "$out/oracle/expected.tsv"
