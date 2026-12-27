"""breaking_check on the one v* release line: its baseline is the latest final v13+ tag, and it prints every finding (#151, #403).

The baseline of every module is the module at the latest final ``vX.Y.Z`` tag of the release line (major 13 or higher) reachable
from the commit checked, never a release candidate (Q-27); the ``v1`` to ``v12`` tags of the retired Python package never are. Before the first such tag the check
reports the initial line. Every finding is printed, none capped (#403). The repository and its tags are real; only oasdiff is
replaced, by a runner that answers its ``breaking`` command with a fixed list of changes.
"""

from __future__ import annotations

import importlib
import json
import shutil
import subprocess
import sys
from collections.abc import Sequence
from pathlib import Path
from types import ModuleType

import pytest

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "contracts" / "tools"
FAKE_OASDIFF = "/nonexistent/oasdiff"


def _breaking_check() -> ModuleType:
    sys.path.insert(0, str(TOOLS))
    try:
        return importlib.import_module("breaking_check")
    finally:
        sys.path.remove(str(TOOLS))


def _git(repo: Path, *args: str) -> None:
    subprocess.run(
        ["git", "-c", "user.name=t", "-c", "user.email=t@example.invalid", *args],
        cwd=repo,
        check=True,
        capture_output=True,
    )


def _set_version(module: Path, version: str, description: str = "") -> None:
    root = module / "openapi.yaml"
    text = root.read_text(encoding="utf-8")
    old = next(line for line in text.splitlines() if line.startswith("  version: "))
    text = text.replace(old, f"  version: {version}", 1)
    if description:
        text = text.replace("info:\n", f"info:\n  x-test-note: {description}\n", 1)
    root.write_text(text, encoding="utf-8")
    changelog = module / "CHANGELOG.md"
    lines = changelog.read_text(encoding="utf-8").splitlines(keepends=True)
    heading = next(i for i, line in enumerate(lines) if line.startswith("## "))
    lines[heading] = f"## {version}\n"
    changelog.write_text("".join(lines), encoding="utf-8")


def _repo(
    tmp_path: Path, tags: Sequence[tuple[str, str]], modules: Sequence[str] = ("mission-write",)
) -> Path:
    """A git repository holding ``modules`` under contracts/, one commit and tag per ``(version, tag)``."""
    repo = tmp_path / "repo"
    contracts = repo / "contracts"
    for part in (*modules, "_shared"):
        shutil.copytree(ROOT / "contracts" / part, contracts / part)
    _git(repo, "init", "-q", "-b", "main")
    for version, tag in tags:
        for module in modules:
            _set_version(contracts / module, version)
        _git(repo, "add", "-A")
        _git(repo, "commit", "-q", "-m", version)
        _git(repo, "tag", tag)
    return repo


def _run(repo: Path, changes: int, module: str = "mission-write") -> tuple[int, list[str]]:
    entries = [
        {
            "id": "response-property-removed",
            "level": 3,
            "operation": "GET",
            "path": f"/p{i}",
            "text": f"change {i}",
        }
        for i in range(changes)
    ]
    real = _breaking_check().subprocess_runner

    def runner(command: Sequence[str], cwd: Path | None = None) -> tuple[int, str, str]:
        if command[0] == FAKE_OASDIFF:
            return 0, json.dumps(entries), ""
        return real(command, cwd)

    printed: list[str] = []
    status = _breaking_check().run(
        ["--root", str(repo / "contracts"), "--module", module],
        runner=runner,
        which=lambda name: shutil.which(name) if name == "git" else FAKE_OASDIFF,
        out=printed.append,
    )
    return status, printed


def test_the_baseline_is_the_latest_release_line_tag_and_every_finding_is_printed(
    tmp_path: Path,
) -> None:
    repo = _repo(
        tmp_path,
        [
            ("1.0.0", "v12.0.0"),
            ("13.0.0-rc.1", "v13.0.0-rc.1"),
            ("13.0.0", "v13.0.0"),
            ("13.0.1-rc.1", "v13.0.1-rc.1"),
        ],
    )
    # a change on the same major: oasdiff's 25 breaking changes are each a finding, none capped (#403)
    _set_version(repo / "contracts" / "mission-write", "13.0.1", description="changed")
    status, printed = _run(repo, 25)
    findings = [line for line in printed if "BREAKING_WITHOUT_MAJOR" in line]
    assert status == 1, printed
    assert len(findings) == 25, printed
    assert all("(baseline v13.0.0 13.0.0, candidate 13.0.1)" in line for line in findings), findings
    assert printed[-1].startswith("counts: modules=1 baselines=1 breaking=25 "), printed


def test_before_the_first_release_line_tag_the_initial_line_is_reported(tmp_path: Path) -> None:
    # only the retired package's tag exists: it is never the baseline
    repo = _repo(tmp_path, [("1.0.0", "v12.0.0")])
    _set_version(repo / "contracts" / "mission-write", "13.0.0-SNAPSHOT")
    status, printed = _run(repo, 25)
    assert status == 0, printed
    assert any(
        "NO_BASELINE_INITIAL_VERSION: mission-write: no release tag exists" in line
        for line in printed
    ), printed
    assert printed[-1].startswith("counts: modules=1 baselines=0 "), printed


def test_a_release_candidate_tag_is_never_the_baseline(tmp_path: Path) -> None:
    # Q-27, "Final tags only": between the candidates of 13.0.0 the contracts may change, so with only rc tags every module
    # reports its initial line, and a change on the SNAPSHOT is no finding
    repo = _repo(tmp_path, [("13.0.0-rc.1", "v13.0.0-rc.1"), ("13.0.0-rc.2", "v13.0.0-rc.2")])
    _set_version(repo / "contracts" / "mission-write", "13.0.0-SNAPSHOT", description="changed")
    status, printed = _run(repo, 25)
    assert status == 0, printed
    assert any("NO_BASELINE_INITIAL_VERSION: mission-write" in line for line in printed), printed
    assert printed[-1].startswith("counts: modules=1 baselines=0 breaking=0 "), printed


def test_a_baseline_module_reaches_its_sibling_modules_at_the_tag(tmp_path: Path) -> None:
    # mission-status takes schemas from mission-write: the baseline is the whole contracts root at the tag, so the
    # resolver finds them (with only the module and _shared/ it refused the baseline, BASELINE_UNBUILDABLE).
    modules = ("mission-status", "mission-write")
    repo = _repo(tmp_path, [("13.0.0", "v13.0.0")], modules)
    for module in modules:
        _set_version(repo / "contracts" / module, "13.0.1", description="changed")
    status, printed = _run(repo, 0, module="mission-status")
    assert status == 0, printed
    assert printed[-1].startswith("counts: modules=1 baselines=1 breaking=0 "), printed


@pytest.mark.parametrize(
    ("tags", "exclude", "latest"),
    [
        # final tags only (Q-27): a release candidate is never the baseline
        (["v12.0.0", "v13.0.0-rc.1", "v13.0.0-rc.10", "v13.0.0-rc.2"], None, None),
        (["v13.0.0", "v13.0.0-rc.3", "v13.1.0-SNAPSHOT"], None, "v13.0.0"),
        (["v13.0.0", "v13.1.0-rc.1", "v13.0.1"], None, "v13.0.1"),
        (["v13.0.0", "v13.1.0"], "v13.1.0", "v13.0.0"),
        (
            [
                "v12.0.0",
                "v11.3.0",
                "v2e-contract",
                "service-v0.1.0-rc.5",
                "contract-mission-status-v1.0.0",
            ],
            None,
            None,
        ),
    ],
)
def test_latest_release_tag_reads_only_the_release_line(
    tags: list[str], exclude: str | None, latest: str | None
) -> None:
    assert _breaking_check().latest_release_tag(tags, exclude) == latest
