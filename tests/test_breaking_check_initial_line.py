"""breaking_check's initial line: the contract versions it accepts while no release tag exists (#388).

Before the first release on the lockstep line a module stays on 13.0.Z, its release candidates 13.0.Z-rc.N and its
snapshot 13.0.Z-SNAPSHOT (contracts/README.md, "Versioning rule"; full lockstep, #436). Pre-releases ship -rc.N contracts,
so the check must take a candidate, and must still refuse a version that only looks like one: the release tooling has no
PEP 440 form for it (scripts/release/python-client-wheel.py). The closed 1.0.Z line is refused.
"""

from __future__ import annotations

import importlib
import shutil
import sys
from pathlib import Path
from types import ModuleType

import pytest

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "contracts" / "tools"


def _breaking_check() -> ModuleType:
    sys.path.insert(0, str(TOOLS))
    try:
        return importlib.import_module("breaking_check")
    finally:
        sys.path.remove(str(TOOLS))


def _first_release(tmp_path: Path, version: str) -> tuple[int, list[str]]:
    """breaking_check on mission-write at ``version`` (its CHANGELOG heading too), with no baseline."""
    contracts = tmp_path / "contracts"
    for part in ("mission-write", "_shared"):
        shutil.copytree(ROOT / "contracts" / part, contracts / part)
    module = contracts / "mission-write"
    root = module / "openapi.yaml"
    text = root.read_text(encoding="utf-8")
    old = next(line for line in text.splitlines() if line.startswith("  version: "))
    root.write_text(text.replace(old, f"  version: {version}", 1), encoding="utf-8")
    changelog = module / "CHANGELOG.md"
    lines = changelog.read_text(encoding="utf-8").splitlines(keepends=True)
    heading = next(i for i, line in enumerate(lines) if line.startswith("## "))
    lines[heading] = f"## {version}\n"
    changelog.write_text("".join(lines), encoding="utf-8")
    (tmp_path / "no-baseline").mkdir()
    printed: list[str] = []
    status = _breaking_check().run(
        [
            "--root",
            str(contracts),
            "--module",
            "mission-write",
            "--baseline-root",
            str(tmp_path / "no-baseline"),
        ],
        # No baseline: oasdiff is never run, but the checker requires one on PATH.
        which=lambda name: f"/nonexistent/{name}",
        out=printed.append,
    )
    return status, printed


ACCEPTED = ["13.0.0", "13.0.2", "13.0.0-SNAPSHOT", "13.0.2-rc.1", "13.0.12-rc.10"]
REFUSED = [
    "13.0.2-rc.0",  # N is a positive integer
    "13.0.2-rc.01",  # without leading zeros
    "13.0.2-rc1",  # the dot is part of the form
    "13.0.2-RC.1",
    "13.0.2-rc.1-SNAPSHOT",  # no snapshot of a candidate: it has no PEP 440 form
    "13.0.2-rc.",
    "13.0.2-beta.1",
    "13.1.0-rc.1",  # not the initial line
    "13.0.02-rc.1",
    "1.0.2-SNAPSHOT",  # the per-module 1.0.Z line is closed
    "1.0.0",
]


@pytest.mark.parametrize(
    ("version", "accepted"), [(v, True) for v in ACCEPTED] + [(v, False) for v in REFUSED]
)
def test_the_initial_line_is_a_final_a_snapshot_or_a_release_candidate(
    version: str, accepted: bool
) -> None:
    assert _breaking_check().is_initial_line(version) is accepted


def test_a_first_release_on_a_release_candidate_passes(tmp_path: Path) -> None:
    status, printed = _first_release(tmp_path, "13.0.0-rc.1")
    assert status == 0, printed
    assert any(
        "NO_BASELINE_INITIAL_VERSION: mission-write: no release tag exists and info.version 13.0.0-rc.1 "
        in line
        for line in printed
    ), printed


def test_a_first_release_on_a_malformed_release_candidate_is_refused(tmp_path: Path) -> None:
    status, printed = _first_release(tmp_path, "13.0.0-rc.01")
    assert status == 1, printed
    assert any(
        "NO_BASELINE_NOT_INITIAL: mission-write: no release tag exists, but info.version is '13.0.0-rc.01'"
        in line
        for line in printed
    ), printed
