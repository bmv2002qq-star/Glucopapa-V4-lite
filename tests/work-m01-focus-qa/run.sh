#!/usr/bin/env bash
# Host check of the focus generation fence; this is not an Android UI test.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
t="$(mktemp -d)"
trap 'rm -rf "$t"' EXIT
platform="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$platform" -d "$t" \
  modules/m01/working/android/org/glukopapa/v4/lite/m01/*.java \
  tests/work-m01-focus-qa/NutritionFocusTest.java
"$JAVA_HOME/bin/java" -cp "$t" org.glukopapa.v4.lite.m01.NutritionFocusTest
