#!/usr/bin/env bash
# Assembles the assets of a release of the one v* line (#436; ADR 0003, "Release assets", amendment of 2026-12-27; the
# asset table there is the contract, and tests/test_service_workflows.py checks this script against it).
#
# Usage:
#   scripts/release/service-release-assets.sh <tag> <outdir> <native-artifacts-dir>
#   scripts/release/service-release-assets.sh --list-assets <ver>
#   scripts/release/service-release-assets.sh --check-contracts
#
# <tag>                   vX.Y.Z[-pre]; <ver> is the tag without its leading v.
# --check-contracts       refuses, with SNAPSHOT_RELEASE_REFUSED, any contract module whose info.version ends in
#                         -SNAPSHOT (Operator decision of 2026-12-24, "Finalise contracts on release"): a release
#                         ships each contract, and its client wheel, only at a released version (13.0.Z-rc.N
#                         counts), so a snapshot's wheel is never published. A contract with no usable version
#                         fails as an unusable contract instead. service-release.yml's gate runs it before
#                         anything is built; assembling the assets runs it again on the bundles. --list-assets
#                         does not refuse, so it still lists the assets of a SNAPSHOT tree (.devN versions).
# <outdir>                created if absent; it must be empty.
# <native-artifacts-dir>  holds the three natives and the JVM fallback jar of each deployable
#                         (mission-status-api-<ver>-<target>[.exe], mission-status-api-<ver>.jar,
#                         command-cli-<ver>-<target>[.exe], command-cli-<ver>.jar), as service.yml uploads them,
#                         and the Python client wheel of each contract module (#388), packed by
#                         python-client-wheel.py from the same bundle: its name carries the PEP 440 form of the
#                         module's info.version, which is <ver> in full lockstep (13.0.0-rc.1 gives 13.0.0rc1;
#                         service-release.yml's gate checks the lockstep before anything is built).
#
# Environment:
#   BUNDLE_OUT         required: the --out directory of `contracts/tools/bundle.py --bundle-only`;
#                      its bundle/ tree becomes contract-bundles-<ver>.tar.gz, and each module's info.version
#                      there names its client wheel. With --list-assets it is optional: without it the
#                      versions are read from the split roots under REPO_ROOT/contracts/.
#   REPO_ROOT          the checkout holding contracts/tools/ and service/ (default: the git top level).
#
# No conformance-fixtures tarball (#436 WP07): the conformance trees, the artifact-conformance cases and the leak
# patterns it staged from service/ were retired with the Python package (WP05), so it is no asset any more.
#   SOURCE_DATE_EPOCH  the tarball mtime (default: the commit time of HEAD in REPO_ROOT).
#
# The tarballs are deterministic (sorted names, owner 0, fixed mode and mtime, gzip -n), so running
# this twice on the same commit gives the same sha256 for every asset. Each client wheel must pass
# python-client-wheel.py verify for its bundle's version (name, METADATA, WHEEL, a self-consistent RECORD, no
# numbered class); that it was generated from that bundle rests on the run that built it and the attestation.
# It publishes nothing. Needs python3 3.10+ (python-client-wheel.py reads TOML with tomllib, or with tomli below
# 3.11; #447).
set -euo pipefail

TAG_RE='^v([0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?)$'
# No macos-arm64 (operator decision of 2026-12-18, wayfinder#81 option C; ADR-0009): a Mac runs the jar.
TARGETS=(linux-x64 linux-arm64 windows-x64)
# The deployables (ADR 0002): the read service and the write service (command-cli, #156).
DEPLOYABLES=(mission-status-api command-cli)
# The contract modules, each with its published Python client (#388): the two ledger contracts and the launch
# contract both services share (#436).
MODULES=(mission-status mission-write service-launch)
WHEEL_TOOL="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/python-client-wheel.py"

die() {
  echo "service-release-assets: $*" >&2
  exit 1
}

# The contract a module's wheel is named from: the bundle when BUNDLE_OUT is set, else the split root.
contract_of() {
  if [ -n "${BUNDLE_OUT:-}" ]; then
    echo "$BUNDLE_OUT/bundle/$1/openapi.yaml"
  else
    echo "${REPO_ROOT:-$(git rev-parse --show-toplevel)}/contracts/$1/openapi.yaml"
  fi
}

# The client wheel's file name for a module (PEP 427, the PEP 440 form of its info.version).
wheel_of() {
  python3 -I "$WHEEL_TOOL" name "$1" "$(contract_of "$1")" || die "no wheel name for the $1 contract"
}

# Exit 1 with SNAPSHOT_RELEASE_REFUSED when any module's contract is unreleased, or naming the unusable contract
# when one cannot be read or its version has no PEP 440 form; prints every refusal.
check_contracts() {
  local module status refused=0 unusable=()
  for module in "${MODULES[@]}"; do
    status=0
    python3 -I "$WHEEL_TOOL" released "$module" "$(contract_of "$module")" || status=$?
    case "$status" in
      0) ;;
      1) refused=1 ;;
      *) unusable+=("$module") ;;
    esac
  done
  [ "${#unusable[@]}" -eq 0 ] || die "unusable contract: ${unusable[*]}: no readable info.version with a PEP 440 form"
  [ "$refused" -eq 0 ] || die "SNAPSHOT_RELEASE_REFUSED: a release needs every contract at a released version"
}

# The release assets for <ver>, without the checksum files. Keep in step with the ADR 0003 table.
assets() {
  local ver="$1" target deployable
  for deployable in "${DEPLOYABLES[@]}"; do
    for target in "${TARGETS[@]}"; do
      if [ "$target" = windows-x64 ]; then
        echo "${deployable}-${ver}-${target}.exe"
      else
        echo "${deployable}-${ver}-${target}"
      fi
    done
    echo "${deployable}-${ver}.jar"
  done
  echo "contract-bundles-${ver}.tar.gz"
  echo "contract-tools-${ver}.tar.gz"
  local module
  for module in "${MODULES[@]}"; do
    wheel_of "$module"
  done
}

if [ "${1:-}" = "--check-contracts" ]; then
  [ $# -eq 1 ] || die "usage: $0 --check-contracts"
  check_contracts
  echo "service-release-assets: every contract module is at a released version"
  exit 0
fi

if [ "${1:-}" = "--list-assets" ]; then
  [ $# -eq 2 ] || die "usage: $0 --list-assets <ver>"
  list="$(assets "$2")" || exit 1
  echo "$list"
  exit 0
fi

[ $# -eq 3 ] || die "usage: $0 <tag> <outdir> <native-artifacts-dir>"
tag="$1"
outdir="$2"
natives="$3"

[[ "$tag" =~ $TAG_RE ]] || die "'$tag' is not a release tag (vX.Y.Z[-pre])"
ver="${BASH_REMATCH[1]}"

: "${BUNDLE_OUT:?BUNDLE_OUT must name the --out directory of contracts/tools/bundle.py --bundle-only}"
[ -d "$BUNDLE_OUT/bundle" ] || die "no bundle/ tree under BUNDLE_OUT=$BUNDLE_OUT"
[ -d "$natives" ] || die "no native artifacts directory: $natives"
# Only released contract versions ship (SNAPSHOT_RELEASE_REFUSED), whoever calls this script.
check_contracts
# The wheel names come from the bundles; a contract version with no PEP 440 form stops here, before anything
# is built (the later uses of `assets` run in command substitutions and pipelines, where a failure would not).
assets "$ver" > /dev/null || die "cannot list the assets of $ver"
REPO_ROOT="${REPO_ROOT:-$(git rev-parse --show-toplevel)}"
[ -d "$REPO_ROOT/contracts/tools" ] || die "no contracts/tools/ under $REPO_ROOT"
[ -d "$REPO_ROOT/service" ] || die "no service/ under $REPO_ROOT: a release needs the services"
if [ -z "${SOURCE_DATE_EPOCH:-}" ]; then
  SOURCE_DATE_EPOCH="$(git -C "$REPO_ROOT" log -1 --format=%ct)"
fi
export SOURCE_DATE_EPOCH

mkdir -p "$outdir"
outdir="$(cd "$outdir" && pwd)"
if [ -n "$(ls -A "$outdir")" ]; then
  die "$outdir is not empty"
fi
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# Deterministic tar.gz of the given paths, relative to <dir>.
det_tar() {
  local out="$1" dir="$2"
  shift 2
  LC_ALL=C tar --sort=name --format=gnu --owner=0 --group=0 --numeric-owner \
    --mode='u+rwX,go+rX,go-w' --mtime="@${SOURCE_DATE_EPOCH}" \
    -C "$dir" -cf - "$@" | gzip -n -9 > "$out"
}

# Copies <src> (relative to <from>) into <to>/<dest>, creating parent directories.
stage() {
  local from="$1" src="$2" to="$3" dest="$4"
  [ -e "$from/$src" ] || die "missing $from/$src"
  mkdir -p "$(dirname "$to/$dest")"
  cp -R "$from/$src" "$to/$dest"
}

# 1. The natives and the JVM fallback jar of each deployable.
for name in $(assets "$ver" | grep -E '^(mission-status-api|command-cli)-'); do
  [ -f "$natives/$name" ] || die "missing $natives/$name"
  cp "$natives/$name" "$outdir/$name"
done

# 1b. The Python client wheels, each checked for the version of the bundle it ships with: its PEP 427 name,
#     METADATA, WHEEL, a self-consistent RECORD and no numbered class (python-client-wheel.py verify). That it was
#     generated from this bundle rests on the build job that produced it, not on this check.
for module in "${MODULES[@]}"; do
  name="$(wheel_of "$module")"
  [ -f "$natives/$name" ] || die "missing $natives/$name"
  python3 -I "$WHEEL_TOOL" verify "$module" "$(contract_of "$module")" "$natives/$name" \
    || die "$name fails the client wheel checks for the $module bundle's version (see above)"
  cp "$natives/$name" "$outdir/$name"
done

# 1c. Each jar carries the licence and the notice (EUPL-1.2 Art. 5; Operator ruling "Before rc.1").
for jar in "mission-status-api-${ver}.jar" "command-cli-${ver}.jar"; do
  listing="$(python3 -I -c 'import sys, zipfile; print("\n".join(zipfile.ZipFile(sys.argv[1]).namelist()))' "$outdir/$jar")"
  for entry in META-INF/LICENSE META-INF/NOTICE; do
    printf '%s\n' "$listing" | grep -qx "$entry" || die "$jar has no $entry"
  done
done

# 2. contract-bundles: the bundle/ tree, as bundle.py wrote it, with the licence and the notice at its root.
bundles="$work/bundles"
mkdir -p "$bundles"
cp -R "$BUNDLE_OUT/bundle" "$bundles/bundle"
stage "$REPO_ROOT" LICENSE "$bundles" LICENSE
stage "$REPO_ROOT" NOTICE "$bundles" NOTICE
det_tar "$outdir/contract-bundles-${ver}.tar.gz" "$bundles" LICENSE NOTICE bundle

# 3. contract-tools: the tool scripts and the two pin files, no test fixtures.
tools="$work/tools"
mkdir -p "$tools"
for f in "$REPO_ROOT"/contracts/tools/*.py; do
  stage "$REPO_ROOT" "contracts/tools/$(basename "$f")" "$tools" "contracts/tools/$(basename "$f")"
done
stage "$REPO_ROOT" contracts/tools/pins.json "$tools" contracts/tools/pins.json
stage "$REPO_ROOT" contracts/tools/enum_pins.json "$tools" contracts/tools/enum_pins.json
stage "$REPO_ROOT" LICENSE "$tools" LICENSE
stage "$REPO_ROOT" NOTICE "$tools" NOTICE
det_tar "$outdir/contract-tools-${ver}.tar.gz" "$tools" LICENSE NOTICE contracts

# 4. One .sha256 per asset and SHA256SUMS, sorted by name.
(
  cd "$outdir"
  for name in $(assets "$ver"); do
    sha256sum "$name" > "$name.sha256"
  done
  assets "$ver" | LC_ALL=C sort | xargs sha256sum > SHA256SUMS
)

# 5. The set must equal the contract exactly: nothing missing, nothing extra.
expected="$work/expected"
actual="$work/actual"
{
  assets "$ver"
  assets "$ver" | sed 's/$/.sha256/'
  echo SHA256SUMS
} | LC_ALL=C sort > "$expected"
(cd "$outdir" && find . -mindepth 1 -maxdepth 1 -printf '%f\n') | LC_ALL=C sort > "$actual"
if ! diff -u "$expected" "$actual"; then
  die "the asset set in $outdir differs from the contract (ADR 0003)"
fi
(cd "$outdir" && sha256sum --check --strict --quiet SHA256SUMS)
echo "service-release-assets: $(wc -l < "$expected" | tr -d ' ') files for $tag in $outdir"
