"""breaking_check's reading of open enums and closed request forms (contracts/versioning-and-compatibility.md).

A value added to an ``x-enum-open`` enum is no break, so it is taken out of what oasdiff compares; a value removed is still
compared. An optional member added to a closed request form is raised to ERR through oasdiff's severity file, because the form
then accepts what it refused. The oasdiff runs over the fixture pairs are the negative cases ``breaking-open-enum-value-added``
and ``breaking-request-property-added`` (contracts/tools/negative_cases.json).
"""

from __future__ import annotations

import importlib
import sys
from pathlib import Path
from types import ModuleType

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "contracts" / "tools"


def _breaking_check() -> ModuleType:
    sys.path.insert(0, str(TOOLS))
    try:
        return importlib.import_module("breaking_check")
    finally:
        sys.path.remove(str(TOOLS))


def _enum(values: list[str], *, open_: bool = True, title: str = "State") -> dict[str, object]:
    node: dict[str, object] = {"title": title, "type": "string", "enum": values}
    if open_:
        node["x-enum-open"] = True
    return node


def _bundle(state: dict[str, object], shade: dict[str, object]) -> dict[str, object]:
    return {
        "paths": {
            "/things": {
                "get": {
                    "responses": {
                        "200": {
                            "content": {
                                "application/json": {
                                    "schema": {
                                        "type": "object",
                                        "properties": {"state": state, "shade": shade},
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }


def test_an_added_open_enum_value_is_taken_out_and_a_closed_one_is_kept() -> None:
    check = _breaking_check()
    baseline = _bundle(
        _enum(["ready", "busy"]), _enum(["light", "dark"], open_=False, title="Shade")
    )
    candidate = _bundle(
        _enum(["ready", "busy", "away"]),
        _enum(["light", "dark", "grey"], open_=False, title="Shade"),
    )

    kept = check.keep_open_enums(candidate, check.open_enum_values(baseline))

    schema = kept["paths"]["/things"]["get"]["responses"]["200"]["content"]["application/json"][
        "schema"
    ]
    assert schema["properties"]["state"]["enum"] == ["ready", "busy"]
    assert schema["properties"]["shade"]["enum"] == ["light", "dark", "grey"], (
        "a closed enum is compared as it is"
    )
    assert candidate["paths"]["/things"]["get"]["responses"]["200"]["content"]["application/json"][
        "schema"
    ]["properties"]["state"]["enum"] == ["ready", "busy", "away"], (
        "the candidate itself is not changed"
    )


def test_a_removed_open_enum_value_and_an_enum_that_closed_are_compared_as_they_are() -> None:
    check = _breaking_check()
    baseline = _bundle(_enum(["ready", "busy"]), _enum(["light"], title="Shade"))
    candidate = _bundle(
        _enum(["ready", "away"]), _enum(["light", "dark"], open_=False, title="Shade")
    )

    kept = check.keep_open_enums(candidate, check.open_enum_values(baseline))

    schema = kept["paths"]["/things"]["get"]["responses"]["200"]["content"]["application/json"][
        "schema"
    ]
    assert schema["properties"]["state"]["enum"] == ["ready", "away"]
    assert schema["properties"]["shade"]["enum"] == ["light", "dark"]


def test_the_severity_file_raises_an_optional_request_member(tmp_path: Path) -> None:
    check = _breaking_check()
    lines = (
        check.write_severity_levels(tmp_path / "levels.txt")
        .read_text(encoding="utf-8")
        .splitlines()
    )
    assert "new-optional-request-property err" in lines
    assert "new-optional-request-parameter err" not in lines, "no parameter list is closed"
    assert "response-optional-property-added err" in lines
