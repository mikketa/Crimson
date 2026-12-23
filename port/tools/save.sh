#!/usr/bin/env bash
# Checks that Crimson reads, resaves, finishes and wakes up the worlds of a real server, and never damages one.
# Usage: save.sh FOLDER CLASSPATH, where FOLDER holds the program, the compiled tools and the game's data. tools/parity.sh calls it.
# The places to go on are NAME:RADIUS@X,Z, with :holes to delete one chunk out of seven first.
set -euo pipefail
out="$1"
cp="$2"
"$out/crimson" world "$out/data" 4 "$out/saves/life" 0 --dimension overworld > /dev/null
(cd "$out" && "$MC_JAVA/bin/java" -cp "$out:$cp" SaveOracle crimson data saves/life overworld:2@0,0:holes the_nether:2@0,0:holes overworld:2@-5,-4:holes the_end:1@-3,2:holes > save.log 2>&1) \
    || { grep -v WARNING "$out/save.log" | tail -30; exit 1; }
grep -oE 'save: .*' "$out/save.log"
rm -rf "$out"/saves/life*
