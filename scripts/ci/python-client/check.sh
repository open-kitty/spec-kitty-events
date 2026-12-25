#!/usr/bin/env bash
# The check of the published Python clients (#388): each wheel a service release ships installs offline over the
# hashed, pinned dependencies, and talks to the service built from the same commit. service.yml's gradle job runs it.
#
#   scripts/ci/python-client/check.sh <mission-status-api.jar> <command-cli.jar> <wheel-dir>
#
# <wheel-dir> holds the two wheels scripts/release/python-client-wheel.py packed
# (openkitty_events_mission_status_client-*.whl, openkitty_events_mission_write_client-*.whl).
#
# requirements.txt is installed with --require-hashes, wheels only; each client wheel is then installed with
# --no-index, so pip refuses it unless the pinned set meets its Requires-Dist, and nothing is fetched unpinned.
# exercise.py then makes real calls through each installed package: against the write service, started as core's
# launcher starts it (on a root, with its own state directory, #404) on a throwaway Events 13 project holding one
# Mission, one transition row with its definition is written; against the read service, started on that root, the Mission is listed and the row is read back
# from the work package's history in the Mission directory the probe names (missionDirectory), and the same request
# without missionDirectory is refused 400 invalid_mission_directory.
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
for distribution in openkitty_events_mission_status_client openkitty_events_mission_write_client; do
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

# The throwaway repository: a project with one Mission and one planned work package, seeded as the write service's
# process tests seed theirs. The seeded row carries a definition: a log with a lane row without one was written for
# Events 12, which both services refuse (EVENTS_12_LOG). exercise.py writes under the same definition.
mission_id=01J6XW9KQT7M0YB3N4R5CQZ2EX
repo="$work/repo"
mission="$repo/kitty-specs/mission"
mkdir -p "$mission/tasks" "$repo/.kittify"
printf 'project:\n  slug: python-client-check\n' > "$repo/.kittify/config.yaml"
printf 'spec_kitty:\n  version: 4.0.0\n  schema_version: 3\n' > "$repo/.kittify/metadata.yaml"
printf '{"created_at": "2026-11-07T09:00:00+00:00", "friendly_name": "Python client check", "mission_id": "%s", "mission_number": null, "mission_slug": "mission", "mission_type": "software-dev", "slug": "mission", "target_branch": "main"}\n' \
  "$mission_id" > "$mission/meta.json"
# The seeded row names its Mission (mission_id): the services take a ledger's identity from its rows, never from
# meta.json (#404), so the write probe's request for another Mission on this ledger is refused MISSION_NOT_FOUND.
printf -- '---\nwork_package_id: WP01\ndependencies: []\nsubtasks: []\n---\n' > "$mission/tasks/WP01.md"
printf '%s\n' '{"actor": "python-client-check", "at": "2026-11-07T09:00:00+00:00", "definition": {"definition_ref": "kitty-specs/mission/mission-type/", "lifecycle_id": "python-client-check", "revision": "sha256:0"}, "event_id": "00000000000000000000000001", "evidence": null, "execution_mode": "direct_repo", "force": false, "from_lane": null, "mission_id": "01J6XW9KQT7M0YB3N4R5CQZ2EX", "policy_metadata": null, "reason": null, "review_ref": null, "to_lane": "planned", "wp_id": "WP01"}' \
  > "$mission/status.events.jsonl"

dump_logs() { for log in "$work"/*.log; do [[ -f "$log" ]] && { echo "--- $log" >&2; cat "$log" >&2; }; done; return 0; }

# The write service, as the launcher starts it (contracts/mission-write/LAUNCHER.md); ready once endpoint.json exists.
# The service runs no git (#404): the root is the storage boundary, and the state directory is where it publishes.
"$java" -jar "$write_jar" serve --root "$repo" --state-dir "$work/write-state" > "$work/write.log" 2>&1 &
write_pid=$!
pids+=("$write_pid")
endpoint="$work/write-state/endpoint.json"
for _ in $(seq 1 60); do
  [[ -f "$endpoint" ]] && break
  kill -0 "$write_pid" 2>/dev/null || { dump_logs; could_not_run "the write service exited"; }
  sleep 1
done
[[ -f "$endpoint" ]] || { dump_logs; could_not_run "the write service published no endpoint in 60 s"; }
"$work/venv/bin/python" -I "$here/exercise.py" write "$endpoint" "$mission_id" || { rc=$?; dump_logs; exit "$rc"; }
# The probe asked it to shut down: it must exit on its own.
for _ in $(seq 1 100); do kill -0 "$write_pid" 2>/dev/null || break; sleep 0.1; done
if kill -0 "$write_pid" 2>/dev/null; then dump_logs; echo "probe failed: the write service did not exit after /shutdown" >&2; exit 1; fi

# The read service on the same repository. A free port is picked, then released before the service binds it;
# if another process takes it in between, the liveness check after readiness catches it.
port=$("$python" -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')
"$java" -jar "$status_jar" --mission-status.project-root="$repo" --mission-status.port="$port" > "$work/status.log" 2>&1 &
status_pid=$!
pids+=("$status_pid")
# Up when the service answers HTTP at all; what it answers is the probe's to judge.
answers() {
  "$python" - "$1" <<'EOF_PY' 2>/dev/null
import sys, urllib.error, urllib.request
try:
    urllib.request.urlopen(sys.argv[1], timeout=2)
except urllib.error.HTTPError:
    pass
except OSError:
    sys.exit(1)
EOF_PY
}
up=""
for _ in $(seq 1 60); do
  kill -0 "$status_pid" 2>/dev/null || { dump_logs; could_not_run "the read service exited"; }
  if answers "http://127.0.0.1:$port/api/v1/missions"; then up=yes; break; fi
  sleep 1
done
[[ -n "$up" ]] || { dump_logs; could_not_run "the read service did not answer in 60 s"; }
kill -0 "$status_pid" 2>/dev/null || { dump_logs; could_not_run "the read service exited after the port answered (port taken?)"; }
"$work/venv/bin/python" -I "$here/exercise.py" status "http://127.0.0.1:$port" "$mission_id" || { rc=$?; dump_logs; exit "$rc"; }
echo "python-client check: both wheels installed offline and answered their services"
