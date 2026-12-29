#!/usr/bin/env python3
"""Packs, names and verifies the published Python client of a service contract (#388).

Standard library only on Python 3.11 or later (tomllib); on 3.10, the declared floor, it reads TOML with tomli (#447).
Run it with ``python3 -I``.

  python-client-wheel.py pack <module> <generated-dir> <contract.yaml> <out-dir>
      Packs what ``./gradlew :contracts:pythonClient_<module>`` wrote (its pyproject.toml and the package directory)
      as a pure-Python wheel in <out-dir>, and prints the wheel's path. The generated version must be the PEP 440
      form of the contract's info.version. Refuses (exit 1, NUMBERED_MODEL_NAME) a client with a model class whose
      name ends in a digit: the generator numbers a name it gives twice (EventRow1), and such a name can move to
      another type when the contract changes, so a consumer would break silently (#388).
  python-client-wheel.py name <module> <contract.yaml>
      Prints the wheel's file name for that contract: what the release ships.
  python-client-wheel.py verify <module> <contract.yaml> <wheel>
      Checks a wheel's form against the contract's version: its PEP 427 file name, its METADATA (Name, Version,
      Requires-Python, Requires-Dist), its WHEEL file, that RECORD is self-consistent (the hash and size of every
      entry, no entry unlisted), and that no model class name ends in a digit. It does not show that the wheel was
      generated from that contract: its provenance rests on the release run's artifacts and attestation.
  python-client-wheel.py released <module> <contract.yaml>
      Refuses (exit 1, SNAPSHOT_RELEASE_REFUSED) a contract whose info.version ends in -SNAPSHOT: a service release
      ships only released contract versions (Operator decision of 2026-12-24, "Finalise contracts on release";
      1.0.Z-rc.N counts as released), so a snapshot's wheel is never published. Exit 2 when the version is not usable.

<module> is a contract module (mission-status, mission-write, service-launch); it names the distribution
(openkitty-events-<module>-client) and the import package (openkitty_events_<module with _>_client).
<contract.yaml> is the module's bundle as contracts/tools/bundle.py writes it, or its split root openapi.yaml;
both carry the same info.version.

No build backend is installed or run, so nothing unpinned enters a release. The same generated tree gives the same
bytes: entries are sorted, every entry has the zip epoch as its time, fixed modes and the Unix creator system,
compiled files are left out, and entries are stored, not deflated, so no zlib build changes them. A wheel's name does
not identify its bytes: they also depend on the generator pin, the template patch and model view in
contracts/build.gradle, the generator options, this packer, LICENSE and NOTICE, so a release whose contract did not move can
ship different bytes under the same name. Consumers pin the release tag and the wheel's sha256. Exit 0 on success, 1
when verify finds a fault or pack or released refuses, 2 when the input is not usable.
"""

from __future__ import annotations

import base64
import csv
import hashlib
import io
import pathlib
import re
import sys
import zipfile

try:
    import tomllib
except ModuleNotFoundError:  # Python 3.10, the declared floor (#447)
    import tomli as tomllib

EPOCH = (1980, 1, 1, 0, 0, 0)
TAG = "py3-none-any"
MODULE = re.compile(r"[a-z][a-z0-9]*(?:-[a-z0-9]+)*")
SEMVER = re.compile(r"(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-(.+))?")
PRE = re.compile(r"(rc|alpha|beta)\.(0|[1-9]\d*)")
PEP440_PRE = {"rc": "rc", "alpha": "a", "beta": "b"}
# The generator writes "urllib3 (>=2.8.0,<3.0.0)" (its floor patched in contracts/build.gradle, #356); PEP 508 allows it, but the plain form is what tools expect.
PARENTHESISED = re.compile(r"^([A-Za-z0-9][A-Za-z0-9._-]*)\s*\((.*)\)$")


class Unusable(Exception):
    """The input cannot be packed or checked (exit 2)."""


class Refused(Exception):
    """The input is usable but must not ship (exit 1)."""


# A model class of the generated client: models/<name>.py holds `class <Name>(BaseModel):`.
MODEL_CLASS = re.compile(r"^class ([A-Za-z_][A-Za-z0-9_]*)\(", re.M)


def numbered_models(models: dict[str, str]) -> list[str]:
    """The model class names ending in a digit, from {models/<file>.py: its text}, sorted."""
    return sorted(
        name for text in models.values() for name in MODEL_CLASS.findall(text) if name[-1].isdigit()
    )


def numbered_refusal(module: str, names: list[str]) -> str:
    return (
        f"NUMBERED_MODEL_NAME: {module}: the generated client names {', '.join(names)} with a number. The generator"
        " numbers a title it meets in two forms; contracts/build.gradle's model view fails on two different schemas"
        " under one title, so check its output and give one of them a distinct title in the contract."
    )


def fail(message: str, code: int = 2) -> None:
    print(f"python-client-wheel: {message}", file=sys.stderr)
    sys.exit(code)


def distribution(module: str) -> str:
    return f"openkitty-events-{module}-client"


def package(module: str) -> str:
    return f"openkitty_events_{module.replace('-', '_')}_client"


def pep440(version: str) -> str:
    """The PEP 440 form of a contract version; contracts/build.gradle holds the same rule."""
    match = SEMVER.fullmatch(version)
    if not match:
        raise Unusable(f"the contract version {version} is not a semantic version")
    release = ".".join(match.group(1, 2, 3))
    pre = match.group(4)
    if pre is None:
        return release
    if pre == "SNAPSHOT":
        return f"{release}.dev0"
    candidate = PRE.fullmatch(pre)
    if not candidate:
        raise Unusable(
            f"the contract version {version} has a pre-release ({pre}) with no PEP 440 form"
        )
    return f"{release}{PEP440_PRE[candidate.group(1)]}{candidate.group(2)}"


def info_version(contract: pathlib.Path) -> str:
    """The first ``  version:`` line under the top-level ``info:``, as bundle.py and the split roots write it."""
    if not contract.is_file():
        raise Unusable(f"no contract at {contract}")
    in_info = False
    for line in contract.read_text(encoding="utf-8").splitlines():
        if line[:1].strip():
            in_info = line == "info:"
        elif in_info:
            match = re.fullmatch(r"  version:\s*['\"]?([^'\"\s]+)['\"]?\s*", line)
            if match:
                return match.group(1)
    raise Unusable(f"{contract} has no info.version")


def wheel_name(module: str, contract: pathlib.Path) -> str:
    """The PEP 427 file name: the distribution with - as _, the version, the tag."""
    return f"{package_stem(module)}-{pep440(info_version(contract))}-{TAG}.whl"


def package_stem(module: str) -> str:
    return distribution(module).replace("-", "_")


def record_hash(data: bytes) -> str:
    digest = base64.urlsafe_b64encode(hashlib.sha256(data).digest()).rstrip(b"=").decode("ascii")
    return f"sha256={digest}"


def requirement(text: str) -> str:
    match = PARENTHESISED.fullmatch(text.strip())
    return f"{match.group(1)}{match.group(2).replace(' ', '')}" if match else text.strip()


def pack(
    module: str, generated: pathlib.Path, contract: pathlib.Path, out: pathlib.Path
) -> pathlib.Path:
    name = package(module)
    source = generated / name
    if not (source / "__init__.py").is_file():
        raise Unusable(f"{source} holds no __init__.py")
    if not out.is_dir():
        raise Unusable(f"{out} is not a directory")
    version = pep440(info_version(contract))
    pyproject = generated / "pyproject.toml"
    try:
        project = tomllib.loads(pyproject.read_text(encoding="utf-8")).get("project", {})
    except (OSError, UnicodeDecodeError, tomllib.TOMLDecodeError) as error:
        raise Unusable(f"cannot read the generated {pyproject}: {error}") from error
    if not isinstance(project, dict):
        raise Unusable(f"the generated {pyproject} has no [project] table")
    if project.get("version") != version:
        raise Unusable(
            f"the generated pyproject.toml has version {project.get('version')}, not {version}"
        )
    init = (source / "__init__.py").read_text(encoding="utf-8")
    declared = re.search(r'^__version__ = "([^"]+)"$', init, re.M)
    if not declared or declared.group(1) != version:
        raise Unusable(
            f"{name}.__version__ is {declared.group(1) if declared else 'missing'}, not {version}"
        )
    numbered = numbered_models(
        {
            path.name: path.read_text(encoding="utf-8")
            for path in sorted((source / "models").glob("*.py"))
        }
    )
    if numbered:
        raise Refused(numbered_refusal(module, numbered))
    licence = pathlib.Path(__file__).resolve().parents[2] / "LICENSE"
    if not licence.is_file():
        raise Unusable(f"no LICENSE at {licence}")
    notice = licence.with_name("NOTICE")
    if not notice.is_file():
        raise Unusable(f"no NOTICE at {notice}")

    dist_info = f"{package_stem(module)}-{version}.dist-info"
    metadata = [
        "Metadata-Version: 2.1",
        f"Name: {distribution(module)}",
        f"Version: {version}",
        f"Summary: The Python client of the Events {module} API, generated from its contract",
        "Home-page: https://github.com/open-kitty/spec-kitty-events",
        "Author: Open Kitty Community",
        "License: EUPL-1.2+",
        "Classifier: License :: OSI Approved :: European Union Public Licence 1.2 (EUPL 1.2)",
    ]
    if project.get("requires-python"):
        metadata.append(f"Requires-Python: {project['requires-python']}")
    dependencies = project.get("dependencies", [])
    if not isinstance(dependencies, list) or not all(isinstance(r, str) for r in dependencies):
        raise Unusable(
            f"the generated {pyproject} has a project.dependencies that is not a list of strings"
        )
    metadata += [f"Requires-Dist: {requirement(r)}" for r in dependencies]

    files = sorted(
        path
        for path in source.rglob("*")
        if path.is_file() and "__pycache__" not in path.parts and path.suffix != ".pyc"
    )
    entries = [(path.relative_to(generated).as_posix(), path.read_bytes()) for path in files]
    entries.append((f"{dist_info}/LICENSE", licence.read_bytes()))
    entries.append((f"{dist_info}/NOTICE", notice.read_bytes()))
    entries.append((f"{dist_info}/METADATA", ("\n".join(metadata) + "\n").encode("utf-8")))
    wheel_file = f"Wheel-Version: 1.0\nGenerator: python-client-wheel.py\nRoot-Is-Purelib: true\nTag: {TAG}\n"
    entries.append((f"{dist_info}/WHEEL", wheel_file.encode("utf-8")))
    record = io.StringIO()
    writer = csv.writer(record, lineterminator="\n")
    writer.writerows([entry, record_hash(data), len(data)] for entry, data in entries)
    writer.writerow([f"{dist_info}/RECORD", "", ""])
    entries.append((f"{dist_info}/RECORD", record.getvalue().encode("utf-8")))

    wheel = out / wheel_name(module, contract)
    with zipfile.ZipFile(wheel, "w", compression=zipfile.ZIP_STORED) as archive:
        for entry, data in entries:
            info = zipfile.ZipInfo(entry, date_time=EPOCH)
            info.external_attr = 0o100644 << 16
            # ZipInfo records the running OS as the creator (0 on Windows); fixed, so every OS writes one header.
            info.create_system = 3
            info.compress_type = zipfile.ZIP_STORED
            archive.writestr(info, data)
    return wheel


def verify(module: str, contract: pathlib.Path, wheel: pathlib.Path) -> list[str]:
    """The faults of ``wheel``'s form against the contract's version; empty when it has none.

    Checks the name, METADATA, WHEEL, RECORD's self-consistency and the model class names; it cannot show which
    contract the wheel was generated from."""
    expected = wheel_name(module, contract)
    if wheel.name != expected:
        return [f"{wheel.name} is not the expected file name {expected}"]
    version = pep440(info_version(contract))
    dist_info = f"{package_stem(module)}-{version}.dist-info"
    faults: list[str] = []
    try:
        archive = zipfile.ZipFile(wheel)
    except (OSError, zipfile.BadZipFile) as error:
        return [f"{wheel.name} is not a zip file: {error}"]
    with archive:
        names = archive.namelist()
        if len(names) != len(set(names)):
            faults.append("an entry occurs twice")
        contents = {name: archive.read(name) for name in names}
    for required in ("METADATA", "WHEEL", "RECORD"):
        if f"{dist_info}/{required}" not in contents:
            return faults + [f"no {dist_info}/{required}"]
    if f"{package(module)}/__init__.py" not in contents:
        faults.append(f"no {package(module)}/__init__.py")
    models_dir = f"{package(module)}/models/"
    numbered = numbered_models(
        {
            n: contents[n].decode("utf-8", "replace")
            for n in names
            if n.startswith(models_dir) and n.endswith(".py")
        }
    )
    if numbered:
        faults.append(numbered_refusal(module, numbered))
    stray = [n for n in names if n.split("/", 1)[0] not in {package(module), dist_info}]
    if stray:
        faults.append(f"entries outside the package and its .dist-info: {stray[:3]}")

    headers: dict[str, list[str]] = {}
    for line in contents[f"{dist_info}/METADATA"].decode("utf-8").splitlines():
        key, sep, value = line.partition(": ")
        if sep:
            headers.setdefault(key, []).append(value)
    if headers.get("Name") != [distribution(module)]:
        faults.append(f"METADATA Name is {headers.get('Name')}, not {distribution(module)}")
    if headers.get("Version") != [version]:
        faults.append(f"METADATA Version is {headers.get('Version')}, not {version}")
    if len(headers.get("Requires-Python", [])) != 1:
        faults.append("METADATA has no single Requires-Python")
    if not headers.get("Requires-Dist"):
        faults.append("METADATA has no Requires-Dist")
    wheel_headers = contents[f"{dist_info}/WHEEL"].decode("utf-8").splitlines()
    for line in ("Wheel-Version: 1.0", "Root-Is-Purelib: true", f"Tag: {TAG}"):
        if line not in wheel_headers:
            faults.append(f"WHEEL lacks '{line}'")

    record_name = f"{dist_info}/RECORD"
    listed: set[str] = set()
    for row in csv.reader(io.StringIO(contents[record_name].decode("utf-8"))):
        if len(row) != 3:
            faults.append(f"RECORD row {row} has not three fields")
            continue
        path, digest, size = row
        listed.add(path)
        if path == record_name:
            if digest or size:
                faults.append("RECORD lists a hash for itself")
            continue
        data = contents.get(path)
        if data is None:
            faults.append(f"RECORD lists {path}, which the wheel lacks")
        elif digest != record_hash(data) or size != str(len(data)):
            faults.append(f"RECORD's hash or size of {path} does not match the entry")
    unlisted = set(names) - listed
    if unlisted:
        faults.append(f"entries RECORD does not list: {sorted(unlisted)[:3]}")
    return faults


SNAPSHOT_SUFFIX = "-SNAPSHOT"


def snapshot_refusal(module: str, contract: pathlib.Path) -> str | None:
    """The SNAPSHOT_RELEASE_REFUSED message for a contract a service release must not ship, else None."""
    version = info_version(contract)
    if not version.endswith(SNAPSHOT_SUFFIX):
        pep440(version)  # a released version must have a PEP 440 form too
        return None
    return (
        f"SNAPSHOT_RELEASE_REFUSED: {module}: info.version {version} is unreleased. A service release ships only"
        f" released contract versions: give {contract} a release candidate version"
        f" ({version[: -len(SNAPSHOT_SUFFIX)]}-rc.N; final only on an Operator decision) and its CHANGELOG heading"
        " in the release pull request."
    )


def main(argv: list[str]) -> None:
    usage = (
        "usage: python-client-wheel.py pack <module> <generated-dir> <contract.yaml> <out-dir>"
        " | name <module> <contract.yaml> | verify <module> <contract.yaml> <wheel>"
        " | released <module> <contract.yaml>"
    )
    arity = {"pack": 5, "name": 3, "verify": 4, "released": 3}
    if not argv or arity.get(argv[0]) != len(argv):
        fail(usage)
    command, module = argv[0], argv[1]
    if not MODULE.fullmatch(module):
        fail(f"{module} is not a contract module name")
    try:
        if command == "pack":
            print(pack(module, pathlib.Path(argv[2]), pathlib.Path(argv[3]), pathlib.Path(argv[4])))
        elif command == "name":
            print(wheel_name(module, pathlib.Path(argv[2])))
        elif command == "released":
            refusal = snapshot_refusal(module, pathlib.Path(argv[2]))
            if refusal:
                print(f"python-client-wheel: {refusal}", file=sys.stderr)
                sys.exit(1)
        else:
            faults = verify(module, pathlib.Path(argv[2]), pathlib.Path(argv[3]))
            for fault in faults:
                print(f"python-client-wheel: {argv[3]}: {fault}", file=sys.stderr)
            if faults:
                sys.exit(1)
    except Refused as error:
        fail(str(error), 1)
    except Unusable as error:
        fail(str(error))


if __name__ == "__main__":
    main(sys.argv[1:])
