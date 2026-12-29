#!/usr/bin/env bash
# Builds, and with --push publishes, the container image of each Events service for a release (#472), from the linux
# natives the release run assembled in <dist> (each named in its SHA256SUMS and checked against it here). Each service gets one image per
# architecture, pushed under <ver>-linux-amd64 and <ver>-linux-arm64, and one multi-architecture index under <ver>.
# Nothing is compiled or run while building (see container/Dockerfile).
#
#   publish-images.sh <tag> <dist> <image prefix> [--push]
#
# Without --push it builds each architecture into the local image store, so a machine can check the images by hand;
# with --push it also writes <out>, the file named by IMAGES_OUT (one "<image>@<digest>" line per service index),
# for the attestation step. The prefix is e.g. ghcr.io/open-kitty/spec-kitty-events.
set -euo pipefail

usage() { echo "usage: $0 <tag> <dist> <image prefix> [--push]" >&2; exit 2; }
[ $# -ge 3 ] || usage
tag=$1 dist=$(cd "$2" && pwd) prefix=$3 push=${4:-}
[ -z "$push" ] || [ "$push" = --push ] || usage
[[ $tag =~ ^v([0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?)$ ]] || { echo "not a release tag: $tag" >&2; exit 2; }
ver=${BASH_REMATCH[1]}
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)
revision=$(git -C "$repo" rev-parse HEAD)
# Reproducible images: every file of the build context and the image config date from the tagged commit, so a re-run
# builds the same digests and re-pushing a tag does not move it.
export SOURCE_DATE_EPOCH=${SOURCE_DATE_EPOCH:-$(git -C "$repo" log -1 --format=%ct HEAD)}

context=$(mktemp -d)
trap 'rm -rf "$context"' EXIT
cp "$repo/LICENSE" "$repo/NOTICE" "$here/container/Dockerfile" "$context/"
touch -d "@$SOURCE_DATE_EPOCH" "$context"/*

: > "${IMAGES_OUT:-/dev/null}"
for service in mission-status-api command-cli; do
  image="$prefix/$service"
  refs=()
  for arch in amd64 arm64; do
    case $arch in amd64) target=linux-x64 ;; arm64) target=linux-arm64 ;; esac
    asset="$service-$ver-$target"
    line=$(grep -x "[0-9a-f]\{64\}  $asset" "$dist/SHA256SUMS") || { echo "$asset is not in SHA256SUMS" >&2; exit 1; }
    (cd "$dist" && sha256sum --check --strict --quiet <<<"$line")
    cp "$dist/$asset" "$context/$service-$arch"
    touch -d "@$SOURCE_DATE_EPOCH" "$context/$service-$arch"
    ref="$image:$ver-linux-$arch"
    docker build --quiet --no-cache --platform "linux/$arch" --provenance=false \
      --build-arg SERVICE="$service" --build-arg VERSION="$ver" --build-arg REVISION="$revision" \
      --build-arg SOURCE_DATE_EPOCH="$SOURCE_DATE_EPOCH" \
      --output "type=image,name=$ref,rewrite-timestamp=true" "$context" >/dev/null
    echo "built $ref"
    if [ "$push" = --push ]; then docker push --quiet "$ref" >/dev/null; refs+=("$ref"); fi
    rm "$context/$service-$arch"
  done
  if [ "$push" = --push ]; then
    # The index carries the description and source, so the package page shows them.
    docker buildx imagetools create --tag "$image:$ver" \
      --annotation "index:org.opencontainers.image.source=https://github.com/open-kitty/spec-kitty-events" \
      --annotation "index:org.opencontainers.image.description=The Events $service service, the GraalVM native of release $tag." \
      --annotation "index:org.opencontainers.image.licenses=EUPL-1.2+" \
      "${refs[@]}"
    digest=$(docker buildx imagetools inspect "$image:$ver" --format '{{json .Manifest}}' | python3 -c 'import json,sys; print(json.load(sys.stdin)["digest"])')
    echo "pushed $image:$ver@$digest"
    echo "$image@$digest" >> "${IMAGES_OUT:-/dev/null}"
  fi
done
