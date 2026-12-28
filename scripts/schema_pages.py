#!/usr/bin/env python3
"""Generate the committed ``kind: Schematic`` pages for the JSON Schemas of the contracts
(spec-kitty-events#195; re-pointed at ``contracts/`` by #436, WP05).

Every ``*.schema.json`` under ``contracts/`` (``contracts/tools/`` excluded: its fixtures are
test inputs, not contract schemas) gets one page. Since the Python package retired (#436,
ADR-0011), the one such schema is the CloudEvents envelope of the contract
(``contracts/cloudevents/envelope.schema.json``); the OpenAPI modules publish as API reference
pages from their bundles, not here. The committed map ``scripts/schema_pages_map.json`` names,
per schema, its page, its hub, its title, its section type and the one line saying what it is;
it fails closed: a schema the map does not name, or a map entry naming no file, exits 1 naming
it.

A page's ``schematic_path`` is ``schemas/<page stem>.schema.json``: the staging script
(``site/scripts/stage-docs-inputs.mjs``) copies each mapped schema there, so a staged name, its
page's route and its built page directory share one stem.

Every hub carries a ``<!-- BEGIN GENERATED: schemas -->`` … ``<!-- END GENERATED: schemas -->``
block listing its pages; content outside the markers is authored and preserved. ``--write``
updates pages and blocks; ``--check`` regenerates without touching the tree and fails naming
the file for each of: missing page, orphan page (a page in a page directory of the map that no
schema maps to), content differs, hub link missing. ``updated:`` on a page stays stable while
its generated content is unchanged (content-hash compare; a changed page gets the run date).

Standard library only: the docs workflow runs this with a bare venv python.
``--root <dir>`` is the test seam; Makefile and CI run it without arguments.
"""

from __future__ import annotations

import argparse
import datetime as _dt
import json
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent

CONTRACTS_DIR = Path("contracts")
EXCLUDED_DIRS = frozenset({"tools", "build", "node_modules"})
MAP_FILE = Path("scripts/schema_pages_map.json")

BEGIN = "<!-- BEGIN GENERATED: schemas -->"
END = "<!-- END GENERATED: schemas -->"

SECTION_TYPES = frozenset({"API", "Architecture", "Integration"})


class SchemaPagesFailure(Exception):
    """A fail-closed problem (unmapped schema, route collision, drift)."""


def _fail(problems: list[str]) -> None:
    raise SchemaPagesFailure("\n".join(f"SCHEMA-PAGES DRIFT: {p}" for p in problems))


# ---------------------------------------------------------------------------
# Small pure helpers
# ---------------------------------------------------------------------------


def _frontmatter_of(text: str) -> list[str]:
    lines = text.splitlines()
    if not lines or lines[0].strip() != "---":
        return []
    for i in range(1, len(lines)):
        if lines[i].strip() == "---":
            return lines[1:i]
    return []


def _frontmatter_value(text: str, key: str) -> str | None:
    for line in _frontmatter_of(text):
        if line.startswith(f"{key}:"):
            return line[len(f"{key}:") :].strip().strip('"').strip("'")
    return None


def _yaml_dq(value: str) -> str:
    """A deterministic YAML double-quoted scalar (JSON escapes are valid YAML)."""
    return json.dumps(value, ensure_ascii=False)


_SENTENCE_END = re.compile(r"\.\s")


def _first_sentence(text: str) -> str:
    flat = " ".join(text.split())
    m = _SENTENCE_END.search(flat)
    return flat[: m.start() + 1] if m else flat


def _trim_180(text: str) -> str:
    """Cap at 180 chars, cutting at a word boundary (never an ellipsis)."""
    if len(text) <= 180:
        return text
    cut = text[:180]
    if " " in cut:
        cut = cut[: cut.rfind(" ")]
    return cut.rstrip(" ,;:")


def _route_of(page_rel: Path) -> str:
    """POSIX route of a docs-relative page path (mirrors the toolkit: README -> index)."""
    p = page_rel.as_posix().removeprefix("docs/")[: -len(".md")]
    if p.endswith("/README"):
        p = p[: -len("/README")]
    return "/" + p + "/"


# ---------------------------------------------------------------------------
# The page model
# ---------------------------------------------------------------------------


@dataclass
class Page:
    """One generated schematic page."""

    source_rel: str  # repo path of the schema, posix
    page_rel: str  # repo path of the generated page, posix
    title: str
    description: str
    section_type: str
    hub_rel: str
    what_line: str

    @property
    def route(self) -> str:
        return _route_of(Path(self.page_rel))

    @property
    def stem(self) -> str:
        return Path(self.page_rel).name[: -len(".md")]

    @property
    def staged_rel(self) -> str:
        return f"schemas/{self.stem}.schema.json"


@dataclass
class Hub:
    """A hub page carrying a BEGIN/END GENERATED block."""

    path_rel: str
    hub_title: str = ""
    members: list[Page] = field(default_factory=list)

    @property
    def route(self) -> str:
        return _route_of(Path(self.path_rel))


def _description_of(doc: object, fallback: str) -> str:
    raw = doc.get("description") if isinstance(doc, dict) else None
    if isinstance(raw, str) and raw.strip():
        return _trim_180(_first_sentence(raw))
    return fallback


# ---------------------------------------------------------------------------
# Enumeration and plan building
# ---------------------------------------------------------------------------


def contract_schemas(root: Path) -> list[str]:
    """Every ``*.schema.json`` under ``contracts/`` outside the excluded directories, posix, sorted."""
    base = root / CONTRACTS_DIR
    found: list[str] = []
    if base.is_dir():
        for path in base.rglob("*.schema.json"):
            parts = path.relative_to(base).parts
            if parts and parts[0] in EXCLUDED_DIRS:
                continue
            found.append(path.relative_to(root).as_posix())
    return sorted(found)


def build_plan(root: Path) -> tuple[list[Page], dict[str, Hub]]:
    """The full expected set of schematic pages and hub blocks over ``root``."""
    data = json.loads((root / MAP_FILE).read_text(encoding="utf-8"))
    entries: dict[str, dict] = data.get("pages", {})
    on_disk = set(contract_schemas(root))
    problems: list[str] = []
    for source in sorted(on_disk - set(entries)):
        problems.append(f"{source} (schema not in the page map)")
    pages: list[Page] = []
    hubs: dict[str, Hub] = {}
    for source, entry in sorted(entries.items()):
        if source not in on_disk:
            problems.append(f"{source} (map entry names a file that does not exist)")
            continue
        missing = [k for k in ("page", "hub", "title", "type", "what") if not entry.get(k)]
        if missing:
            problems.append(f"{source} (map entry lacks {', '.join(missing)})")
            continue
        if entry["type"] not in SECTION_TYPES:
            problems.append(f"{source} (map entry type {entry['type']!r} is not a section type)")
            continue
        doc = json.loads((root / source).read_text(encoding="utf-8"))
        page = Page(
            source_rel=source,
            page_rel=entry["page"],
            title=entry["title"],
            description=_description_of(doc, entry["what"]),
            section_type=entry["type"],
            hub_rel=entry["hub"],
            what_line=entry["what"],
        )
        pages.append(page)
        hubs.setdefault(page.hub_rel, Hub(path_rel=page.hub_rel)).members.append(page)
    by_route: dict[str, list[Page]] = {}
    for page in pages:
        by_route.setdefault(page.route, []).append(page)
    for route, clash in sorted(by_route.items()):
        if len(clash) > 1:
            sources = ", ".join(sorted(p.source_rel for p in clash))
            problems.append(f"{route} (route collision: {sources})")
    if problems:
        _fail(problems)
    pages.sort(key=lambda p: p.page_rel)
    return pages, hubs


# ---------------------------------------------------------------------------
# Emission
# ---------------------------------------------------------------------------


def _page_body(page: Page, hubs: dict[str, Hub], run_date: str) -> str:
    lines: list[str] = ["---"]
    for key, value in (
        ("title", _yaml_dq(page.title)),
        ("description", _yaml_dq(page.description)),
        ("doc_status", "active"),
        ("updated", run_date),
        ("type", page.section_type),
        ("kind", "Schematic"),
        ("schematic_path", page.staged_rel),
        # No "Edit page" link: this file is regenerated, and a hand edit fails --check.
        # doc-kitty treats only its own producers as generated, so the page opts out of
        # Starlight's edit link itself (#371).
        ("editUrl", "false"),
        # No page comments either (ADR-0094's reason for generated pages): a comment here
        # cannot reach the schema it describes, and the page is rewritten from it.
        ("feedback", "false"),
    ):
        lines.append(f"{key}: {value}")
    lines.append("---")
    lines.append("")
    lines.append(f"# {page.title}")
    lines.append("")
    lines.append(page.what_line)
    lines.append("")
    lines.append(
        f"Generated from `{page.source_rel}` by `scripts/schema_pages.py`; never hand-edit (C-001)."
    )
    lines.append("")
    hub = hubs[page.hub_rel]
    lines.append("## Family")
    lines.append("")
    lines.append(f"Listed on the [{hub.hub_title}]({hub.route}) hub.")
    return "\n".join(lines).rstrip("\n") + "\n"


def _hub_block(hub: Hub) -> str:
    out = [BEGIN, "## Schemas", ""]
    for page in sorted(hub.members, key=lambda p: p.route):
        out.append(f"- [{page.title}]({page.route}) — {page.description}")
    out.append(END)
    return "\n".join(out)


def update_hub_text(old: str, hub: Hub) -> str:
    """Replace the generated block in a hub's text."""
    block = _hub_block(hub)
    if BEGIN in old and END in old:
        pre, rest = old.split(BEGIN, 1)
        _, post = rest.split(END, 1)
        return (pre + block + post).rstrip("\n") + "\n"
    raise SchemaPagesFailure(
        f"SCHEMA-PAGES DRIFT: {hub.path_rel} (hub link missing: no BEGIN/END GENERATED markers)"
    )


def _read_hub_titles(root: Path, hubs: dict[str, Hub]) -> None:
    problems: list[str] = []
    for hub in hubs.values():
        path = root / hub.path_rel
        if not path.is_file():
            problems.append(f"{hub.path_rel} (hub link missing: hub page does not exist)")
            continue
        title = _frontmatter_value(path.read_text(encoding="utf-8"), "title")
        if not title:
            problems.append(f"{hub.path_rel} (hub page has no frontmatter title)")
        else:
            hub.hub_title = title
    if problems:
        _fail(problems)


# ---------------------------------------------------------------------------
# --write / --check
# ---------------------------------------------------------------------------


def _page_bytes(root: Path, page: Page, hubs: dict[str, Hub], run_date: str) -> str:
    """Expected page text. Reuses the committed ``updated:`` when nothing else changed."""
    fresh = _page_body(page, hubs, f"{run_date}T00:00:00Z")
    path = root / page.page_rel
    if path.is_file():
        old = path.read_text(encoding="utf-8")
        old_updated = _frontmatter_value(old, "updated")
        if old_updated:
            kept = _page_body(page, hubs, old_updated)
            if kept == old:
                return kept
    return fresh


def _find_orphans(root: Path, pages: list[Page]) -> list[str]:
    """Pages in a page directory of the map (hub README.md files exempt) that no schema maps to."""
    expected = {p.page_rel for p in pages}
    problems: list[str] = []
    for directory in sorted({str(Path(p.page_rel).parent) for p in pages}):
        for path in sorted((root / directory).glob("*.md")):
            rel = path.relative_to(root).as_posix()
            if rel in expected or path.name == "README.md":
                continue
            if _frontmatter_value(path.read_text(encoding="utf-8"), "kind") != "Schematic":
                continue
            problems.append(f"{rel} (orphan page: no schema maps to this page)")
    return problems


def _check_or_write(root: Path, write: bool) -> tuple[int, list[str]]:
    run_date = _dt.datetime.now(_dt.timezone.utc).date().isoformat()
    pages, hubs = build_plan(root)
    _read_hub_titles(root, hubs)
    problems: list[str] = []
    changed = 0
    for page in pages:
        path = root / page.page_rel
        expected = _page_bytes(root, page, hubs, run_date)
        if not path.is_file():
            if not write:
                problems.append(
                    f"{page.page_rel} (missing page: no page for schema {page.source_rel})"
                )
                continue
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(expected, encoding="utf-8")
            changed += 1
        elif path.read_text(encoding="utf-8") != expected:
            if not write:
                problems.append(f"{page.page_rel} (content differs from the generator output)")
            else:
                path.write_text(expected, encoding="utf-8")
                changed += 1
    problems.extend(_find_orphans(root, pages))
    for hub in sorted(hubs.values(), key=lambda h: h.path_rel):
        path = root / hub.path_rel
        old = path.read_text(encoding="utf-8")
        try:
            new = update_hub_text(old, hub)
        except SchemaPagesFailure as exc:
            problems.append(str(exc).removeprefix("SCHEMA-PAGES DRIFT: "))
            continue
        if old != new:
            if write:
                path.write_text(new, encoding="utf-8")
                changed += 1
            else:
                old_lines = set(old.splitlines())
                missing = [
                    ln
                    for ln in _hub_block(hub).splitlines()
                    if ln.startswith("- [") and ln not in old_lines
                ]
                problem = "hub link missing" if missing else "content differs"
                problems.append(f"{hub.path_rel} ({problem}: {missing[0] if missing else 'block'})")
    return changed, problems


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--write", action="store_true", help="write pages and hub blocks")
    mode.add_argument("--check", action="store_true", help="fail on any drift, writing nothing")
    parser.add_argument(
        "--root",
        type=Path,
        default=REPO_ROOT,
        help="repository root to operate on (test seam; default: this script's repo)",
    )
    args = parser.parse_args(argv)
    root = args.root.resolve()
    try:
        changed, problems = _check_or_write(root, write=args.write)
    except SchemaPagesFailure as exc:
        print(str(exc), file=sys.stderr)
        return 1
    if problems:
        print("\n".join(f"SCHEMA-PAGES DRIFT: {p}" for p in problems), file=sys.stderr)
        return 1
    verb = "written" if args.write else "checked"
    print(f"schema_pages: {verb}; {changed} file(s) {'changed' if args.write else 'clean'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
