#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../../.."
w="$(mktemp -d)"
trap 'rm -rf "$w"' EXIT
java --module jdk.compiler/com.sun.tools.javac.Main -d "$w" \
  modules/m05/research/java/{SyntheticHistory,SyntheticHistoryAdmission}.java \
  modules/m05/research/numeric/*.java
python3 - "$w" <<'PY'
from pathlib import Path
import sys
for file in Path(sys.argv[1]).rglob('*.class'):
    if file.name in ('FixtureIobTest.class','IobBatchReferenceTest.class','IobBatchReferenceTest$BatchRows.class'):continue
    assert not any(tag in file.read_bytes() for tag in (b'android/',b'java/net/',b'java/sql/',b'java/nio/file/',b'GFForecast',b'glukopapa/v4/lite/working/')),file
print('PASS isolated numerical IOB dependency fence')
PY
java -cp "$w" org.glukopapa.v4.lite.research.iobnumeric.FixtureIobTest

python3 modules/m05/research/numeric/batch_oracle.py "$w/oracle"
java -cp "$w" org.glukopapa.v4.lite.research.iobnumeric.IobBatchReferenceTest "$w/oracle/batch.tsv" "$w/oracle/expected.tsv"
