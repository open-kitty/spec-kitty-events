"""Full lockstep of the contract modules (#436, FR-052): every module carries exactly the release version.

contracts/versioning-and-compatibility.md states the rule; breaking_check.py and release_check.py enforce it with
VERSION_NOT_LOCKSTEP. A module on another version than the others, or than the release version a run names, fails both;
the modules on one version pass. The check covers every module under the root, whichever module a run names.
"""

from __future__ import annotations

import importlib
import shutil
import sys
from pathlib import Path
from types import ModuleType

import pytest
import yaml

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "contracts" / "tools"
RELEASE_FIXTURES = TOOLS / "fixtures" / "release_check" / "root"


def _tool(name: str) -> ModuleType:
    sys.path.insert(0, str(TOOLS))
    try:
        return importlib.import_module(name)
    finally:
        sys.path.remove(str(TOOLS))


def _set_version(module: Path, version: str) -> None:
    """Give ``module`` the ``info.version`` ``version`` and a CHANGELOG heading for it."""
    root = module / "openapi.yaml"
    text = root.read_text(encoding="utf-8")
    old = next(line for line in text.splitlines() if line.startswith("  version: "))
    root.write_text(text.replace(old, f"  version: {version}", 1), encoding="utf-8")
    changelog = module / "CHANGELOG.md"
    lines = changelog.read_text(encoding="utf-8").splitlines(keepends=True)
    heading = next(i for i, line in enumerate(lines) if line.startswith("## "))
    lines[heading] = f"## {version}\n"
    changelog.write_text("".join(lines), encoding="utf-8")


def _contracts(tmp_path: Path, versions: dict[str, str]) -> Path:
    """A contracts root holding the real modules named in ``versions``, each at its version, and ``_shared``."""
    contracts = tmp_path / "contracts"
    shutil.copytree(ROOT / "contracts" / "_shared", contracts / "_shared")
    for module, version in versions.items():
        shutil.copytree(ROOT / "contracts" / module, contracts / module)
        _set_version(contracts / module, version)
    return contracts


def _breaking_check(contracts: Path, tmp_path: Path, *extra: str) -> tuple[int, list[str]]:
    (tmp_path / "no-baseline").mkdir(exist_ok=True)
    printed: list[str] = []
    status = _tool("breaking_check").run(
        ["--root", str(contracts), "--baseline-root", str(tmp_path / "no-baseline"), *extra],
        # No baseline: oasdiff is never run, but the checker requires one on PATH.
        which=lambda name: f"/nonexistent/{name}",
        out=printed.append,
    )
    return status, printed


def _lockstep_refusals(printed: list[str]) -> list[str]:
    return [line for line in printed if "VERSION_NOT_LOCKSTEP" in line]


def test_the_modules_of_this_repository_are_in_lockstep() -> None:
    modules = sorted(path.parent for path in (ROOT / "contracts").glob("*/openapi.yaml"))
    versions = {
        module.name: yaml.safe_load((module / "openapi.yaml").read_text(encoding="utf-8"))["info"][
            "version"
        ]
        for module in modules
    }
    assert len(versions) >= 2, versions
    # one version for every module (lockstep); which one moves with each release pull request
    assert len(set(versions.values())) == 1, versions


def test_breaking_check_passes_modules_on_one_version(tmp_path: Path) -> None:
    contracts = _contracts(
        tmp_path, {"mission-status": "13.0.0-SNAPSHOT", "mission-write": "13.0.0-SNAPSHOT"}
    )
    status, printed = _breaking_check(contracts, tmp_path)
    assert status == 0, printed
    assert not _lockstep_refusals(printed), printed


def test_breaking_check_refuses_a_module_on_another_version(tmp_path: Path) -> None:
    contracts = _contracts(
        tmp_path, {"mission-status": "13.0.0-SNAPSHOT", "mission-write": "13.0.1-SNAPSHOT"}
    )
    # Naming one module does not narrow the rule: the other module is held to it too.
    status, printed = _breaking_check(contracts, tmp_path, "--module", "mission-status")
    assert status == 1, printed
    (refusal,) = _lockstep_refusals(printed)
    assert (
        "mission-status '13.0.0-SNAPSHOT'" in refusal
        and "mission-write '13.0.1-SNAPSHOT'" in refusal
    ), refusal


def test_breaking_check_refuses_modules_off_the_named_release_version(tmp_path: Path) -> None:
    contracts = _contracts(
        tmp_path, {"mission-status": "13.0.0-SNAPSHOT", "mission-write": "13.0.0-SNAPSHOT"}
    )
    status, printed = _breaking_check(contracts, tmp_path, "--release-version", "13.0.0-rc.1")
    assert status == 1, printed
    (refusal,) = _lockstep_refusals(printed)
    assert "release version 13.0.0-rc.1" in refusal, refusal


def _release_root(tmp_path: Path, modules: dict[str, str]) -> Path:
    """A root of the small release_check fixture modules: {name in the root: fixture module}."""
    root = tmp_path / "root"
    for name, fixture in modules.items():
        shutil.copytree(RELEASE_FIXTURES / fixture, root / name)
    return root


def _release_check(root: Path, tmp_path: Path, *extra: str) -> tuple[int, list[str]]:
    printed: list[str] = []
    out = tmp_path / "out"
    out.mkdir(exist_ok=True)
    status = _tool("release_check").run(
        ["--root", str(root), "--out", str(out), "--min-paths", "1", *extra], out=printed.append
    )
    return status, printed


@pytest.mark.parametrize("tag", [None, "contract-clean-v1.0.0"])
def test_release_check_refuses_a_module_on_another_version(tmp_path: Path, tag: str | None) -> None:
    root = _release_root(tmp_path, {"clean": "clean", "other": "mismatch"})  # 1.0.0 and 2.0.0
    status, printed = _release_check(root, tmp_path, *(["--tag", tag] if tag else []))
    assert status == 1, printed
    (refusal,) = _lockstep_refusals(printed)
    assert "other" in refusal, refusal


def test_release_check_passes_modules_on_the_release_version(tmp_path: Path) -> None:
    root = _release_root(tmp_path, {"clean": "clean", "twin": "clean"})
    status, printed = _release_check(root, tmp_path, "--tag", "contract-clean-v1.0.0")
    assert status == 0, printed
    assert not _lockstep_refusals(printed), printed
