#!/bin/bash
# Does the app's Kotlin compile? On the PC, in about 20 seconds, without the cloud and without Gradle.
# It finds mistakes of language and of names; it builds no app. Needs, once, in ~/bin/android-check:
#   kotlinc-unzip/  (kotlin-compiler-2.0.21.zip from github.com/JetBrains/kotlin/releases)
#   platform/android.jar  (from dl.google.com/android/repository/platform-35_r02.zip)
#   webkit/classes.jar    (from the androidx.webkit 1.12.1 .aar on dl.google.com/dl/android/maven2)
set -e
here="$(cd "$(dirname "$0")/.." && pwd)"
tools="$HOME/bin/android-check"
work="${TMPDIR:-/tmp}/ettube-compile-check"
rm -rf "$work"; mkdir -p "$work/out" "$work/gen/com/nexapp/ettube"
# A stand-in for the list of pictures and texts that the real build writes by itself.
{
  echo "package com.nexapp.ettube"
  echo "object R {"
  echo "  object drawable {"
  i=1; for f in "$here"/app/src/main/res/drawable/*.xml; do echo "    const val $(basename "$f" .xml) = $i"; i=$((i+1)); done
  echo "  }"
  echo "  object mipmap { const val ic_launcher = 1000 }"
  echo "  object string { const val app_name = 2000 }"
  echo "  object xml { const val automotive_app_desc = 3000 }"
  echo "}"
} > "$work/gen/com/nexapp/ettube/R.kt"
w() { cygpath -w "$1"; }
files=()
for f in "$here"/app/src/main/java/com/nexapp/ettube/*.kt "$work/gen/com/nexapp/ettube/R.kt"; do files+=("$(w "$f")"); done
"$tools/kotlinc-unzip/kotlinc/bin/kotlinc" -jvm-target 17 -no-jdk \
  -cp "$(w "$tools/platform/android.jar");$(w "$tools/webkit/classes.jar")" \
  -d "$(w "$work/out")" "${files[@]}" 2>&1 | grep -v -E "^warning: (unable to find kotlin-stdlib|classpath entry)" || true
ls "$work/out/com/nexapp/ettube" | wc -l | xargs echo "classes written:"
