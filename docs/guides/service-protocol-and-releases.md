---
title: Service protocol and releases
description: 'The CLI-to-write-service protocol in practice, the one v* release line and its assets, how core pins a release, how to cut one, and its protection.'
doc_status: active
updated: 2026-12-29T00:00:00Z
type: Guide
kind: How-To
related:
  - guides/running-the-service
  - guides/service-cutover-runbook
---

# Service protocol and releases

> **Where the services live.** The services and their contracts live in this repository,
> under `service/` and `contracts/`, imported from core at `512567eee71e31bb39f580c4f7acf8b865e9d1b2` with their history
> ([ADR-0002](../adr/0002-events-domain-owns-its-services.md)).
> - The write service, `command-cli`, is built (#156); it shipped on the ended `service-v*` line from
>   `service-v0.1.0-rc.2`, and ships on the `v*` line from 13.0.0.
> - Its write core (#160, #161) ships from `service-v0.1.0-rc.3`, the release core's binding
>   (#6195) pins. Since #404 the service runs no git and commits nothing (`coordination_ref_commit`
>   is removed); since #418 it keeps each Mission's ledger in its own storage by `mission_id` and
>   mints every `event_id` ([ADR-0010](../adr/0010-events-services-keep-ledgers-in-their-own-storage.md)). See
>   [`service/command-cli/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/command-cli/README.md).
> - The `service-v*` rc line, which has ended (the one `v*` line replaced it, see [Releases](#releases)):
>   - `service-v0.1.0-rc.1` carries the read service only.
>   - `service-v0.1.0-rc.2` adds the `command-cli` assets
>     ([the release notes](../changelog/2026-11-01-service-v0-1-0-rc-2.md)).
>   - `service-v0.1.0-rc.3` adds the write core, built and tested against package `11.5.0`
>     ([the release notes](../changelog/2026-11-30-service-v0-1-0-rc-3.md)).
>   - `service-v0.1.0-rc.4` is a conformance fix for rc.3
>     ([the release notes](../changelog/2026-12-03-service-v0-1-0-rc-4.md)).
>   - `service-v0.1.0-rc.5` (17 December 2026), the line's last release, has no notes section of its own; its changes
>     are in 13.0.0's notes.

This page is the how-to. The reasons are in the architecture pages and the ADRs it links.

## The CLI-to-write-service protocol in practice

The protocol was first set by core
[ADR 2026-10-27-1](https://github.com/open-kitty/spec-kitty/blob/e1ff192fa07e67ff972a08590b149716cbac3e97/docs/adr/4.x/2026-10-27-1-the-write-service-protocol-is-loopback-http-with-a-bearer-token.md)
and written down in
[`contracts/mission-write`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/mission-write),
whose [launcher contract](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md)
records the process lifecycle. The
[write-service protocol](../architecture/services/write-service-protocol.md) page explains
it, including the launcher process contract the operator accepted on 2026-10-29 (start,
single instance, ready, stop). That contract is not restated here.

### Find and check the endpoint file

The service publishes its endpoint file in the state directory its launcher names (`--state-dir`,
#404). Core's launcher names `<git common dir>/spec-kitty-write-service` and starts the service on the
main working tree (#418), so every worktree of a clone reaches the same service and storage:

```bash
gcd="$(cd "$(git rev-parse --git-common-dir)" && pwd -P)"
ep="$gcd/spec-kitty-write-service/endpoint.json"   # <state-dir>/endpoint.json
ls -l "$ep"              # POSIX: -rw------- , owned by you, a regular file, not a link
ls -ld "$(dirname "$ep")"  # POSIX: drwx------ , no group or other bits
jq '{schema_version, host, port, instance_id, protocol_versions}' "$ep"
```

The client refuses a file with any group or other bit, a link, a non-regular file, another
owner or a host other than `127.0.0.1`. On POSIX it also refuses when the directory that
holds the file (`spec-kitty-write-service/`) has any group or other bit (mode mask `0o077`,
the same mask as the file; core `_refuse_exposed` in
`src/specify_cli/status/write_service_protocol.py`). On Windows the mode and owner checks
are skipped: an owner-only ACL is the service's duty. The refusal codes name the case:
`WRITE_SERVICE_ENDPOINT_EXPOSED`, `WRITE_SERVICE_ENDPOINT_NOT_LOOPBACK`,
`WRITE_SERVICE_ENDPOINT_MALFORMED`, `WRITE_SERVICE_ENDPOINT_MISSING`.

The read service has the same launcher contract since #434
([`contracts/service-launch/LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md)):
its endpoint file is `$gcd/spec-kitty-read-service/endpoint.json`, with the same keys and file-safety rules,
so one reader parses both. Both files also carry `contract` (the contract's name and version) and
`storage_dir` (the storage directory the service bound); Core passes both services the same
`--storage-dir`. The read service's routes take its own token and no protocol header.

### Handshake, then write

Every request carries `Authorization: Bearer <token>`. Never print the token or paste it
into an issue.

```bash
port="$(jq -r .port "$ep")"; token="$(jq -r .token "$ep")"
curl -s -H "Authorization: Bearer $token" "http://127.0.0.1:$port/api/v1/handshake"
curl -s -H "Authorization: Bearer $token" "http://127.0.0.1:$port/api/v1/health"
```

Check the handshake the way the CLI does:

1. `instanceId` equals the endpoint file's `instance_id`; otherwise the file is stale.
2. `repositoryId` equals the lowercase hex SHA-256 of the root's real path (the main working tree) in
   forward-slash form (#404).
3. Pick the highest major in both `protocolVersions` and the client's list (the write service speaks
   `2` only) and send it as `Spec-Kitty-Write-Protocol: <major>` on every request except
   `/handshake` and `/health`. Every write also carries `Sent-At`, and may carry an `Idempotency-Key`
   and an `Activation-Id`.

### Read a refusal

A refusal is a `WriteRefusal` problem whose `code` is one of `WriteRefusalCode.yaml`, an open enum: route a code
you do not know to generic handling. A stale write also names its `reason`. The checks run in a fixed order, so
the status tells you which one failed:

| Status | Check | Typical code |
|---|---|---|
| 403 | Host and Origin guard | `REQUEST_REFUSED` |
| 401 | bearer token | `WRITE_TOKEN_INVALID` |
| 400 | canonical request target | `REQUEST_MALFORMED` |
| 400 | protocol header | `PROTOCOL_VERSION_UNSUPPORTED` |
| 413 | size cap | `REQUEST_TOO_LARGE` |
| 503 | the service drains before it exits (after `/shutdown` or its idle timeout); a write or repair still waiting for the turn or the Mission lock stops waiting and writes nothing | `SERVICE_DRAINING` |
| 400 | body shape: not I-JSON, not of the contract's form, a missing `Sent-At` (a batch over 64 units included) | `REQUEST_MALFORMED` |
| 404, 409, 422, 500 | the domain | such as `MISSION_NOT_FOUND`, `TRANSITION_REJECTED`, `LEDGER_UNPARSEABLE`, `IDEMPOTENCY_KEY_REUSED`, or `SERVICE_FAULT` for a defect |

There are two `503` codes:
- `SERVICE_DRAINING`, settled with `command-cli` (#156): re-read the endpoint file and retry
  against the service it names. It carries no `Retry-After`.
- `SERVICE_BUSY`, still provisional: retry the same service after `Retry-After` seconds.

The service is authoritative on the record. A write that passes every check is appended and synced before the
`201`; under an `Idempotency-Key` the ledger already holds, equal rows append nothing and a write cut short is
completed, once (FR-037). A retry without a key appends again, so send one key per logical write. The service
mints every row's `event_id` and answers `{eventIds}`. A `201` therefore
means durable: one `O_APPEND` write and one `fsync` (plus a parent
directory sync when the log is created), rolled back and refused `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`
on a failed write. A refused write wrote nothing. A torn tail is refused by every write, and it is
repaired only by the explicit repair operation (`POST /api/v1/missions/{missionId}/status-log-repairs`,
[#222](https://github.com/open-kitty/spec-kitty-events/issues/222)). The repair is never part of a write.
The service commits and publishes nothing (#404): the write surface, `destinationRef` and
`statusCommit` are removed from the contract. The user's ordinary commits carry the storage folder
(`LAUNCHER.md`); neither Core nor the service commits it.

The full check order, the refusals and the recorded rulings are in [write-service protocol](../architecture/services/write-service-protocol.md) and
[`service/command-cli/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/command-cli/README.md).

## Releases

### The release line

There is **one release line, `v*`** (#436; [ADR-0003](../adr/0003-gradle-build-and-service-release-line.md),
amendment of 2026-12-27). A tag `vX.Y.Z[-pre]` publishes, on GitHub only and never on PyPI, the services' natives and
jars, the contract bundles and tools and the three generated client wheels, all at one version: every contract
module's `info.version` is the release version (full lockstep, `contracts/versioning-and-compatibility.md`).
`service-release.yml` is the only workflow that runs on `v*` tags. A breaking change to any contract module is a
major; a breaking write-protocol change also needs a new protocol major in the handshake.

It replaces the two lines of [ADR-0004](../adr/0004-dual-artifact-line.md) (superseded): the Python package's `v*`,
which retired with the package (ADR-0011; its last release is a 12.x, and `publish-release.yml` is gone), and the
services' `service-vX.Y.Z[-pre]`, which has ended. The `service-v0.1.0-rc.1` to `rc.5` releases stay as published;
their notes are in `service/CHANGELOG.md` and the dated pages under `docs/changelog/`.

The order was `v13.0.0-rc.1`, then Core S1b-α integrated the release candidate (it pins rc.1's services), then
further release candidates if needed, then `v13.0.0` (FR-053). The Operator ruled on 2026-12-29 that 13.0.0 needs
no further candidate: one is cut only if Core needs a published artefact before the final. Tags are the Operator's
act.

**The first tag waited for two things.** The Operator's settings acts (see [Release protection](#release-protection)),
and the Lab's licence-metadata pull request: no release was cut before that pull request had merged.

**The docs site flipped on the first final tag.** The services' OpenAPI reference pages on
the docs site ([mission-status](/reference/api/mission-status/),
[mission-write](/reference/api/mission-write/), [service-launch](/reference/api/service-launch/)) showed
`unreleased` until the first final `v*` tag of the line, `v13.0.0` (see [the services hub](../api/services.md)); its
release pull request flipped them by setting `released: true` for every spec in `site/astro.config.mjs` (#194). A
release candidate does not flip them.

### The assets

[ADR-0003](../adr/0003-gradle-build-and-service-release-line.md) is the contract for these
names; only `<ver>` (the tag without its leading `v`) changes between releases. No release carries a macOS native
(#352, [ADR-0009](../adr/0009-macos-runs-the-service-jars.md),
[open-kitty/wayfinder#81](https://github.com/open-kitty/wayfinder/pull/81) option C). On macOS the jar
is expected to run on Java 25, but it is not qualified there in CI: the macOS jobs were removed from
the service pipeline on 2026-12-25 (#407, ADR-0009 amendment of that date). Core resolves a Mac to the jar.

| Asset | Content |
|---|---|
| `mission-status-api-<ver>-linux-x64` | GraalVM native executable |
| `mission-status-api-<ver>-linux-arm64` | GraalVM native executable |
| `mission-status-api-<ver>-windows-x64.exe` | GraalVM native executable |
| `mission-status-api-<ver>.jar` | Spring Boot executable jar, the JVM fallback; `META-INF/LICENSE` and `META-INF/NOTICE` |
| `command-cli-<ver>-linux-x64` | the write service: GraalVM native executable |
| `command-cli-<ver>-linux-arm64` | the write service: GraalVM native executable |
| `command-cli-<ver>-windows-x64.exe` | the write service: GraalVM native executable |
| `command-cli-<ver>.jar` | the write service: Spring Boot executable jar, the JVM fallback on Java 25; `META-INF/LICENSE` and `META-INF/NOTICE` |
| `contract-bundles-<ver>.tar.gz` | `LICENSE`, `NOTICE`, `bundle/mission-status/openapi.yaml`, `bundle/mission-write/openapi.yaml`, `bundle/service-launch/openapi.yaml` |
| `contract-tools-<ver>.tar.gz` | `LICENSE`, `NOTICE`, `contracts/tools/*.py`, `contracts/tools/pins.json`, `contracts/tools/enum_pins.json` |
| `openkitty_events_mission_status_client-<pep440>-py3-none-any.whl` | the Python client of the read service, generated from its bundle ([Python client](./python-client.md)) |
| `openkitty_events_mission_write_client-<pep440>-py3-none-any.whl` | the Python client of the write service, generated from its bundle |
| `openkitty_events_service_launch_client-<pep440>-py3-none-any.whl` | the Python client of the launch contract both services serve |
| `<asset>.sha256` | one per asset above: `<64-hex>  <asset>` |
| `SHA256SUMS` | every asset above, sorted by name |

`<pep440>` is the PEP 440 form of `<ver>` (`13.0.0-rc.1` is `13.0.0rc1`), because each wheel is named from its
bundle's `info.version`, which is `<ver>`. The `conformance-fixtures-<ver>.tar.gz` that the `service-v*` releases
carried is gone: what it staged (the conformance trees, the artifact-conformance cases, the leak patterns) retired
with the Python package (#436 WP05; ADR-0003, amendment of 2026-12-27).

Every asset except the checksum files has a build-provenance attestation. The tarballs are
deterministic (sorted names, owner 0, mtime of the tagged commit, `gzip -n`), so rebuilding
the same commit gives the same sha256. `scripts/release/service-release-assets.sh` builds
the set and fails when it differs from the table by one file. A release refuses a `-SNAPSHOT` contract
(`SNAPSHOT_RELEASE_REFUSED`, step 2 of "Cut a release"), so a snapshot's wheel is never published.
A wheel's name does not identify its bytes: they also depend on the generator pin, the template
patch and model view in `contracts/build.gradle`, the generator options, the packer, `LICENSE` and `NOTICE`,
so a contract unchanged since the last release can ship a wheel with different bytes under the
same name when that toolchain changed. Identify a client by the release tag and the wheel's sha256
(`SHA256SUMS`, the attestation). Within one commit the wheels are packed reproducibly: CI generates
and packs them twice on Linux and requires the same bytes, and two development machines gave the
same bytes too; that is not guaranteed across generator versions. The script refuses a wheel that
fails `python-client-wheel.py verify` for the version of the bundle it ships with: its name,
version, METADATA and WHEEL, a self-consistent RECORD and no numbered class name. That the wheel
was generated from that bundle rests on the release run's artifacts and attestation (#388).

The two tarballs have fixed roots: `contract-bundles` holds `LICENSE`, `NOTICE` and `bundle/`, `contract-tools` holds `LICENSE`,
`NOTICE` and `contracts/tools/`.

**The licence travels with every asset** (EUPL-1.2 Art. 5; the Operator's ruling "Before rc.1"). The jars carry
`META-INF/LICENSE` and `META-INF/NOTICE`, which the assembly checks; the tarballs carry both at their root; the wheels
carry both in their `dist-info`; every contract states `info.license` (`EUPL-1.2+`). A native is a single executable and
cannot carry a file: the natives are distributed under the EUPL-1.2 or later, with `LICENSE` and `NOTICE` in the same
release (the jars and both tarballs hold them).

**Which natives a run builds.** A pull request builds and tests the native images on linux-x64 only; the push to
`main` after a merge, a dispatch and every release run (the tag push and the rehearsal) build all three targets
(`service.yml`'s `detect`, #341, the Captain's ruling of 2026-12-17). A regression specific to linux-arm64 or
windows-x64 is therefore caught on `main` after the merge, not on the pull request; the release itself stays gated
on every platform it ships. The Operator observed this arrangement on #446; it is recorded here, and nothing
monitors or gates it beyond the release run itself.

### GitHub Packages

Every release since `v13.0.0` also publishes to GitHub Packages (#472; the Operator's decision of 2026-12-29), from
the `packages` job, after the release exists and from the release's own files. The packages are the release assets:
nothing is rebuilt, so a Maven artifact has the sha256 of its asset in `SHA256SUMS`, and the release's attestations
cover it. `v13.0.0` published the Maven packages only: its image index failed (#476), and images publish
from the next release.

| Package | Where | Content |
|---|---|---|
| `org.open-kitty.events:mission-status-api:<ver>` | Maven, `https://maven.pkg.github.com/open-kitty/spec-kitty-events` | `mission-status-api-<ver>.jar` |
| `org.open-kitty.events:command-cli:<ver>` | Maven, the same | `command-cli-<ver>.jar` |
| `org.open-kitty.events:contract-bundles:<ver>@tar.gz` | Maven, the same | `contract-bundles-<ver>.tar.gz` |
| `ghcr.io/open-kitty/spec-kitty-events/mission-status-api:<ver>` | container, ghcr.io | the read service's linux native, `linux/amd64` and `linux/arm64` |
| `ghcr.io/open-kitty/spec-kitty-events/command-cli:<ver>` | container, ghcr.io | the write service's linux native, the same platforms |

- **The images** (`scripts/release/container/Dockerfile`, `scripts/release/publish-images.sh`) copy the release's
  linux natives onto a pinned `debian:bookworm-slim`, since the natives link glibc and libz. They run as user `65532`,
  carry `LICENSE` and `NOTICE` under `/usr/share/doc/events/` and the OCI labels (source, version, revision, licence
  `EUPL-1.2+`), and their entrypoint is the service, so `docker run <image> serve --root … --state-dir …
  --storage-dir …` starts it. A service binds `127.0.0.1` only (`LAUNCHER.md`): run it with `--network host`, or reach
  it from inside the container's network namespace. Bind-mounted `--root`, `--state-dir` and `--storage-dir`
  directories must be usable by user `65532` (the launcher refuses a state directory others can reach), or run the
  container with `--user <your uid>`. Each architecture is also tagged `<ver>-linux-amd64` and `<ver>-linux-arm64`.
  Each index has a build-provenance attestation in the registry, and no annotations of its own: on GitHub's runner
  the images carry Docker media types, and a Docker manifest list takes none (#476); each image's labels name the
  source, description and licence. Every file and the image config date from the tagged commit
  (`SOURCE_DATE_EPOCH`, `rewrite-timestamp`). On a containerd image store two builds gave the same digests; whether
  a push from GitHub's runner, with Docker's classic store, repeats its digests is not yet shown.
- **The Maven artifacts** (`scripts/release/packages/`, a build of its own that resolves no dependency) carry a POM
  naming the licence and the tag. GitHub's Maven registry asks for a token with `read:packages` even to read.
- **No wheels.** GitHub Packages has no Python registry: the client wheels are on the release only.
- **Visibility.** The Maven packages follow the repository's visibility, so they are public with it. A new container
  image is private until an organisation owner makes it public, which is the Operator's act, once per image.
- **A failed `packages` job** leaves the release in place. Re-run it: the Maven step skips an artifact already
  published with the release's bytes and refuses one with other bytes (`scripts/release/maven-published.sh`; the
  registry refuses to overwrite a version), and the images push again under the same tags.
- **Only the release's files.** The job downloads them from the release, and the release's `SHA256SUMS` must be
  byte-identical to the one the run assembled and attested.
- **The rehearsal** builds the images and the Maven artifacts in `assemble`: it pushes the images to a throwaway
  registry on the runner and builds their index there, and publishes the Maven artifacts to a local directory. So a
  rehearsal shows both publish; it publishes nothing outside the run.

### How core pins a release

Core pins a `vX.Y.Z[-pre]` tag and the sha256 of each asset it uses, and moves the pin
only by a reviewed PR. It never fetches by a moving reference (no `latest`, no branch). One tag
pins the services, the bundles and the clients together; they cannot disagree on a version.

- **The binary.** On first run core downloads the native binary for the host (the jar is
  the JVM fallback), checks its sha256 against the pin before it runs it, and refuses on a
  mismatch.
- **The clients.** Core installs the client wheels of the same tag as the services it launches, checked by their
  sha256 (Core 4.0 pins `openkitty-events-*-client>=13,<14`; lockstep 13.x, FR-052).
- **`acceptance-jvm`.** Core's acceptance runner uses `contracts/tools/install_tools.py` and
  `gradle_pin_check.py` from the pinned `contract-tools-<ver>.tar.gz` instead of a source checkout:

  ```bash
  gh release download "v${ver}" --repo open-kitty/spec-kitty-events \
    --pattern "contract-tools-${ver}.tar.gz" --dir "$RUNNER_TEMP"
  echo "${PINNED_SHA256}  $RUNNER_TEMP/contract-tools-${ver}.tar.gz" | sha256sum -c -
  tar -xzf "$RUNNER_TEMP/contract-tools-${ver}.tar.gz" -C "$RUNNER_TEMP"
  python "$RUNNER_TEMP/contracts/tools/install_tools.py" --pins acceptance-jvm/tools/pins.json \
    --dest "$RUNNER_TEMP/tools" --only gradle
  ```

### Cut a release

**Pushing a `v*` tag is the Operator's act.** Never push `main`. Each tag gets its own small release pull request
(the Operator's ruling Q-1 of Mission `events-13-full-cut-01MASNQX`). Between tags `main` carries a development version,
`<next>-SNAPSHOT`, never a released one (the Operator's decision on #452, 2026-12-28). The release pull request moves
it to the release version (step 2), the tag names that version, and a reopening pull request moves `main` on to the
next development version (step 8).

1. **Choose the version.** The line's semantic version: `13.0.0-rc.N` for a release candidate, `13.0.0` for the final.
2. **Open the release pull request.** In it:
   - **Give every contract the release version** (full lockstep; Operator decision of 2026-12-24, "Finalise contracts
     on release", #388): `info.version` in each `contracts/<module>/openapi.yaml` and the top heading of each
     `contracts/<module>/CHANGELOG.md` move from the development version `<next>-SNAPSHOT` to `<ver>`. The version names the natives, the
     jars and the client wheels, so a snapshot's wheel is never published.
   - **Collect the release notes**: `uv run python scripts/changelog.py collect --version <ver> --date <YYYY-MM-DD>`
     folds both fragment folders (`docs/changelog/unreleased/` and `docs/changelog/unreleased-service/`) into a new
     `## [<ver>]` section of `CHANGELOG.md`. Write its opening paragraph and add a dated `docs/changelog/` notes page.
   - For `v13.0.0` only: set `released: true` for every spec (three) in `site/astro.config.mjs`.

   Check it locally before it merges: `uv run python scripts/changelog.py release-check --version <ver>`,
   `uv run --frozen python contracts/tools/release_check.py --root contracts --out <dir> --release-version <ver>`
   (both must pass) and `scripts/release/service-release-assets.sh --check-contracts`.
3. **Rehearse.** Run `service-release` by hand on the release pull request's branch (Actions → service-release → Run
   workflow, or `gh workflow run service-release.yml --ref <branch> -f tag=v<ver>`). It runs the gate's checks (the
   release notes and contract versions only warn here), builds and assembles every asset and uploads them as the
   `service-release` artifact; it publishes nothing. Check the artifact holds the table's files and that
   `sha256sum --check --strict SHA256SUMS` passes.

   **No separate qualification run.** The release run itself runs every job `service-gate` needs, on all three
   native targets. **macOS is not qualified** (#407, [ADR-0009](../adr/0009-macos-runs-the-service-jars.md),
   amendment 2026-12-25): the jars are expected to run on macOS with Java 25, but a release is not qualified there.
   *Optional:* if a Mac is available, run the by-hand checks that ADR-0009's amendment of 2026-12-25 lists on the
   commit to tag, and record the result on the release pull request.
4. **Tag the release pull request's merge commit on `main`** and push the tag only:

   ```bash
   git fetch origin main
   git tag -a "v<ver>" <release-pr-merge-sha> -m "v<ver>"
   git push origin "v<ver>"
   ```

5. **Watch the gates.** `service-release.yml`'s `gate` refuses a tag that does not match
   `^v[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$`, a checkout without `service/`, a version without its
   `CHANGELOG.md` section or with a fragment still pending (`scripts/changelog.py release-check`), a contract module
   not at exactly `<ver>` or without its heading (`release_check.py --release-version`, #314), a `-SNAPSHOT` contract,
   and a commit that is not an ancestor of `origin/main`, all before anything is built. It builds through
   `service.yml` (natives on three targets, golden replay, the jars and the wheels) in read-only jobs. Only `publish`
   and `packages` hold a write token, and both run in the `service-release` environment: the run waits until
   a required reviewer approves `publish` under Actions → the run → Review deployments, and once more for `packages`
   after the release exists (see [Release protection](#release-protection)). Before approving, the reviewer confirms that the
   release run's own `service-gate` passed. Then it checks every asset
   against `SHA256SUMS`, attests provenance, re-checks that the tag still names the built commit, and runs
   `gh release create --verify-tag`, with `--prerelease --latest=false` for a `-` suffix and `--latest` for a final.
   An existing release of the tag fails the step; a release is never replaced. `packages` then downloads the release
   it created, checks it against `SHA256SUMS` and publishes it to GitHub Packages (see [GitHub Packages](#github-packages)).
6. **Verify** the published release: download every asset, run
   `sha256sum --check --strict SHA256SUMS` and
   `gh attestation verify <asset> --repo open-kitty/spec-kitty-events --signer-workflow open-kitty/spec-kitty-events/.github/workflows/service-release.yml --source-ref refs/tags/<tag>`
   for each non-checksum asset. The signer and ref flags matter: `--repo` alone accepts an
   attestation from any workflow or branch in the repository. After publishing, run the release-protection audit by
   hand; it must stay green (see [Run and read the audit](#run-and-read-the-audit)). Then verify the packages: each
   Maven artifact's sha256 equals its release asset's line in `SHA256SUMS`, and each image index holds `linux/amd64`
   and `linux/arm64` and verifies with
   `gh attestation verify oci://ghcr.io/open-kitty/spec-kitty-events/<service>:<ver> --repo open-kitty/spec-kitty-events --signer-workflow open-kitty/spec-kitty-events/.github/workflows/service-release.yml --source-ref refs/tags/<tag>`.
7. **Hand the pins to core**: the tag, the asset names and their sha256 sums.
8. **Reopen the next development version** in a small pull request once the tag is pushed. It cannot be part of the
   release pull request, whose merge commit the tag names at the release version. Move `info.version` in each
   `contracts/<module>/openapi.yaml` to `<next>-SNAPSHOT`, and give each `contracts/<module>/CHANGELOG.md` a new top
   heading `## <next>-SNAPSHOT` above the released one:
   - after a release candidate `X.Y.Z-rc.N`, `<next>` is `X.Y.Z` (the version the candidates lead to);
   - after a final `X.Y.Z`, `<next>` is `X.Y.(Z+1)`. A later pull request whose change needs a minor or a major
     (a breaking change, or an add to a served closed form, see `contracts/README.md`) raises the snapshot to it, in
     every module at once.

   `13.0.0-SNAPSHOT` reopened after `13.0.0-rc.1` sorts below `13.0.0-rc.1` by semver precedence, though it is the
   later work: as in Maven, a snapshot is read as the work in progress of `X.Y.Z`. No check compares the two, because a
   release candidate is never a baseline (`breaking_check.py`, ruling Q-27), and a snapshot is never released.

A failed run publishes nothing. Fix on `main` by a reviewed PR, then tag a new version; do
not move or re-push a tag.

### Release protection

The workflow side is in `service-release.yml`: `publish` and `packages` declare `environment: service-release`
(#152, #472). The protection itself is repository settings, which only an administrator can change. Keep the environment
in place: a run that names a missing environment makes GitHub create it with no protection.

**Before the first `v13` tag the Operator changes three settings personally** (C-006 of Mission
`events-13-full-cut-01MASNQX`; the ruling "I'll do them myself"; Q-28). None is prepared or applied by a pull request;
`scripts/release/release-protection-expected.json` already expects all three, so the daily audit is red until they
are applied. **Apply them in this order:** the tag ruleset first, and only then the environment's move to `v*`, so
that no unprotected `v*` tag can ever reach the release environment:

- **Add a tag ruleset protecting `v*`** (Settings → Rules → Rulesets → New tag ruleset): name `release-tags`, target
  `refs/tags/v*` (include only, no exclude), enforcement *Active*, with *Restrict creations*, *Restrict updates*,
  *Restrict deletions* and *Block force pushes*; bypass: the `admins` team and `stijn-dejongh`, always (as
  `service-release-tags`). Keep `service-release-tags` as it is: it protects the published `service-v*` tags.
- **Move the `service-release` environment's tag policy from `service-v*` to `v*`** (Settings → Environments →
  `service-release` → Deployment branches and tags): delete the tag rule `service-v*` and add the tag rule `v*`; keep
  *Selected branches and tags*, the reviewers, *Prevent self-review* off, admin bypass on and no wait timer. The
  environment keeps its name.
- **Delete the `pypi` and `testpypi` environments** (Settings → Environments → the environment → Delete
  environment). Nothing has published to PyPI since #339, and no workflow names either environment (ruling Q-28).

Then run the audit by hand from `main` (see [Run and read the audit](#run-and-read-the-audit)); it must be green
before the first tag. Items 1 and 2 below describe the settings once these acts are applied.

1. **The `service-release` environment** (Settings → Environments → New environment):
   - *Required reviewers*: `stijn-dejongh` and the `admins` team. While there is a single
     maintainer, *Prevent self-review* is off and *Allow administrators to bypass configured
     protection rules* is on, so the maintainer who pushes the tag can approve the release
     (accepted risk D9 under [Release-protection posture](#release-protection-posture); #329).
   - *Deployment branches and tags*: *Selected branches and tags*, with one tag rule, `v*` (`service-v*` until the
     Operator's act above).
     A run from any other ref cannot enter the environment, so neither `publish` nor `packages` runs there. The
     environment guards only those two: another workflow that asks for `contents: write` (for
     example on a branch with an edited workflow) is not held by it (#221). See [Release-protection posture](#release-protection-posture).
   - No environment secrets are needed: `publish` and `packages` use the job's `GITHUB_TOKEN` and OIDC.
2. **Two tag rulesets.** `release-tags` (the Operator's act above), target `refs/tags/v*`, and `service-release-tags`
   (`26752412`, applied on 2026-11-07), target `refs/tags/service-v*`, which keeps the ended line's tags. Both are
   *Active*, with *Restrict creations*, *Restrict updates*, *Restrict deletions* and *Block force pushes*; only
   `stijn-dejongh` and the `admins` team bypass them. A published tag can then be neither moved nor deleted, which the
   release notes and core's pins rely on.
3. **The `main` ruleset** (`26558116`), *Active* since 2026-11-05, requiring
   `service-gate`, `acceptance` and `docs-build` (and `cross-repo-harness-tests` until its
   retirement on 2026-12-15). The `gate` job's
   ancestor-of-`main` check is only as strong as what reaches `main` (#208, #111). The ruleset
   requires no approving review, and `stijn-dejongh` can bypass it.

Check the result with read-only calls:

```bash
gh api repos/open-kitty/spec-kitty-events/environments/service-release \
  --jq '{reviewers: [.protection_rules[] | select(.type=="required_reviewers") | .reviewers[].reviewer.login], policy: .deployment_branch_policy}'
gh api repos/open-kitty/spec-kitty-events/environments/service-release/deployment-branch-policies --jq '.branch_policies[] | {name, type}'
gh api repos/open-kitty/spec-kitty-events/rulesets --jq '.[] | {id, name, target, enforcement}'
```

### Release-protection posture

The environment guards only `publish` and `packages`. This section lists every other path to a release of the line (`v13` and
later, and the ended `service-v*` releases) and what covers it. The audit (`release-protection-audit.yml`, daily and read-only) is the compensating control.

| Vector | Control | Status | Check it |
|---|---|---|---|
| A workflow on any pushed branch requests `contents: write` and runs `gh release create` on an existing tag of the line (#152, #221). | The audit checks every release of the line's author and verifies every non-checksum asset's attestation: it must be signed by exactly `service-release.yml` running at `refs/tags/<tag>`. A final release that fails turns the run red. A pass proves that workflow file signed the asset at that tag, not that the `service-release` environment approved it. Consumers verify downloads with the step 5 command ([Cut a release](#cut-a-release)) and core pins by sha256. That command's `--signer-workflow` is a prefix match; the audit pins the exact identity with `--cert-identity https://github.com/open-kitty/spec-kitty-events/.github/workflows/service-release.yml@refs/tags/<tag>`, which consumers can use too (#253). | **Detected, not prevented.** GitHub has no rule that restricts who creates a release. | The audit run; the step 5 command for each asset. |
| Settings drift: someone loosens the `service-release` environment, or changes, disables, adds or deletes a ruleset. | The audit compares the live settings with `scripts/release/release-protection-expected.json`. | **Detected daily, not prevented.** It does not see the bypass lists (below), branch protection, the Actions default token permissions, or any environment other than `service-release` beyond its name. | The audit run. |
| A tag of the line is moved or deleted after release. | The `release-tags` and `service-release-tags` rulesets (item 2 above) plus `publish`'s re-check that the tag still names the built commit. | Controlled. | The ruleset list in the check commands above. |
| The `main` ruleset needs 0 approving reviews and `stijn-dejongh` can bypass it, so the `gate`'s ancestor-of-`main` check is only as strong as what reaches `main`. | Compensating control: the audit. | **Accepted risk, D5.** Signed off by `stijn-dejongh` on 2026-11-09 (#239). Revisit when a second maintainer exists. | `gh api repos/open-kitty/spec-kitty-events/rulesets/26558116 --jq '.rules'` (the `pull_request` rule's `required_approving_review_count`), plus the bypass check in the last row. |
| The PR-lane canary (`ci-pr-lane-canary.yml`) minted a `spec-kitty-factory-ci` App token for every repository the former org-wide installation reached. | None needed. | **Retired** with the canary on the move off the planning-driven CI lane (#341). D7 (signed off by `stijn-dejongh` on 2026-11-11, #239; decision record `DM-01M755JB9N018XSX5VJ39HQRXP`) no longer applies. | None. |
| The `service-release` environment lets the maintainer who pushes a `v*` tag approve its `publish`, and lets administrators bypass the approval, so the approval is not a second person's check. | The `release-tags` ruleset (`service-release-tags` for the ended line) restricts tag creation to `stijn-dejongh` and the `admins` team; its bypass list is checked by hand only (D6). The `gate` job's ancestor-of-`main` check is only as strong as D5. The audit expects exactly this posture and reports any change to it. | **Accepted risk, D9.** Signed off by `stijn-dejongh` on 2026-12-12 (#329). With one maintainer, *Prevent self-review* made every release unapprovable (it blocked rc.3). Combined with D5, one account controls the whole path from `main` through the tag and the approval to `publish`. Revisit when a second maintainer exists: turn *Prevent self-review* on and admin bypass off, then regenerate the expected file. | `gh api repos/open-kitty/spec-kitty-events/environments/service-release --jq '{can_admins_bypass, prevent_self_review: [.protection_rules[] \| select(.type=="required_reviewers") \| .prevent_self_review]}'` |
| The rulesets' bypass lists. The audit's read-only token cannot read them (`bypass_actors` comes back null), so adding a bypass actor is not detected. | None in the audit. | **Accepted risk, D6.** Signed off by `stijn-dejongh` on 2026-11-11 (#239; decision record `DM-01M755J5E9J11CFV1JEA9T2X1A`). Revisit if GitHub exposes the lists to read tokens. | Run by hand with an admin login: `gh api repos/open-kitty/spec-kitty-events/rulesets/<id> --jq '.bypass_actors'` for `26558116`, `26752412` and the `release-tags` ruleset's id. Expected: `main` → the user `stijn-dejongh` (always); `service-release-tags` and `release-tags` → the `admins` team and `stijn-dejongh` (always). |
| A published release's assets are replaced, or assets are added to it later. | The audit re-verifies every asset's digest and attestation each day. *Immutable releases* (Settings → General → Releases) prevents it: it is on, enforced by the owner, as the API reported on 2026-12-29 (`gh api repos/open-kitty/spec-kitty-events/immutable-releases`). | **Prevented; also detected daily.** The audit does not yet check that the setting stays on. | The audit run. |
| A GitHub Packages tag is moved or an extra version is published outside the release run (#472): another workflow that asks for `packages: write`, for example on a branch with an edited workflow, or a maintainer token. A container tag can be overwritten; a Maven version cannot. | Consumers pin an image by digest and verify its attestation (`gh attestation verify oci://…`), and a Maven artifact by its release asset's sha256. | **Not detected yet.** The audit checks release assets only; extending it to the packages is #474. | — |
| The audit itself is silenced: the workflow is disabled, its scheduled run is cancelled, or someone dispatches it from a branch with an edited script. | Trust only `schedule` runs and dispatch runs on `main`. A missing or cancelled daily run on `main` is itself a red signal. | **Residual risk, not yet signed off** (anyone with write access can do this; the audit cannot stop it; #254). | Actions → release-protection-audit, filtered to `main`. |

A final release flagged by the audit is untrusted. Do not pin it, and investigate how it was created.
A prerelease is checked the same way but only warns (D8). A rehearsal publishes nothing.

#### Run and read the audit

Run the audit by hand from Actions → release-protection-audit → Run workflow, or with
`gh workflow run release-protection-audit.yml`. Run it from `main` after changing a setting and after publishing a release.
To check the settings locally (read-only, with a `gh` login that can read the repository):

```bash
python3 scripts/release/release_protection_audit.py --repo open-kitty/spec-kitty-events \
  --expected scripts/release/release-protection-expected.json --skip-releases
```

The audit exits with one of three codes:

- `0`: no failures. Warnings are allowed.
- `1`: at least one failure. Each failure is a `FAIL` line in the run summary; any `ERROR` lines are listed too.
- `2`: no failure, but something could not be checked: an API, network or verification-infrastructure fault, each an `ERROR` line. A fault on one asset does not stop the others from being checked. Run it again; an `ERROR` that persists on the same asset is a finding to investigate, not noise.

A `FAIL settings …` line means a live setting differs from the expected file. A `FAIL release <tag> …` line
means a final release not authored by `github-actions[bot]`, or an asset whose attestation was not signed by `service-release.yml` at its tag. Treat that release as untrusted.
Prerelease verification faults appear as `WARN` lines and do not fail the run; an `ERROR` on a prerelease asset still exits 2.

The audit records only the environment settings it knows: reviewers, self-review, admin bypass, wait timer
and deployment policy. A new environment-level setting that GitHub adds later is not compared until the script learns it.
A new rule parameter in a ruleset shows up as drift.

A deliberate settings change lands with a reviewed PR that updates `scripts/release/release-protection-expected.json`. Regenerate the file from fresh API responses as `tests/fixtures/release_protection/README.md` describes; do not edit it by hand.
The audit is red until that PR merges, by design.

### What CI does not gate

Recorded at the import (#147); the [cutover runbook](./service-cutover-runbook.md#4-post-import-edits-wp07),
section 4 item 7, holds the same record.

- **Cross-leg native digest comparison and `nativePerf`: deliberately omitted so far (as of
  `service-v0.1.0-rc.2`); follow-up.** Core compared the four `native` legs' replay digests
  (`scripts/ci/mission_status_gate_checks.py digests`) and ran `nativePerf`; neither is wired
  here yet. Each leg still uploads its `digest-<target>` artifact, so compare them by hand
  before you tag.
- **Lock interop with core is retired** (#436, the Operator's ruling "Retire it"; ADR-0002 D4 as
  amended). No job runs core's Python and no core pin exists: the services have no test-time
  coupling to Core. What stays is the Events-owned ledger lock across two processes
  (`LedgerLockProcessTest`), which runs in the `gradle` job's `verifyAll` on Linux and, by the
  Operator's ruling "Keep it" (2026-12-26), in its own `ledger-lock (windows)` job on Windows, where
  the lock is `FileChannel.lock` rather than `flock(2)`. `service-gate` needs that job.
- **Reachability metadata** is uploaded by each `native` leg as
  `reachability-metadata-<target>` for review; nothing checks it.
