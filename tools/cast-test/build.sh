#!/bin/bash
# Compiles the app's "send to the screen" code with this test, for the PC. Needs ~/bin/android-check
# (Kotlin compiler 2.0.21 and org.json, downloaded once; see README.md).
set -e
here="$(cd "$(dirname "$0")" && pwd)"
tools="$HOME/bin/android-check"
out="${TMPDIR:-/tmp}/ettube-cast-test"
rm -rf "$out"; mkdir -p "$out"
"$tools/kotlinc-unzip/kotlinc/bin/kotlinc" -nowarn -jvm-target 1.8 -cp "$(cygpath -w "$tools/json.jar")" \
  -d "$(cygpath -w "$out")" \
  "$(cygpath -w "$here/../../app/src/main/java/com/nexapp/ettube/CastEngine.kt")" "$(cygpath -w "$here/CastTest.kt")"
echo "$out"
