#!/usr/bin/env bash
# Splits a git diff into one file per area, so a read-only reviewer that cannot run
# a shell (headless Gemini: read_file only) can read each area on its own.
#
# Usage: .agents/scripts/review-diff.sh [base] [out-dir]
#   base     branch/commit to compare against (default: develop)
#   out-dir  where the files go (default: build/review-diff, which is git-ignored)
# Run from anywhere inside the repo (Git Bash on Windows).
set -euo pipefail

root=$(git rev-parse --show-toplevel)
cd "$root"
base=${1:-develop}
out=${2:-build/review-diff}

git rev-parse --verify --quiet "$base" >/dev/null || { echo "unknown base: $base" >&2; exit 1; }
rm -rf "$out"; mkdir -p "$out"

# area|pathspec (first match wins; anything left goes to "other")
areas=(
  "playback|app/src/main/java/com/argon/luvionxt/playback app/src/test/java/com/argon/luvionxt/playback app/src/androidTest"
  "audio-native|app/src/main/cpp native"
  "download|app/src/main/java/com/argon/luvionxt/download"
  "scrobble-account-auth|app/src/main/java/com/argon/luvionxt/auth app/src/main/java/com/argon/luvionxt/data/scrobbling"
  "data-sources|app/src/main/java/com/argon/luvionxt/data/sources app/src/main/java/com/argon/luvionxt/data/lyrics"
  "data-other|app/src/main/java/com/argon/luvionxt/data shared"
  "ui|app/src/main/java/com/argon/luvionxt/ui sharedUi tv wearos"
  "tests-other|app/src/test"
  "backend|backend"
  "web|web"
  "resources|app/src/main/res"
  "build-ci-docs|.github build.gradle.kts app/build.gradle.kts docs AGENTS.md CLAUDE.md GEMINI.md .agents .claude"
)

claimed=()
for entry in "${areas[@]}"; do
  name=${entry%%|*}; specs=${entry#*|}
  # shellcheck disable=SC2086
  git diff "$base"...HEAD -- $specs > "$out/$name.diff" || true
  if [ -s "$out/$name.diff" ]; then
    # shellcheck disable=SC2086
    for s in $specs; do claimed+=(":(exclude)$s"); done
  else
    rm -f "$out/$name.diff"
  fi
done
git diff "$base"...HEAD -- . "${claimed[@]}" > "$out/other.diff" || true
[ -s "$out/other.diff" ] || rm -f "$out/other.diff"

git diff --stat "$base"...HEAD > "$out/_stat.txt"
{
  echo "Base: $base  Head: $(git rev-parse --short HEAD)  Branch: $(git branch --show-current)"
  echo
  wc -c "$out"/*.diff | sed "s|$out/||"
} > "$out/_index.txt"

echo "Wrote $(ls "$out"/*.diff | wc -l) area diff(s) to $out"
cat "$out/_index.txt"
echo
echo "Give Gemini the folder (absolute path): $root/$out"
echo "Prompt: Read-only review. Use ONLY read_file, never a shell. Read <area>.diff in $root/$out, then the changed files if you need context. Report real bugs only: file:line, a concrete failure scenario, severity. Max 10 bullets."
