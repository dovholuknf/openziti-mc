#!/bin/bash
# Fail when Mojang has shipped a Minecraft release that this repo does not cover.
#
# "Covered" means an uncommented `include "mc-<version>"` line in settings.gradle. Every Mojang release-type version
# (snapshots, pre-releases and release candidates are ignored) released on or after the oldest covered version must be
# either covered or listed in scripts/mc-versions-ignore.txt. Releases older than the oldest covered version never
# fail: dropping old versions is a decision, not drift. Ordering uses Mojang's releaseTime rather than the version
# string, because Mojang switched from 1.21.x to year-based ids (26.1, 26.2, ...) in 2026.
#
# For each uncovered release the script also reports whether Fabric already supports it (stable game version in
# Fabric meta, newest fabric-api build on maven.fabricmc.net) and whether an mc-<version>/ module is already on disk.
#
# Requires: bash, curl, jq. Runs on Linux, macOS and Git Bash on Windows (jq CRLF output is stripped).
# Usage:  ./scripts/check-mc-versions.sh
# Exit:   0 all releases covered or ignored, 1 uncovered releases found, 2 setup or network error.
#
# Overrides (for testing): MOJANG_MANIFEST_URL, FABRIC_GAME_URL, FABRIC_API_METADATA_URL, MC_IGNORE_FILE.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
settings="$repo_root/settings.gradle"
ignore_file="${MC_IGNORE_FILE:-$repo_root/scripts/mc-versions-ignore.txt}"
mojang_url="${MOJANG_MANIFEST_URL:-https://piston-meta.mojang.com/mc/game/version_manifest_v2.json}"
fabric_game_url="${FABRIC_GAME_URL:-https://meta.fabricmc.net/v2/versions/game}"
fabric_api_url="${FABRIC_API_METADATA_URL:-https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/maven-metadata.xml}"

die() { echo "error: $*" >&2; exit 2; }

for tool in curl jq; do
    command -v "$tool" >/dev/null 2>&1 || die "$tool is required"
done
[ -f "$settings" ] || die "settings.gradle not found at $settings"

fetch() { curl -fsSL --retry 3 --retry-delay 5 "$1" || die "could not fetch $1"; }
# jq builds for Windows end lines with CRLF; strip the CR so ids compare cleanly under Git Bash.
jqr() { jq -r "$@" | tr -d '\r'; }

# Covered versions: uncommented `include "mc-X"` / `include 'mc-X'` lines.
covered="$(sed -nE "s/^[[:space:]]*include[[:space:]]+[\"']mc-([^\"']+)[\"'].*/\1/p" "$settings")"
[ -n "$covered" ] || die "no mc-* modules are included in settings.gradle"

# Ignored versions: one per line, `#` starts a comment.
ignored=""
if [ -f "$ignore_file" ]; then
    ignored="$(sed -E 's/#.*//; s/[[:space:]]+//g; /^$/d' "$ignore_file")"
fi

manifest="$(fetch "$mojang_url")"
releases="$(jqr '.versions[] | select(.type == "release") | "\(.releaseTime)\t\(.id)"' <<<"$manifest" | sort)"
[ -n "$releases" ] || die "Mojang manifest lists no releases"

# The oldest covered version, by Mojang release time, is the floor for the check.
floor_time=""
floor_id=""
while IFS= read -r v; do
    t="$(awk -F'\t' -v id="$v" '$2 == id { print $1 }' <<<"$releases")"
    [ -n "$t" ] || die "settings.gradle covers mc-$v but Mojang lists no release with id $v"
    if [ -z "$floor_time" ] || [[ "$t" < "$floor_time" ]]; then
        floor_time="$t"
        floor_id="$v"
    fi
done <<<"$covered"

in_list() { grep -qxF -- "$1" <<<"$2"; }

uncovered=()
ignored_hits=()
while IFS=$'\t' read -r t id; do
    [[ "$t" < "$floor_time" ]] && continue
    in_list "$id" "$covered" && continue
    if [ -n "$ignored" ] && in_list "$id" "$ignored"; then
        ignored_hits+=("$id")
        continue
    fi
    uncovered+=("$id")
done <<<"$releases"

latest="$(jqr '.latest.release' <<<"$manifest")"
echo "Mojang latest release: $latest"
echo "Covered by settings.gradle ($(wc -l <<<"$covered" | tr -d ' ')): $(paste -sd' ' - <<<"$covered")"
echo "Floor: releases before $floor_id (${floor_time%%T*}) are not checked"
if [ ${#ignored_hits[@]} -gt 0 ]; then
    echo "Ignored via $(basename "$ignore_file"): ${ignored_hits[*]}"
fi

if [ ${#uncovered[@]} -eq 0 ]; then
    echo "OK: every Minecraft release since $floor_id is covered or ignored."
    exit 0
fi

# Fabric status is informational; a Fabric outage must not hide the real failure, so fall back to "unknown".
fabric_game="$(curl -fsSL --retry 3 --retry-delay 5 "$fabric_game_url" 2>/dev/null || true)"
fabric_api="$(curl -fsSL --retry 3 --retry-delay 5 "$fabric_api_url" 2>/dev/null || true)"

echo
echo "FAIL: ${#uncovered[@]} Minecraft release(s) not covered:"
for id in "${uncovered[@]}"; do
    t="$(awk -F'\t' -v id="$id" '$2 == id { print $1 }' <<<"$releases")"
    if [ -z "$fabric_game" ]; then
        loader="unknown"
    elif jq -e --arg v "$id" 'any(.[]; .version == $v and .stable)' <<<"$fabric_game" >/dev/null; then
        loader="yes"
    else
        loader="no"
    fi
    if [ -z "$fabric_api" ]; then
        api="unknown"
    else
        api="$(grep -oE "<version>[^<]+\+${id//./\\.}</version>" <<<"$fabric_api" | sed -E 's/<\/?version>//g' \
            | sort -V | tail -1 || true)"
        api="${api:-none}"
    fi
    if [ -d "$repo_root/mc-$id" ]; then
        module="mc-$id/ scaffolded, not included in settings.gradle"
    else
        module="no module"
    fi
    echo "  - $id (released ${t%%T*}): fabric loader=$loader, fabric-api=$api, $module"
done
echo
echo "Add an mc-<version> module and include it in settings.gradle, or list the version in"
echo "scripts/mc-versions-ignore.txt to skip it on purpose."
exit 1
