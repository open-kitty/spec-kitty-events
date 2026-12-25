"""The published Python client wheel (#388): its version rule and the wheel a consumer's index serves.

scripts/release/python-client-wheel.py packs each contract module's generated client. Core serves the wheels from the
service-v* release through its PEP 503 index, so the file name (PEP 427), METADATA and RECORD must be standard, and
the version must be the PEP 440 form of the contract's info.version. service.yml checks the real wheels against the
services; this checks the packer on a minimal generated tree.
"""

from __future__ import annotations

import importlib.util
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
TOOL = ROOT / "scripts" / "release" / "python-client-wheel.py"
needs_tomllib = pytest.mark.skipif(sys.version_info < (3, 11), reason="the packer needs tomllib")


def _tool():  # type: ignore[no-untyped-def]
    spec = importlib.util.spec_from_file_location("python_client_wheel", TOOL)
    assert spec and spec.loader
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@needs_tomllib
@pytest.mark.parametrize(
    ("contract", "wheel"),
    [
        ("1.0.2", "1.0.2"),
        ("1.0.2-SNAPSHOT", "1.0.2.dev0"),
        ("1.0.2-rc.3", "1.0.2rc3"),
        ("2.0.0-alpha.1", "2.0.0a1"),
        ("2.0.0-beta.10", "2.0.0b10"),
    ],
)
def test_the_wheel_version_is_the_pep440_form_of_the_contract_version(
    contract: str, wheel: str
) -> None:
    assert _tool().pep440(contract) == wheel


@needs_tomllib
@pytest.mark.parametrize("contract", ["1.0", "1.0.2-preview", "1.0.2-rc1", "01.0.0"])
def test_a_contract_version_with_no_pep440_form_is_refused(contract: str) -> None:
    tool = _tool()
    with pytest.raises(tool.Unusable):
        tool.pep440(contract)


@needs_tomllib
@pytest.mark.parametrize(
    ("version", "refused"),
    [("1.0.1-SNAPSHOT", True), ("1.0.1-rc.1", False), ("1.0.1", False)],
)
def test_only_a_released_contract_version_is_releasable(
    tmp_path: Path, version: str, refused: bool
) -> None:
    contract = _contract(tmp_path / "openapi.yaml", version)
    done = _run("released", "mission-write", str(contract))
    assert (done.returncode == 1) == refused, done.stderr
    assert ("SNAPSHOT_RELEASE_REFUSED: mission-write" in done.stderr) == refused


def _contract(path: Path, version: str) -> Path:
    path.write_text(f"openapi: 3.1.0\ninfo:\n  title: t\n  version: {version}\npaths: {{}}\n")
    return path


def _generated(base: Path, version: str) -> Path:
    package = base / "openkitty_events_mission_write_client"
    package.mkdir(parents=True)
    (package / "__init__.py").write_text(f'__version__ = "{version}"\n')
    (package / "models").mkdir()
    (package / "models" / "unit.py").write_text("UNIT = 1\n")
    (package / "__pycache__").mkdir()
    (package / "__pycache__" / "unit.cpython-312.pyc").write_bytes(b"\0")
    (base / "pyproject.toml").write_text(
        f'[project]\nversion = "{version}"\nrequires-python = ">=3.10"\n'
        'dependencies = ["urllib3 (>=2.7.0,<3.0.0)", "pydantic (>=2.11)"]\n'
    )
    return base


def _run(*args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, "-I", str(TOOL), *args], capture_output=True, text=True, check=False
    )


def _copy_with_other_stat(source: Path, target: Path) -> Path:
    """A copy of a generated tree whose files have other mtimes (2011) and other permission bits."""
    shutil.copytree(source, target)
    for path in sorted(target.rglob("*")):
        if path.is_file():
            path.chmod(0o600 if path.suffix == ".py" else 0o755)
        os.utime(path, (1_300_000_000, 1_300_000_000))
    return target


@needs_tomllib
def test_a_packed_wheel_is_standard_and_reproducible(tmp_path: Path) -> None:
    contract = _contract(tmp_path / "openapi.yaml", "1.0.1-SNAPSHOT")
    generated = _generated(tmp_path / "gen", "1.0.1.dev0")
    # The second pack reads a copy whose mtimes and modes differ: neither may reach the wheel.
    trees = [generated, _copy_with_other_stat(generated, tmp_path / "gen-copy")]
    wheels = []
    for out, tree in zip(("a", "b"), trees):
        (tmp_path / out).mkdir()
        done = _run("pack", "mission-write", str(tree), str(contract), str(tmp_path / out))
        assert done.returncode == 0, done.stderr
        wheels.append(Path(done.stdout.strip()))
    assert wheels[0].name == "openkitty_events_mission_write_client-1.0.1.dev0-py3-none-any.whl"
    assert wheels[0].read_bytes() == wheels[1].read_bytes()
    with zipfile.ZipFile(wheels[0]) as archive:
        names = archive.namelist()
        # No time of any clock or file and no file mode is recorded: equal packs made at different times agree too.
        assert {(i.date_time, i.external_attr >> 16) for i in archive.infolist()} == {
            ((1980, 1, 1, 0, 0, 0), 0o100644)
        }
        metadata = archive.read(
            "openkitty_events_mission_write_client-1.0.1.dev0.dist-info/METADATA"
        ).decode()
    assert not [n for n in names if "__pycache__" in n]
    assert "Name: openkitty-events-mission-write-client\n" in metadata
    assert "Version: 1.0.1.dev0\n" in metadata
    assert "Requires-Python: >=3.10\n" in metadata
    assert "Requires-Dist: urllib3>=2.7.0,<3.0.0\n" in metadata
    verified = _run("verify", "mission-write", str(contract), str(wheels[0]))
    assert verified.returncode == 0, verified.stderr


def _packed(tmp_path: Path) -> tuple[Path, Path]:
    """A contract at 1.0.2 and the wheel packed from its minimal generated tree."""
    contract = _contract(tmp_path / "openapi.yaml", "1.0.2")
    generated = _generated(tmp_path / "gen", "1.0.2")
    (tmp_path / "out").mkdir()
    done = _run("pack", "mission-write", str(generated), str(contract), str(tmp_path / "out"))
    assert done.returncode == 0, done.stderr
    return contract, Path(done.stdout.strip())


DIST_INFO = "openkitty_events_mission_write_client-1.0.2.dist-info"


def _rewrite(wheel: Path, change) -> None:  # type: ignore[no-untyped-def]
    """Rewrites ``wheel`` with ``change`` applied to its {entry: bytes}, in place."""
    with zipfile.ZipFile(wheel) as archive:
        entries = {name: archive.read(name) for name in archive.namelist()}
    entries = change(entries)
    with zipfile.ZipFile(wheel, "w") as archive:
        for name, data in entries.items():
            archive.writestr(name, data)


def _relisted(entries: dict[str, bytes]) -> dict[str, bytes]:
    """The entries with a RECORD that lists every other entry with its real hash and size."""
    tool = _tool()
    record = f"{DIST_INFO}/RECORD"
    rows = [
        f"{name},{tool.record_hash(data)},{len(data)}\n"
        for name, data in entries.items()
        if name != record
    ]
    return {**entries, record: ("".join(rows) + f"{record},,\n").encode()}


@needs_tomllib
def test_verify_refuses_a_correctly_named_wheel_of_another_version(tmp_path: Path) -> None:
    contract, wheel = _packed(tmp_path)

    def other_version(entries: dict[str, bytes]) -> dict[str, bytes]:
        metadata = f"{DIST_INFO}/METADATA"
        text = entries[metadata].replace(b"Version: 1.0.2\n", b"Version: 1.0.1\n")
        return _relisted({**entries, metadata: text})

    _rewrite(wheel, other_version)
    done = _run("verify", "mission-write", str(contract), str(wheel))
    assert done.returncode == 1
    assert "METADATA Version is ['1.0.1'], not 1.0.2" in done.stderr
    assert "RECORD" not in done.stderr


@needs_tomllib
def test_verify_refuses_an_entry_record_does_not_list(tmp_path: Path) -> None:
    contract, wheel = _packed(tmp_path)
    smuggled = "openkitty_events_mission_write_client/extra.py"
    _rewrite(wheel, lambda entries: {**entries, smuggled: b"X = 1\n"})
    done = _run("verify", "mission-write", str(contract), str(wheel))
    assert done.returncode == 1
    assert f"entries RECORD does not list: ['{smuggled}']" in done.stderr


@needs_tomllib
@pytest.mark.parametrize("pyproject", [None, "[project\nversion = 1"])
def test_an_unreadable_generated_pyproject_is_unusable(
    tmp_path: Path, pyproject: str | None
) -> None:
    contract = _contract(tmp_path / "openapi.yaml", "1.0.2")
    generated = _generated(tmp_path / "gen", "1.0.2")
    if pyproject is None:
        (generated / "pyproject.toml").unlink()
    else:
        (generated / "pyproject.toml").write_text(pyproject)
    done = _run("pack", "mission-write", str(generated), str(contract), str(tmp_path))
    assert done.returncode == 2
    assert "cannot read the generated" in done.stderr
    assert "Traceback" not in done.stderr


@needs_tomllib
def test_a_generation_at_another_version_is_not_packed(tmp_path: Path) -> None:
    contract = _contract(tmp_path / "openapi.yaml", "1.0.2")
    generated = _generated(tmp_path / "gen", "1.0.1.dev0")
    done = _run("pack", "mission-write", str(generated), str(contract), str(tmp_path))
    assert done.returncode == 2
    assert "not 1.0.2" in done.stderr


@needs_tomllib
def test_a_client_with_a_numbered_model_name_is_not_packed(tmp_path: Path) -> None:
    # The generator numbers a title it meets in two forms (EventRow1); such a name can move to another type when the
    # contract changes, so Core asked that none ships (#388). A digit inside a name is not a number the generator added.
    contract = _contract(tmp_path / "openapi.yaml", "1.0.2")
    generated = _generated(tmp_path / "gen", "1.0.2")
    models = generated / "openkitty_events_mission_write_client" / "models"
    (models / "events12_refusal.py").write_text("class Events12Refusal(BaseModel):\n    pass\n")
    done = _run("pack", "mission-write", str(generated), str(contract), str(tmp_path))
    assert done.returncode == 0, done.stderr
    Path(done.stdout.strip()).unlink()
    (models / "event_row1.py").write_text("class EventRow1(BaseModel):\n    pass\n")
    done = _run("pack", "mission-write", str(generated), str(contract), str(tmp_path))
    assert done.returncode == 1
    assert (
        "NUMBERED_MODEL_NAME: mission-write: the generated client names EventRow1 " in done.stderr
    )
    assert not list(tmp_path.glob("*.whl"))
