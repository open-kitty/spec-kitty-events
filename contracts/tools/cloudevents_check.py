"""Registry check for the CloudEvents convention of the contracts (spec-kitty-events#436, FR-031, SC-005).

``cloudevents/registry.json`` under ``--root`` (the contracts directory) names one CloudEvents type per stored row form.
An entry's ``dataschema`` is a ``$ref`` to a stored-row component of ``mission-write/openapi.yaml`` (a component whose
``row`` member is a ``oneOf`` of variants: ``StoredWorkPackageRow``, ``StoredMissionRow``) and its ``row`` a ``$ref`` to
one variant of that ``oneOf``; the pair is one stored form. The check fails (exit 1) when:

* ``REF_UNRESOLVED``: a ``$ref`` of an entry (``dataschema`` or ``row``), or of a stored component (its ``row`` and the
  variants of its ``oneOf``), names a file that does not exist or a JSON pointer that the file does not hold.
* ``NOT_A_STORED_COMPONENT``: an entry's ``dataschema`` resolves, but not to a stored-row component of the module.
* ``NOT_A_VARIANT``: an entry's ``row`` resolves, but is not a variant of its ``dataschema``'s ``row``.
* ``STORED_FORM_WITHOUT_TYPE``: a stored form (a stored component and one of its variants) has no entry.
* ``STORED_FORM_WITH_TWO_TYPES``: a stored form has more than one entry.
* ``TYPE_DUPLICATE``: two entries carry one ``type``.
* ``TYPE_INVALID``: a ``type`` does not match the ``type`` pattern of ``cloudevents/envelope.schema.json`` or does not
  start with the registry's ``type_prefix``.
* ``ENTRY_INVALID``: an entry is not an object with a string ``type`` and ``{"$ref": <string>}`` ``dataschema`` and
  ``row``, or carries another member than ``type``, ``dataschema``, ``row`` and ``subject``.

It cannot do its job (exit 2) when the registry, the envelope schema or ``mission-write/openapi.yaml`` is missing or
unreadable (``FILE_MISSING``, ``FILE_UNREADABLE``) or no stored-row component is found (``ZERO_STORED_FORMS``). Output
``CONTRACT-CHECK cloudevents_check: <CODE>: <subject>: <detail>`` per finding and a last ``counts: types=N
stored_forms=N`` line; exit 0 pass, 1 violation, 2 cannot do its job.

Run as a bare script (``python contracts/tools/cloudevents_check.py [--root contracts]``); ``:contracts:check`` runs it
too. Standard library plus PyYAML; imports nothing from ``tests/`` or ``scripts/``.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import yaml

CHECK_NAME = "cloudevents_check"
REGISTRY = Path("cloudevents") / "registry.json"
ENVELOPE = Path("cloudevents") / "envelope.schema.json"
WRITE_MODULE = Path("mission-write") / "openapi.yaml"
ENTRY_MEMBERS = frozenset({"type", "dataschema", "row", "subject"})


@dataclass(frozen=True)
class Finding:
    code: str
    subject: str
    detail: str

    def render(self) -> str:
        return f"CONTRACT-CHECK {CHECK_NAME}: {self.code}: {self.subject}: {self.detail}"


@dataclass
class Report:
    findings: list[Finding] = field(default_factory=list)
    blocked: list[Finding] = field(default_factory=list)
    counts: dict[str, int] = field(default_factory=lambda: {"types": 0, "stored_forms": 0})

    @property
    def exit_code(self) -> int:
        if self.blocked:
            return 2
        return 1 if self.findings else 0


class Unresolved(Exception):
    """A ``$ref`` that names no file, or a pointer the file does not hold."""


class Documents:
    """Parsed documents by path, each read once."""

    def __init__(self) -> None:
        self._cache: dict[Path, Any] = {}

    def load(self, path: Path) -> Any:
        path = path.resolve()
        if path not in self._cache:
            if not path.is_file():
                raise Unresolved(f"no file {path}")
            text = path.read_text(encoding="utf-8")
            self._cache[path] = json.loads(text) if path.suffix == ".json" else yaml.safe_load(text)
        return self._cache[path]

    def resolve(self, base: Path, ref: str) -> tuple[Path, str, Any]:
        """``(file, pointer, node)`` of ``ref`` written in the file ``base``."""
        file_part, _, pointer = ref.partition("#")
        target = (base.parent / file_part).resolve() if file_part else base.resolve()
        node = self.load(target)
        if pointer:
            if not pointer.startswith("/"):
                raise Unresolved(f"{ref}: the fragment is not a JSON pointer")
            for token in pointer[1:].split("/"):
                token = token.replace("~1", "/").replace("~0", "~")
                if isinstance(node, dict) and token in node:
                    node = node[token]
                elif isinstance(node, list) and token.isdigit() and int(token) < len(node):
                    node = node[int(token)]
                else:
                    raise Unresolved(f"{ref}: {target.name} holds no {pointer}")
        return target, pointer, node

    def follow(self, base: Path, ref: str) -> tuple[Path, str, Any]:
        """Like :meth:`resolve`, then through a chain of bare ``$ref`` nodes (a component that only refers on)."""
        target, pointer, node = self.resolve(base, ref)
        seen = {(target, pointer)}
        while isinstance(node, dict) and set(node) == {"$ref"} and isinstance(node["$ref"], str):
            target, pointer, node = self.resolve(target, node["$ref"])
            if (target, pointer) in seen:
                raise Unresolved(f"{ref}: a $ref cycle")
            seen.add((target, pointer))
        return target, pointer, node


def stored_forms(root: Path, documents: Documents, report: Report) -> dict[tuple[Path, str], set[Path]]:
    """The stored-row components of the write module: ``(file, "") -> {variant file, ...}``, keyed by the component's own file."""
    module = root / WRITE_MODULE
    components = ((documents.load(module) or {}).get("components") or {}).get("schemas") or {}
    forms: dict[tuple[Path, str], set[Path]] = {}
    for name, component in sorted(components.items()):
        if not (isinstance(component, dict) and isinstance(component.get("$ref"), str)):
            continue
        subject = f"{WRITE_MODULE.as_posix()}#/components/schemas/{name}"
        try:
            file, pointer, node = documents.follow(module, component["$ref"])
        except Unresolved as error:
            report.findings.append(Finding("REF_UNRESOLVED", subject, str(error)))
            continue
        row = ((node or {}).get("properties") or {}).get("row") if isinstance(node, dict) else None
        if not (isinstance(row, dict) and isinstance(row.get("$ref"), str)):
            continue
        try:
            row_file, _, row_node = documents.follow(file, row["$ref"])
        except Unresolved as error:
            report.findings.append(Finding("REF_UNRESOLVED", f"{subject}.row", str(error)))
            continue
        variants: set[Path] = set()
        for index, variant in enumerate((row_node or {}).get("oneOf") or [] if isinstance(row_node, dict) else []):
            if not (isinstance(variant, dict) and isinstance(variant.get("$ref"), str)):
                continue
            try:
                variant_file, variant_pointer, _ = documents.follow(row_file, variant["$ref"])
            except Unresolved as error:
                report.findings.append(Finding("REF_UNRESOLVED", f"{subject}.row.oneOf[{index}]", str(error)))
                continue
            variants.add(variant_file if not variant_pointer else Path(f"{variant_file}#{variant_pointer}"))
        if variants:
            forms[(file, pointer)] = variants
    return forms


def type_pattern(root: Path, documents: Documents) -> re.Pattern[str] | None:
    pattern = (((documents.load(root / ENVELOPE) or {}).get("properties") or {}).get("type") or {}).get("pattern")
    return re.compile(pattern) if isinstance(pattern, str) else None


def is_ref(value: Any) -> bool:
    return isinstance(value, dict) and set(value) == {"$ref"} and isinstance(value["$ref"], str)


def check(root: str | Path) -> Report:
    root = Path(root)
    report = Report()
    documents = Documents()
    for required in (REGISTRY, ENVELOPE, WRITE_MODULE):
        path = root / required
        if not path.is_file():
            report.blocked.append(Finding("FILE_MISSING", required.as_posix(), f"no {path}"))
            continue
        try:
            documents.load(path)
        except (OSError, ValueError, yaml.YAMLError) as error:
            report.blocked.append(Finding("FILE_UNREADABLE", required.as_posix(), str(error).splitlines()[0]))
    if report.blocked:
        return report
    registry_path = root / REGISTRY
    registry = documents.load(registry_path)
    forms = stored_forms(root, documents, report)
    report.counts["stored_forms"] = sum(len(variants) for variants in forms.values())
    if not forms:
        report.blocked.append(Finding("ZERO_STORED_FORMS", WRITE_MODULE.as_posix(), "no component with a row member that is a oneOf of variants"))
        return report
    pattern = type_pattern(root, documents)
    prefix = registry.get("type_prefix") if isinstance(registry, dict) else None
    entries = registry.get("types") if isinstance(registry, dict) else None
    if not isinstance(entries, list):
        report.blocked.append(Finding("FILE_UNREADABLE", REGISTRY.as_posix(), "the registry has no types list"))
        return report
    report.counts["types"] = len(entries)
    seen_types: dict[str, int] = {}
    claimed: dict[tuple[tuple[Path, str], Path], list[str]] = {}
    for index, entry in enumerate(entries):
        subject = f"{REGISTRY.as_posix()}#/types/{index}"
        if not (isinstance(entry, dict) and isinstance(entry.get("type"), str) and is_ref(entry.get("dataschema")) and is_ref(entry.get("row"))):
            report.findings.append(Finding("ENTRY_INVALID", subject, "an entry is {type, dataschema: {$ref}, row: {$ref}[, subject]}"))
            continue
        extra = sorted(set(entry) - ENTRY_MEMBERS)
        if extra:
            report.findings.append(Finding("ENTRY_INVALID", subject, f"undeclared members {extra}"))
        name = entry["type"]
        subject = f"{subject} ({name})"
        if name in seen_types:
            report.findings.append(Finding("TYPE_DUPLICATE", subject, f"also #/types/{seen_types[name]}"))
        seen_types.setdefault(name, index)
        if (pattern is not None and not pattern.search(name)) or (isinstance(prefix, str) and not name.startswith(prefix + ".")):
            report.findings.append(Finding("TYPE_INVALID", subject, f"does not match the envelope's type pattern and the prefix {prefix!r}"))
        try:
            stored_file, stored_pointer, _ = documents.follow(registry_path, entry["dataschema"]["$ref"])
        except Unresolved as error:
            report.findings.append(Finding("REF_UNRESOLVED", f"{subject}.dataschema", str(error)))
            continue
        try:
            row_file, row_pointer, _ = documents.follow(registry_path, entry["row"]["$ref"])
        except Unresolved as error:
            report.findings.append(Finding("REF_UNRESOLVED", f"{subject}.row", str(error)))
            continue
        key = (stored_file, stored_pointer)
        if key not in forms:
            report.findings.append(Finding("NOT_A_STORED_COMPONENT", f"{subject}.dataschema", f"{entry['dataschema']['$ref']} is no stored-row component of {WRITE_MODULE.as_posix()}"))
            continue
        variant = row_file if not row_pointer else Path(f"{row_file}#{row_pointer}")
        if variant not in forms[key]:
            report.findings.append(Finding("NOT_A_VARIANT", f"{subject}.row", f"{entry['row']['$ref']} is no variant of {entry['dataschema']['$ref']}'s row"))
            continue
        claimed.setdefault((key, variant), []).append(name)
    for key, variants in sorted(forms.items(), key=lambda item: str(item[0])):
        for variant in sorted(variants, key=str):
            names = claimed.get((key, variant), [])
            form = f"{key[0].name} row {variant.name}"
            if not names:
                report.findings.append(Finding("STORED_FORM_WITHOUT_TYPE", form, "no registry entry names this stored form"))
            elif len(names) > 1:
                report.findings.append(Finding("STORED_FORM_WITH_TWO_TYPES", form, f"named by {sorted(names)}"))
    return report


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Check the CloudEvents registry against the stored-row components of the contracts.")
    parser.add_argument("--root", default="contracts", help="the contracts directory (default: contracts)")
    arguments = parser.parse_args(argv)
    report = check(arguments.root)
    for finding in (*report.blocked, *report.findings):
        print(finding.render())
    print("counts: " + " ".join(f"{key}={value}" for key, value in report.counts.items()))
    return report.exit_code


if __name__ == "__main__":
    sys.exit(main())
