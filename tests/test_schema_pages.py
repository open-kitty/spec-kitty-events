"""The schema-page generator and its drift check (issue #195; re-pointed at ``contracts/`` by #436, WP05).

``scripts/schema_pages.py --write`` emits one committed ``kind: Schematic`` page per JSON Schema of
the contracts (every ``contracts/**/*.schema.json`` outside ``contracts/tools/``), as the committed
map names it, and fills each hub's ``BEGIN/END GENERATED: schemas`` block. ``--check`` fails
closed, naming the file, on missing pages, orphan pages, drifted content, unmapped schemas, map
entries naming no file, hubs without markers and route collisions. The tests build fixture
mini-trees (``--root`` is the test seam); no network, fully deterministic.
"""

from __future__ import annotations

import datetime as dt
import json
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "scripts"))
import schema_pages as sp  # noqa: E402

_REPO_ROOT = Path(__file__).resolve().parent.parent

# The stdlib datetime CLASS, captured before any monkeypatching of the stdlib module.
_REAL_DATETIME = dt.datetime

_HUB = """\
---
title: The envelope
description: Fake fixture hub.
doc_status: active
updated: 2026-11-03T00:00:00Z
type: API
kind: Hub
---

# The envelope

Authored text that must survive.

<!-- BEGIN GENERATED: schemas -->
<!-- END GENERATED: schemas -->
"""


def _schema(description: str) -> str:
    return json.dumps({"type": "object", "description": description}) + "\n"


def _entry(page: str, title: str = "Schema: alpha") -> dict[str, str]:
    return {
        "page": page,
        "hub": "docs/api/envelope/README.md",
        "title": title,
        "type": "API",
        "what": "What alpha is.",
    }


def _tree(tmp_path: Path) -> Path:
    root = tmp_path / "repo"
    (root / "contracts" / "cloudevents").mkdir(parents=True)
    (root / "contracts" / "cloudevents" / "alpha.schema.json").write_text(
        _schema("The alpha schema. More detail."), encoding="utf-8"
    )
    # A tool fixture is a test input, never a contract schema: it gets no page.
    (root / "contracts" / "tools" / "fixtures").mkdir(parents=True)
    (root / "contracts" / "tools" / "fixtures" / "x.schema.json").write_text("{}\n")
    (root / "docs" / "api" / "envelope").mkdir(parents=True)
    (root / "docs" / "api" / "envelope" / "README.md").write_text(_HUB, encoding="utf-8")
    _write_map(
        root, {"contracts/cloudevents/alpha.schema.json": _entry("docs/api/envelope/alpha.md")}
    )
    return root


def _write_map(root: Path, pages: dict[str, dict[str, str]]) -> None:
    path = root / "scripts" / "schema_pages_map.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"version": 2, "pages": pages}), encoding="utf-8")


def _write(root: Path) -> int:
    return sp.main(["--write", "--root", str(root)])


def _check(root: Path) -> int:
    return sp.main(["--check", "--root", str(root)])


def _freeze_run_date(monkeypatch: pytest.MonkeyPatch, date: str) -> None:
    """Pin the generator's run date (updated: <date>T00:00:00Z)."""
    frozen = _REAL_DATETIME.fromisoformat(f"{date}T00:00:00+00:00")

    class _FrozenDateTime:
        @staticmethod
        def now(tz: dt.tzinfo | None = None) -> dt.datetime:
            del tz
            return frozen

    monkeypatch.setattr(sp._dt, "datetime", _FrozenDateTime)


def test_write_produces_the_page_and_the_hub_block_and_check_is_clean(tmp_path: Path) -> None:
    root = _tree(tmp_path)
    assert _check(root) == 1  # the page does not exist yet
    assert _write(root) == 0
    assert _check(root) == 0
    assert sorted(p.name for p in (root / "docs" / "api" / "envelope").glob("*.md")) == [
        "README.md",
        "alpha.md",
    ]
    page = (root / "docs/api/envelope/alpha.md").read_text(encoding="utf-8")
    assert "\nkind: Schematic\n" in page
    # A generated page takes no page comments: they could not reach the schema (ADR-0094).
    assert "\nfeedback: false\n" in page
    # The staged name is the page's stem (site/scripts/stage-docs-inputs.mjs).
    assert "\nschematic_path: schemas/alpha.schema.json\n" in page
    assert '\ndescription: "The alpha schema."\n' in page
    assert "Generated from `contracts/cloudevents/alpha.schema.json`" in page
    hub = (root / "docs/api/envelope/README.md").read_text(encoding="utf-8")
    assert "Authored text that must survive." in hub
    assert "- [Schema: alpha](/api/envelope/alpha/) — The alpha schema." in hub


def test_an_unmapped_contract_schema_fails_naming_it(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    root = _tree(tmp_path)
    (root / "contracts" / "cloudevents" / "beta.schema.json").write_text(_schema("Beta."))
    assert _write(root) == 1
    assert "contracts/cloudevents/beta.schema.json (schema not in the page map)" in (
        capsys.readouterr().err
    )


def test_a_map_entry_naming_no_file_fails(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    root = _tree(tmp_path)
    _write_map(
        root,
        {
            "contracts/cloudevents/alpha.schema.json": _entry("docs/api/envelope/alpha.md"),
            "contracts/cloudevents/gone.schema.json": _entry("docs/api/envelope/gone.md", "Gone"),
        },
    )
    assert _check(root) == 1
    assert "gone.schema.json (map entry names a file that does not exist)" in (
        capsys.readouterr().err
    )


def test_a_hand_edited_page_and_an_orphan_page_fail_naming_them(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    root = _tree(tmp_path)
    assert _write(root) == 0
    page = root / "docs/api/envelope/alpha.md"
    page.write_text(page.read_text(encoding="utf-8") + "hand edit\n", encoding="utf-8")
    orphan = root / "docs/api/envelope/stale.md"
    orphan.write_text("---\ntitle: Stale\nkind: Schematic\n---\n", encoding="utf-8")
    assert _check(root) == 1
    err = capsys.readouterr().err
    assert "docs/api/envelope/alpha.md (content differs from the generator output)" in err
    assert "docs/api/envelope/stale.md (orphan page: no schema maps to this page)" in err


def test_a_deleted_hub_link_and_a_hub_without_markers_fail(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    root = _tree(tmp_path)
    assert _write(root) == 0
    hub = root / "docs/api/envelope/README.md"
    hub.write_text(_HUB, encoding="utf-8")
    assert _check(root) == 1
    assert "hub link missing" in capsys.readouterr().err
    hub.write_text(_HUB.split("<!-- BEGIN")[0], encoding="utf-8")
    assert _write(root) == 1
    assert "no BEGIN/END GENERATED markers" in capsys.readouterr().err


def test_a_route_collision_fails_naming_both_schemas(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    root = _tree(tmp_path)
    (root / "contracts" / "cloudevents" / "beta.schema.json").write_text(_schema("Beta."))
    _write_map(
        root,
        {
            "contracts/cloudevents/alpha.schema.json": _entry("docs/api/envelope/alpha.md"),
            "contracts/cloudevents/beta.schema.json": _entry("docs/api/envelope/alpha.md", "B"),
        },
    )
    assert _check(root) == 1
    err = capsys.readouterr().err
    assert "route collision" in err and "alpha.schema.json" in err and "beta.schema.json" in err


def test_updated_stays_stable_when_the_content_is_unchanged(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    root = _tree(tmp_path)
    _freeze_run_date(monkeypatch, "2026-08-01")
    assert _write(root) == 0
    page = root / "docs/api/envelope/alpha.md"
    assert "\nupdated: 2026-08-01T00:00:00Z\n" in page.read_text(encoding="utf-8")
    _freeze_run_date(monkeypatch, "2026-09-02")
    (root / "contracts/cloudevents/alpha.schema.json").write_text(_schema("Improved alpha."))
    assert _write(root) == 0
    after = page.read_text(encoding="utf-8")
    assert "\nupdated: 2026-09-02T00:00:00Z\n" in after and "Improved alpha." in after
    _freeze_run_date(monkeypatch, "2026-12-31")
    assert _write(root) == 0
    assert page.read_text(encoding="utf-8") == after
    assert _check(root) == 0


def test_the_committed_tree_has_no_drift_and_renders_the_cloudevents_envelope() -> None:
    """The contract's one JSON Schema, the CloudEvents envelope (#436, FR-031), has its page."""
    assert sp.contract_schemas(_REPO_ROOT) == ["contracts/cloudevents/envelope.schema.json"]
    pages, _ = sp.build_plan(_REPO_ROOT)
    assert [p.page_rel for p in pages] == ["docs/api/envelope/cloudevents-envelope.md"]
    assert _check(_REPO_ROOT) == 0
