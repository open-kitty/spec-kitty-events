#!/usr/bin/env bash
# The check of the published Python clients (#388): each wheel a service release ships installs offline over the
# hashed, pinned dependencies, and talks to the service built from the same commit. service.yml's gradle job runs it.
#
#   scripts/ci/python-client/check.sh <mission-status-api.jar> <command-cli.jar> <wheel-dir>
#
# <wheel-dir> holds the three wheels scripts/release/python-client-wheel.py packed
# (openkitty_events_mission_status_client-*.whl, openkitty_events_mission_write_client-*.whl and, since #436,
# openkitty_events_service_launch_client-*.whl, the handshake, health and shutdown both services serve).
#
# requirements.txt is installed with --require-hashes, wheels only; each client wheel is then installed with
# --no-index, so pip refuses it unless the pinned set meets its Requires-Dist, and nothing is fetched unpinned.
# exercise.py then makes real calls through each installed package. Both services are started as core's launcher
# starts them (#404, #434): on the same root of a throwaway Events 13 project, each with its own state directory, the
# siblings <common>/spec-kitty-write-service and <common>/spec-kitty-read-service, and the same --storage-dir
# (kitty-events/, #418), which holds one Mission. Each service is checked and stopped through the launch client (#436). Against
# the write service, one transition with its definition and its claim annotation is
# written under an Idempotency-Key with its Sent-At, its retry with a fresh Sent-At is answered byte for byte and appends
# nothing, a write without Sent-At is refused 400 (Q-5), a reuse of the key for
# another request is refused, and the claim is released with null members (#436); typed Mission-level rows are written
# through the Mission route under a key, retried byte for byte, refused under a reused key and appended unkeyed (#436), and the
# stored-row forms StoredWorkPackageRow and StoredMissionRow refuse an undeclared member and every optional member that is not
# nullable refuses null (landing review M2, e); against the
# read service, which was running all along, the Mission is listed and read by its id alone, the row the write service
# wrote is read back from the work package's history (each stored line with the first attempt's sent_at, round-tripping through the
# generated items, paged by the event_id cursor; #436 WP04, Q-4, Q-5), the event stream is resumed from an event_id and a byte
# cursor is refused 400 (Q-6), a second Mission with an empty ledger serves the all-zero ULID as its streamCursor and the
# stream resumed from that id serves the first row (Q-7), the read contract's open enums keep an unknown value and its closed
# forms refuse an unknown member, the Mission's position and history are read from its own ledger,
# whose stored rows round-trip through the generated StoredMissionRow, a call without the read service's token is
# refused, and the service is stopped.
# Exit 0 when every probe answers as expected; 1 when one does not; 2 when the check could not run.
set -euo pipefail

if [[ $# -ne 3 ]]; then
  echo "usage: $0 <mission-status-api.jar> <command-cli.jar> <wheel-dir>" >&2
  exit 2
fi
could_not_run() { echo "could not run: $*" >&2; exit 2; }
[[ -f "$1" ]] || could_not_run "no read-service jar at $1"
[[ -f "$2" ]] || could_not_run "no write-service jar at $2"
[[ -d "$3" ]] || could_not_run "no wheel directory at $3"
here=$(cd "$(dirname "$0")" && pwd)
status_jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
write_jar=$(cd "$(dirname "$2")" && pwd)/$(basename "$2")
wheels=()
for distribution in openkitty_events_mission_status_client openkitty_events_mission_write_client openkitty_events_service_launch_client; do
  found=("$3"/"$distribution"-*-py3-none-any.whl)
  [[ ${#found[@]} -eq 1 && -f "${found[0]}" ]] || could_not_run "expected one $distribution wheel in $3"
  wheels+=("${found[0]}")
done
java="java"
if [[ -n "${JAVA_HOME:-}" ]]; then java="$JAVA_HOME/bin/java"; fi
python="${PYTHON:-python3}"

work=$(mktemp -d)
pids=()
cleanup() {
  for pid in "${pids[@]}"; do
    if kill -0 "$pid" 2>/dev/null; then
      kill "$pid" 2>/dev/null || true
      for _ in $(seq 1 50); do kill -0 "$pid" 2>/dev/null || break; sleep 0.1; done
      kill -9 "$pid" 2>/dev/null || true
    fi
    wait "$pid" 2>/dev/null || true
  done
  rm -rf "$work"
}
trap cleanup EXIT

"$python" -m venv "$work/venv" || could_not_run "$python -m venv"
pip=("$work/venv/bin/python" -m pip --quiet --disable-pip-version-check)
"${pip[@]}" install --require-hashes --only-binary :all: -r "$here/requirements.txt" \
  || could_not_run "the hashed install of requirements.txt"
"${pip[@]}" install --no-index "${wheels[@]}" \
  || could_not_run "a wheel does not install over requirements.txt (its Requires-Dist not met?)"

# The throwaway repository: a project whose storage holds one Mission with one planned work package, kept where the
# write service keeps it, <root>/kitty-events/<mission_id>/status.events.jsonl (#418). The seeded row is a stored
# line as the write service writes it (#436): {event_id, row, sent_at} in JCS (Q-5), the row a transition with its definition, naming
# its Mission (both services take a ledger's identity from its rows). exercise.py writes under the same definition.
# A second Mission's ledger is empty: its overview serves the all-zero ULID as its streamCursor (Q-7).
mission_id=01J6XW9KQT7M0YB3N4R5CQZ2EX
empty_id=01J6XW9KQT7M0YB3N4R5CQZ2EY
repo="$work/repo"
mission="$repo/kitty-events/$mission_id"
mkdir -p "$mission" "$repo/kitty-events/$empty_id" "$repo/.kittify"
: > "$repo/kitty-events/$empty_id/status.events.jsonl"
printf 'project:\n  slug: python-client-check\n' > "$repo/.kittify/config.yaml"
printf 'spec_kitty:\n  version: 4.0.0\n  schema_version: 3\n' > "$repo/.kittify/metadata.yaml"
printf '%s\n' '{"event_id":"00000000000000000000000001","row":{"actor":"python-client-check","at":"2026-11-07T09:00:00+00:00","definition":{"definition_ref":"kitty-specs/mission/mission-type/","lifecycle_id":"python-client-check","revision":"sha256:0"},"execution_mode":"direct_repo","force":false,"from_lane":null,"kind":"transition","mission_id":"01J6XW9KQT7M0YB3N4R5CQZ2EX","to_lane":"planned","wp_id":"WP01"},"sent_at":"2026-11-07T09:00:01+00:00"}' \
  > "$mission/status.events.jsonl"

dump_logs() { for log in "$work"/*.log; do [[ -f "$log" ]] && { echo "--- $log" >&2; cat "$log" >&2; }; done; return 0; }

# Both services as the launcher starts them (contracts/service-launch/LAUNCHER.md):
# the same root and storage directory, sibling state directories under one common directory (Core's is the git common dir),
# each ready once its endpoint.json exists. Neither runs git (#404).
common="$work/common"
mkdir -m 700 "$common"
storage="$repo/kitty-events"
"$java" -jar "$write_jar" serve --root "$repo" --state-dir "$common/spec-kitty-write-service" --storage-dir "$storage" \
  > "$work/write.log" 2>&1 &
write_pid=$!
pids+=("$write_pid")
"$java" -jar "$status_jar" serve --root "$repo" --state-dir "$common/spec-kitty-read-service" --storage-dir "$storage" \
  > "$work/status.log" 2>&1 &
status_pid=$!
pids+=("$status_pid")
await_endpoint() {  # <pid> <endpoint.json> <name>
  for _ in $(seq 1 60); do
    [[ -f "$2" ]] && return 0
    kill -0 "$1" 2>/dev/null || { dump_logs; could_not_run "the $3 service exited"; }
    sleep 1
  done
  dump_logs; could_not_run "the $3 service published no endpoint in 60 s"
}
write_endpoint="$common/spec-kitty-write-service/endpoint.json"
status_endpoint="$common/spec-kitty-read-service/endpoint.json"
await_endpoint "$write_pid" "$write_endpoint" write
await_endpoint "$status_pid" "$status_endpoint" read
"$work/venv/bin/python" -I "$here/exercise.py" write "$write_endpoint" "$mission_id" || { rc=$?; dump_logs; exit "$rc"; }
# The probe asked it to shut down: it must exit on its own.
for _ in $(seq 1 100); do kill -0 "$write_pid" 2>/dev/null || break; sleep 0.1; done
if kill -0 "$write_pid" 2>/dev/null; then dump_logs; echo "probe failed: the write service did not exit after /shutdown" >&2; exit 1; fi

# The read service, started beside the write service, serves what it wrote, then is stopped the same way.
"$work/venv/bin/python" -I "$here/exercise.py" status "$status_endpoint" "$mission_id" "$storage" || { rc=$?; dump_logs; exit "$rc"; }
for _ in $(seq 1 100); do kill -0 "$status_pid" 2>/dev/null || break; sleep 0.1; done
if kill -0 "$status_pid" 2>/dev/null; then dump_logs; echo "probe failed: the read service did not exit after /shutdown" >&2; exit 1; fi
echo "python-client check: the three wheels installed offline and answered their services"
