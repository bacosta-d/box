#!/bin/sh
# Builds the Kotlin HCT port with the standalone Kotlin compiler, runs it over the
# shared case list, and diffs it against the JavaScript reference.
#
#   sh prism/tools/hctcheck/run.sh
#
# Artefacts (cases, both outputs) land in $HCTCHECK_OUT, default /tmp/hctcheck.
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
PRISM=$(cd "$HERE/../.." && pwd)
OUT=${HCTCHECK_OUT:-/tmp/hctcheck}
mkdir -p "$OUT"

KC=$(ls /root/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-compiler-embeddable/2.4.21/*/*.jar | head -1)
STD=$(ls /root/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.4.21/*/kotlin-stdlib-2.4.21.jar | head -1)
TR=$(find /root/.gradle/caches -name "trove4j*.jar" | head -1)
CO=$(find /root/.gradle/caches -name "kotlinx-coroutines-core-jvm-*.jar" | sort | tail -1)
AN=$(find /root/.gradle/caches -path "*org.jetbrains/annotations*" -name "annotations-*.jar" | sort | tail -1)
echo "kotlin compiler: $KC"
echo "kotlin stdlib:   $STD"
echo "annotations:     $AN"

node "$HERE/gen_cases.mjs"

echo "--- compiling"
java -cp "$KC:$STD:$TR:$CO:$AN" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  "$PRISM"/src/main/java/io/github/prism/ui/hct/*.kt \
  "$HERE/HctCheck.kt" \
  -d "$OUT/out.jar" -no-reflect -no-stdlib -cp "$STD"

echo "--- kotlin run"
java -cp "$OUT/out.jar:$STD" io.github.prism.ui.hct.HctCheckKt "$OUT/cases.txt" > "$OUT/kot.out"

echo "--- js reference run"
node "$HERE/ref.mjs" "$OUT/cases.txt" > "$OUT/ref.out"

echo "--- comparing"
node "$HERE/compare.mjs" "$OUT/ref.out" "$OUT/kot.out"
