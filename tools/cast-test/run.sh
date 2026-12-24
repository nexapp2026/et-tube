#!/bin/bash
# run.sh find <this computer's address>   |   run.sh run <tv address> <youtube id> <channel address> [second youtube id]
tools="$HOME/bin/android-check"
out="${TMPDIR:-/tmp}/ettube-cast-test"
java -cp "$(cygpath -w "$out");$(cygpath -w "$tools/kotlinc-unzip/kotlinc/lib/kotlin-stdlib.jar");$(cygpath -w "$tools/json.jar")" CastTestKt "$@"
