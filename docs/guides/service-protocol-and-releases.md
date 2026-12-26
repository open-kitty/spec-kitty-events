---
title: Service protocol and releases
description: 'The CLI-to-write-service protocol in practice, the two release lines, the service-v* assets and tarball layouts, how core pins a release, and how to cut one.'
doc_status: active
updated: 2026-12-26T00:00:00Z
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
> - The write service, `command-cli`, is built (#156) and ships on the `service-v*` line since
>   `service-v0.1.0-rc.2`.
> - Its write core (#160, #161) ships from `service-v0.1.0-rc.3`, the release core's binding
>   (#6195) pins. Since #404 the service runs no git and commits nothing (`coordination_ref_commit`
>   is removed); since #418 it keeps each Mission's ledger in its own storage by `mission_id` and
>   mints every `event_id` ([ADR-0010](../adr/0010-events-services-keep-ledgers-in-their-own-storage.md)). See
>   [`service/command-cli/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/command-cli/README.md).
> - The rc line so far:
>   - `service-v0.1.0-rc.1` carries the read service only.
>   - `service-v0.1.0-rc.2` adds the `command-cli` assets
>     ([the release notes](../changelog/2026-11-01-service-v0-1-0-rc-2.md)).
>   - `service-v0.1.0-rc.3` adds the write core, built and tested against package `11.5.0`
>     ([the release notes](../changelog/2026-11-30-service-v0-1-0-rc-3.md)).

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
2. `repositoryId` equals the lowercase hex SHA-256 of the git common dir's real path in
   forward-slash form.
3. Pick the highest major in both `protocolVersions` and the client's list (the CLI speaks
   `1`) and send it as `Spec-Kitty-Write-Protocol: <major>` on every request except
   `/handshake` and `/health`.

### Read a refusal

A refusal is a `Problem` whose `code` is one of the 27 in `WriteRefusalCode.yaml`. The checks
run in a fixed order, so the status tells you which one failed:

| Status | Check | Typical code |
|---|---|---|
| 403 | Host and Origin guard | `REQUEST_REFUSED` |
| 401 | bearer token | `WRITE_TOKEN_INVALID` |
| 400 | canonical request target | `REQUEST_MALFORMED` |
| 400 | protocol header | `PROTOCOL_VERSION_UNSUPPORTED` |
| 413 | size cap | `REQUEST_TOO_LARGE` |
| 503 | the service drains before it exits (after `/shutdown` or its idle timeout); a write or repair still waiting for the turn or the Mission lock stops waiting and writes nothing | `SERVICE_DRAINING` |
| 400 | body shape (a batch over 64 units included) | `REQUEST_MALFORMED` |
| 404, 409, 422, 500 | the domain | the CLI's codes and the protocol-only domain codes, such as `TRANSITION_REJECTED`, `EVENTS_12_LOG` or `IDEMPOTENCY_KEY_REUSED` |

There are two `503` codes:
- `SERVICE_DRAINING`, settled with `command-cli` (#156): re-read the endpoint file and retry
  against the service it names. It carries no `Retry-After`.
- `SERVICE_BUSY`, still provisional: retry the same service after `Retry-After` seconds.

The service is authoritative. A write that passes every check is appended and synced before the
`201`, or replayed when the request's `Idempotency-Key` names an earlier write with the same rows
(#418); the service mints every row's `event_id` and answers it. A `201` therefore
means durable: one `O_APPEND` write and one `fsync` (plus a parent
directory sync when the log is created), rolled back and refused `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`
on a failed write. A refused write wrote nothing. A torn tail is refused by every write, and it is
repaired only by the explicit repair operation (`POST /api/v1/missions/{missionId}/status-log-repairs`,
[#222](https://github.com/open-kitty/spec-kitty-events/issues/222)). The repair is never part of a write.
The service commits and publishes nothing (#404): the write surface, `destinationRef` and
`statusCommit` are removed from the contract. The user's ordinary commits carry the storage folder
(`LAUNCHER.md`); neither Core nor the service commits it.

The client-side checks that stay advisory (C-004) are `move-task`'s agent-mismatch guard and the
lane-specific for-review commit gate; they run above core's emit pipeline and do not replace the
service's checks. The full check order, the refusals and the deliberate divergences from core
are in [write-service protocol](../architecture/services/write-service-protocol.md) and
[`service/command-cli/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/command-cli/README.md).

## Releases

### Two release lines

[ADR-0004](../adr/0004-dual-artifact-line.md) keeps two independent lines:

| Line | Tag | Workflow | Carries |
|---|---|---|---|
| Package | `vX.Y.Z` | `publish-release.yml` | the Python package, published as a GitHub release (#339); the Java binding is versioned with it |
| Services | `service-vX.Y.Z[-pre]` | `service-release.yml` | the service binaries and jar, the contract bundles and tools, the conformance fixtures |

The patterns are disjoint: a `v*` tag never starts the service workflow, and the reverse.
Each service release's notes name the package version (`pyproject.toml` at the tag) it was
built and tested against. A breaking change to `mission-status`, `mission-write` or the
asset contract is a service major; a breaking write-protocol change also needs a new
protocol major in core's handshake.

**The docs site flips on the first final tag.** The services' OpenAPI reference pages on
the docs site ([mission-status](/reference/api/mission-status/),
[mission-write](/reference/api/mission-write/)) show `unreleased` until the first final `service-v*` tag exists (see
[the services hub](../api/services.md)); the release PR that cuts that first final tag
flips them by setting `released: true` for both specs in `site/astro.config.mjs` (#194).

### The assets

[ADR-0003](../adr/0003-gradle-build-and-service-release-line.md) is the contract for these
names; only `<ver>` (the tag without `service-v`) changes between releases. Releases cut after
2026-12-18 carry no `macos-arm64` natives (#352, [ADR-0009](../adr/0009-macos-runs-the-service-jars.md),
[open-kitty/wayfinder#81](https://github.com/open-kitty/wayfinder/pull/81) option C). On macOS the jar
is expected to run on Java 25, but it is no longer qualified there in CI: the macOS jobs were removed from
the service pipeline on 2026-12-25 (#407, ADR-0009 amendment of that date). Core's
`spec-kitty service vendor` records the macOS target as absent, and core resolves a Mac to the jar.

| Asset | Content |
|---|---|
| `mission-status-api-<ver>-linux-x64` | GraalVM native executable |
| `mission-status-api-<ver>-linux-arm64` | GraalVM native executable |
| `mission-status-api-<ver>-windows-x64.exe` | GraalVM native executable |
| `mission-status-api-<ver>.jar` | Spring Boot executable jar, the JVM fallback |
| `command-cli-<ver>-linux-x64` | the write service: GraalVM native executable |
| `command-cli-<ver>-linux-arm64` | the write service: GraalVM native executable |
| `command-cli-<ver>-windows-x64.exe` | the write service: GraalVM native executable |
| `command-cli-<ver>.jar` | the write service: Spring Boot executable jar, the JVM fallback on Java 25 |
| `contract-bundles-<ver>.tar.gz` | `bundle/mission-status/openapi.yaml`, `bundle/mission-write/openapi.yaml` |
| `contract-tools-<ver>.tar.gz` | `contracts/tools/*.py`, `contracts/tools/pins.json`, `contracts/tools/enum_pins.json` |
| `conformance-fixtures-<ver>.tar.gz` | see the layout below |
| `openkitty_events_mission_status_client-<mission-status-pep440>-py3-none-any.whl` | the Python client of the read service, generated from its bundle ([Python client](./python-client.md)) |
| `openkitty_events_mission_write_client-<mission-write-pep440>-py3-none-any.whl` | the Python client of the write service, generated from its bundle |
| `<asset>.sha256` | one per asset above: `<64-hex>  <asset>` |
| `SHA256SUMS` | every asset above, sorted by name |

Every asset except the checksum files has a build-provenance attestation. The tarballs are
deterministic (sorted names, owner 0, mtime of the tagged commit, `gzip -n`), so rebuilding
the same commit gives the same sha256. `scripts/release/service-release-assets.sh` builds
the set and fails when it differs from the table by one file. The two wheels are versioned with
their released contract, not with `<ver>`: `<mission-status-pep440>` is the PEP 440 form of the
bundle's `info.version` (`1.0.0-rc.1` is `1.0.0rc1`). A release refuses a `-SNAPSHOT` contract
(`SNAPSHOT_RELEASE_REFUSED`, step 2 of "Cut a release"), so a snapshot's wheel is never published.
A wheel's name does not identify its bytes: they also depend on the generator pin, the template
patch and model view in `contracts/build.gradle`, the generator options, the packer and `LICENSE`,
so a contract unchanged since the last release can ship a wheel with different bytes under the
same name when that toolchain changed. Identify a client by the release tag and the wheel's sha256
(`SHA256SUMS`, the attestation). Within one commit the wheels are packed reproducibly: CI generates
and packs them twice on Linux and requires the same bytes, and two development machines gave the
same bytes too; that is not guaranteed across generator versions. The script refuses a wheel that
fails `python-client-wheel.py verify` for the version of the bundle it ships with: its name,
version, METADATA and WHEEL, a self-consistent RECORD and no numbered class name. That the wheel
was generated from that bundle rests on the release run's artifacts and attestation (#388).

### The conformance-fixtures layout

Core codes against these entry names. Each is staged from the `service/` path on the right:

| Entry in the tarball | Staged from |
|---|---|
| `conformance/**` | `service/src/test/resources/conformance/**` |
| `artifact-conformance/cases.json` | `service/src/test/resources/artifact-conformance/cases.json` |
| `artifact-conformance/golden.json` | `service/src/test/resources/artifact-conformance/golden.json` |
| `nativesmoke/requests.json` | `service/src/test/resources/nativesmoke/requests.json` |
| `leak-patterns.json` | `service/src/main/resources/leak-patterns.json` |
| `event-log/torn-tail/repair-cases.json` | `service/event-log/src/test/resources/torn-tail/repair-cases.json` |

There is no top-level directory: entries start at the names above. The two other tarballs
also have fixed roots: `contract-bundles` starts at `bundle/`, `contract-tools` at
`contracts/tools/`.

### How core pins a release

Core pins a `service-vX.Y.Z` tag and the sha256 of each asset it uses, and moves the pin
only by a reviewed PR. It never fetches by a moving reference (no `latest`, no branch).

- **The binary.** On first run core downloads the native binary for the host (the jar is
  the JVM fallback), checks its sha256 against the pin before it runs it, and refuses on a
  mismatch. The package wheel carries no binary. This fetch is core's launcher work (#6676);
  until it lands, the read service is the only one core pins.
- **CI.** The read service is pinned for core's CI only.
- **`acceptance-jvm`.** Core's acceptance runner uses `contracts/tools/install_tools.py` and
  `gradle_pin_check.py`. After cutover it takes them from the pinned
  `contract-tools-<ver>.tar.gz` instead of a source checkout:

  ```bash
  gh release download "service-v${ver}" --repo open-kitty/spec-kitty-events \
    --pattern "contract-tools-${ver}.tar.gz" --dir "$RUNNER_TEMP"
  echo "${PINNED_SHA256}  $RUNNER_TEMP/contract-tools-${ver}.tar.gz" | sha256sum -c -
  tar -xzf "$RUNNER_TEMP/contract-tools-${ver}.tar.gz" -C "$RUNNER_TEMP"
  python "$RUNNER_TEMP/contracts/tools/install_tools.py" --pins acceptance-jvm/tools/pins.json \
    --dest "$RUNNER_TEMP/tools" --only gradle
  ```

A core change that needs a new package and a new service release bumps both pins in one PR.

### Cut a release

**Pushing a `service-v*` tag needs the operator's approval.** Never push `main`.

1. **Choose the version.** `X.Y.Z` by the service SemVer rules above; add `-rc.N` (or another
   `-` suffix) for a pre-release. The first one is a `service-v0.x` pre-release.
2. **Collect the release notes** in a release pull request (ADR-0004, amendment of
   2026-11-29): `uv run python scripts/changelog.py collect --service-version service-v<ver>
   --date <YYYY-MM-DD>` folds `docs/changelog/unreleased-service/` into a new
   `## [service-v<ver>]` section of `service/CHANGELOG.md`. Write its opening paragraph: the
   package version it is built and tested against (ADR-0004, decision 2) and a link to its dated
   `docs/changelog/` notes page, which you add in the same pull request. After it merges,
   `uv run python scripts/changelog.py release-check --service-version service-v<ver>` must pass
   on the commit you tag (no service fragment pending, the section present).

   **Give every contract a release version** in the same pull request (Operator decision of
   2026-12-24, "Finalise contracts on release"; #388). A release refuses any module whose
   `info.version` ends in `-SNAPSHOT`, with `SNAPSHOT_RELEASE_REFUSED`, in the gate of both the tag
   run and the rehearsal, before anything is built. Make it a release candidate by default
   (`1.0.1-SNAPSHOT` → `1.0.1-rc.1`), in `contracts/<module>/openapi.yaml` and in the top heading
   of `contracts/<module>/CHANGELOG.md`. Drop the suffix to the final `1.0.1` only on an explicit
   Operator decision: it ends the contract's pre-final line
   (`contracts/README.md`, "Versioning rule"). A contract unchanged
   since the last release keeps its released version. The version names the module's Python client
   wheel, so a snapshot's wheel is never published; the name alone does not pin the wheel's bytes
   (see [The assets](#the-assets)), so consumers pin the tag and the sha256.
   `scripts/release/service-release-assets.sh --check-contracts` runs the same check locally.

   **No release with client wheels before #404: satisfied.** The Operator decided on 2026-12-25 that
   no service release carrying the client wheels is cut before
   [#404](https://github.com/open-kitty/spec-kitty-events/issues/404) lands, so that Core adopts no
   member it would then lose (`writeSurface: coordination_ref_commit`, `destinationRef`). #404 has
   landed, and #418 removed `missionDirectory`, which #404 had added, and the client-sent `event_id`
   before any release; the gate no longer holds a release back.
3. **Rehearse.** Run `service-release` by hand (Actions → service-release → Run workflow,
   or `gh workflow run service-release.yml -f tag=service-v<ver>`). It builds and assembles
   every asset and uploads them as the `service-release` artifact; it publishes nothing.
   Check the artifact holds the table's files and that `sha256sum --check --strict SHA256SUMS`
   passes.

   **The lock-interop check of the commit to tag.** The release run cannot carry it, because it
   executes core's Python (see [What CI does not gate](#what-ci-does-not-gate)). Find the
   `service` run of the release pull request's merge commit (step 4) on `main`. If it is still
   pending, wait for it to complete. Check that its `service-gate` passed, with its Linux and
   Windows `lock-interop` legs. If the merge commit has no completed `service` run whose
   `service-gate` passed (there is none, for example because a later push replaced it while
   pending, or it was cancelled, or it failed for runner reasons rather than on the code), run
   `service` on a short-lived branch at that commit. Do not dispatch on `main`: a dispatch runs
   only the head of its ref, and `main` can move past the merge commit because "up to date before
   merging" is off.

   ```bash
   git push origin <release-pr-merge-sha>:refs/heads/qualify/service-v<ver>
   gh workflow run service.yml --ref qualify/service-v<ver>
   ```

   The branch push starts no run (`service.yml` and the other workflows run on pushes to `main`
   only). Wait for the run to complete, check that its head SHA is the merge commit and that its
   `service-gate` passed, then delete the branch (`git push origin --delete qualify/service-v<ver>`).

   On either path, record the run's URL and head SHA on the release pull request.

   **macOS is not qualified.** Until 2026-12-25 this step was "Qualify on macOS": a dispatch that
   ran `lock-interop (macos)` and `jar-journey (macos)` on the commit to tag, and the release run
   itself ran `jar-journey (macos)`. The Operator removed the macOS jobs from the pipeline after
   their hosted runner repeatedly was not acquired (#407, [ADR-0009](../adr/0009-macos-runs-the-service-jars.md),
   amendment 2026-12-25). The jars are expected to run on macOS with Java 25, but a release is
   not qualified there. The read service's golden replay against its jar now runs on Linux, in
   the `gradle` job of every `service` run and of the release run.

   *Optional:* if a Mac is available, run the by-hand checks that ADR-0009's amendment of
   2026-12-25 lists on the commit to tag, and record the result on the release pull request.
4. **Tag the release pull request's merge commit on `main`** and push the tag only:

   ```bash
   git fetch origin main
   git tag -a "service-v<ver>" <release-pr-merge-sha> -m "service-v<ver>"
   git push origin "service-v<ver>"
   ```

5. **Watch the gates.** `service-release.yml` refuses a tag that does not match
   `^service-v[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$`, a commit that is not an ancestor of
   `origin/main`, or a checkout without `service/`. It builds through `service.yml` (natives
   on three targets, golden replay and the jar) in read-only jobs; lock-interop is skipped in a
   release run (see [What CI does not gate](#what-ci-does-not-gate)). Only `publish`
   holds a write token, and it runs in the `service-release` environment: the run waits until
   a required reviewer approves it under Actions → the run → Review deployments (see
   [Release protection](#release-protection)). Before approving, the reviewer confirms that the
   `service` run recorded on the release pull request (step 3) is for the tagged commit and that
   its `service-gate` passed. No macOS job is part of either run. Then it checks every asset
   against `SHA256SUMS`, attests provenance, re-checks that the tag still names the built commit, and runs
   `gh release create --verify-tag`, with `--prerelease` for a `-` suffix and never as
   latest. An existing release of the tag fails the step; a release is never replaced.
6. **Verify** the published release: download every asset, run
   `sha256sum --check --strict SHA256SUMS` and
   `gh attestation verify <asset> --repo open-kitty/spec-kitty-events --signer-workflow open-kitty/spec-kitty-events/.github/workflows/service-release.yml --source-ref refs/tags/<tag>`
   for each non-checksum asset. The signer and ref flags matter: `--repo` alone accepts an
   attestation from any workflow or branch in the repository. The `service-v0.1.0-rc.1` to
   `rc.4` prereleases predate the move to `open-kitty` and have no attestation found under it
   ([Running the service](./running-the-service.md#run-a-release), #341).
   After publishing, run the release-protection audit by hand; it must stay green (see
   [Run and read the audit](#run-and-read-the-audit)).
7. **Hand the pins to core**: the tag, the asset names and their sha256 sums.

A failed run publishes nothing. Fix on `main` by a reviewed PR, then tag a new version; do
not move or re-push a tag.

### Release protection

The workflow side is in `service-release.yml`: `publish` declares `environment: service-release`
(#152). The protection itself is repository settings, which only an administrator can change. All
three were applied on 2026-11-07. Keep the environment in place: a run that names a missing
environment makes GitHub create it with no protection.

1. **The `service-release` environment** (Settings → Environments → New environment):
   - *Required reviewers*: `stijn-dejongh` and the `admins` team. While there is a single
     maintainer, *Prevent self-review* is off and *Allow administrators to bypass configured
     protection rules* is on, so the maintainer who pushes the tag can approve the release
     (accepted risk D9 under [Release-protection posture](#release-protection-posture); #329).
   - *Deployment branches and tags*: *Selected branches and tags*, with one tag rule, `service-v*`.
     A run from any other ref cannot enter the environment, so `publish` never runs there. The
     environment guards only `publish`: another workflow that asks for `contents: write` (for
     example on a branch with an edited workflow) is not held by it (#221). See [Release-protection posture](#release-protection-posture).
   - No environment secrets are needed: `publish` uses the job's `GITHUB_TOKEN` and OIDC.
2. **A tag ruleset for `service-v*`** (Settings → Rules → Rulesets → New tag ruleset): `service-release-tags`,
   target `refs/tags/service-v*`, enforcement *Active*, with *Restrict creations*, *Restrict updates*,
   *Restrict deletions* and *Block force pushes*; only `stijn-dejongh` and the `admins` team bypass it. A published tag can then
   be neither moved nor deleted, which the release notes and core's pins rely on.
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

The environment guards only `publish`. This section lists every other path to a `service-v*` release
and what covers it. The audit (`release-protection-audit.yml`, daily and read-only) is the compensating control.

| Vector | Control | Status | Check it |
|---|---|---|---|
| A workflow on any pushed branch requests `contents: write` and runs `gh release create` on an existing `service-v*` tag (#152, #221). | The audit checks every `service-v*` release's author and verifies every non-checksum asset's attestation: it must be signed by exactly `service-release.yml` running at `refs/tags/<tag>`. A final release that fails turns the run red. A pass proves that workflow file signed the asset at that tag, not that the `service-release` environment approved it. Consumers verify downloads with the step 5 command ([Cut a release](#cut-a-release)) and core pins by sha256. That command's `--signer-workflow` is a prefix match; the audit pins the exact identity with `--cert-identity https://github.com/open-kitty/spec-kitty-events/.github/workflows/service-release.yml@refs/tags/<tag>`, which consumers can use too (#253). | **Detected, not prevented.** GitHub has no rule that restricts who creates a release. | The audit run; the step 5 command for each asset. |
| Settings drift: someone loosens the `service-release` environment, or changes, disables, adds or deletes a ruleset. | The audit compares the live settings with `scripts/release/release-protection-expected.json`. | **Detected daily, not prevented.** It does not see the bypass lists (below), branch protection, the Actions default token permissions, or any environment other than `service-release` beyond its name. | The audit run. |
| A `service-v*` tag is moved or deleted after release. | The `service-release-tags` ruleset (item 2 above) plus `publish`'s re-check that the tag still names the built commit. | Controlled. | The ruleset list in the check commands above. |
| The `main` ruleset needs 0 approving reviews and `stijn-dejongh` can bypass it, so the `gate`'s ancestor-of-`main` check is only as strong as what reaches `main`. | Compensating control: the audit. | **Accepted risk, D5.** Signed off by `stijn-dejongh` on 2026-11-09 (#239). Revisit when a second maintainer exists. | `gh api repos/open-kitty/spec-kitty-events/rulesets/26558116 --jq '.rules'` (the `pull_request` rule's `required_approving_review_count`), plus the bypass check in the last row. |
| The PR-lane canary (`ci-pr-lane-canary.yml`) minted a `spec-kitty-factory-ci` App token for every repository the former org-wide installation reached. | None needed. | **Retired** with the canary on the move off the planning-driven CI lane (#341). D7 (signed off by `stijn-dejongh` on 2026-11-11, #239; decision record `DM-01M755JB9N018XSX5VJ39HQRXP`) no longer applies. | None. |
| The `service-release` environment lets the maintainer who pushes a `service-v*` tag approve its `publish`, and lets administrators bypass the approval, so the approval is not a second person's check. | The `service-v*` tag ruleset restricts tag creation to `stijn-dejongh` and the `admins` team; its bypass list is checked by hand only (D6). The `gate` job's ancestor-of-`main` check is only as strong as D5. The audit expects exactly this posture and reports any change to it. | **Accepted risk, D9.** Signed off by `stijn-dejongh` on 2026-12-12 (#329). With one maintainer, *Prevent self-review* made every release unapprovable (it blocked rc.3). Combined with D5, one account controls the whole path from `main` through the tag and the approval to `publish`. Revisit when a second maintainer exists: turn *Prevent self-review* on and admin bypass off, then regenerate the expected file. | `gh api repos/open-kitty/spec-kitty-events/environments/service-release --jq '{can_admins_bypass, prevent_self_review: [.protection_rules[] \| select(.type=="required_reviewers") \| .prevent_self_review]}'` |
| The rulesets' bypass lists. The audit's read-only token cannot read them (`bypass_actors` comes back null), so adding a bypass actor is not detected. | None in the audit. | **Accepted risk, D6.** Signed off by `stijn-dejongh` on 2026-11-11 (#239; decision record `DM-01M755J5E9J11CFV1JEA9T2X1A`). Revisit if GitHub exposes the lists to read tokens. | Run by hand with an admin login: `gh api repos/open-kitty/spec-kitty-events/rulesets/<id> --jq '.bypass_actors'` for `26558116` and `26752412`. Expected: `main` → the user `stijn-dejongh` (always); `service-release-tags` → the `admins` team and `stijn-dejongh` (always). |
| A published release's assets are replaced, or assets are added to it later. | The audit re-verifies every asset's digest and attestation each day. | **Detected daily, not prevented.** *Immutable releases* (Settings → General → Releases) would prevent it; it is off today. | The audit run. |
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
- **Lock interop is a gate wherever it runs, but not inside a release run** (operator decision,
  2026-10-31). `service-gate` needs it, so a red lock-interop fails the gate. It never runs inside
  a release run, because it executes core's Python at the SHA in `service/core-pin.json`; cut a
  tag only from a commit whose `service` run's `service-gate` is green
  ([Cut a release](#cut-a-release), step 3). A lock-interop leg that failed its assertions on the
  commit to tag is a verdict: do not tag. (Core treated it as evidence only;
  this repository keeps it blocking.) It runs a Linux and a Windows leg on every pull request that
  touches the build, on `main` pushes and on a dispatch. Until 2026-12-25 a macOS leg also ran on
  pull requests that touched the macOS lock surface, nightly and on the release qualification
  dispatch (#337); it was removed with the other macOS job (#407,
  [ADR-0009](../adr/0009-macos-runs-the-service-jars.md), amendment 2026-12-25), so CI no longer
  checks the macOS lock against core's writers.
- **Reachability metadata** is uploaded by each `native` leg as
  `reachability-metadata-<target>` for review; nothing checks it.
