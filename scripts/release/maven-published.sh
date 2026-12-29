#!/usr/bin/env bash
# Which of a release's Maven artifacts (#472) the registry already holds, so a re-run of the packages job publishes
# only what is missing: GitHub's Maven registry refuses a version that is already there (409), so publishing it again
# would fail the job before the images. Prints the artifactIds to skip, comma-separated (possibly none). An artifact
# already there must have the bytes of its release asset (its line in SHA256SUMS); a different one fails (exit 1).
#
#   maven-published.sh <dist> <ver> <repository url>
#
# The url is the Maven repository, e.g. https://maven.pkg.github.com/open-kitty/spec-kitty-events, or a file:// one;
# GITHUB_TOKEN, when set, is sent as the bearer token.
set -euo pipefail
[ $# -eq 3 ] || { echo "usage: $0 <dist> <ver> <repository url>" >&2; exit 2; }
dist=$1 ver=$2 url=${3%/}
auth=()
[ -z "${GITHUB_TOKEN:-}" ] || auth=(--header "Authorization: Bearer $GITHUB_TOKEN")
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT

skip=()
for item in mission-status-api:jar command-cli:jar contract-bundles:tar.gz; do
  id=${item%%:*} ext=${item#*:}
  file="$id-$ver.$ext"
  want=$(awk -v f="$file" '$2 == f {print $1}' "$dist/SHA256SUMS")
  [ -n "$want" ] || { echo "$file is not in $dist/SHA256SUMS" >&2; exit 1; }
  : > "$tmp"
  remote="$url/org/open-kitty/events/$id/$ver/$file"
  if [[ $remote == file://* ]]; then
    # A file:// repository (a check by hand): there or not.
    if [ -f "${remote#file://}" ]; then cp "${remote#file://}" "$tmp"; code=200; else code=404; fi
  else
    code=$(curl --silent --location --output "$tmp" --write-out '%{http_code}' "${auth[@]}" "$remote") || code=000
  fi
  case $code in
    200)
      got=$(sha256sum "$tmp" | cut -d' ' -f1)
      if [ "$got" != "$want" ]; then
        echo "$file is already published with sha256 $got, not the release's $want" >&2
        exit 1
      fi
      skip+=("$id") ;;
    *)
      # Anything but a download counts as not published: if it is there after all, publishing it fails (409), which
      # is the failure this script avoids, never a wrong skip. The registry's answer for a version not yet published
      # is not pinned here.
      echo "$file: HTTP $code, publishing it" >&2 ;;
  esac
done
(IFS=,; echo "${skip[*]}")
