"""Static checks of the service CI and the one v* release line (ADR 0003 and its amendment of 2026-12-27; #436 WP07).

The asset contract is the table in ADR 0003 (its durable home); the assets script must produce
exactly that set, deterministically. Only service-release.yml runs on v* tags.
"""

from __future__ import annotations

import fnmatch
import hashlib
import importlib.util
import os
import re
import shutil
import subprocess
import zipfile
from pathlib import Path

import pytest
import yaml

ROOT = Path(__file__).resolve().parents[1]
WORKFLOWS = ROOT / ".github" / "workflows"
SERVICE = WORKFLOWS / "service.yml"
RELEASE = WORKFLOWS / "service-release.yml"
SCRIPT = ROOT / "scripts" / "release" / "service-release-assets.sh"
ADR = ROOT / "docs" / "adr" / "0003-gradle-build-and-service-release-line.md"
WHEEL_TOOL = ROOT / "scripts" / "release" / "python-client-wheel.py"

SHA_PIN = re.compile(r"^[^@\s]+@[0-9a-f]{40}$")
# No macos-arm64: operator decision of 2026-12-18 (open-kitty/wayfinder#81, option C; ADR-0009).
TARGETS = ["linux-x64", "linux-arm64", "windows-x64"]
SERVICE_JOBS = [
    "contract-bundle",
    "contract-tools",
    "native",
    "native-command-cli",
    "ledger-lock-windows",
]
DEPLOYABLES = ["mission-status-api", "command-cli"]
# The contract modules, each with its published Python client wheel (#388).
MODULES = ["mission-status", "mission-write", "service-launch"]


def _wheel_tool():  # type: ignore[no-untyped-def]
    spec = importlib.util.spec_from_file_location("python_client_wheel", WHEEL_TOOL)
    assert spec and spec.loader
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _split_root_pep440() -> dict[str, str]:
    """Each module's info.version in the checkout, in PEP 440 form: what --list-assets names the wheels with."""
    tool = _wheel_tool()
    return {
        m: tool.pep440(tool.info_version(ROOT / "contracts" / m / "openapi.yaml")) for m in MODULES
    }


def _has_gnu_tar() -> bool:
    if shutil.which("tar") is None:
        return False
    return "GNU" in subprocess.run(["tar", "--version"], capture_output=True, text=True).stdout


needs_tools = pytest.mark.skipif(
    shutil.which("bash") is None or shutil.which("sha256sum") is None or not _has_gnu_tar(),
    reason="the assets script needs bash, GNU tar and sha256sum",
)


def _load(path: Path) -> dict:
    return yaml.safe_load(path.read_text(encoding="utf-8"))


def _on(workflow: dict) -> dict:
    # PyYAML (YAML 1.1) reads the bare key `on` as True.
    return workflow.get("on", workflow.get(True))


def _uses(node: object) -> list[str]:
    found: list[str] = []
    if isinstance(node, dict):
        for key, value in node.items():
            if key == "uses" and isinstance(value, str):
                found.append(value)
            else:
                found.extend(_uses(value))
    elif isinstance(node, list):
        for item in node:
            found.extend(_uses(item))
    return found


@pytest.mark.parametrize("path", [SERVICE, RELEASE], ids=lambda p: p.name)
def test_every_action_is_pinned_to_a_full_commit_sha(path: Path) -> None:
    uses = _uses(_load(path)["jobs"])
    assert uses
    for ref in uses:
        if ref.startswith("./"):
            continue  # a local reusable workflow
        assert SHA_PIN.match(ref), f"{path.name}: {ref} is not pinned to a 40-hex commit SHA"


@pytest.mark.parametrize("path", [SERVICE, RELEASE], ids=lambda p: p.name)
def test_every_pin_carries_a_version_comment(path: Path) -> None:
    for line in path.read_text(encoding="utf-8").splitlines():
        if re.search(r"uses: [^.\s][^@\s]*@", line):
            assert re.search(r"@[0-9a-f]{40} # v\d+\.\d+\.\d+$", line), line


@pytest.mark.parametrize("path", [SERVICE, RELEASE], ids=lambda p: p.name)
def test_workflow_token_is_read_only_by_default(path: Path) -> None:
    assert _load(path)["permissions"] == {"contents": "read"}


def test_only_the_publish_and_packages_jobs_can_write() -> None:
    jobs = _load(RELEASE)["jobs"]
    writers = {name for name, job in jobs.items() if "permissions" in job}
    assert writers == {"publish", "packages"}
    assert jobs["publish"]["permissions"] == {
        "contents": "write",
        "id-token": "write",
        "attestations": "write",
    }
    # #472: packages writes packages and image attestations only; it cannot touch the release or the repository.
    assert jobs["packages"]["permissions"] == {
        "contents": "read",
        "packages": "write",
        "id-token": "write",
        "attestations": "write",
    }
    for name in ("publish", "packages"):
        assert jobs[name]["if"] == "github.event_name == 'push'"


def test_packages_publish_only_after_the_release_exists() -> None:
    # #472: a package is never published for a release that was not created.
    needs = _load(RELEASE)["jobs"]["packages"]["needs"]
    assert "publish" in needs


def test_publish_runs_in_the_protected_release_environment() -> None:
    # #152: the environment carries the required reviewers and the v* tag policy, so the
    # write token is only issued after a reviewer approves the run.
    jobs = _load(RELEASE)["jobs"]
    writers = {"publish", "packages"}
    assert all(jobs[name]["environment"] == "service-release" for name in writers)
    assert all("environment" not in job for name, job in jobs.items() if name not in writers)


def test_only_the_release_workflow_owns_v_tags() -> None:
    # One release line (#436 WP07, FR-050): service-release.yml alone runs on a tag push, on v*. The package's
    # publish-release.yml is gone, and no workflow runs on service-v* any more.
    on = _on(_load(RELEASE))
    assert set(on) == {"push", "workflow_dispatch"}
    assert on["push"] == {"tags": ["v*"]}
    assert not (WORKFLOWS / "publish-release.yml").exists()
    for path in sorted(WORKFLOWS.glob("*.yml")):
        if path == RELEASE:
            continue
        push = _on(_load(path)).get("push") or {}
        assert not (isinstance(push, dict) and push.get("tags")), f"{path.name} runs on a tag push"
    # GitHub's glob: v* takes every release tag of the line, and the ended service-v* tags no longer match.
    assert fnmatch.fnmatchcase("v13.0.0-rc.1", "v*") and not fnmatch.fnmatchcase(
        "service-v0.1.0-rc.5", "v*"
    )


def test_the_release_takes_its_version_from_the_tag_alone() -> None:
    # One version source (#436 WP07): the tag's version, which every contract module's info.version must equal
    # (release_check.py --release-version); no version is read from pyproject.toml.
    text = RELEASE.read_text(encoding="utf-8")
    assert "pyproject.toml" not in text and "package-version" not in text
    assert '--release-version "$VER"' in text


def test_service_jobs_are_guarded_by_detect() -> None:
    jobs = _load(SERVICE)["jobs"]
    for name in SERVICE_JOBS:
        needs = jobs[name]["needs"]
        assert "detect" in ([needs] if isinstance(needs, str) else needs), name
        assert "needs.detect.outputs.service == 'true'" in jobs[name]["if"], name
    # The binding's build runs today, without the guard.
    assert "needs.detect.outputs.service == 'true'" not in jobs["gradle"]["if"]


# The contract tools the retired conformance gate held (landing review M4): each must run in contract-tools, under
# service-gate, so a contract change that breaks one is refused by the required check.
CONTRACT_TOOLS = [
    "example_check",
    "layout_check",
    "structure_check",
    "leak_scan",
    "enum_pin_check",
    "provisional_check",
    "cloudevents_check",
    "gradle_pin_check",
    "lint_check",
    "run_negative_cases",
]


def test_the_contract_tools_run_under_the_required_gate() -> None:
    jobs = _load(SERVICE)["jobs"]
    job = jobs["contract-tools"]
    assert "contract-tools" in jobs["service-gate"]["needs"]
    assert "contract-bundle" in job["needs"]
    text = "\n".join(step.get("run", "") for step in job["steps"])
    loop = re.search(r"^\s*for check in ([\w ]+); do$", text, re.M)
    looped = loop.group(1).split() if loop and "contracts/tools/$check.py" in text else []
    for tool in CONTRACT_TOOLS:
        assert (ROOT / "contracts" / "tools" / f"{tool}.py").is_file(), tool
        invoked = re.search(rf"python contracts/tools/{tool}\.py ", text)
        assert invoked or tool in looped, f"contract-tools does not run {tool}"
    # vacuum (lint), oasdiff and the pinned Gradle (negative cases) come from pins.json, checked by sha256
    install = next(
        step["run"] for step in job["steps"] if "install_tools.py" in step.get("run", "")
    )
    for tool in ("gradle", "vacuum", "oasdiff"):
        assert f"--only {tool}" in install, tool
    # the negative cases skip nothing: no --exclude-tag, and the JDK their jvm cases need is set up
    assert "--exclude-tag" not in text
    assert any("actions/setup-java@" in step.get("uses", "") for step in job["steps"])
    # every check runs even when one fails, and any failure fails the job
    assert "set -e" not in text.replace("set -uo pipefail", "")
    assert "exit 1" in text
    # no step may swallow a failure
    assert all("continue-on-error" not in step for step in job["steps"])
    assert "continue-on-error" not in job
    assert "|| true" not in text


def test_gradle_job_runs_the_aggregate_verify_on_jdk_25() -> None:
    steps = _load(SERVICE)["jobs"]["gradle"]["steps"]
    java = next(s for s in steps if s.get("uses", "").startswith("actions/setup-java@"))
    assert java["with"] == {"distribution": "temurin", "java-version": "25.0.5"}
    assert any(s.get("run") == "./gradlew --no-daemon verifyAll" for s in steps)


def test_gradle_job_survives_the_skipped_contract_bundle() -> None:
    # Before cutover contract-bundle is skipped; without a status function GitHub ANDs an implicit
    # success() into `if:` and would skip the one job that runs today.
    condition = _load(SERVICE)["jobs"]["gradle"]["if"]
    assert "!cancelled()" in condition
    assert "needs.contract-bundle.result != 'failure'" in condition


def test_gradle_job_replays_the_golden_set_against_the_read_service_jar() -> None:
    # #407: with jar-journey (macos) gone, this is the only CI run that starts the read service's
    # jar (`java -jar` on Java 25, the JVM fallback asset) and replays the golden requests against it.
    steps = _load(SERVICE)["jobs"]["gradle"]["steps"]
    runs = [s.get("run", "") for s in steps]
    built = next(i for i, run in enumerate(runs) if ":mission-status-api:bootJar" in run)
    replay = next(i for i, run in enumerate(runs) if ":mission-status-api:nativeSmoke" in run)
    assert built < replay
    run = runs[replay]
    assert "exec java -jar" in run and "service/build/libs/mission-status-api.jar" in run
    assert "-PnativeBinary=$launcher" in run
    assert steps[replay]["if"] == "needs.detect.outputs.service == 'true'"


# The events this workflow runs on; a service-release call runs with the tag push's event.
EVENTS = ["pull_request", "push", "workflow_dispatch"]
needs_bash_and_jq = pytest.mark.skipif(
    shutil.which("bash") is None or shutil.which("jq") is None, reason="bash or jq missing"
)


@needs_bash_and_jq
@pytest.mark.parametrize("event", EVENTS)
def test_nothing_service_gate_needs_runs_on_macos(event: str, tmp_path: Path) -> None:
    # #407: the hosted macOS runner was repeatedly not acquired (#387, head c61a736), which held the
    # required service-gate red with no verdict on the code. So no job on service-gate's required
    # path (the jobs it needs, and the jobs those need) may wait for one. A job outside that path, an
    # optional report-only Mac job for instance, is not this test's concern (the Operator,
    # 2026-12-25). Matrix jobs take their runners from detect, whose outputs are run here per event.
    jobs = _load(SERVICE)["jobs"]
    matrix_runners = {
        "native-targets": {runner for _, runner, _ in _native_targets(event, tmp_path)},
    }
    required: set[str] = set()
    pending = ["service-gate"]
    while pending:
        needs = jobs[pending.pop()].get("needs", [])
        for name in [needs] if isinstance(needs, str) else needs:
            if name not in required:
                required.add(name)
                pending.append(name)
    assert {"gradle", "native"} <= required
    runners: dict[str, set[str]] = {}
    for name in required:
        job = jobs[name]
        if job["runs-on"] == "${{ matrix.runner }}":
            include = job["strategy"]["matrix"]["include"]
            match = re.fullmatch(
                r"\$\{\{ fromJSON\(needs\.detect\.outputs\.([\w-]+)\) \}\}", include
            )
            assert match and match.group(1) in matrix_runners, (name, include)
            runners[name] = matrix_runners[match.group(1)]
        else:
            runners[name] = {job["runs-on"]}
    assert all(runners.values()), runners
    on_macos = {name: r for name, rs in runners.items() for r in rs if r.startswith("macos")}
    assert not on_macos, on_macos


def test_dispatched_runs_do_not_queue_with_main_pushes() -> None:
    # #337: a dispatch in the push's group would hold up main pushes or be replaced by one while
    # pending.
    workflow = _load(SERVICE)
    assert "github.event_name" in workflow["concurrency"]["group"]


def _checks_out_core(job: dict) -> bool:
    return any(s.get("with", {}).get("path") == "core" for s in job.get("steps", []))


def test_no_job_runs_core_and_nothing_reads_a_core_pin() -> None:
    # Lock-interop is retired (#436, FR-042; the Operator's ruling "Retire it"): the services have no
    # test-time coupling to Core (ADR-0002 D4 as amended), so no job checks out core, no core pin is
    # read, and service-gate, the required check, needs no lock-interop job. The Events-owned ledger
    # lock across two processes (LedgerLockProcessTest) runs in the gradle job's verifyAll, and on
    # Windows in ledger-lock-windows (test_the_ledger_lock_runs_across_processes_on_windows).
    workflow = _load(SERVICE)
    jobs = workflow["jobs"]
    assert [name for name, job in jobs.items() if _checks_out_core(job)] == []
    assert "lock-interop" not in jobs
    assert "lock-interop" not in jobs["service-gate"]["needs"]
    assert "core-pin" not in SERVICE.read_text(encoding="utf-8").split("jobs:", 1)[1]
    assert not (ROOT / "service" / "core-pin.json").exists()
    detect = jobs["detect"]
    assert not {"core-sha", "core-repository", "lock-interop-legs"} & set(detect["outputs"])


def test_the_ledger_lock_runs_across_processes_on_windows() -> None:
    # The Operator's ruling "Keep it" (2026-12-26, #436): retiring lock-interop removed the only
    # Windows run of LedgerLockProcessTest, where the ledger lock is FileChannel.lock, not flock(2).
    # This job restores it: Windows, the one test class, no core and no Python, and a check that the
    # class ran (the test task accepts a filter that matches nothing).
    jobs = _load(SERVICE)["jobs"]
    job = jobs["ledger-lock-windows"]
    assert job["name"] == "ledger-lock (windows)"
    assert job["runs-on"].startswith("windows-")
    assert not _checks_out_core(job)
    uses = [s.get("uses", "") for s in job["steps"]]
    assert not [u for u in uses if u.startswith(("actions/setup-python@", "astral-sh/setup-uv@"))]
    java = next(s for s in job["steps"] if s.get("uses", "").startswith("actions/setup-java@"))
    gradle_java = next(
        s for s in jobs["gradle"]["steps"] if s.get("uses", "").startswith("actions/setup-java@")
    )
    assert java["with"] == gradle_java["with"]
    runs = [s.get("run", "") for s in job["steps"]]
    assert any(
        ":event-log:test --tests '*LedgerLockProcessTest'" in run and "./gradlew" in run
        for run in runs
    )
    check = next(run for run in runs if "LedgerLockProcessTest.xml" in run)
    assert 'skipped="0"' in check and "tests=" in check
    assert "ledger-lock-windows" in jobs["service-gate"]["needs"]


def test_release_runs_restore_no_gradle_cache() -> None:
    jobs = _load(SERVICE)["jobs"]
    gradle_steps = [
        step
        for job in jobs.values()
        for step in job.get("steps", [])
        if step.get("uses", "").startswith("gradle/actions/setup-gradle@")
    ]
    assert gradle_steps
    for step in gradle_steps:
        assert step["with"]["cache-disabled"] == "${{ inputs.release-version != '' }}"


def test_the_saved_gradle_cache_is_not_pruned() -> None:
    # #363: setup-gradle's post-build cleanup dropped the root build's plugin classpath from the
    # entry main saves, so every job that restored it fetched ~239 files from Maven Central and drew
    # 429s. A diagnostic on the branch showed 0 downloads once the saved entry was left whole.
    # This pins a workaround for a gap in setup-gradle's journal-based cleanup; go back to the default
    # `on-success` once that gap is fixed upstream.
    jobs = _load(SERVICE)["jobs"]
    gradle_steps = [
        step
        for job in jobs.values()
        for step in job.get("steps", [])
        if step.get("uses", "").startswith("gradle/actions/setup-gradle@")
    ]
    assert gradle_steps
    for step in gradle_steps:
        assert step.get("with", {}).get("cache-cleanup") == "never"


def test_publish_uploads_only_the_listed_assets() -> None:
    publish = _load(RELEASE)["jobs"]["publish"]
    script = "\n".join(step.get("run", "") for step in publish["steps"])
    assert "dist/*" not in script
    assert "awk '{print $2}' dist/SHA256SUMS" in script
    assert "--signer-workflow" in script


def test_gate_needs_every_job_and_tolerates_skips() -> None:
    jobs = _load(SERVICE)["jobs"]
    gate = jobs["service-gate"]
    assert gate["if"] == "always()"
    # contract-compatibility is advisory (#151): no new required check without the Operator's word.
    assert set(gate["needs"]) == set(jobs) - {"service-gate", "contract-compatibility"}
    script = gate["steps"][0]["run"]
    assert "success|skipped" in script


RELEASE_TARGETS = {
    ("linux-x64", "ubuntu-24.04", ""),
    ("linux-arm64", "ubuntu-24.04-arm", ""),
    ("windows-x64", "windows-2025", ".exe"),
}


def _native_targets(event: str, tmp_path: Path) -> set[tuple[str, str, str]]:
    """Run detect's "Choose the native targets" step for ``event``; the matrix it outputs."""
    import json

    steps = _load(SERVICE)["jobs"]["detect"]["steps"]
    step = next(s for s in steps if s.get("name") == "Choose the native targets")
    out = tmp_path / "github_output"
    out.write_text("", encoding="utf-8")
    script = tmp_path / "step.sh"
    script.write_text(step["run"], encoding="utf-8")
    env = {
        **os.environ,
        "EVENT": event,
        "GITHUB_OUTPUT": str(out),
        "GITHUB_STEP_SUMMARY": os.devnull,
    }
    subprocess.run(["bash", "--noprofile", "--norc", "-e", str(script)], env=env, check=True)
    line = next(
        ln
        for ln in out.read_text(encoding="utf-8").splitlines()
        if ln.startswith("native-targets=")
    )
    return {(i["target"], i["runner"], i["exe"]) for i in json.loads(line.split("=", 1)[1])}


@needs_bash_and_jq
@pytest.mark.parametrize("event", ["push", "workflow_dispatch"])
def test_native_legs_cover_the_release_targets_outside_pull_requests(
    event: str, tmp_path: Path
) -> None:
    # The main push after a merge, a dispatch and the service-release call (its event is the tag
    # push) build every release target, so a release stays gated on every platform (#341).
    assert _native_targets(event, tmp_path) == RELEASE_TARGETS


@pytest.mark.skipif(
    shutil.which("bash") is None or shutil.which("jq") is None, reason="bash or jq missing"
)
def test_a_pull_request_builds_the_native_legs_on_linux_x64_only(tmp_path: Path) -> None:
    # Captain's ruling of 2026-12-17 (#341): platform-specific native regressions are caught on
    # main after the merge; the PR keeps one native leg so the image itself is still checked.
    assert _native_targets("pull_request", tmp_path) == {("linux-x64", "ubuntu-24.04", "")}


def test_both_native_jobs_take_their_matrix_from_detect() -> None:
    jobs = _load(SERVICE)["jobs"]
    assert jobs["detect"]["outputs"]["native-targets"] == (
        "${{ steps.targets.outputs.native-targets }}"
    )
    for name in ("native", "native-command-cli"):
        assert jobs[name]["strategy"]["matrix"]["include"] == (
            "${{ fromJSON(needs.detect.outputs.native-targets) }}"
        ), name
        assert "detect" in jobs[name]["needs"], name


def test_native_legs_enforce_the_tagged_test_floor() -> None:
    # Core's native-tag-floor gate: a native leg that executed no tagged test must not read as green.
    steps = _load(SERVICE)["jobs"]["native"]["steps"]
    floors = [s for s in steps if "native-tag-floor" in s.get("run", "")]
    assert len(floors) == 2  # python3 on Linux, python on Windows
    for step in floors:
        assert "scripts/ci/mission_status_gate_checks.py native-tag-floor" in step["run"]
        assert "--junit-dir service/build/test-results/test-native --floor 3" in step["run"]
        # the gate must stay free to fail its leg, never silently continue
        assert "continue-on-error" not in step
    # the two legs are mutually exclusive on OS, so every native runner is gated exactly once
    assert {s["if"] for s in floors} == {
        "${{ !cancelled() && runner.os != 'Windows' }}",
        "${{ !cancelled() && runner.os == 'Windows' }}",
    }
    assert (ROOT / "scripts/ci/mission_status_gate_checks.py").is_file()


def test_native_uploads_the_reachability_metadata_for_review() -> None:
    steps = _load(SERVICE)["jobs"]["native"]["steps"]
    uploads = [s for s in steps if s.get("uses", "").startswith("actions/upload-artifact@")]
    metadata = [
        s for s in uploads if s["with"]["name"] == "reachability-metadata-${{ matrix.target }}"
    ]
    assert len(metadata) == 1
    step = metadata[0]
    assert step["with"]["if-no-files-found"] == "warn"
    paths = step["with"]["path"].split()
    assert "service/build/generated/aotResources/META-INF/native-image" in paths
    assert "service/build/generated/aotTestResources/META-INF/native-image" in paths


def test_release_calls_the_service_build_with_the_version() -> None:
    jobs = _load(RELEASE)["jobs"]
    assert jobs["build"]["uses"] == "./.github/workflows/service.yml"
    assert jobs["build"]["with"] == {"release-version": "${{ needs.gate.outputs.ver }}"}
    assert "workflow_call" in _on(_load(SERVICE))
    gate = "\n".join(s.get("run", "") for s in jobs["gate"]["steps"])
    assert "v* releases need the events-domain service tree" in gate
    assert 'git merge-base --is-ancestor "$GITHUB_SHA" origin/main' in gate


# --- the asset contract ---------------------------------------------------------------------------


def _adr_assets(ver: str, pep440: dict[str, str]) -> list[str]:
    """The backticked asset names of the ADR 0003 'Release assets' table, for <ver> and each
    module's PEP 440 contract version (<mission-status-pep440>, <mission-write-pep440>, <service-launch-pep440>)."""
    section = ADR.read_text(encoding="utf-8").split("### Release assets", 1)[1]
    names = re.findall(r"^\| `([^`]+)` \|", section, flags=re.MULTILINE)
    assert names, "no asset table found in ADR 0003"
    names = [n.replace("<ver>", ver) for n in names]
    for module, version in pep440.items():
        names = [n.replace(f"<{module}-pep440>", version) for n in names]
    return names


def _expected_files(ver: str, pep440: dict[str, str]) -> set[str]:
    rows = _adr_assets(ver, pep440)
    assert "<asset>.sha256" in rows and "SHA256SUMS" in rows
    assets = [r for r in rows if r not in {"<asset>.sha256", "SHA256SUMS"}]
    return set(assets) | {f"{a}.sha256" for a in assets} | {"SHA256SUMS"}


@needs_tools
def test_script_asset_list_equals_the_adr_table() -> None:
    listed = subprocess.run(
        [str(SCRIPT), "--list-assets", "1.2.3-rc.1"], capture_output=True, text=True, check=True
    ).stdout.split()
    adr = [
        r
        for r in _adr_assets("1.2.3-rc.1", _split_root_pep440())
        if r not in {"<asset>.sha256", "SHA256SUMS"}
    ]
    assert sorted(listed) == sorted(adr)


# The fake bundles' contract versions, released as a release requires: a final and a release
# candidate, and their PEP 440 forms.
FAKE_CONTRACT_VERSIONS = {
    "mission-status": "2.1.0",
    "mission-write": "1.4.0-rc.2",
    "service-launch": "3.0.0-rc.1",
}
FAKE_PEP440 = {"mission-status": "2.1.0", "mission-write": "1.4.0rc2", "service-launch": "3.0.0rc1"}


def _fake_wheel(base: Path, module: str, contract: Path, out: Path) -> Path:
    """A client wheel packed by python-client-wheel.py from a minimal generated tree."""
    tool = _wheel_tool()
    version = FAKE_PEP440[module]
    generated = base / "generated" / module
    package = generated / tool.package(module)
    package.mkdir(parents=True)
    (package / "__init__.py").write_text(f'__version__ = "{version}"\n')
    (generated / "pyproject.toml").write_text(
        f'[project]\nversion = "{version}"\nrequires-python = ">=3.10"\n'
        'dependencies = ["urllib3 (>=2.8.0,<3.0.0)", "pydantic (>=2.11)"]\n'
    )
    done = subprocess.run(
        ["python3", "-I", str(WHEEL_TOOL), "pack", module, str(generated), str(contract), str(out)],
        capture_output=True,
        text=True,
        check=True,
    )
    return Path(done.stdout.strip())


def _fake_tree(base: Path, ver: str) -> tuple[Path, Path, Path]:
    repo = base / "repo"
    tools = repo / "contracts" / "tools"
    tools.mkdir(parents=True)
    for name in ("bundle.py", "contract_resolver.py"):
        (tools / name).write_text(f"# {name}\n")
    (tools / "pins.json").write_text("{}\n")
    (tools / "enum_pins.json").write_text("{}\n")
    (tools / "fixtures").mkdir()
    (tools / "fixtures" / "not-shipped.json").write_text("{}\n")
    (repo / "service").mkdir()
    (repo / "LICENSE").write_text("EUPL-1.2\n")
    (repo / "NOTICE").write_text("notice\n")
    bundle_out = base / "bundle-out"
    for module in MODULES:
        (bundle_out / "bundle" / module).mkdir(parents=True)
        (bundle_out / "bundle" / module / "openapi.yaml").write_text(
            f"openapi: 3.1.0 # {module}\ninfo:\n  title: {module}\n"
            f"  version: {FAKE_CONTRACT_VERSIONS[module]}\npaths: {{}}\n"
        )
    natives = base / "natives"
    natives.mkdir()
    for module in MODULES:
        _fake_wheel(base, module, bundle_out / "bundle" / module / "openapi.yaml", natives)
    for deployable in DEPLOYABLES:
        for target in TARGETS:
            exe = ".exe" if target == "windows-x64" else ""
            (natives / f"{deployable}-{ver}-{target}{exe}").write_bytes(
                f"{deployable} {target}".encode()
            )
        _fake_jar(natives / f"{deployable}-{ver}.jar", deployable)
    return repo, bundle_out, natives


def _fake_jar(
    path: Path, deployable: str, entries: tuple[str, ...] = ("META-INF/LICENSE", "META-INF/NOTICE")
) -> None:
    with zipfile.ZipFile(path, "w") as jar:
        jar.writestr(
            zipfile.ZipInfo("META-INF/MANIFEST.MF", (1980, 1, 1, 0, 0, 0)), f"{deployable}\n"
        )
        for entry in entries:
            jar.writestr(zipfile.ZipInfo(entry, (1980, 1, 1, 0, 0, 0)), "text\n")


def _run(repo: Path, bundle_out: Path, natives: Path, tag: str, out: Path) -> dict[str, str]:
    env = {
        **os.environ,
        "REPO_ROOT": str(repo),
        "BUNDLE_OUT": str(bundle_out),
        "SOURCE_DATE_EPOCH": "1761696000",
    }
    subprocess.run([str(SCRIPT), tag, str(out), str(natives)], env=env, check=True)
    return {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in sorted(out.iterdir())}


@needs_tools
def test_script_builds_exactly_the_contract_set_deterministically(tmp_path: Path) -> None:
    ver = "0.1.0-rc.1"
    repo, bundle_out, natives = _fake_tree(tmp_path, ver)
    first = _run(repo, bundle_out, natives, f"v{ver}", tmp_path / "out1")
    # Touch every input: the mtimes must not reach the tarballs.
    for path in [*repo.rglob("*"), *bundle_out.rglob("*")]:
        os.utime(path, (1, 1))
    second = _run(repo, bundle_out, natives, f"v{ver}", tmp_path / "out2")
    assert set(first) == _expected_files(ver, FAKE_PEP440)
    assert first == second
    sums = (tmp_path / "out1" / "SHA256SUMS").read_text().splitlines()
    assert [line.split("  ", 1)[1] for line in sums] == sorted(
        n for n in first if not n.endswith(".sha256") and n != "SHA256SUMS"
    )
    tools = subprocess.run(
        ["tar", "-tzf", str(tmp_path / "out1" / f"contract-tools-{ver}.tar.gz")],
        capture_output=True,
        text=True,
        check=True,
    ).stdout.split()
    assert "contracts/tools/fixtures/not-shipped.json" not in tools
    assert "contracts/tools/pins.json" in tools
    # The licence travels with every asset (EUPL-1.2 Art. 5; the Operator's ruling "Before rc.1").
    bundles = subprocess.run(
        ["tar", "-tzf", str(tmp_path / "out1" / f"contract-bundles-{ver}.tar.gz")],
        capture_output=True,
        text=True,
        check=True,
    ).stdout.split()
    for listing in (tools, bundles):
        assert {"LICENSE", "NOTICE"} <= set(listing), listing


@needs_tools
@pytest.mark.parametrize("missing", ["META-INF/LICENSE", "META-INF/NOTICE"])
def test_script_refuses_a_jar_without_the_licence(tmp_path: Path, missing: str) -> None:
    repo, bundle_out, natives = _fake_tree(tmp_path, "1.0.0")
    kept = tuple(e for e in ("META-INF/LICENSE", "META-INF/NOTICE") if e != missing)
    _fake_jar(natives / "command-cli-1.0.0.jar", "command-cli", kept)
    done = _run_refused(repo, bundle_out, natives, tmp_path / "out")
    assert f"command-cli-1.0.0.jar has no {missing}" in done.stderr


@needs_tools
@pytest.mark.parametrize("tag", ["service-v1.0.0", "v1.0", "v1.0.0+build", "v1", "1.0.0"])
def test_script_refuses_a_tag_outside_the_release_line(tmp_path: Path, tag: str) -> None:
    repo, bundle_out, natives = _fake_tree(tmp_path, "1.0.0")
    with pytest.raises(subprocess.CalledProcessError):
        _run(repo, bundle_out, natives, tag, tmp_path / "out")


@needs_tools
def test_script_refuses_a_missing_native(tmp_path: Path) -> None:
    repo, bundle_out, natives = _fake_tree(tmp_path, "1.0.0")
    (natives / "mission-status-api-1.0.0-linux-arm64").unlink()
    with pytest.raises(subprocess.CalledProcessError):
        _run(repo, bundle_out, natives, "v1.0.0", tmp_path / "out")


@needs_tools
@pytest.mark.parametrize(
    "missing",
    ["command-cli-1.0.0-windows-x64.exe", "command-cli-1.0.0-linux-arm64", "command-cli-1.0.0.jar"],
)
def test_script_refuses_a_missing_write_service_asset(tmp_path: Path, missing: str) -> None:
    repo, bundle_out, natives = _fake_tree(tmp_path, "1.0.0")
    (natives / missing).unlink()
    with pytest.raises(subprocess.CalledProcessError):
        _run(repo, bundle_out, natives, "v1.0.0", tmp_path / "out")


def _run_refused(
    repo: Path, bundle_out: Path, natives: Path, out: Path
) -> subprocess.CompletedProcess[str]:
    """The assets script on v1.0.0, expected to refuse: its result, with nothing shipped."""
    env = {
        **os.environ,
        "REPO_ROOT": str(repo),
        "BUNDLE_OUT": str(bundle_out),
        "SOURCE_DATE_EPOCH": "1761696000",
    }
    done = subprocess.run(
        [str(SCRIPT), "v1.0.0", str(out), str(natives)],
        env=env,
        capture_output=True,
        text=True,
    )
    assert done.returncode != 0, done.stderr
    assert not (out / "SHA256SUMS").exists()
    return done


@needs_tools
def test_script_refuses_a_client_wheel_of_another_contract_version(tmp_path: Path) -> None:
    # A wheel present under the name the bundle's version gives, but packed at another contract
    # version, is not taken: verify finds no .dist-info of the bundle's version in it.
    repo, bundle_out, natives = _fake_tree(tmp_path, "1.0.0")
    bundle = bundle_out / "bundle" / "mission-write" / "openapi.yaml"
    bundle.write_text(bundle.read_text().replace("1.4.0-rc.2", "1.4.0-rc.3"))
    old = natives / "openkitty_events_mission_write_client-1.4.0rc2-py3-none-any.whl"
    renamed = natives / "openkitty_events_mission_write_client-1.4.0rc3-py3-none-any.whl"
    old.rename(renamed)
    done = _run_refused(repo, bundle_out, natives, tmp_path / "out")
    assert "missing" not in done.stderr
    assert "no openkitty_events_mission_write_client-1.4.0rc3.dist-info/METADATA" in done.stderr
    assert f"{renamed.name} fails the client wheel checks" in done.stderr


@needs_tools
def test_a_release_refuses_a_snapshot_contract_before_building(tmp_path: Path) -> None:
    # Operator decision of 2026-12-24, "Finalise contracts on release": a snapshot's client wheel
    # is never published.
    repo, bundle_out, natives = _fake_tree(tmp_path, "1.0.0")
    bundle = bundle_out / "bundle" / "mission-status" / "openapi.yaml"
    bundle.write_text(bundle.read_text().replace("version: 2.1.0\n", "version: 2.1.0-SNAPSHOT\n"))
    env = {**os.environ, "REPO_ROOT": str(repo), "BUNDLE_OUT": str(bundle_out)}
    out = tmp_path / "out"
    done = subprocess.run(
        [str(SCRIPT), "v1.0.0", str(out), str(natives)],
        env=env,
        capture_output=True,
        text=True,
    )
    assert done.returncode != 0
    assert "SNAPSHOT_RELEASE_REFUSED: mission-status" in done.stderr
    assert not out.exists() or not any(out.iterdir())


def _check_contracts(repo: Path) -> subprocess.CompletedProcess[str]:
    env = {k: v for k, v in os.environ.items() if k != "BUNDLE_OUT"}
    return subprocess.run(
        [str(SCRIPT), "--check-contracts"],
        env={**env, "REPO_ROOT": str(repo)},
        capture_output=True,
        text=True,
    )


@needs_tools
@pytest.mark.parametrize(
    ("versions", "refused"),
    [
        ({"mission-status": "1.0.0", "mission-write": "1.0.1-rc.1", "service-launch": "1.0.0"}, []),
        (
            {
                "mission-status": "1.0.0-SNAPSHOT",
                "mission-write": "1.0.1-rc.1",
                "service-launch": "1.0.0",
            },
            ["mission-status"],
        ),
        (
            {
                "mission-status": "1.0.0-SNAPSHOT",
                "mission-write": "1.0.1-SNAPSHOT",
                "service-launch": "1.0.0-SNAPSHOT",
            },
            MODULES,
        ),
    ],
)
def test_the_release_gate_takes_only_released_contract_versions(
    tmp_path: Path, versions: dict[str, str], refused: list[str]
) -> None:
    for module, version in versions.items():
        root = tmp_path / "contracts" / module
        root.mkdir(parents=True)
        (root / "openapi.yaml").write_text(f"openapi: 3.1.0\ninfo:\n  version: {version}\n")
    done = _check_contracts(tmp_path)
    assert (done.returncode == 0) == (not refused), done.stderr
    for module in MODULES:
        assert (f"SNAPSHOT_RELEASE_REFUSED: {module}:" in done.stderr) == (module in refused)


def test_the_release_gate_checks_the_contract_versions_before_the_build() -> None:
    release = _load(RELEASE)["jobs"]
    runs = [step.get("run", "") for step in release["gate"]["steps"]]
    assert "scripts/release/service-release-assets.sh --check-contracts" in runs
    assert release["build"]["needs"] == "gate"


@needs_tools
def test_script_refuses_a_client_wheel_whose_record_does_not_match(tmp_path: Path) -> None:
    import zipfile

    repo, bundle_out, natives = _fake_tree(tmp_path, "1.0.0")
    wheel = natives / "openkitty_events_mission_status_client-2.1.0-py3-none-any.whl"
    with zipfile.ZipFile(wheel) as archive:
        entries = [(info, archive.read(info)) for info in archive.infolist()]
    with zipfile.ZipFile(wheel, "w") as archive:
        for info, data in entries:
            archive.writestr(
                info, data + b"# changed\n" if info.filename.endswith("__init__.py") else data
            )
    done = _run_refused(repo, bundle_out, natives, tmp_path / "out")
    assert (
        "RECORD's hash or size of openkitty_events_mission_status_client/__init__.py"
        " does not match the entry" in done.stderr
    )


@needs_tools
def test_the_release_gate_names_an_unusable_contract(tmp_path: Path) -> None:
    # A version with no PEP 440 form is not a snapshot to finalise: the gate says what is wrong.
    for module, version in {"mission-status": "1.0.0", "mission-write": "1.0.1-preview"}.items():
        root = tmp_path / "contracts" / module
        root.mkdir(parents=True)
        (root / "openapi.yaml").write_text(f"openapi: 3.1.0\ninfo:\n  version: {version}\n")
    done = _check_contracts(tmp_path)
    assert done.returncode == 1
    assert "unusable contract: mission-write" in done.stderr
    assert "SNAPSHOT_RELEASE_REFUSED" not in done.stderr


@needs_tools
def test_the_write_service_ships_three_natives_and_a_jar() -> None:
    # core pins the write service by the asset prefix command-cli (core src/kernel/service_pin.py)
    listed = subprocess.run(
        [str(SCRIPT), "--list-assets", "0.2.0"], capture_output=True, text=True, check=True
    ).stdout.split()
    assert sorted(n for n in listed if n.startswith("command-cli-")) == sorted(
        [
            "command-cli-0.2.0-linux-x64",
            "command-cli-0.2.0-linux-arm64",
            "command-cli-0.2.0-windows-x64.exe",
            "command-cli-0.2.0.jar",
        ]
    )


def test_command_cli_native_legs_never_fail_fast() -> None:
    assert _load(SERVICE)["jobs"]["native-command-cli"]["strategy"]["fail-fast"] is False


def test_command_cli_native_legs_test_smoke_and_upload_for_the_release() -> None:
    steps = _load(SERVICE)["jobs"]["native-command-cli"]["steps"]
    runs = "\n".join(s.get("run", "") for s in steps)
    assert ":command-cli:nativeCompile :command-cli:nativeTest" in runs
    assert ":command-cli:nativeSmoke" in runs
    assert "-PnativeBinary=" in runs
    assert "-PreleaseVersion=$SERVICE_VERSION" in runs
    floors = [s for s in steps if "native-tag-floor" in s.get("run", "")]
    assert len(floors) == 1
    assert "--junit-dir service/command-cli/build/test-results/test-native" in floors[0]["run"]
    assert "continue-on-error" not in floors[0]
    assert 'name="command-cli-${SERVICE_VERSION}-${{ matrix.target }}${{ matrix.exe }}"' in runs
    uploads = [
        s["with"]["name"] for s in steps if s.get("uses", "").startswith("actions/upload-artifact@")
    ]
    binary = "native-command-cli-${{ matrix.target }}"
    assert binary in uploads
    # service-release.yml collects the natives with the native-* pattern
    assemble = _load(RELEASE)["jobs"]["assemble"]["steps"]
    patterns = [s["with"]["pattern"] for s in assemble if "pattern" in s.get("with", {})]
    assert any(fnmatch.fnmatch(binary, pattern) for pattern in patterns)


def test_gradle_job_builds_both_jvm_fallback_jars() -> None:
    steps = _load(SERVICE)["jobs"]["gradle"]["steps"]
    runs = "\n".join(s.get("run", "") for s in steps)
    assert ':command-cli:bootJar "-PreleaseVersion=$ver"' in runs
    assert '"$RUNNER_TEMP/service-jar/command-cli-${ver}.jar"' in runs
    assert '"$RUNNER_TEMP/service-jar/mission-status-api-${ver}.jar"' in runs


@pytest.mark.skipif(shutil.which("actionlint") is None, reason="actionlint is not installed")
def test_actionlint_accepts_both_workflows() -> None:
    subprocess.run(["actionlint", str(SERVICE), str(RELEASE)], check=True)


# --- #314 and #151: the release checks in the gate, the contract checks on contract pull requests --------------------


def _gate_step(name: str) -> dict:
    return next(s for s in _load(RELEASE)["jobs"]["gate"]["steps"] if s.get("name") == name)


RELEASE_CHECKS = "Check the release notes and the contract versions"


def test_the_gate_runs_both_release_checks_before_anything_is_built() -> None:
    # #314: on the tag's version, before the build job (which needs the gate) and before the snapshot refusal.
    names = [s.get("name") for s in _load(RELEASE)["jobs"]["gate"]["steps"]]
    assert names.index(RELEASE_CHECKS) < names.index("Require released contract versions")
    run = _gate_step(RELEASE_CHECKS)["run"]
    assert 'scripts/changelog.py release-check --version "$VER"' in run
    assert (
        "contracts/tools/release_check.py --root contracts" in run
        and '--release-version "$VER"' in run
    )


@needs_tools
@pytest.mark.parametrize(
    ("event", "refusing", "status", "says"),
    [
        ("push", "", 0, "ready for 13.0.0-rc.1"),
        (
            "push",
            "changelog.py",
            1,
            "::error::v13.0.0-rc.1 is not ready to release: scripts/changelog.py release-check",
        ),
        ("push", "release_check.py", 1, "refused it"),
        (
            "workflow_dispatch",
            "changelog.py",
            0,
            "::warning::rehearsal: scripts/changelog.py release-check would refuse",
        ),
        (
            "workflow_dispatch",
            "release_check.py",
            0,
            "::warning::rehearsal: contracts/tools/release_check.py would refuse",
        ),
    ],
)
def test_a_tag_push_fails_on_a_refused_release_check_and_a_rehearsal_warns(
    tmp_path: Path, event: str, refusing: str, status: int, says: str
) -> None:
    # The step's own script, with a uv stand-in that refuses for the named check only.
    bin_dir = tmp_path / "bin"
    bin_dir.mkdir()
    uv = bin_dir / "uv"
    uv.write_text(
        "#!/usr/bin/env bash\n"
        f'if [ -n "{refusing}" ] && [[ " $* " == *"{refusing}"* ]]; then echo refused; exit 1; fi\n'
        "exit 0\n"
    )
    uv.chmod(0o755)
    script = tmp_path / "step.sh"
    script.write_text(_gate_step(RELEASE_CHECKS)["run"])
    env = {
        **os.environ,
        "PATH": f"{bin_dir}{os.pathsep}{os.environ['PATH']}",
        "EVENT": event,
        "VER": "13.0.0-rc.1",
        "RUNNER_TEMP": str(tmp_path),
    }
    done = subprocess.run(["bash", "-e", str(script)], env=env, capture_output=True, text=True)
    assert done.returncode == status, done.stdout + done.stderr
    assert says in done.stdout, done.stdout


def test_contract_pull_requests_run_the_advisory_contract_checks() -> None:
    # #151, the runner part: on a pull request that touches contracts/, with full history (the baseline is a v* tag),
    # oasdiff installed from pins.json, then breaking_check.py and release_check.py. Not needed by service-gate.
    jobs = _load(SERVICE)["jobs"]
    job = jobs["contract-compatibility"]
    assert job["needs"] == "detect"
    assert (
        job["if"]
        == "github.event_name == 'pull_request' && needs.detect.outputs.contracts == 'true'"
    )
    assert job["steps"][0]["with"]["fetch-depth"] == 0
    runs = "\n".join(step.get("run", "") for step in job["steps"])
    assert "install_tools.py --pins contracts/tools/pins.json" in runs and "--only oasdiff" in runs
    assert "contracts/tools/breaking_check.py --root contracts" in runs
    assert "contracts/tools/release_check.py --root contracts" in runs
    assert "contract-compatibility" not in jobs["service-gate"]["needs"]
    assert jobs["detect"]["outputs"]["contracts"] == "${{ steps.changes.outputs.contracts }}"


def test_the_write_jobs_interpolate_nothing_into_their_scripts() -> None:
    # #472: the two jobs that hold a write token pass every value through env:, never `${{ }}` inside run:, so no
    # value can change the script it runs in.
    jobs = _load(RELEASE)["jobs"]
    for name in ("publish", "packages"):
        for step in jobs[name]["steps"]:
            assert "${{" not in step.get("run", ""), (name, step.get("name"))


def test_packages_publish_the_release_this_run_assembled() -> None:
    # #472: the packages are made of the release's files, and the release's SHA256SUMS must be the one this run
    # built and attested (the service-release artifact), so a release changed since cannot be republished.
    steps = _load(RELEASE)["jobs"]["packages"]["steps"]
    assert any(step.get("with", {}).get("name") == "service-release" for step in steps)
    download = next(step for step in steps if step.get("name") == "Download the release")
    assert 'cmp dist/SHA256SUMS "$ASSEMBLED/SHA256SUMS"' in download["run"]


def test_assemble_publishes_the_images_to_a_throwaway_registry() -> None:
    # #476: the v13.0.0 run failed building the images' index, a step a build-only check never reached. assemble,
    # which every rehearsal runs, pushes the images to a registry on the runner and builds their index there; it
    # holds no token that could reach ghcr.io.
    job = _load(RELEASE)["jobs"]["assemble"]
    assert "permissions" not in job or "packages" not in job["permissions"]
    registry = job["services"]["registry"]
    assert re.fullmatch(r"registry:2@sha256:[0-9a-f]{64}", registry["image"])
    port = registry["ports"][0].split(":")[0]
    runs = [step.get("run", "") for step in job["steps"]]
    assert any(
        "scripts/release/publish-images.sh" in run
        and f'"localhost:{port}/' in run
        and "--push" in run
        for run in runs
    )
