---
title: Running the Mission Status Read API
description: 'How to run the Mission Status Read API from a service-v* release or from source: verify the download, start it, configure it, and which routes it serves.'
doc_status: active
updated: 2026-12-26T00:00:00Z
type: Guide
kind: How-To
related:
  - guides/service-protocol-and-releases
  - guides/service-cutover-runbook
---

# Running the Mission Status Read API

> **Where the service lives.** The service lives in this repository under `service/`,
> imported with its history from core's `services/mission-status-api/` at `512567eee71e31bb39f580c4f7acf8b865e9d1b2`
> ([ADR-0002](../adr/0002-events-domain-owns-its-services.md)). The native binaries and the
> jar are built, attested and published by `service-release.yml` on `service-v*` tags;
> the current pre-release is `service-v0.1.0-rc.3`. Every property and route below is quoted from the
> service here ([README](https://github.com/open-kitty/spec-kitty-events/blob/main/service/README.md),
> [`application.properties`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/src/main/resources/application.properties)).

The Mission Status Read API reads the Missions of one project directory and serves their
status over HTTP. It is read-only and loopback-only. What it is and why it is shaped this way
is in [the read-write split](../architecture/services/read-write-split.md); this page is how
to run it.

## Prerequisites

Pick one:

- **A released native binary** for your platform (linux-x64, linux-arm64 or windows-x64).
  Nothing else is needed.
- **The released JVM jar**, with a Java 25 runtime. This is the supported way to run the
  service on macOS: releases cut after 2026-12-18 carry no macos-arm64 native. The jar is
  expected to run on macOS with Java 25, but since 2026-12-25 CI no longer qualifies it there
  ([ADR-0009](../adr/0009-macos-runs-the-service-jars.md), amendment 2026-12-25).
- **The source**, with JDK 25 and Python with this repository's locked
  environment (`uv sync --frozen`) to build the contract bundle. GraalVM CE 25 is needed
  only for a local native build. `scripts/ensure_jdk25.sh` finds a JDK 25 or provisions
  Temurin 25 into `.cache/`.

## Run a release

1. **Download** the asset for your platform and its checksum file from the
   `service-v<ver>` release. The names are fixed by
   [ADR-0003](../adr/0003-gradle-build-and-service-release-line.md):

   ```bash
   ver=0.1.0-rc.3        # the tag without the service-v prefix
   asset=mission-status-api-${ver}-linux-x64
   gh release download "service-v${ver}" --repo open-kitty/spec-kitty-events \
     --pattern "$asset" --pattern "$asset.sha256"
   ```

   On Windows the binary is `mission-status-api-<ver>-windows-x64.exe`. On macOS, and anywhere
   you prefer the JVM, download `mission-status-api-<ver>.jar` (set `asset` to that name) and
   check that `java -version` reports 25 or later.

2. **Verify** the bytes and their provenance:

   ```bash
   sha256sum -c "$asset.sha256"
   gh attestation verify "$asset" --repo open-kitty/spec-kitty-events \
     --signer-workflow open-kitty/spec-kitty-events/.github/workflows/service-release.yml \
     --source-ref "refs/tags/service-v$ver"
   ```

   Expected: `<asset>: OK`, then a verification that names this repository and the
   `service-release` workflow. The checksum shows the download matches what the build
   produced; the attestation shows where it was built. Stop if either fails.

   The `service-v0.1.0-rc.1` to `rc.4` prereleases were built before this repository moved from
   the `spec-kitty` organization to `open-kitty` (2026-12-15). Their attestations are not found
   under `open-kitty/spec-kitty-events` (the release-protection audit reports every one of their
   assets as having none), so this command fails for them. Check those downloads by their sha256
   only. The loss cannot be repaired retroactively (#341); releases built after the move verify
   as shown.

3. **Start** it against a repository, as Core's launcher does
   ([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md),
   the write service's launcher contract, #434). A release asset carries no file mode, so on Linux
   make it executable first. The binaries are unsigned, so Windows SmartScreen warns on the
   first run. On macOS, start the jar with `java -jar` instead.

   ```bash
   chmod +x "$asset"
   repo=/path/to/main/working/tree
   gcd="$(git -C "$repo" rev-parse --path-format=absolute --git-common-dir)"
   ./"$asset" serve --root "$repo" --state-dir "$gcd/spec-kitty-read-service" &
   # or the JVM fallback
   java -jar mission-status-api-${ver}.jar serve --root "$repo" --state-dir "$gcd/spec-kitty-read-service" &
   ```

   Pass the write service's `--storage-dir` too when it was started with one: both services read and write
   the same storage directory.

4. **Check** it answers, with the port and the token of its endpoint file:

   ```bash
   ep="$gcd/spec-kitty-read-service/endpoint.json"
   port="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["port"])' "$ep")"
   token="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["token"])' "$ep")"
   curl -s -H "Authorization: Bearer $token" "http://127.0.0.1:$port/api/v1/missions?pageSize=1"
   ```

5. **Stop** it: `curl -s -X POST -H "Authorization: Bearer $token" "http://127.0.0.1:$port/api/v1/shutdown"`.
   It also stops by itself after 30 minutes without a request (`--idle-timeout <seconds>` changes that).

## Run from source

The service build serves the contract document it was given, checked against a digest, so
build the bundle once, outside the repository, and point Gradle at it. These are the steps
`service.yml`'s `contract-bundle` and `gradle` jobs run, and the ones the
[cutover runbook](./service-cutover-runbook.md#5-verification) runs before `verifyAll`:

```bash
export LC_ALL=C.UTF-8
out="$(mktemp -d)"
uv run --frozen python contracts/tools/bundle.py --root contracts --out "$out" --bundle-only
export CONTRACT_BUNDLE="$out/bundle/mission-status/openapi.yaml"
export CONTRACT_BUNDLE_SHA256="$(sha256sum "$CONTRACT_BUNDLE" | cut -d' ' -f1)"

./gradlew --no-daemon verifyAll                  # every module, the service's check included
./gradlew :mission-status-api:bootRun --args='serve --root /path/to/project --state-dir /path/to/state/spec-kitty-read-service'
./gradlew :mission-status-api:nativeCompile     # GraalVM CE 25; the binary is in service/build/native/nativeCompile/
```

`-PcontractBundle=<file> -PcontractBundleSha256=<digest>` work instead of the two variables.
Without either, `bundleContract` fails and names what is missing, and so does every task
that depends on it (`verifyAll` included). Without `--module`, `bundle.py` writes every
module (`bundle/mission-status`, `bundle/mission-write`); the service reads only
`mission-status`. Run the Gradle tests under a UTF-8 locale (`LC_ALL=C.UTF-8`).

## Configuration

The service is started with the write service's command line (README, "How to run";
[`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md)):
`serve --root <abs> --state-dir <abs> [--storage-dir <abs>] [--idle-timeout <seconds>]`. Any other command line
exits 2; the former keys `mission-status.project-root`, `mission-status.storage-dir` and `mission-status.port`
were removed by #434 with no compatibility layer.

| Flag | Default | Meaning |
|---|---|---|
| `--root` | none, required | The repository's main working tree, the root the write service serves. Its digest is the handshake's `repositoryId`. |
| `--state-dir` | none, required | The read service's own directory: Core names `<git common dir>/spec-kitty-read-service`, the sibling of the write service's. It holds `binding.json`, `service.lock`, `endpoint.json` and `service.log`. |
| `--storage-dir` | `<root>/kitty-events` | The write service's storage directory (the same `--storage-dir`); the ledgers read are its `<mission_id>/status.events.jsonl`. It need not exist yet: the listing is then empty. |
| `--idle-timeout` | `1800` | Seconds without a request (an open event stream counts as one) before the service drains and exits. |

The port is the one the operating system picks; the service publishes it, with a bearer token every route
requires, in `endpoint.json`. The stream knobs are packaged defaults in `application.properties`, not flags:

| Key | Default | Meaning |
|---|---|---|
| `mission-status.stream.queue-capacity` | `1024` | The capacity of each stream subscriber's queue. |
| `mission-status.stream.heartbeat-interval` | `PT30S` | The interval of the idle-stream heartbeat comment (ISO-8601 duration). |
| `mission-status.stream.max-connections` | `128` | The most event streams open at once. Over it a request is answered `503` with `stream_capacity_reached`. |

What you cannot change:

- **The bind address.** `server.address` is packaged as `127.0.0.1`. BindGuard refuses any
  other value, `localhost` included, and exits non-zero. A port already in use also exits
  non-zero; the service never falls back to another port or interface.
- **Where configuration files come from.** ConfigPin fixes them to the packaged
  `application.properties`. A `./application.properties`, `./config/application.properties`,
  `SPRING_CONFIG_LOCATION`, `SPRING_CONFIG_ADDITIONAL_LOCATION` or `spring.config.import` is
  not read, so a project cannot reconfigure a service started inside it.
- **Static serving.** `spring.web.resources.add-mappings` is `false`.

Reads are capped: an event log at 64 MiB. Size the heap (`-Xmx`) for the number of concurrent ledger reads you
allow, since the cap is per read.

## Routes

The service answers these routes, and every other path is `404`
(the contract is [`contracts/mission-status`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/mission-status);
a running service serves it at `/api/v1/openapi.yaml`, and the
[mission-status API reference](/reference/api/mission-status/) renders it; the
[service APIs hub](../api/services.md) introduces both services):

| Route | What it returns |
|---|---|
| `GET /api/v1/missions` | A page of Mission overviews, one per ledger of the storage, newest `missionId` first: `missionId` and `mid8`, `ledger`, the latest recorded state of each work package with its definition, `stateCounts`, `transitionCount`, `lastTransitionEventId` and the stream cursor (the all-zero ULID when the log holds no row, null when it was not read). `pageSize` defaults to 50 and is clamped to 1–200; a `pageCursor` the service did not issue is `400 invalid_page_cursor`. |
| `GET /api/v1/missions/{missionId}` | The overview of one Mission, its item of the listing. |
| `GET /api/v1/missions/{missionId}/work-packages/{wpId}` | The latest recorded state of one work package, its entry in the overview; `422 EVENTS_12_LOG` or `500` when the log was not read. |
| `GET /api/v1/missions/{missionId}/history` | The Mission-level rows of the log as recorded (envelope and retrospective rows), in log order. |
| `GET /api/v1/missions/{missionId}/work-packages/{wpId}/history` | The lane rows (with their `evidence`, `reviewRef`, `reviewResult` and `executionMode` as written, #411) and operational facts of one work package in record order, with the anomalies the record reports; `404 not_found` when the Mission or the work package has none. |
| `GET /api/v1/events` | The change stream (`text/event-stream`): every row in log order as `transition`, `operational-fact`, `annotation` and `mission-event`, plus `log-truncated` and `mission-dropped`, with a `: heartbeat` comment while idle. Scope it with `missionId`; resume with an `event_id` as `streamCursor` or `Last-Event-ID` (Q-6), such as the overview's `streamCursor`: for a ledger with no row that is the all-zero ULID, from which the stream delivers every row from the start (Q-7). |
| `GET /api/v1/openapi.yaml` | The contract document the service was built with. |
| `GET /api/v1/handshake`, `GET /api/v1/health` | What the service is (`protocolVersions`, `serviceVersion`, `instanceId`, `repositoryId`) and whether it is `ready` or `draining`, as the write service answers them. |
| `POST /api/v1/shutdown` | Drain and exit (`202`); the endpoint file is removed. |

A Mission is found by its id alone: its ledger is `<storage>/<missionId>/status.events.jsonl`, in the
write service's storage ([ADR-0010](../adr/0010-events-services-keep-ledgers-in-their-own-storage.md),
#418). The service resolves nothing of Core's layout and reads no `meta.json` and no `kitty-specs/`:
a Mission's identity is its folder name and its rows' `mission_id`, so a ledger holding a row of another
Mission is left out of the listing and is an unknown Mission (`404`) on a per-Mission route. A
Mission's slug, friendly name, number, type, target branch and creation date are not served.

**Where the ledgers are.** By default both services keep the ledgers in `<main working tree>/kitty-events`.
**That default does not follow the standing rule** for ledgers in git: keep them in a dedicated ledger
worktree and commit them frequently, because a checkout, reset, stash, pull or merge of the working tree
that holds them takes no lock and can lose rows the write service has acknowledged. A conflicted merge
leaves conflict markers in a ledger: the Mission is then unreducible, and the write service refuses every
write to it until the file is fixed by hand. The dedicated worktree is opt-in:

1. Create a dedicated ledger worktree, for instance `git worktree add <ledger worktree> -b <ledger branch>`.
2. Start both services with `--storage-dir <ledger worktree>/kitty-events`; both keep the main working tree
   as their root.
3. Do it before the services' first start: each state directory's `binding.json` pins the storage it was
   first started with, and a start with another exits 3 (`STATE_DIR_ROOT_MISMATCH`). To move later, stop
   both services, move the ledgers yourself, and remove both `<state-dir>/binding.json` before starting them
   with the new `--storage-dir`
   ([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md#the-binding-of-a-state-directory)).

The write service writes `kitty-events/.gitignore` (it leaves out the lock files, `*.lock`, and the
torn-tail quarantine files, `*.torn`), and writes it again at its next start if it was deleted; an existing
one is left as it is.

**Which root it serves.** As the write service, since #434: the first start on a state directory binds it
to its service, root and storage directory, and a start with another, or of the write service, exits 3
(`STATE_DIR_ROOT_MISMATCH`). Start it
with the same root the write service serves, the repository's main working tree, and the same
`--storage-dir`. A Core in a linked worktree that took the worktree's top level for the root is refused by
name instead of serving that checkout's `kitty-events/`.

Every request passes the Host and Origin guard first: `Host` must be `127.0.0.1:<port>` or
`localhost:<port>`, an `Origin` must name the same, and `Sec-Fetch-Site: cross-site` is
refused, all with `403 request_refused`. It must then carry `Authorization: Bearer <token>` with the
token of the endpoint file, or it is answered `401 token_invalid`. The service never answers a fault as a healthy
success; the service README lists each fault (L1 to L11) with its status and diagnostic code, and
the exact paths each read opens (the read allowlist). The service reads Events 13 logs only: a
log holding a lane row without a `definition` was written for Events 12 and is refused with
`422 EVENTS_12_LOG` on the history routes and the scoped stream (the overview lists the Mission
with `ledger: events_12`); read such a log with a spec-kitty-events 12.x release.

## Who runs it

- **Core's launcher.** From Events 13.0.0 Core reads Mission status through this service and starts it
  beside the write service, with the launcher contract above (#434). It is not in the package's wheel.
- **External UIs.** The dashboard in `spec-kitty-mission-ui` and Kitty Desktop start and read it. Since #434 they
  must start it with the launcher's command line and read its endpoint file for the port and the token; a UI
  that still passes the removed `mission-status.*` keys or calls without the token breaks (not verified in
  those repositories).
- **Core CI only.** Core pins a `service-v*` release by tag and sha256 for its own CI
  ([ADR-0002](../adr/0002-events-domain-owns-its-services.md), decision 3); see
  [service protocol and releases](./service-protocol-and-releases.md).
- **This repository's CI.** `service.yml` builds it, replays the golden requests against the
  native binary on three targets (linux-x64, linux-arm64, windows-x64), and, nightly, compares it with core's Python reducer over
  core's corpus.
