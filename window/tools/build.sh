#!/usr/bin/env bash
# Builds the window. Arguments: the output folder, then --published for a build meant to be released, where the offline mode is refused.
# A published build is made from a copy of the sources whose window/edition.blood says so, then tried: it has to refuse.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
[ $# -ge 1 ] || { echo "usage: build.sh FOLDER [--published]"; exit 1; }
mkdir -p "$1"
out="$(cd "$1" && pwd)"
export PATH="$HOME/.blood/bin:$PATH"
if [ "${2:-}" = "--published" ]; then
    copy="$(mktemp -d)"
    trap 'rm -rf "$copy"' EXIT
    cp -r "$root/workspace.blood" "$root/port" "$root/window" "$copy/"
    sed -i 's/^pub const PUBLISHED: bool = false$/pub const PUBLISHED: bool = true/' "$copy/window/edition.blood"
    grep -q '^pub const PUBLISHED: bool = true$' "$copy/window/edition.blood"
    (cd "$copy/window" && blood build window.main --release -o "$out/crimson-window")
    if "$out/crimson-window" offline "$out" "$out" "$out" > "$out/refusal.txt" 2>&1 || ! grep -q "released build" "$out/refusal.txt"; then
        rm -f "$out/crimson-window" "$out/refusal.txt"
        echo "the published build accepts the offline mode"
        exit 1
    fi
    rm "$out/refusal.txt"
else
    (cd "$root/window" && blood build window.main --release -o "$out/crimson-window")
fi
"$root/window/tools/shaders.sh" "$out/shaders"
echo "built $out/crimson-window"
