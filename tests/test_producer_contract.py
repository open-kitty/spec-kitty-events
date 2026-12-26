"""Producer contract: registry integrity, schema shape, model parity, mutation checks.

The fixture-driven checks (valid, invalid, legacy-invalid) live in the packaged
``spec_kitty_events/conformance/test_producer_contract.py``; this module covers what is
about the registry and the schemas themselves.
"""

from __future__ import annotations

import copy
import json
import re
from pathlib import Path
from typing import Any, Dict, Iterator, List, Tuple

import pytest
from jsonschema import Draft202012Validator

from spec_kitty_events import decision_significance as ds
from spec_kitty_events import decisionpoint as dp
from spec_kitty_events import lifecycle as lc
from spec_kitty_events import mission_next as mn
from spec_kitty_events import producer_contract as pc
from spec_kitty_events import project_lifecycle as pl
from spec_kitty_events.definition_reference import (
    DEFINITION_STRING_PATTERN,
    NO_SPACE_OR_CONTROL_PATTERN,
    WHITESPACE,
)

_ROOT = Path(pc.__file__).resolve().parent
_ROWS = _ROOT / "fixtures" / "rows"
_CE_NAME = re.compile(r"^[a-z0-9]{1,20}$")

# The census: data-model section 3 of spec-kitty#6185, stated here independently of the
# registry so a type added or dropped there without a decision fails this test.
EXPECTED_NAMES = {
    "lane.transitioned.v2",
    "wp.innerstate.changed.v1",
    "wp.fact.recorded.v1",
    "project.initialized.v1",
    "mission.created.v2",
    "mission.specify.started.v2",
    "mission.plan.started.v2",
    "mission.tasks.started.v2",
    "mission.specify.completed.v2",
    "mission.plan.completed.v2",
    "mission.tasks.completed.v2",
    "wp.created.v2",
    "wp.reviewer.selfapproved.v2",
    "mission.reopened.v2",
    "mission.followup.recorded.v2",
    "decision.opened.v2",
    "decision.resolved.v2",
    "decision.deferred.v2",
    "decision.canceled.v2",
    "run.started.v2",
    "run.step.issued.v2",
    "run.step.autocompleted.v2",
    "run.decision.requested.v2",
    "run.decision.answered.v2",
    "run.completed.v2",
    "run.significance.evaluated.v2",
    "run.decision.timeoutexpired.v2",
    "run.decision.denied.v2",
    "mission.started.v2",
    "mission.completed.v2",
    "mission.cancelled.v2",
    "mission.closed.v2",
    "mission.phase.entered.v2",
    "retrospective.captured.v1",
    "retrospective.capturefailed.v1",
    "retrospective.skipped.v1",
}
# spec-kitty-events#92: the strict types without a CLI legacy form, read from the 3.0.0
# transport envelope only (registry ``legacy: null``). The five Mission rows that were (started,
# completed, cancelled, closed, phase entered) are Mission-level rows since 13.0.0 (#428): their
# persisted form is the lifecycle envelope.
TRANSPORT_ONLY = {
    "wp.review.rolledback.v1",
}
EXPECTED_NAMES = EXPECTED_NAMES | TRANSPORT_ONLY
WITH_LEGACY = EXPECTED_NAMES - TRANSPORT_ONLY
URN_BASE = "urn:org.open-kitty:schema:"


def _validator(schema: Dict[str, Any]) -> Draft202012Validator:
    Draft202012Validator.check_schema(schema)
    return Draft202012Validator(schema)


def _walk(node: Any) -> Iterator[Tuple[str, Any]]:
    if isinstance(node, dict):
        for key, value in node.items():
            yield key, value
            yield from _walk(value)
    elif isinstance(node, list):
        for item in node:
            yield from _walk(item)


def _valid_fixtures() -> List[Dict[str, Any]]:
    return [
        json.loads(p.read_text(encoding="utf-8")) for p in sorted((_ROWS / "valid").glob("*.json"))
    ]


# ------------------------------------------------------------------------- registry
def test_registry_holds_exactly_the_producer_types() -> None:
    registry = pc.load_registry()
    assert {t["name"] for t in registry["types"]} == EXPECTED_NAMES
    assert len(registry["types"]) == len(EXPECTED_NAMES) == 37
    assert pc.registered_types() == tuple(t["type"] for t in registry["types"])


def test_registry_header() -> None:
    registry = pc.load_registry()
    assert registry["type_prefix"] == "org.open-kitty"
    assert registry["specversion"] == "1.0"
    assert registry["schemaversion"] == "4.0.0"
    assert registry["datacontenttype"] == "application/json"
    assert registry["dataschema_base"] == URN_BASE
    assert "INTERIM" not in registry["description"]
    assert registry["envelope_schemas"] == {
        "write": "envelope.schema.json",
        "read": "envelope.read.schema.json",
    }
    assert registry["envelope_schema"] == registry["envelope_schemas"]["write"]


@pytest.mark.parametrize("name", sorted(EXPECTED_NAMES))
def test_entry_is_well_formed(name: str) -> None:
    registry = pc.load_registry()
    entry = pc.get_entry(name)
    assert entry["type"] == f"{registry['type_prefix']}.{name}"
    assert re.fullmatch(r"[a-z0-9]+(\.[a-z0-9]+)*\.v[0-9]+", name)
    assert entry["dataschema"] == registry["dataschema_base"] + name
    assert entry["scope"] in {"mission", "project"}
    assert entry["subject"] in {"none", "wp_id"}
    if entry["scope"] == "project":
        assert entry["subject"] == "none"
    assert (_ROOT / entry["schema"]).is_file()
    assert (entry["legacy"] is None) == (name in TRANSPORT_ONLY)
    if entry["legacy"] is not None:
        assert entry["legacy"]["shape"] in registry["legacy_shapes"]
    transport = entry["transport"]
    if transport is not None:
        assert set(transport) == {"event_type", "lifted"}
        for lifted in transport["lifted"]:
            assert _CE_NAME.fullmatch(lifted["attribute"]), lifted
    attributes = [lifted["attribute"] for lifted in entry["lifted"]]
    assert len(attributes) == len(set(attributes)), "an attribute is lifted twice"
    members = [lifted["member"] for lifted in entry["lifted"]]
    assert len(members) == len(set(members)), "a member is lifted twice"
    for attribute in attributes + entry["required_attributes"]:
        assert _CE_NAME.fullmatch(attribute), attribute
        assert attribute != "data"
    for lifted in entry["lifted"]:
        if registry["legacy_shapes"][entry["legacy"]["shape"]]["form"] == "flat":
            assert {"required", "legacy_schema"} <= set(lifted)


def test_every_transport_event_type_has_exactly_one_entry() -> None:
    by_event_type: Dict[str, List[str]] = {}
    for entry in pc.load_registry()["types"]:
        if entry["transport"] is not None:
            by_event_type.setdefault(entry["transport"]["event_type"], []).append(entry["name"])
    assert all(len(names) == 1 for names in by_event_type.values()), by_event_type
    assert by_event_type["WPStatusChanged"] == ["lane.transitioned.v2"]
    for name in TRANSPORT_ONLY:
        assert pc.get_entry(name)["transport"] is not None, name


#: The Mission-level row types (13.0.0, #402).
_MISSION_LEVEL = (
    "mission.created.v2",
    "run.started.v2",
    "run.step.issued.v2",
    "run.step.autocompleted.v2",
    "run.decision.requested.v2",
    "run.decision.answered.v2",
    "run.completed.v2",
    # the ten lifecycle-envelope types of the scope widening of 26 Dec (#427)
    "mission.specify.started.v2",
    "mission.specify.completed.v2",
    "mission.plan.started.v2",
    "mission.plan.completed.v2",
    "mission.tasks.started.v2",
    "mission.tasks.completed.v2",
    "wp.created.v2",
    "wp.reviewer.selfapproved.v2",
    "mission.reopened.v2",
    "mission.followup.recorded.v2",
    # the decision-envelope types of the scope widening (#427); they have no transport form
    "decision.opened.v2",
    "decision.resolved.v2",
    "decision.deferred.v2",
    "decision.canceled.v2",
    # the eight further Mission-scope types brought into #428 (Operator ruling of 26 Dec): three
    # in the run journal (no transport form), five in the lifecycle envelope
    "run.significance.evaluated.v2",
    "run.decision.timeoutexpired.v2",
    "run.decision.denied.v2",
    "mission.started.v2",
    "mission.closed.v2",
    "mission.completed.v2",
    "mission.cancelled.v2",
    "mission.phase.entered.v2",
)
_MISSION_ID_KEPT = {"member": "mission_id", "attribute": "missionid", "keep_in_data": True}


def test_lane_transport_lifts_the_repeated_members_and_rewrites_no_state_name() -> None:
    transport = pc.get_entry("lane.transitioned.v2")["transport"]
    assert [(item["member"], item["attribute"]) for item in transport["lifted"]] == [
        ("mission_slug", "missionslug"),
        ("mission_id", "missionid"),
        ("wp_id", "subject"),
        ("actor", "actor"),
        ("execution_mode", "executionmode"),
    ]
    actor = transport["lifted"][3]
    assert actor["projection"] == "actor_identity"
    assert actor["binding_member"] == "actorbinding"
    # 13.0.0 (#382): the doing -> in_progress transport alias is retired; no entry has one
    for entry in pc.load_registry()["types"]:
        if entry["transport"] is not None:
            assert "lane_aliases" not in entry["transport"]
            if entry["name"] in _MISSION_LEVEL:
                # 13.0.0 (#402): mission_id names the Mission and stays in data
                assert entry["transport"]["lifted"] == [_MISSION_ID_KEPT]
            elif entry["name"] != "lane.transitioned.v2":
                assert entry["transport"]["lifted"] == []


def test_every_dataschema_is_a_urn_and_equals_the_schema_id() -> None:
    for name in EXPECTED_NAMES:
        entry = pc.get_entry(name)
        assert entry["dataschema"] == URN_BASE + name
        assert pc.data_schema(name)["$id"] == entry["dataschema"]
    assert "example.invalid" not in json.dumps(pc.load_registry())


def test_lookup_by_name_and_by_type_and_unknown() -> None:
    assert pc.get_entry("lane.transitioned.v2") == pc.get_entry(
        "org.open-kitty.lane.transitioned.v2"
    )
    with pytest.raises(pc.RegistryError):
        pc.get_entry("lane.transitioned.v1")  # retired in 13.0.0 (#382)
    with pytest.raises(pc.RegistryError):
        pc.get_entry("lane.transitioned.v3")
    with pytest.raises(pc.RegistryError):
        pc.get_entry("dev.spec-kitty.lane.transitioned.v2")
    with pytest.raises(pc.RegistryError):
        pc.row_schema("nope")
    with pytest.raises(pc.RegistryError):
        pc.legacy_row_form_schema("nope")
    with pytest.raises(pc.RegistryError):
        pc.data_schema("nope")


def test_loaders_return_copies() -> None:
    pc.load_registry()["types"].clear()
    pc.get_entry("lane.transitioned.v2")["lifted"].clear()
    pc.data_schema("lane.transitioned.v2")["properties"].clear()
    pc.envelope_schema()["properties"].clear()
    assert len(pc.registered_types()) == 37
    assert pc.get_entry("lane.transitioned.v2")["lifted"]
    assert pc.data_schema("lane.transitioned.v2")["properties"]
    assert pc.envelope_schema()["properties"]


def test_every_schema_file_is_registered() -> None:
    on_disk = {p.name for p in (_ROOT / "data").glob("*.schema.json")}
    registered = {Path(pc.get_entry(n)["schema"]).name for n in EXPECTED_NAMES}
    assert on_disk == registered


def test_deferred_rows_are_named() -> None:
    deferred = {item["legacy"] for item in pc.load_registry()["deferred"]}
    assert "DecisionPointWidened" in deferred
    # 13.0.0 (#428): a deferral and a cancellation are registered types, no longer deferred kinds
    assert not {"DecisionPointDeferred", "DecisionPointCanceled"} & deferred
    assert any("glossary" in item for item in deferred)


# ------------------------------------------------------------------------- schemas
@pytest.mark.parametrize("name", sorted(EXPECTED_NAMES))
def test_data_schema_is_self_contained_and_closed(name: str) -> None:
    schema = pc.data_schema(name)
    _validator(schema)
    assert schema["$schema"] == "https://json-schema.org/draft/2020-12/schema"
    assert schema["$id"] == pc.get_entry(name)["dataschema"]
    assert schema["type"] == "object"
    assert schema["additionalProperties"] is False
    keys = {key for key, _ in _walk(schema)}
    assert "$ref" not in keys and "$defs" not in keys and "definitions" not in keys
    assert "default" not in keys, "a default would let a consumer invent a value"
    for member in schema.get("required", []):
        assert member in schema["properties"]


@pytest.mark.parametrize("name", sorted(EXPECTED_NAMES))
def test_composed_schemas_are_valid_schemas(name: str) -> None:
    _validator(pc.row_schema(name))
    _validator(pc.row_schema(name, profile="read"))
    if name in WITH_LEGACY:
        _validator(pc.legacy_row_form_schema(name))
    else:
        with pytest.raises(pc.RegistryError):
            pc.legacy_row_form_schema(name)


def test_envelope_schema_rules() -> None:
    schema = pc.envelope_schema()
    _validator(schema)
    props = schema["properties"]
    assert all(_CE_NAME.fullmatch(name) for name in props)
    assert props["lamportclock"]["maximum"] == 2**31 - 1 and props["lamportclock"]["minimum"] == 0
    assert schema["additionalProperties"] is False
    for required in (
        "specversion",
        "id",
        "source",
        "type",
        "time",
        "lamportclock",
        "nodeid",
        "data",
    ):
        assert required in schema["required"]


@pytest.mark.parametrize("profile", ["write", "read"])
def test_envelope_identifier_patterns_follow_the_registry(profile: str) -> None:
    # The bare envelope profiles are published on their own (site/schemas/), so their
    # type/dataschema patterns must accept every registered identifier and refuse the
    # retired ai.spec-kitty prefix (#334: a clean swap, no alias).
    props = pc.envelope_schema(profile)["properties"]
    type_pattern = re.compile(props["type"]["pattern"])
    urn_pattern = re.compile(props["dataschema"]["pattern"])
    for event_type in pc.registered_types():
        entry = pc.get_entry(event_type)
        assert type_pattern.search(entry["type"]), entry["type"]
        assert urn_pattern.search(entry["dataschema"]), entry["dataschema"]
    assert not type_pattern.search("ai.spec-kitty.lane.transitioned.v2")
    assert not urn_pattern.search("urn:ai.spec-kitty:schema:lane.transitioned.v2")


_CLOCKLESS_UUID_ROW: Dict[str, Any] = {
    "specversion": "1.0",
    "id": "0f8fad5b-d9cb-469f-a165-70867728950e",
    "source": "/spec-kitty/missions/01J0000000000000000000MSN1",
    "type": "org.open-kitty.lane.transitioned.v2",
    "time": "2026-01-01T00:00:00+00:00",
    "datacontenttype": "application/json",
    "dataschema": URN_BASE + "lane.transitioned.v2",
    "schemaversion": "4.0.0",
    "subject": "WP01",
    "missionid": "01J0000000000000000000MSN1",
    "missionslug": "041-demo",
    "actor": "claude",
    "executionmode": "worktree",
    "data": {
        "definition": {
            "lifecycle_id": "software-dev",
            "definition_ref": "kitty-specs/041-demo/mission-type/",
            "revision": "sha256:00",
        },
        "from_lane": "planned",
        "to_lane": "claimed",
    },
}


def test_read_profile_accepts_what_a_legacy_row_can_carry_and_write_does_not() -> None:
    read = _validator(pc.row_schema("lane.transitioned.v2", profile="read"))
    write = _validator(pc.row_schema("lane.transitioned.v2"))
    assert read.is_valid(_CLOCKLESS_UUID_ROW)
    assert not write.is_valid(_CLOCKLESS_UUID_ROW)
    transport = dict(
        _CLOCKLESS_UUID_ROW,
        id="01J0000000000000000000F001",
        buildid="b-1",
        nodeid="node-a",
        lamportclock=3,
        causationid="01J0000000000000000000F000",
        correlationid="01J0000000000000000000C000",
        projectuuid="5c0f6f0e-3b1a-4d8e-9a55-0d7e3f2b9c11",
        projectslug="demo",
        datatier=2,
    )
    assert read.is_valid(transport)
    assert not write.is_valid(transport)
    assert not read.is_valid(dict(transport, datatier=5))
    assert not read.is_valid(dict(transport, id="0F8FAD5B-D9CB-469F-A165-70867728950E"))
    assert not read.is_valid(dict(transport, dataschema="https://x/lane.transitioned.v2"))
    with pytest.raises(ValueError):
        pc.row_schema("lane.transitioned.v2", profile="other")


def test_read_and_write_profiles_differ_only_where_the_data_model_says() -> None:
    read, write = pc.envelope_schema(profile="read"), pc.envelope_schema()
    assert set(read["properties"]) - set(write["properties"]) == {
        "buildid",
        "causationid",
        "correlationid",
        "projectuuid",
        "projectslug",
        "datatier",
    }
    assert set(write["required"]) - set(read["required"]) == {"lamportclock", "nodeid"}
    assert set(read["required"]) <= set(write["required"])
    for attribute in set(write["properties"]) - {"id", "nodeid"}:
        assert read["properties"][attribute] == write["properties"][attribute], attribute


_DEFINITION = _CLOCKLESS_UUID_ROW["data"]["definition"]


def test_state_names_are_open_and_have_a_form() -> None:
    # 13.0.0 (#382): no closed lane vocabulary anywhere in the producer contract.
    validator = _validator(pc.data_schema("lane.transitioned.v2"))
    row = {"definition": _DEFINITION, "from_lane": None, "to_lane": "planned"}
    assert validator.is_valid(row)
    for name in ("doing", "uninitialized", "proposed", "in_progress"):
        assert validator.is_valid(dict(row, from_lane=name, to_lane=name)), name
    for bad in ("", "in progress", "done\n", "x\u200b", 1):
        assert not validator.is_valid(dict(row, to_lane=bad)), repr(bad)
        assert not validator.is_valid(dict(row, from_lane=bad)), repr(bad)
    assert not validator.is_valid({"definition": _DEFINITION, "from_lane": "planned"})
    subtasks = pc.data_schema("wp.innerstate.changed.v1")["properties"]["delta"]["properties"][
        "subtasks"
    ]["additionalProperties"]
    lane = pc.data_schema("lane.transitioned.v2")["properties"]["to_lane"]
    assert "enum" not in subtasks and subtasks["pattern"] == lane["pattern"]


def _anchored(pattern: str) -> str:
    return re.sub(r"(?<!\\)\$", lambda _: "(?![\\s\\S])", pattern)


def test_the_name_patterns_are_the_models_and_name_no_binding_specific_class() -> None:
    # #401 review: Python reads \s as Unicode whitespace, Java (networknt) as ASCII, so a
    # state name with a NO-BREAK SPACE was invalid in one binding and valid in the other.
    # The contract spells the whitespace out, from the one constant the models use.
    data = pc.data_schema("lane.transitioned.v2")["properties"]
    assert data["to_lane"]["pattern"] == _anchored(NO_SPACE_OR_CONTROL_PATTERN)
    for member in data["definition"]["properties"].values():
        assert member["pattern"] == _anchored(DEFINITION_STRING_PATTERN)
    for pattern in (NO_SPACE_OR_CONTROL_PATTERN, DEFINITION_STRING_PATTERN):
        assert "\\s" not in pattern and "\\S" not in pattern
    spaces = re.compile(f"[{WHITESPACE}]")
    assert [c for c in map(chr, range(0x110000)) if spaces.fullmatch(c)] == [
        c for c in map(chr, range(0x110000)) if c.isspace()
    ]


@pytest.mark.parametrize("space", ["\u00a0", "\u2003", "\u1680", "\u3000"])
def test_a_non_ascii_space_is_a_space_in_names_and_at_definition_edges(space: str) -> None:
    validator = _validator(pc.data_schema("lane.transitioned.v2"))
    row = {"definition": _DEFINITION, "from_lane": None, "to_lane": "planned"}
    for name in (f"a{space}b", f"{space}planned", f"planned{space}"):
        assert not validator.is_valid(dict(row, to_lane=name)), repr(name)
    lifecycle = _DEFINITION["lifecycle_id"]
    for edge in (f"{space}{lifecycle}", f"{lifecycle}{space}"):
        definition = dict(_DEFINITION, lifecycle_id=edge)
        assert not validator.is_valid(dict(row, definition=definition)), repr(edge)
    inner = dict(_DEFINITION, lifecycle_id=f"software{space}dev")
    assert validator.is_valid(dict(row, definition=inner))


def test_a_lane_row_without_definition_is_not_a_lane_row() -> None:
    validator = _validator(pc.data_schema("lane.transitioned.v2"))
    assert not validator.is_valid({"from_lane": "planned", "to_lane": "claimed"})
    assert not validator.is_valid({"definition": None, "from_lane": "planned", "to_lane": "x"})
    for member in ("lifecycle_id", "definition_ref", "revision"):
        partial = {k: v for k, v in _DEFINITION.items() if k != member}
        assert not validator.is_valid({"definition": partial, "from_lane": None, "to_lane": "x"})
        blank = dict(_DEFINITION, **{member: " padded"})
        assert not validator.is_valid({"definition": blank, "from_lane": None, "to_lane": "x"})


# Types that already have a typed payload model in this package. The schema must name the
# same members as the model, so the two cannot drift apart without a test failing.
_MODELS: Dict[str, Any] = {
    "project.initialized.v1": pl.ProjectInitializedPayload,
    "mission.created.v2": lc.MissionCreatedPayload,
    "mission.specify.started.v2": pl.SpecifyStartedPayload,
    "mission.plan.started.v2": pl.PlanStartedPayload,
    "mission.tasks.started.v2": pl.TasksStartedPayload,
    "mission.specify.completed.v2": pl.SpecifyCompletedPayload,
    "mission.plan.completed.v2": pl.PlanCompletedPayload,
    "mission.tasks.completed.v2": pl.TasksCompletedPayload,
    "wp.created.v2": pl.WPCreatedPayload,
    "wp.reviewer.selfapproved.v2": pl.ReviewerSelfApprovalPayload,
    "mission.reopened.v2": lc.MissionReopenedPayload,
    "mission.followup.recorded.v2": lc.FollowUpRecordedPayload,
    "decision.opened.v2": dp.DecisionPointOpenedInterviewPayload,
    "decision.resolved.v2": dp.DecisionPointResolvedInterviewPayload,
    "decision.deferred.v2": dp.DecisionPointDeferredPayload,
    "decision.canceled.v2": dp.DecisionPointCanceledPayload,
    "run.started.v2": mn.MissionRunStartedPayload,
    "run.step.issued.v2": mn.NextStepIssuedPayload,
    "run.step.autocompleted.v2": mn.NextStepAutoCompletedPayload,
    "run.decision.requested.v2": mn.DecisionInputRequestedPayload,
    "run.decision.answered.v2": mn.DecisionInputAnsweredPayload,
    "run.completed.v2": mn.MissionRunCompletedPayload,
    "run.significance.evaluated.v2": ds.SignificanceEvaluatedPayload,
    "run.decision.timeoutexpired.v2": ds.DecisionTimeoutExpiredPayload,
    "run.decision.denied.v2": ds.DecisionAuthorityDeniedPayload,
    "mission.started.v2": lc.MissionStartedPayload,
    "mission.completed.v2": lc.MissionCompletedPayload,
    "mission.cancelled.v2": lc.MissionCancelledPayload,
    "mission.closed.v2": lc.MissionClosedPayload,
    "mission.phase.entered.v2": lc.PhaseEnteredPayload,
    "wp.review.rolledback.v1": lc.ReviewRollbackPayload,
}
_LOCAL_ONLY = {
    # the Events write service's stored key (#418), an envelope member of the persisted line and
    # a data member of the CloudEvent, never a payload member (#402)
    **{name: {"idempotency_key"} for name in _MISSION_LEVEL},
    "mission.specify.started.v2": {"artifact_path", "idempotency_key"},
    "mission.plan.started.v2": {"artifact_path", "idempotency_key"},
    "mission.tasks.started.v2": {"artifact_path", "idempotency_key"},
}


@pytest.mark.parametrize("name", sorted(_MODELS))
def test_schema_names_the_same_members_as_its_typed_model(name: str) -> None:
    model = _MODELS[name]
    schema = pc.data_schema(name)
    assert set(schema["properties"]) == set(model.model_fields) | _LOCAL_ONLY.get(name, set())
    model_required = {n for n, f in model.model_fields.items() if f.is_required()}
    assert set(schema["required"]) == model_required


@pytest.mark.parametrize("name", sorted(_MODELS))
def test_what_the_model_writes_validates(name: str) -> None:
    fixture = next(f for f in _valid_fixtures() if f["type"].endswith("." + name))
    model = _MODELS[name]
    payload = {
        k: v for k, v in fixture["input"]["data"].items() if k not in _LOCAL_ONLY.get(name, set())
    }
    dumped = json.loads(model.model_validate(payload).model_dump_json())
    assert _validator(pc.data_schema(name)).is_valid(dumped), name


# ------------------------------------------------------------------------- fixtures
def test_valid_fixtures_cover_every_type_and_are_unique() -> None:
    fixtures = _valid_fixtures()
    assert {f["type"] for f in fixtures} == set(pc.registered_types())
    ids = [f["input"]["id"] for f in fixtures]
    assert len(ids) == len(set(ids))
    clocks = [f["input"]["lamportclock"] for f in fixtures]
    assert len(clocks) == len(set(clocks))


def _independent_projection(entry: Dict[str, Any], legacy: Dict[str, Any]) -> Dict[str, Any]:
    """The data a legacy row yields: written separately from the fixture generator."""
    legacy_shape = pc.load_registry()["legacy_shapes"][entry["legacy"]["shape"]]
    if legacy_shape["form"] == "payload_envelope":
        data = copy.deepcopy(legacy["payload"])
        # the envelope members that are data (the Mission-level rows' stored idempotency_key)
        for member in entry["legacy"].get("data_members", []):
            if member in legacy:
                data[member] = legacy[member]
        return data
    lifted_members = {item["member"] for item in entry["lifted"]}
    constants = set(entry["legacy"]["constants"])
    data = {k: copy.deepcopy(v) for k, v in legacy.items() if k not in lifted_members | constants}
    for item in entry["lifted"]:
        binding = item.get("binding_member")
        if binding and isinstance(legacy.get(item["member"]), dict):
            data[binding] = copy.deepcopy(legacy[item["member"]])
    return data


@pytest.mark.parametrize(
    "fixture",
    [f for f in _valid_fixtures() if "legacy_row" in f],
    ids=lambda f: f["input"]["type"] + ":" + f["input"]["id"][-4:],
)
def test_legacy_row_projects_to_the_fixtures_data_and_attributes(fixture: Dict[str, Any]) -> None:
    entry = pc.get_entry(fixture["type"])
    row, legacy = fixture["input"], fixture["legacy_row"]
    assert row["data"] == _independent_projection(entry, legacy)
    assert row["id"] == legacy["event_id"]
    for item in entry["lifted"]:
        attribute, member = item["attribute"], item["member"]
        if attribute == "actor" or member not in legacy or legacy[member] is None:
            continue
        if attribute == "type":
            continue
        value = legacy[member]
        assert row.get(attribute) == value, f"{member} -> {attribute}"
    shape = pc.load_registry()["legacy_shapes"][entry["legacy"]["shape"]]
    if shape["form"] == "flat":
        # the actor attribute is the identity projection of the row's actor
        actor = legacy["actor"]
        expected = (
            actor
            if isinstance(actor, str)
            else (actor.get("id") or actor.get("tool") or actor.get("role"))
        )
        assert row["actor"] == expected


# ------------------------------------------------------------------------- mutation
def _mutations(row: Dict[str, Any], schema: Dict[str, Any]) -> Iterator[Tuple[str, Dict[str, Any]]]:
    """Single defects that the row schema must reject."""
    data_schema = schema["properties"]["data"]
    extra = copy.deepcopy(row)
    extra["data"]["zz_unknown"] = 1
    yield "unknown data member", extra
    for member in data_schema.get("required", []):
        missing = copy.deepcopy(row)
        missing["data"].pop(member, None)
        yield f"data member {member} missing", missing
    for attribute in schema["required"]:
        gone = copy.deepcopy(row)
        gone.pop(attribute, None)
        yield f"attribute {attribute} missing", gone
    stray = copy.deepcopy(row)
    stray["zz"] = 1
    yield "unknown attribute", stray


@pytest.mark.parametrize(
    "fixture", _valid_fixtures(), ids=lambda f: f["input"]["type"] + ":" + f["input"]["id"][-4:]
)
def test_every_single_defect_is_rejected(fixture: Dict[str, Any]) -> None:
    schema = pc.row_schema(fixture["type"])
    validator = _validator(schema)
    assert validator.is_valid(fixture["input"])
    seen = 0
    for label, mutated in _mutations(fixture["input"], schema):
        seen += 1
        assert not validator.is_valid(mutated), label
    assert seen >= 3  # a floor: the loop above is never vacuous


def test_the_registry_driven_loop_visits_every_type() -> None:
    assert {f["type"] for f in _valid_fixtures()} == set(pc.registered_types())


def test_an_empty_schema_set_would_be_noticed() -> None:
    assert len(pc.registered_types()) > 0 and len(list((_ROOT / "data").glob("*.json"))) > 0


# -------------------------------------------------------------- composed row schemas
def _fixture(name: str) -> Dict[str, Any]:
    return json.loads((_ROWS / "valid" / f"{name}.json").read_text(encoding="utf-8"))


def _project_fallback(name: str) -> Dict[str, Any]:
    """A mission-scoped row on the project-scoped fallback source: no missionid, the
    aggregate as subject. Built from the type's fixture: since 13.0.0 (#402) no fixture
    holds one (MissionCreated, whose unresolved-Mission fixture it was, names its Mission)."""
    row = copy.deepcopy(_fixture(name)["input"])
    row.pop("missionid")
    row["source"] = "/spec-kitty/projects/5c0f6f0e-3b1a-4d8e-9a55-0d7e3f2b9c11"
    row["subject"] = "041-reducer-unification"
    return row


def test_row_schema_subject_and_missionid_rules() -> None:
    lane = _validator(pc.row_schema("lane.transitioned.v2"))
    row = _fixture("lane.transitioned.v2")["input"]
    assert lane.is_valid(row)
    without_subject = {k: v for k, v in row.items() if k != "subject"}
    assert not lane.is_valid(without_subject)

    created = _validator(pc.row_schema("mission.created.v2"))
    mission_level = _fixture("mission.created.v2")["input"]
    assert created.is_valid(mission_level)
    assert not created.is_valid(dict(mission_level, subject="WP01"))
    assert not created.is_valid({k: v for k, v in mission_level.items() if k != "missionid"})
    rollback = _validator(pc.row_schema("wp.review.rolledback.v1"))
    fallback = _project_fallback("wp.review.rolledback.v1")
    assert rollback.is_valid(fallback)
    assert not rollback.is_valid(dict(fallback, missionid=mission_level["missionid"]))
    # 13.0.0 (#428): MissionClosed names its Mission, so it has no project-scoped fallback
    closed = _validator(pc.row_schema("mission.closed.v2"))
    assert not closed.is_valid(_project_fallback("mission.closed.v2"))

    project = _validator(pc.row_schema("project.initialized.v1"))
    init = _fixture("project.initialized.v1")["input"]
    assert project.is_valid(init)
    assert not project.is_valid(dict(init, subject="x"))
    assert not project.is_valid(dict(init, missionid=mission_level["missionid"]))


def test_row_schema_pins_type_and_dataschema() -> None:
    schema = pc.row_schema("wp.created.v2")
    entry = pc.get_entry("wp.created.v2")
    assert schema["properties"]["type"] == {"type": "string", "const": entry["type"]}
    assert schema["properties"]["dataschema"] == {"type": "string", "const": entry["dataschema"]}
    other = _fixture("wp.reviewer.selfapproved.v2")["input"]
    assert not _validator(schema).is_valid(other)


# ----------------------------------------------------------- legacy-row-form generation
def test_legacy_form_of_a_flat_row_puts_the_lifted_members_back() -> None:
    schema = pc.legacy_row_form_schema("lane.transitioned.v2")
    props = schema["properties"]
    assert "actorbinding" not in props and "actorbinding" not in schema["required"]
    for member in (
        "event_id",
        "at",
        "mission_slug",
        "mission_id",
        "wp_id",
        "actor",
        "execution_mode",
    ):
        assert member in props
    assert "mission_id" not in schema["required"] and "wp_id" in schema["required"]
    assert schema["additionalProperties"] is False


def test_legacy_form_constants_and_discriminators() -> None:
    annotation = pc.legacy_row_form_schema("wp.innerstate.changed.v1")
    assert annotation["properties"]["kind"] == {"const": "annotation"}
    retro = pc.legacy_row_form_schema("retrospective.skipped.v1")
    assert retro["properties"]["type"] == {"const": "RetrospectiveSkipped"}
    life = pc.legacy_row_form_schema("mission.created.v2")
    assert life["properties"]["event_type"] == {"type": "string", "const": "MissionCreated"}
    data = pc.data_schema("mission.created.v2")
    key = data["properties"].pop("idempotency_key")
    assert life["properties"]["payload"] == {
        k: v for k, v in data.items() if k not in ("$schema", "$id", "title")
    }
    # the stored key (#418, #402) is an optional envelope member beside event_id, not a payload one
    assert life["properties"]["idempotency_key"] == key
    assert "idempotency_key" not in life["required"]
    journal = pc.legacy_row_form_schema("run.completed.v2")
    assert (
        journal["properties"]["row_version"]["const"] == 1 and "row_version" in journal["required"]
    )


def test_every_payload_envelope_type_distinguishes_its_event_type() -> None:
    names = [n for n in WITH_LEGACY if pc.get_entry(n)["legacy"]["shape"] != "flat"]
    discriminators = {pc.get_entry(n)["legacy"]["discriminator_value"] for n in names}
    assert len(discriminators) == len(names)


# ------------------------------------------------------------------- the CloudEvents rules
@pytest.mark.parametrize(
    "stamp, ok",
    [
        ("2026-01-01T00:00:00+00:00", True),
        ("2026-01-01T00:00:00Z", True),
        ("2026-01-01T00:00:00.123456+02:00", True),
        ("2026-01-01", False),
        ("2026-01-01T00:00:00", False),
        ("20260101T000000Z", False),
    ],
)
def test_envelope_time_pattern(stamp: str, ok: bool) -> None:
    row = copy.deepcopy(_fixture("lane.transitioned.v2")["input"])
    row["time"] = stamp
    assert _validator(pc.row_schema("lane.transitioned.v2")).is_valid(row) is ok


@pytest.mark.parametrize(
    "clock, ok",
    [
        (0, True),
        (2**31 - 1, True),
        (2**31, False),
        (-1, False),
        (1.5, False),
        ("1", False),
        (None, False),
    ],
)
def test_envelope_clock_bounds(clock: Any, ok: bool) -> None:
    row = copy.deepcopy(_fixture("lane.transitioned.v2")["input"])
    row["lamportclock"] = clock
    assert _validator(pc.row_schema("lane.transitioned.v2")).is_valid(row) is ok


@pytest.mark.parametrize(
    "ident, ok",
    [
        ("01J0000000000000000000F001", True),
        ("01j0000000000000000000f001", False),
        ("0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b", False),
        ("01J0000000000000000000FI01", False),  # I is not Crockford base32
        ("", False),
    ],
)
def test_envelope_id_is_an_upper_case_ulid(ident: str, ok: bool) -> None:
    row = copy.deepcopy(_fixture("lane.transitioned.v2")["input"])
    row["id"] = ident
    assert _validator(pc.row_schema("lane.transitioned.v2")).is_valid(row) is ok


def test_load_does_not_need_jsonschema() -> None:
    """Loading is stdlib only; the module must not import jsonschema."""
    source = Path(pc.__file__).read_text(encoding="utf-8")
    assert "jsonschema" not in re.sub(r'""".*?"""', "", source, flags=re.S).replace("# ", "")


# --------------------------------------------------- guards added after the squad round
_COMMON_RETRO = ["schema_version", "lamport", "wp_id", "force", "execution_mode", "actorbinding"]
# Hand-listed from the real writers, for the types that have no typed model to compare with.
EXPECTED_REQUIRED: Dict[str, List[str]] = {
    "lane.transitioned.v2": ["definition", "from_lane", "to_lane"],
    "wp.innerstate.changed.v1": ["delta"],
    "wp.fact.recorded.v1": ["fact_type", "payload"],
    "retrospective.captured.v1": _COMMON_RETRO
    + [
        "findings_status",
        "record_path",
        "generator_version",
        "policy_source",
        "provenance_kind",
        "proposal_count",
        "evidence_ref_count",
    ],
    "retrospective.capturefailed.v1": _COMMON_RETRO
    + [
        "failure_category",
        "failure_message",
        "remediation_hint",
        "policy_source",
        "attempted_provenance_kind",
        "missing_artifacts",
    ],
    "retrospective.skipped.v1": _COMMON_RETRO
    + [
        "skip_reason",
        "skip_reason_source",
        "policy_source",
        "bypassed_provenance_kind",
        "would_have_attempted",
    ],
}


@pytest.mark.parametrize("name", sorted(EXPECTED_REQUIRED))
def test_required_members_of_the_types_without_a_model(name: str) -> None:
    assert sorted(pc.data_schema(name)["required"]) == sorted(EXPECTED_REQUIRED[name])


_LIFE = ["id", "time", "type"]
EXPECTED_LIFTED: Dict[str, List[str]] = {
    "lane.transitioned.v2": [
        "id",
        "time",
        "missionslug",
        "missionid",
        "subject",
        "actor",
        "executionmode",
    ],
    "wp.innerstate.changed.v1": ["id", "subject", "time", "actor"],
    "wp.fact.recorded.v1": ["id", "time", "missionslug", "missionid", "subject", "actor"],
    "retrospective.captured.v1": ["id", "time", "actor", "missionid", "missionslug"],
    "retrospective.capturefailed.v1": ["id", "time", "actor", "missionid", "missionslug"],
    "retrospective.skipped.v1": ["id", "time", "actor", "missionid", "missionslug"],
    **{name: _LIFE + ["missionid"] for name in _MISSION_LEVEL},
    # a work-package subject stays the subject (#402): the aggregate, beside the Mission's id
    "wp.created.v2": _LIFE + ["subject", "missionid"],
    "wp.reviewer.selfapproved.v2": _LIFE + ["subject", "missionid"],
    **{name: [] for name in TRANSPORT_ONLY},
}


@pytest.mark.parametrize("name", sorted(EXPECTED_NAMES))
def test_lifted_attributes_match_the_type_table(name: str) -> None:
    got = sorted(item["attribute"] for item in pc.get_entry(name)["lifted"])
    assert got == sorted(EXPECTED_LIFTED.get(name, _LIFE)), name


def _open_objects(node: Any, path: str = "") -> Iterator[str]:
    if isinstance(node, dict):
        # an if/then condition constrains members of a closed object; it declares none
        conditional = path.endswith(("/if", "/then"))
        if (
            "properties" in node
            and node.get("additionalProperties") is not False
            and not conditional
        ):
            yield path
        for key, value in node.items():
            yield from _open_objects(value, f"{path}/{key}")
    elif isinstance(node, list):
        for index, value in enumerate(node):
            yield from _open_objects(value, f"{path}/{index}")


def test_every_nested_object_is_closed_except_the_one_taken_from_a_model_that_is_open() -> None:
    open_ones = {
        (name, path) for name in EXPECTED_NAMES for path in _open_objects(pc.data_schema(name))
    }
    # ParticipantIdentity is an open model in decisionpoint.py; the schema mirrors it.
    assert open_ones == {("decision.resolved.v2", "/properties/actual_participants/items")}


def test_nested_stray_members_are_rejected() -> None:
    lane = _validator(pc.data_schema("lane.transitioned.v2"))
    review = {"reviewer": "r", "verdict": "approved", "reference": "x"}
    base = {"definition": _DEFINITION, "from_lane": "approved", "to_lane": "done"}
    assert lane.is_valid(dict(base, evidence={"review": review}))
    assert not lane.is_valid(dict(base, evidence={"review": dict(review, zz=1)}))
    assert not lane.is_valid(dict(base, evidence={"review": review, "zz": 1}))
    assert not lane.is_valid(dict(base, definition=dict(_DEFINITION, zz="1")))
    assert not lane.is_valid(
        {
            "definition": _DEFINITION,
            "from_lane": "a",
            "to_lane": "done",
            "actorbinding": {"role": None, "profile": None, "tool": None, "model": None, "zz": 1},
        }
    )


def _fact_rows() -> List[Dict[str, Any]]:
    path = (
        _ROOT.parent
        / "conformance"
        / "fixtures"
        / "status_diary"
        / "referenced"
        / "status_diary_referenced_operational_facts.jsonl"
    )
    rows = [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line]
    return [row for row in rows if row.get("kind") == "operational_fact"]


def test_the_fact_data_schema_is_the_one_the_fact_models_give() -> None:
    # One authoritative representation: the models (operational_fact.py, #379).
    import importlib.util

    script = Path(__file__).resolve().parents[1] / "scripts" / "generate_fact_data_schema.py"
    spec = importlib.util.spec_from_file_location("generate_fact_data_schema", script)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    assert pc.data_schema("wp.fact.recorded.v1") == module.build()


def test_the_mission_level_data_schemas_are_the_ones_their_models_give() -> None:
    # One authoritative representation: the payload models (#402), as for the fact row.
    import importlib.util

    script = (
        Path(__file__).resolve().parents[1] / "scripts" / "generate_mission_row_data_schemas.py"
    )
    spec = importlib.util.spec_from_file_location("generate_mission_row_data_schemas", script)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    assert set(module.TYPES) == set(_MISSION_LEVEL)
    for name in module.TYPES:
        assert pc.data_schema(name) == module.build(name), name


def test_a_mission_level_row_names_its_mission_and_carries_a_definition() -> None:
    # 13.0.0 (#402): mission_id non-null and definition required on every Mission-level
    # row; a move also records from_step (key present; null only on a step issue, never on
    # the final move: ruling of 26 Dec 2026) and event.
    for name in _MISSION_LEVEL:
        validator = _validator(pc.data_schema(name))
        data = next(f for f in _valid_fixtures() if f["type"].endswith("." + name))["input"]["data"]
        assert validator.is_valid(data), name
        assert not validator.is_valid(dict(data, mission_id=None)), name
        assert not validator.is_valid({k: v for k, v in data.items() if k != "definition"}), name
        if name in ("run.step.issued.v2", "run.completed.v2"):
            ends = name == "run.completed.v2"
            assert validator.is_valid(dict(data, from_step=None)) is not ends, name
            assert not validator.is_valid({k: v for k, v in data.items() if k != "from_step"})
            assert not validator.is_valid(dict(data, event=None)), name


def test_the_legacy_fact_form_agrees_with_the_strict_fact_model() -> None:
    # A fact row the strict model accepts is a valid legacy line, and one it refuses is not
    # (the replay also holds rows only the tolerant reader takes: unknown members, values
    # and fact types).
    from pydantic import ValidationError

    from spec_kitty_events.operational_fact import OperationalFactRow

    legacy = _validator(pc.legacy_row_form_schema("wp.fact.recorded.v1"))
    accepted = refused = 0
    for row in _fact_rows():
        try:
            OperationalFactRow.model_validate(row)
        except ValidationError:
            refused += 1
            assert not legacy.is_valid(row), row["event_id"]
        else:
            accepted += 1
            assert legacy.is_valid(row), row["event_id"]
    assert accepted >= 4 and refused >= 2


def test_only_a_progression_outcome_carries_definition() -> None:
    validator = _validator(pc.data_schema("wp.fact.recorded.v1"))
    boundary = {"fact_type": "contribution_boundary", "payload": {"contribution_id": "c1"}}
    assert validator.is_valid(boundary)
    assert not validator.is_valid(dict(boundary, definition=_DEFINITION))
    assert not validator.is_valid(dict(boundary, payload={"contribution_id": "c1", "zz": 1}))
    assert not validator.is_valid(dict(boundary, payload={"decision": "admit"}))
    progression = {
        "fact_type": "progression_outcome",
        "payload": {
            "occurrence": "landed",
            "transition": {"to": "done", "event": "land"},
            "result": "taken",
        },
    }
    assert not validator.is_valid(progression)
    assert validator.is_valid(dict(progression, definition=_DEFINITION))


def test_skipped_subtask_is_accepted() -> None:
    schema = pc.data_schema("wp.innerstate.changed.v1")
    assert _validator(schema).is_valid({"delta": {"subtasks": {"T001": "skipped", "T002": "done"}}})


def _all_nodes(node: Any) -> Iterator[Dict[str, Any]]:
    if isinstance(node, dict):
        yield node
        for value in node.values():
            yield from _all_nodes(value)
    elif isinstance(node, list):
        for value in node:
            yield from _all_nodes(value)


def test_every_date_time_has_a_pattern_that_rejects_non_timestamps() -> None:
    sources: List[Any] = [pc.data_schema(n) for n in EXPECTED_NAMES]
    sources += [pc.load_registry(), pc.envelope_schema()]
    seen = 0
    for source in sources:
        for node in _all_nodes(source):
            if node.get("format") == "date-time":
                seen += 1
                assert "pattern" in node, node
                assert re.search(node["pattern"], "2026-01-01T00:00:00+00:00")
                assert re.search(node["pattern"], "2026-01-01T00:00:00.123456Z")
                for bad in (
                    "yesterday",
                    "2026-01-01",
                    "2026-01-01T00:00:00",
                    "2026-01-01T00:00:00Z\n",
                ):
                    assert not re.search(node["pattern"], bad), bad
    assert seen > 20
    created = pc.data_schema("wp.created.v2")
    bad_row = {
        "mission_slug": "m",
        "wp_id": "WP01",
        "wp_title": "t",
        "actor": "a",
        "created_at": "yesterday",
    }
    assert not _validator(created).is_valid(bad_row)


@pytest.mark.parametrize("attribute", ["id", "nodeid", "missionid", "source", "time"])
def test_a_trailing_newline_is_not_accepted(attribute: str) -> None:
    row = copy.deepcopy(_fixture("lane.transitioned.v2")["input"])
    assert _validator(pc.row_schema("lane.transitioned.v2")).is_valid(row)
    row[attribute] = row[attribute] + "\n"
    assert not _validator(pc.row_schema("lane.transitioned.v2")).is_valid(row)


def test_time_fraction_is_bounded_to_nine_digits() -> None:
    row = copy.deepcopy(_fixture("lane.transitioned.v2")["input"])
    validator = _validator(pc.row_schema("lane.transitioned.v2"))
    row["time"] = "2026-01-01T00:00:00.123456789Z"
    assert validator.is_valid(row)
    row["time"] = "2026-01-01T00:00:00.1234567890Z"
    assert not validator.is_valid(row)


def test_mission_scoped_types_on_a_project_source_need_the_fallback_shape() -> None:
    rollback = _validator(pc.row_schema("wp.review.rolledback.v1"))
    fallback = _project_fallback("wp.review.rolledback.v1")
    assert rollback.is_valid(fallback)
    assert not rollback.is_valid({k: v for k, v in fallback.items() if k != "subject"})
    wp = _validator(pc.row_schema("wp.innerstate.changed.v1"))
    row = copy.deepcopy(_fixture("wp.innerstate.changed.v1")["input"])
    row.pop("missionid")
    row["source"] = "/spec-kitty/projects/P1"
    assert wp.is_valid(row)
    row.pop("subject")
    assert not wp.is_valid(row)
    # 13.0.0 (#402): a Mission-level row of a work-package subject names its Mission too, so it
    # has no project-scoped fallback; its subject stays the work package
    created = _validator(pc.row_schema("wp.created.v2"))
    row = copy.deepcopy(_fixture("wp.created.v2")["input"])
    assert created.is_valid(row)
    assert not created.is_valid({k: v for k, v in row.items() if k != "subject"})
    row.pop("missionid")
    row["source"] = "/spec-kitty/projects/P1"
    assert not created.is_valid(row)


def test_composed_schemas_on_disk_equal_what_the_functions_return() -> None:
    def on_disk(*parts: str) -> Any:
        return json.loads((_ROOT / "composed").joinpath(*parts).read_text(encoding="utf-8"))

    for name in EXPECTED_NAMES:
        assert on_disk("rows", f"{name}.row.schema.json") == pc.row_schema(name), name
        assert on_disk("read", f"{name}.row.schema.json") == pc.row_schema(name, profile="read"), (
            name
        )
    for name in WITH_LEGACY:
        assert on_disk("legacy", f"{name}.legacy.schema.json") == pc.legacy_row_form_schema(name), (
            name
        )
    assert len(list((_ROOT / "composed").rglob("*.json"))) == 2 * 37 + 36


def test_the_packaged_total_order_contract_is_a_copy_of_the_contract() -> None:
    repo = Path(__file__).resolve().parent.parent
    assert (_ROOT / "total-order.md").read_bytes() == (
        repo / "contracts" / "total-order.md"
    ).read_bytes()


def test_every_type_has_invalid_fixtures_in_both_forms() -> None:
    invalid = {
        json.loads(p.read_text(encoding="utf-8"))["type"]
        for p in (_ROWS / "invalid").glob("*.json")
    }
    legacy = {
        json.loads(p.read_text(encoding="utf-8"))["type"]
        for p in (_ROWS / "legacy_invalid").glob("*.json")
    }
    assert invalid == set(pc.registered_types())
    assert legacy == {pc.get_entry(name)["type"] for name in WITH_LEGACY}
