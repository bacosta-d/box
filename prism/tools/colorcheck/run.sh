#!/bin/sh
# Builds the Kotlin dynamic colour port with the standalone Kotlin compiler, runs
# it over the fixed seed/variant/role grid, and diffs it against the JavaScript
# reference implementation.
#
#   sh prism/tools/colorcheck/run.sh
#
# Artefacts (both outputs) land in $COLORCHECK_OUT, default /tmp/colorcheck.
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
PRISM=$(cd "$HERE/../.." && pwd)
OUT=${COLORCHECK_OUT:-/tmp/colorcheck}
mkdir -p "$OUT"

KC=$(ls /root/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-compiler-embeddable/2.4.21/*/*.jar | head -1)
STD=$(ls /root/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.4.21/*/kotlin-stdlib-2.4.21.jar | head -1)
TR=$(find /root/.gradle/caches -name "trove4j*.jar" | head -1)
CO=$(find /root/.gradle/caches -name "kotlinx-coroutines-core-jvm-*.jar" | sort | tail -1)
AN=$(find /root/.gradle/caches -path "*org.jetbrains/annotations*" -name "annotations-*.jar" | sort | tail -1)
echo "kotlin compiler: $KC"
echo "kotlin stdlib:   $STD"

echo "--- compiling"
java -cp "$KC:$STD:$TR:$CO:$AN" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  "$PRISM"/src/main/java/io/github/prism/ui/hct/*.kt \
  "$PRISM"/src/main/java/io/github/prism/ui/color/*.kt \
  "$HERE"/ColorCheck.kt \
  -d "$OUT/out.jar" -no-reflect -no-stdlib -cp "$STD"

echo "--- kotlin run"
java -cp "$OUT/out.jar:$STD" io.github.prism.ui.color.ColorCheckKt > "$OUT/kot.out"

echo "--- js reference run"
node "$HERE/ref.mjs" > "$OUT/ref.out"

echo "--- comparing"
if diff -q "$OUT/ref.out" "$OUT/kot.out" > /dev/null; then
  echo "0 mismatches over $(wc -l < "$OUT/ref.out") lines"
else
  diff -u "$OUT/ref.out" "$OUT/kot.out" | head -60
  DIFFERING=$(diff --unchanged-line-format= --old-line-format='%L' \
    --new-line-format='' "$OUT/ref.out" "$OUT/kot.out" | wc -l)
  echo "MISMATCHES: $DIFFERING lines differ (of $(wc -l < "$OUT/ref.out"))"
  exit 1
fi
