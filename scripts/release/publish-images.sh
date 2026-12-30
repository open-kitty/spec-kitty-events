#!/usr/bin/env bash
# Builds, and with --push publishes, the container image of each Events service for a release (#472), from the linux
# natives the release run assembled in <dist> (each named in its SHA256SUMS and checked against it here). Each service
# gets one image for linux/amd64 and linux/arm64, under the tag <ver>. Nothing is compiled or run while building (see
# container/Dockerfile).
#
#   publish-images.sh <tag> <dist> <image prefix> [--push]
#
# The images are built by a BuildKit builder created for this run (docker-container driver, pinned by digest), as the
# Charter's scripts/release/publish-image.sh does: it writes OCI images whatever the machine's image store, so each
# index carries its own annotations (#476). Without --push both platforms are only built, in that builder; with --push
# each index is pushed and IMAGES_OUT names a file that gets one "<image>@<digest>" line per service, for the
# attestation step. The prefix is e.g. ghcr.io/open-kitty/spec-kitty-events.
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
# Every file of the build context and the image config date from the tagged commit, so a rebuild gives the same digests.
export SOURCE_DATE_EPOCH=${SOURCE_DATE_EPOCH:-$(git -C "$repo" log -1 --format=%ct HEAD)}

context=$(mktemp -d)
builder="events-images-$$"
trap 'rm -rf "$context"; docker buildx rm --force "$builder" >/dev/null 2>&1 || true' EXIT
# network=host lets the builder reach a registry on the machine's loopback, as the rehearsal's throwaway one.
docker buildx create --name "$builder" --driver docker-container --driver-opt network=host \
  --driver-opt image=moby/buildkit:v0.33.1@sha256:cec9f139f45e93c5c69c60f8b07cfad9f43f4ef6b6a6cd917527fea5ff2e3dea \
  >/dev/null
cp "$repo/LICENSE" "$repo/NOTICE" "$here/container/Dockerfile" "$context/"

: > "${IMAGES_OUT:-/dev/null}"
for service in mission-status-api command-cli; do
  image="$prefix/$service"
  for arch in amd64 arm64; do
    case $arch in amd64) target=linux-x64 ;; arm64) target=linux-arm64 ;; esac
    asset="$service-$ver-$target"
    line=$(grep -x "[0-9a-f]\{64\}  $asset" "$dist/SHA256SUMS") || { echo "$asset is not in SHA256SUMS" >&2; exit 1; }
    (cd "$dist" && sha256sum --check --strict --quiet <<<"$line")
    cp "$dist/$asset" "$context/$service-$arch"
  done
  touch -d "@$SOURCE_DATE_EPOCH" "$context"/*
  output="type=image,name=$image:$ver,oci-mediatypes=true,rewrite-timestamp=true"
  [ "$push" = --push ] && output="$output,push=true"
  docker buildx build --builder "$builder" --quiet --no-cache --platform linux/amd64,linux/arm64 --provenance=false \
    --build-arg SERVICE="$service" --build-arg VERSION="$ver" --build-arg REVISION="$revision" \
    --build-arg SOURCE_DATE_EPOCH="$SOURCE_DATE_EPOCH" \
    --annotation "index:org.opencontainers.image.source=https://github.com/open-kitty/spec-kitty-events" \
    --annotation "index:org.opencontainers.image.description=The Events $service service, the GraalVM native of release v$ver." \
    --annotation "index:org.opencontainers.image.licenses=EUPL-1.2+" \
    --output "$output" "$context" >/dev/null
  rm "$context/$service-amd64" "$context/$service-arm64"
  if [ "$push" = --push ]; then
    digest=$(docker buildx imagetools inspect "$image:$ver" --format '{{json .Manifest}}' | python3 -c 'import json,sys; print(json.load(sys.stdin)["digest"])')
    echo "pushed $image:$ver@$digest"
    echo "$image@$digest" >> "${IMAGES_OUT:-/dev/null}"
  else
    echo "built $image:$ver"
  fi
done
