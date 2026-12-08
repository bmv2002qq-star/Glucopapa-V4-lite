#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
curl --proto '=https' --fail --silent --show-error --retry 2 https://repo.maven.apache.org/maven2/org/apache/commons/commons-math3/3.6.1/commons-math3-3.6.1.jar -o "$work/commons.jar"
printf '1e56d7b058d28b65abd256b8458e3885b674c1d588fa43cd7d1cbb9c7ef2b308  %s\n' "$work/commons.jar" | sha256sum -c -
java -cp "$work/commons.jar" GammaReference.java vectors.csv
