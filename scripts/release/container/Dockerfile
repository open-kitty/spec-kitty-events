# The container image of one Events service (#472): the release's linux native of that service, as assembled and
# attested by the release run, on a pinned Debian base. Nothing is compiled or run while building, so an arm64 image
# builds on an x64 runner without emulation. Debian, not distroless: the natives link glibc and libz, and the
# distroless images carry no libz.
FROM debian:bookworm-slim@sha256:8fc23199a66929a35c183c2592c022cd5a99f07fd512fc0e1b9cee4b7329fe2c
ARG SERVICE
ARG VERSION
ARG REVISION
ARG TARGETARCH
LABEL org.opencontainers.image.source="https://github.com/open-kitty/spec-kitty-events" \
      org.opencontainers.image.url="https://github.com/open-kitty/spec-kitty-events/releases/tag/v${VERSION}" \
      org.opencontainers.image.version="${VERSION}" \
      org.opencontainers.image.revision="${REVISION}" \
      org.opencontainers.image.licenses="EUPL-1.2+" \
      org.opencontainers.image.title="Events ${SERVICE}" \
      org.opencontainers.image.description="The Events ${SERVICE} service, the GraalVM native of release v${VERSION}."
COPY LICENSE NOTICE /usr/share/doc/events/
# One fixed path for both services, since an exec-form ENTRYPOINT cannot name a build argument.
COPY --chmod=0755 ${SERVICE}-${TARGETARCH} /usr/local/bin/events-service
# The service needs no root; 65532 is the conventional unprivileged id. A bind-mounted --state-dir or --storage-dir
# must be owned by it (the launcher refuses a state directory others can reach), or run with --user <your uid>.
USER 65532:65532
# The services bind 127.0.0.1 only (LAUNCHER.md): run the container with --network host, or reach it from inside.
ENTRYPOINT ["/usr/local/bin/events-service"]
