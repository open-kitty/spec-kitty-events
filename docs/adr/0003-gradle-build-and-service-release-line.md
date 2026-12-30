---
title: 'ADR-0003: one Gradle build and the release line (service-v*, ended 2026-12-27; now v*)'
description: 'Accepted: Gradle Kotlin DSL on JDK 25 builds every Java artifact; the release asset contract. Amended: Groovy contracts; no macOS natives; one v* line; snapshot between tags.'
doc_status: active
updated: 2026-12-29T00:00:00Z
type: ADR
kind: ADR
authors:
  - human:stijn
---

# ADR-0003: one Gradle build and the release line (`service-v*`, ended 2026-12-27; now `v*`)

**Status:** Accepted

**Date:** 2026-10-29

**Deciders:** operator stijn-dejongh with the Spec Kitty CEO, 2026-10-29.

**Reader:** a maintainer changing how a Java artifact of this repository is built, or how a
service release is cut and what it contains; a core maintainer writing the pin that fetches
a service release.

**Technical Story:** [#147](https://github.com/spec-kitty/spec-kitty-events/issues/147).
Mission `events-domain-services-home-01M64MSB`, operator decisions D3, D4 and D6; research
R-3 and R-4.

Related records: [ADR-0002](./0002-events-domain-owns-its-services.md) (why the services
live here) and [ADR-0004](./0004-dual-artifact-line.md) (how this release line relates to the
Python package line).

**Status note (2026-10-31).** When this record was accepted (2026-10-29), nothing in it had
shipped: the binding's build was moving, the services were to join the build at cutover, and
the first `service-v0.x` pre-release was to be cut only with operator approval. Since then:

- The root Gradle build covers the binding, the services and the contracts:
  `./gradlew verifyAll` checks `:java-binding`, `:mission-status-api`, `:domain-model`,
  `:event-log` and `:contracts`
  ([#150](https://github.com/spec-kitty/spec-kitty-events/pull/150), merged 2026-10-31).
- `service.yml` runs its service jobs on `main`: the four native images (linux-x64,
  linux-arm64, macos-arm64, windows-x64) with their native tests and golden replay, and the
  JVM jar.
- The first pre-release, `service-v0.1.0-rc.1`, has the operator's approval of 2026-10-31
  (rulings on
  [spec-kitty/spec-kitty#6117](https://github.com/spec-kitty/spec-kitty/issues/6117#issuecomment-6544221340)).
  The operator pushes the tag, and `service-release.yml` publishes the asset set of
  [Release assets](#release-assets).

The decisions below are unchanged, apart from the amendments to decision 1 and, on 2026-12-27, to the release line.

**Amended 2026-12-27: one `v*` release line** (#436 WP07; the Operator's ruling "One v13.0.0 line", Appendix Q5 of
Mission `events-13-full-cut-01MASNQX`, under the Architect's direction "Events 13.0.0 as a full architectural cut",
wayfinder `612f2bf`). The `service-v*` part of decisions 3 and 4 is superseded: a release is a tag `vX.Y.Z[-pre]`, and
the `service-v*` line has ended. [ADR-0004](./0004-dual-artifact-line.md) is superseded with it. The asset table below
is the current contract. See [Amendment of 2026-12-27](#amendment-of-2026-12-27-one-v-release-line).

**Amended 2026-11-05:** decision 1 gains one exception: the imported `contracts/build.gradle`
stays Groovy DSL until it is converted. See the amendment under decision 1.

**Amended 2026-12-18 by [ADR-0009](./0009-macos-runs-the-service-jars.md)** (operator
decision, [open-kitty/wayfinder#81](https://github.com/open-kitty/wayfinder/pull/81) option C):
decision 2 builds three targets, not four, and the asset table loses the two `macos-arm64`
natives. macOS stays supported through the jar on Java 25, qualified on macOS in CI and in every
release run. *2026-12-25: no longer qualified on macOS in CI; the macOS jobs are removed (ADR-0009,
amendment 2026-12-25, #407).*

---

## Context and Problem Statement

[ADR-0002](./0002-events-domain-owns-its-services.md) brings the Mission Status Read API and
the Mission Write API write core into this repository. They arrive with build and release
machinery that does not match what is here:

- The Java binding under `java/` builds with Maven (#92).
- Core's service builds with its own Gradle 9.7.1 wrapper, without convention plugins.
- Core's `contracts/` build is Groovy Gradle on 8.14.5.
- Core releases contracts on its own `contract-<module>-v*` tag line.
- Core's `mission-status-api.yml` builds GraalVM native images on a 4-OS matrix with
  build-provenance attestation.

Core [ADR 2026-10-22-1](https://github.com/open-kitty/spec-kitty/blob/e1ff192fa07e67ff972a08590b149716cbac3e97/docs/adr/4.x/2026-10-22-1-the-java-write-service-is-the-canonical-event-writer.md)
D-5 makes the service native first, with a JVM jar as the fallback. Core fetches the binary on
first run and verifies its digest (D6), so the asset names and their checksums are an
interface core codes against. This record decides the toolchain, the native targets, the
release gate and the asset contract.

## Decision Drivers

- One toolchain for every Java artifact in the repository (D3).
- Native first, JVM jar as fallback (core ADR 2026-10-22-1 D-5).
- Core pins a tag and a sha256 per asset, so names must be stable and digests reproducible.
- A release can only be cut from reviewed code on `main`.
- Supply chain: SHA-pinned actions, strict dependency verification, provenance.

## Considered Options

1. **Maven** for every Java artifact.
2. **Gradle with the Kotlin DSL** as the single toolchain (chosen).
3. For distribution: **a jlink JVM-only image** instead of native binaries.
4. For contracts: **a separate contracts tag line** beside the service line.

## Decision Outcome

**Chosen option:** Gradle with the Kotlin DSL, GraalVM native images plus a JVM jar, and one
`service-v*` release line that also carries the contract bundles and tools.

1. **Build.** Gradle with the Kotlin DSL is the single Java toolchain (D3).
   - A root build at the repository root includes `build-logic/`, a build of convention
     plugins.
   - Dependencies come from a version catalog, under strict dependency verification.
   - Gradle wrapper 9.8.1 (sha256-pinned) and JDK 25.
   - The Maven binding migrates to this build (mission WP03), with an unchanged test count.
   - The services and `contracts/` join it at cutover.

   **Amended 2026-11-05 (operator decision).** As first accepted, this decision made the
   Kotlin DSL the single toolchain with no exception. The cutover import (#150) brought core's
   `contracts/build.gradle` in as Groovy DSL, and the root build includes it unchanged as
   `:contracts` (`settings.gradle.kts`); only the mission plan and the cutover runbook recorded
   that. **Changed decision:** `contracts/build.gradle` is a recorded exception and stays
   Groovy until it is converted to the Kotlin DSL. **Reason:** converting it was not part of
   the history-preserving import, and the build runs it green under the same wrapper, JDK and
   dependency verification as every other module. Every new build script is still Kotlin DSL,
   and the exception ends with the conversion, which is tracked in #213. The
   Groovy files under `contracts/tools/fixtures/` are test inputs of the contract tools, not
   build scripts, and are not covered by this decision.

2. **Native image.** GraalVM CE 25 builds 3 targets: linux-x64, linux-arm64 and
   windows-x64 (macos-arm64 dropped for now by ADR-0009; a Mac runs the jar). Reachability hints live in code (`@ImportRuntimeHints`) plus Spring
   AOT. There are no hand-written reflect-config files.
3. **Release.** A release is a tag `service-vX.Y.Z[-pre]` (*superseded 2026-12-27: a tag `vX.Y.Z[-pre]`; see the
   amendment of that date*).
   - The tag must be an ancestor of `main`. The workflow refuses any other tag.
   - Assets are built in a read-only job.
   - The publish job verifies the sha256 sums and attests build provenance. It re-checks
     that the tag still names the built commit, then creates the GitHub release. A `-`
     suffix makes it a pre-release.
   - The asset names are those in the table below, copied from the mission contract
     `contracts/service-release-assets.md`; this record is their durable home.
   - Names are stable: only `<ver>` changes. Adding a deployable or an asset kind is
     additive. Renaming or removing an asset needs a new ADR.
4. **Contract releases.** Core's `contract-<module>-v*` tag line retires. Contract bundles
   and contract tools ride on `service-v*` (D4) (*from 2026-12-27 on `v*`, at the release version*).
5. **Precedent.** The spec-kitty-charter repository has no native or attestation pipeline.
   - The native and attestation design comes from core's `mission-status-api.yml`.
   - The tag, ancestor, verify and publish gate comes from the charter's
     `contract-release.yml`.

### Release assets

`<ver>` is the tag without its leading `v` (amendment of 2026-12-27). For example, tag `v13.0.0-rc.1` gives
`<ver>` = `13.0.0-rc.1`. Every asset is at `<ver>`: every contract module's `info.version` is `<ver>` (full lockstep,
`contracts/versioning-and-compatibility.md`), so `<mission-status-pep440>`, `<mission-write-pep440>` and
`<service-launch-pep440>` are all the PEP 440 form of `<ver>` (`13.0.0rc1`).

| Asset | Content |
|---|---|
| `mission-status-api-<ver>-linux-x64` | GraalVM native executable |
| `mission-status-api-<ver>-linux-arm64` | GraalVM native executable |
| `mission-status-api-<ver>-windows-x64.exe` | GraalVM native executable |
| `mission-status-api-<ver>.jar` | Spring Boot executable jar (JVM fallback, core ADR 2026-10-22-1), with `META-INF/LICENSE` and `META-INF/NOTICE` |
| `command-cli-<ver>-linux-x64` | GraalVM native executable of the write service (#156) |
| `command-cli-<ver>-linux-arm64` | GraalVM native executable of the write service |
| `command-cli-<ver>-windows-x64.exe` | GraalVM native executable of the write service |
| `command-cli-<ver>.jar` | Spring Boot executable jar of the write service (JVM fallback on Java 25), with `META-INF/LICENSE` and `META-INF/NOTICE` |
| `contract-bundles-<ver>.tar.gz` | `LICENSE`, `NOTICE` and the `bundle/` tree that `contracts/tools/bundle.py --bundle-only` writes: `bundle/mission-status/openapi.yaml`, `bundle/mission-write/openapi.yaml` and `bundle/service-launch/openapi.yaml` (deterministic, self-contained) |
| `contract-tools-<ver>.tar.gz` | `LICENSE`, `NOTICE`, `contracts/tools/*.py`, `pins.json`, `enum_pins.json` (no test fixtures) |
| `openkitty_events_mission_status_client-<mission-status-pep440>-py3-none-any.whl` | the Python client generated from `bundle/mission-status/openapi.yaml` (distribution `openkitty-events-mission-status-client`, import package `openkitty_events_mission_status_client`, #388) |
| `openkitty_events_mission_write_client-<mission-write-pep440>-py3-none-any.whl` | the Python client generated from `bundle/mission-write/openapi.yaml` (distribution `openkitty-events-mission-write-client`, import package `openkitty_events_mission_write_client`, #388) |
| `openkitty_events_service_launch_client-<service-launch-pep440>-py3-none-any.whl` | the Python client generated from `bundle/service-launch/openapi.yaml`, the handshake, health and shutdown both services serve (distribution `openkitty-events-service-launch-client`, import package `openkitty_events_service_launch_client`, #436) |
| `<asset>.sha256` | one per asset above, in `sha256sum` format: `<64-hex>  <asset>` |
| `SHA256SUMS` | every asset above, in `sha256sum` format, sorted by name |

- **Provenance:** every asset except the `.sha256` files and `SHA256SUMS` has a
  build-provenance attestation
  (`gh attestation verify <asset> --repo open-kitty/spec-kitty-events --signer-workflow open-kitty/spec-kitty-events/.github/workflows/service-release.yml --source-ref
  refs/tags/<tag>`; without the signer and ref flags any workflow in the repository would pass).
- **Tarballs** are built with a deterministic file order and owner
  (`tar --sort=name --owner=0 --group=0 --numeric-owner --mtime=@<commit-time>`, then
  `gzip -n`). Rebuilding from the same commit gives the same sha256.
- **The write service** (`command-cli`, #156) follows the same scheme:
  `command-cli-<ver>-<target>[.exe]` and `command-cli-<ver>.jar`. Added on 2026-10-31, as the
  additive change this ADR allows; it was "future" until then. Core pins it with the asset prefix
  `command-cli` (core `src/kernel/service_pin.py`).
- **The Python clients** (#388, operator decision of 2026-12-24; [ADR-0002](./0002-events-domain-owns-its-services.md)
  amendment of that date): one wheel per contract module, generated from the module's bundle in the
  release's `contract-bundles-<ver>.tar.gz` and packed with the standard library only
  (`scripts/release/python-client-wheel.py`), so the same commit gives the same bytes (shown on
  Linux in CI and on two development machines; not guaranteed across generator versions). The
  generator reads a model view of the bundle, with one template patch (`contracts/build.gradle`),
  because `bundle.py` fully dereferences by design and the generator numbers or misreads the inlined
  schemas; whether to generate from the split tree instead is a follow-up question. A wheel is
  versioned with its released contract (which, from 2026-12-27, is `<ver>` itself: full lockstep): `<mission-status-pep440>` is the PEP 440
  form of `bundle/mission-status/openapi.yaml`'s `info.version` (`1.0.2` stays `1.0.2`, `1.0.2-rc.1`
  is `1.0.2rc1`), and likewise for `mission-write`. A release ships no `-SNAPSHOT` contract
  (Operator decision of 2026-12-24, "Finalise contracts on release"): the release workflow's gate
  refuses one with `SNAPSHOT_RELEASE_REFUSED` before anything is built, on the tag push and the
  rehearsal alike (`service-release-assets.sh --check-contracts`), and the assets script refuses
  it again on the bundles, so a snapshot's wheel is never published, and every service release
  pull request gives each contract a release version (`1.0.Z-rc.N` on the initial line; the final
  only on an Operator decision; from 2026-12-27 every module carries the release version, `13.0.0-rc.N` then
  `13.0.0`). A wheel's name does not identify its bytes: they depend also on
  the generator pin, the template patch and model view, the generator options, the packer and
  `LICENSE`, so a contract unchanged since the last release can ship different bytes under the
  same name. Consumers identify a client by the release tag and the wheel's sha256 (`SHA256SUMS`,
  the attestation). The assets script runs `python-client-wheel.py verify` on each wheel for its
  bundle's version (file name and version, METADATA and WHEEL, a self-consistent RECORD, no
  numbered class name); that the wheel was generated from that bundle rests on the release run's
  artifacts and attestation. Added on 2026-12-24, as the additive change this ADR
  allows; consumers read [the Python client guide](../guides/python-client.md).

## Amendment of 2026-12-27: one `v*` release line

**Decision.** One release line, `v*` (#436 WP07, FR-050 to FR-053; the Operator's ruling "One v13.0.0 line"; wayfinder
`612f2bf`). A tag `vX.Y.Z[-pre]` on a commit of `main` runs `service-release.yml`, the only workflow that runs on
`v*` tags, and it publishes on GitHub only, never on PyPI: the natives of both services for linux-x64, linux-arm64 and
windows-x64 (no macOS, [ADR-0009](./0009-macos-runs-the-service-jars.md)), their JVM jars, the contract bundles, the
contract tools and the three client wheels, each with its `.sha256` and a provenance attestation, all at `<ver>`.

- **One version.** The version is recorded once, in every contract module's `info.version` (full lockstep). The release
  pull request of each tag sets it (`13.0.0-rc.N`, then `13.0.0`) and runs `scripts/changelog.py collect`, which folds
  both fragment folders into one section of `CHANGELOG.md`. The tag must name exactly that version: `service-release.yml`'s
  gate runs `contracts/tools/release_check.py --release-version <ver>` and `scripts/changelog.py release-check --version <ver>`
  before anything is built (#314); a rehearsal only warns. The natives and the jars take `<ver>` from the tag, and the
  wheels are named from the bundles' version. No version is read from `pyproject.toml`, which is the manifest of the
  development tooling only.
- **The assets.** As the table above, which loses `conformance-fixtures-<ver>.tar.gz`: the conformance trees, the
  artifact-conformance cases and the leak patterns it staged were retired with the Python package (#436 WP05), so
  `scripts/release/service-release-assets.sh` staged paths that no longer exist and would have failed. Removing an
  asset needs a new ADR (decision 3); this amendment is that record.
- **Order.** `v13.0.0-rc.1`, Core S1b-α integrates, further release candidates if needed, then `v13.0.0` (FR-053;
  the Operator ruled on 2026-12-29 that no further candidate is needed, so `v13.0.0` follows `v13.0.0-rc.1`).
  Tags are the Operator's act. Before the first `v13` tag the Operator adds a tag ruleset protecting `v*` and, only
  after it is in place, moves the `service-release` environment's tag policy from `service-v*` to `v*` (C-006), so no
  unprotected `v*` tag can reach the environment; the environment keeps its name.
  The Operator also deletes the `pypi` and `testpypi` environments, which nothing has used since #339 (ruling Q-28);
  the release-protection audit no longer expects them.
- **What ends.** The `service-v*` line: its released history stays in `service/CHANGELOG.md`, and its tags and
  releases stay as published. [ADR-0004](./0004-dual-artifact-line.md) (two independent lines) is superseded.
- **Contract compatibility.** `contracts/tools/breaking_check.py` takes its baseline from the latest final `vX.Y.Z`
  tag of the line (major 13 or higher; a release candidate is never a baseline, ruling Q-27) and runs on pull requests that touch `contracts/` (#151, the runner part); it is advisory,
  not a required check.
- **Editorial correction.** The provenance command under [Release assets](#release-assets) names
  `open-kitty/spec-kitty-events` as repository and signer, the repository 13.0.0 is built from; it named the former
  `spec-kitty` org.

## Amendment of 2026-12-28: `main` reopens a development version after every tag

**Decision.** Between tags `main` carries a development version, `<next>-SNAPSHOT`, in every contract module's
`info.version` and as the top heading of every module `CHANGELOG.md` (the Operator's decision on #452, option B,
2026-12-28). The release pull request still sets the release version, and the tag names its merge commit. A small
reopening pull request after the tag then moves `main` on:

- after a release candidate `X.Y.Z-rc.N`, to `X.Y.Z-SNAPSHOT`;
- after a final `X.Y.Z`, to `X.Y.(Z+1)-SNAPSHOT`. A later pull request whose change needs a minor or a major raises
  it, in every module at once.

**Why.** Without the step, `main` went on naming a released version after `v13.0.0-rc.1`. The next contract change
then had nowhere to record itself: a module `CHANGELOG.md` heading for a version already released, or a heading
of its own invention (#460 added `## Unreleased`). After a final tag, the next contract change would also have had to
move every module's version itself (#180's hotspot). The rejected option was to keep the released version on `main`
and teach the tools to read it as the next one not yet named. That changes the version rules of two tools, while this
option uses the snapshot reading that `breaking_check.py` and `release_check.py` already have.

**Consequences.** One more small pull request per tag. `13.0.0-SNAPSHOT` after `13.0.0-rc.1` sorts below the release
candidate by semver precedence, though it is the later work. No check compares the two: a release candidate is never a
baseline (ruling Q-27), and a snapshot is never released (`SNAPSHOT_RELEASE_REFUSED`). The steps are in the release
guide, [Cut a release](../guides/service-protocol-and-releases.md#cut-a-release), step 8.

## Amendment of 2026-12-29: releases also publish to GitHub Packages

**Decision.** From `v13.0.0` a release also publishes to GitHub Packages (#472; the Operator's decision of
2026-12-29, which held the tag for it). The service jars and the contract bundles go to the Maven registry as
`org.open-kitty.events:<name>:<ver>`, and one container image per service, built from its linux natives, goes to
`ghcr.io/open-kitty/spec-kitty-events/<service>:<ver>`. The GitHub release stays the canonical distribution and keeps
every asset of the table above; the wheels stay there only, since GitHub Packages has no Python registry.

**How.** A second write job, `packages`, runs after `publish` in the same `service-release` environment, with
`packages: write` and what the image attestations need, and no `contents: write`. It downloads the release
`publish` created, checks it against `SHA256SUMS`, and publishes those files: nothing is rebuilt, so a Maven artifact
has its asset's sha256 and the release's attestations cover it, and an image holds its asset's bytes on a pinned base.
The images get attestations of their own. The read-only `assemble` job builds both on every run and publishes them
to a throwaway registry and a local directory, so a rehearsal shows they publish.

**Why this way.** Publishing from the assembled, attested files keeps one build and one set of bytes per version. A
separate job after the release keeps `publish` as it was. It also means no package exists for a release that was not
created, and a failed package step can be re-run without touching the release: the Maven step skips what is already
published with the release's bytes, and the images push again under the same tags. The cost is a second approval per
release.

**Consequences.** The Maven packages follow the repository's visibility; a new container image is private until an
organisation owner makes it public. Reading from GitHub's Maven registry needs a token even when a package is
public. A package tag moved outside the release run is not yet detected by the audit (#474). The steps and the table are in the release guide,
[GitHub Packages](../guides/service-protocol-and-releases.md#github-packages).

**Follow-up of 2026-12-30 (#476).** The `v13.0.0` run published the Maven packages and then failed building the
images' index: on GitHub's runner the images carry Docker media types, and a Docker manifest list takes no
annotations. The images are now built as the Charter's are (its `scripts/release/publish-image.sh`): a BuildKit
builder created for the run, pinned by digest, builds both platforms and pushes OCI images, whose index keeps its
annotations, under one tag per release. `assemble` now pushes the images to a throwaway registry, since a build-only
check had not reached the push. `v13.0.0` has no images; they publish from the next release.

## Consequences

### Positive

- One wrapper, one catalog and one verification file for every Java artifact.
- Core codes against fixed asset names and verifies every download by digest.
- Provenance can be checked independently of this repository's CI logs.
- `acceptance-jvm` in core gets its contract tools from a release
  (`contract-tools-<ver>.tar.gz`) instead of a source checkout (D6).
- (2026-12-27) A consumer pins one tag for the services, the bundles and the clients, which cannot disagree on a version.

### Negative

- Contributors need JDK 25. Native builds need GraalVM, which runs in CI, not locally.
- At cutover the service's 9.7.1 build and the contracts' 8.14.5 build must be re-wrapped
  onto 9.8.1, and their verification metadata merged into the root file.
- A contract-only fix now costs a service release, because contracts ride on `service-v*` (on `v*` from
  2026-12-27, where every module moves with every release: full lockstep).

### Risks

- **Native image drift.** A missing reachability hint shows up only in the native build.
  Mitigation: the native tests run in CI on every native target. Publishing the reachability
  metadata they generate as a build artifact for review is a cutover follow-up (runbook
  section 4).
- **Platform runners.** The arm64 and Windows runners may lag or fail (the macOS runner did,
  which is one reason for ADR-0009). Every asset in the
  table is part of the contract, so a failed target blocks the release rather than
  shipping a partial set.
- **Binary size.** Native binaries are large. Sizes are recorded on the first build; the
  first-run fetch (D6) keeps them out of the PyPI wheel.

## Alternatives considered

### Maven

Rejected (D3). The service and the contracts already build with Gradle; keeping Maven for the
binding means two toolchains.

### A jlink JVM-only distribution

Rejected. Core ADR 2026-10-22-1 D-5 makes the service native first, with the JVM jar only as
the fallback. Each release still carries the jar, for that fallback.

### A separate contracts tag line

Rejected (D4). The contracts are versioned with the services that implement them; a second
tag line would let a contract release and the service that serves it disagree.

## Revisit when

- A target platform is added or dropped.
- A consumer needs contract bundles on a cadence the service line does not give.

## References

- Core ADRs:
  [2026-10-01-2](https://github.com/spec-kitty/spec-kitty/blob/main/docs/adr/4.x/2026-10-01-2-mission-status-read-api-and-dashboard-extraction.md),
  [2026-10-14-1](https://github.com/spec-kitty/spec-kitty/blob/main/docs/adr/4.x/2026-10-14-1-event-native-core-one-canonical-event-writer.md),
  [2026-10-22-1](https://github.com/open-kitty/spec-kitty/blob/e1ff192fa07e67ff972a08590b149716cbac3e97/docs/adr/4.x/2026-10-22-1-the-java-write-service-is-the-canonical-event-writer.md),
  [2026-10-27-1](https://github.com/open-kitty/spec-kitty/blob/e1ff192fa07e67ff972a08590b149716cbac3e97/docs/adr/4.x/2026-10-27-1-the-write-service-protocol-is-loopback-http-with-a-bearer-token.md).
- Mission artifacts: `kitty-specs/events-domain-services-home-01M64MSB/spec.md` (D3, D4, D6),
  `research.md` (R-3, R-4), `contracts/service-release-assets.md`.
