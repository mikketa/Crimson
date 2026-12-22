#!/usr/bin/env bash
# Definition of done for Crimson: no comments outside file headers, types and ownership, unit tests,
# lint, then bit-for-bit parity with Minecraft. Parity needs the 26.3 jar, its libraries and a Java 25
# JDK, with the same defaults as port/tools/parity.sh; without them it is reported as SKIPPED.
set -uo pipefail
cd "$(dirname "$0")/../port" || { echo "FAILED: port/ is missing"; exit 1; }
export PATH="$HOME/.blood/bin:$PATH"
step() { echo "== $*"; "$@" || { echo "FAILED: $*"; exit 1; }; }

command -v blood >/dev/null || { echo "FAILED: blood is not installed (expected in ~/.blood/bin)"; exit 1; }

step python3 tools/check_comments.py
step blood check
step blood test
step blood lint

ref="$HOME/.local/share/tacz-reference/bench"
export MC_JAR="${MC_JAR:-$ref/minecraft/versions/26.3/26.3.jar}"
export MC_LIBS="${MC_LIBS:-$ref/minecraft/libraries}"
export MC_JAVA="${MC_JAVA:-$ref/jdk}"
missing=""
[ -f "$MC_JAR" ] || missing="$missing $MC_JAR"
[ -d "$MC_LIBS" ] || missing="$missing $MC_LIBS"
[ -x "$MC_JAVA/bin/javac" ] || missing="$missing $MC_JAVA/bin/javac"
if [ -n "$missing" ]; then
    echo "SKIPPED: parity with Minecraft (missing:$missing)"
else
    step ./tools/parity.sh
fi
