---
title: "Consumer contract: mission dossier events (v2.4.0)"
description: "Archived 2.4.0 dossier event contract (sections 1-6), plus the current review-rejection backward-transition family (section 7)."
doc_status: active
updated: 2026-12-25T00:00:00Z
type: API
kind: Reference
tags: [dossier, contract, backward-transitions]
---

# Consumer Contract: Mission Dossier Events — v2.4.0

> Archived historical document.
>
> This page describes the pre-cutover `2.4.0` dossier contract and is not
> current consumer guidance for `spec-kitty-events` `3.0.0`.
>
> The canonical live contract now uses the `3.0.0` cutover artifact, fail-closed
> validation, and canonical mission taxonomy. In particular, public live
> contracts should not treat `feature_slug` or `mission_key` as canonical
> mission-domain fields.

**Status**: Archived historical reference only.
**Package**: `spec-kitty-events==2.4.0`

---

## 1. Event Types

| Event Type | Constant | Description |
|---|---|---|
| `MissionDossierArtifactIndexed` | `MISSION_DOSSIER_ARTIFACT_INDEXED` | An artifact has been indexed into the dossier |
| `MissionDossierArtifactMissing` | `MISSION_DOSSIER_ARTIFACT_MISSING` | An expected artifact was not found |
| `MissionDossierSnapshotComputed` | `MISSION_DOSSIER_SNAPSHOT_COMPUTED` | A deterministic snapshot of dossier state was computed |
| `MissionDossierParityDriftDetected` | `MISSION_DOSSIER_PARITY_DRIFT_DETECTED` | A parity drift was detected between snapshots |

All four types are members of `DOSSIER_EVENT_TYPES` (frozenset).

---

## 2. Required Fields per Event Type

### MissionDossierArtifactIndexed

| Field | Type | Required | Notes |
|---|---|---|---|
| `namespace` | `LocalNamespaceTuple` | yes | 5-tuple + optional step_id |
| `artifact_id` | `ArtifactIdentity` | yes | Carries artifact_class |
| `content_ref` | `ContentHashRef` | yes | Hash + algorithm |
| `indexed_at` | `str` (ISO 8601) | yes | |
| `provenance` | `ProvenanceRef` | no | |
| `step_id` | `str` | no | Per-artifact step context |
| `supersedes` | `ArtifactIdentity` | no | Prior version identity |
| `context_diagnostics` | `Dict[str, str]` | no | |

### MissionDossierArtifactMissing

| Field | Type | Required | Notes |
|---|---|---|---|
| `namespace` | `LocalNamespaceTuple` | yes | |
| `expected_identity` | `ArtifactIdentity` | yes | Path + class of missing artifact |
| `manifest_step` | `str` | yes | `"required_always"` or step_id |
| `checked_at` | `str` (ISO 8601) | yes | |
| `last_known_ref` | `ProvenanceRef` | no | |
| `remediation_hint` | `str` | no | |
| `context_diagnostics` | `Dict[str, str]` | no | |

### MissionDossierSnapshotComputed

| Field | Type | Required | Notes |
|---|---|---|---|
| `namespace` | `LocalNamespaceTuple` | yes | manifest_version lives here only |
| `snapshot_hash` | `str` | yes | Hex-encoded deterministic hash |
| `artifact_count` | `int` (≥0) | yes | |
| `anomaly_count` | `int` (≥0) | yes | |
| `computed_at` | `str` (ISO 8601) | yes | |
| `algorithm` | `AlgorithmT` | no | Absent means none recorded. Up to 12.x the reducer's `SnapshotSummary` substituted `"sha256"`; since 13.0.0 it keeps `None` (#397) |
| `context_diagnostics` | `Dict[str, str]` | no | |

### MissionDossierParityDriftDetected

| Field | Type | Required | Notes |
|---|---|---|---|
| `namespace` | `LocalNamespaceTuple` | yes | |
| `expected_hash` | `str` | yes | |
| `actual_hash` | `str` | yes | |
| `drift_kind` | `DriftKindT` | yes | See allowed values below |
| `detected_at` | `str` (ISO 8601) | yes | |
| `artifact_ids_changed` | `Tuple[ArtifactIdentity, ...]` | no | |
| `rebuild_hint` | `str` | no | |
| `context_diagnostics` | `Dict[str, str]` | no | |

**DriftKindT values**: `"artifact_added"`, `"artifact_removed"`, `"artifact_mutated"`, `"anomaly_introduced"`, `"anomaly_resolved"`, `"manifest_version_changed"`

---

## 3. Namespace Identity

Namespace identity is a **5-tuple**:

```
(project_uuid, feature_slug, target_branch, mission_key, manifest_version)
```

`step_id` is **NOT** part of namespace identity. It is optional per-event context. When a stream contains events with multiple distinct `step_id` values, the reducer normalizes `namespace.step_id` to `None` in the output state.

The reducer raises `NamespaceMixedStreamError` if events span multiple 5-tuple namespaces.

---

## 4. Content Constraint

Dossier events carry **hash and provenance references only** — no markdown body content. The `content_ref` field contains a hex-encoded content hash, algorithm identifier, and optional size/encoding metadata. Actual file content is never embedded in event payloads.

---

## 5. Payload Shape Freeze

The field schemas defined above are **frozen for the v2.4.0 release wave**. No further field additions, removals, or type changes will occur within this version. Consumers can depend on these shapes without risk of churn.

Breaking changes (field removal, type change, namespace identity mutation) require a semver major bump per SyncLaneV1 mapping rules (historical: the sync-lane mappings were removed in 13.0.0, #382).

---

## 6. Upgrade Instructions

### Install

```bash
pip install "spec-kitty-events==2.4.0"
```

### Verify installation

```python
from spec_kitty_events.dossier import (
    DOSSIER_EVENT_TYPES,
    reduce_mission_dossier,
    MissionDossierState,
    LocalNamespaceTuple,
)

# Confirm all 4 event types present
assert len(DOSSIER_EVENT_TYPES) == 4
```

### Verify reducer against canonical fixture

```python
import json
from importlib.resources import files

from spec_kitty_events.conformance import load_replay_stream
from spec_kitty_events.dossier import reduce_mission_dossier
from spec_kitty_events.models import Event

# Load and reduce happy-path fixture
raw = load_replay_stream("dossier-replay-happy-path")
events = [Event(**e) for e in raw]
state = reduce_mission_dossier(events)

# Load canonical expected output
fixture_path = (
    files("spec_kitty_events.conformance.fixtures.dossier.replay")
    / "canonical_output_snapshot.json"
)
expected = json.loads(fixture_path.read_text())

# Compare
assert state.model_dump(mode="json") == expected, "Reducer output does not match canonical snapshot"
```

> **Since `13.0.0`** (spec-kitty-events#397) `MissionDossierState` has no `parity_status` and the
> canonical snapshot carries none. The state holds recorded facts only: `latest_snapshot` (the
> latest `MissionDossierSnapshotComputed`, as recorded) and `drift_history` (every
> `MissionDossierParityDriftDetected`, in order). Up to 12.x the reducer derived a verdict:
> `drifted` once any drift was recorded, even before a later snapshot, `clean` with a snapshot and
> no drift, `unknown` otherwise. A consumer that needs a verdict draws it from those facts under its
> own rules.

### Downstream repo integration

Both downstream repos should:
1. Add `spec-kitty-events>=2.4.0,<3.0.0` to their dependencies
2. Import and use the `reduce_mission_dossier()` reducer for event processing
3. Run the canonical fixture verification above as a CI smoke test

---

## 7. Backward Transitions: The Review-Rejection Family

The **review-rejection transition family** is the named set of backward
lane transitions that return a work package to `planned` in
`WPStatusChanged` events:

| `from_lane`   | `to_lane` | core edge | `force` |
|---------------|-----------|-----------|---------|
| `in_progress` | `planned` | yes | not needed |
| `in_review`   | `planned` | yes | not needed |
| `approved`    | `planned` | yes | not needed |
| `for_review`  | `planned` | no  | required |

These transitions arise from user-deliberate rewinds in the work-package
lifecycle — most commonly a review rejection that returns a WP to `planned`
for re-implementation. They are not infrastructure events and they are not
graph errors.

> **Since `13.0.0` the package does not judge these moves** (spec-kitty-events#394).
> `validate_transition` is removed, and `conformance.validate_event` checks a
> `WPStatusChanged` payload's form only. The "core edge" and "force" columns
> describe core's lane machine, which decides legality; the package records
> any well-formed member, forced or not (see `COMPATIBILITY.md`, `13.0.0`).

### Core's rules for the family

These are core's rules, applied by core's lane machine when it writes. Since
`13.0.0` the package no longer enforces them: `conformance.validate_event`
accepts any well-formed member, forced or not, and `reduce_status_events`
applies any member whose `from_lane` continues the lane held.

Core treats three members as edges of its lane machine, valid without
`force`, on the evidence its own guards ask for:

- `in_progress → planned`: a non-empty `reason`.
- `in_review → planned`: a non-empty `review_ref`.
- `approved → planned`: a non-empty `review_ref`.

`for_review → planned` is not a core edge. Core refuses it unforced; its
valid form there is `force = True` with a non-empty `reason`. The package
records `force` and `reason` as written and requires neither (Operator ruling,
2026-12-25): the `reason` rule is core's write policy.

Core accepts a forced member with a `reason` and no `review_ref`, so logs
written while every member needed `force` replay unchanged.

Recommended `reason` shape for a forced member:

```
backward rewind: <from_lane> -> <to_lane>[: <feedback-ref>]
```

- `<from_lane>` / `<to_lane>` are the state names as written (open names under the row's
  `definition` since `13.0.0`).
- `<feedback-ref>` is optional. When present, the recommended URI shape is
  `feedback://<mission-slug>/<wp-id>/<timestamp>-<hash>.md`.

The wire payload shape is otherwise unchanged from
`StatusTransitionPayload`. No new fields, no removed fields.

### Why core does not require `force` for the edge members

`force` is the break-glass override. Core uses it to bypass its edge check.
Up to `13.0.0` a forced transition also skipped the status diary's `from_lane`
continuity check, so a stale forced `approved → planned` arriving after
`approved → done` reopened the completed WP. Since #396 no row is exempt: the
diary reports any discontinuous row, forced or not. Core's write authority has
always accepted the three edges unforced, and the status-transition parity
corpus acknowledges them.

### Relationship to `ReviewRollback`

`ReviewRollbackPayload` (declared in `src/spec_kitty_events/lifecycle.py`)
is a **mission-level** event recording the higher-level intent of a review
rejection (`mission_id`, `review_ref`, `target_phase`, `affected_wp_ids`,
`actor`). It is NOT a substitute for the per-WP `WPStatusChanged` events
in the family. The two are complementary records:

- `ReviewRollback` = "the mission rolled back to phase X because of review
  Y, affecting WPs [A, B, C]".
- `WPStatusChanged` per affected WP = "WP-A moved from
  `in_review` to `planned` as part of that rollback".

A projection that wants both views reduces both event streams. A log can
hold only the per-WP `WPStatusChanged` events when no mission-level rollback
occurred (e.g. a single reviewer rejecting a single WP).

### No bootstrap-planned rule

Up to `13.0.0`, `is_bootstrap_planned_event()` singled out a forced `* → planned` row with
`from_lane = None` as an initialize-only seed. It is removed (#396): every row carries
`definition`, a work package's first row has `from_lane = null`, and a later such row is
discontinuous and reported like any other.

### Forward-transition guards unaffected

Forward-transition guard semantics — including but not limited to
`planned → claimed`, `in_progress → for_review`, `in_review → approved` —
are unchanged by this contract section. They are core's to enforce; the
package checks only the payload's form, including that it carries `definition`
(#396); `force` and `reason` are recorded as written, and no state name requires evidence.

### Conformance fixtures

| Manifest id | Path | Purpose |
|---|---|---|
| `wp-review-rejection-cycle-replay` | `src/spec_kitty_events/conformance/fixtures/edge_cases/replay/wp_review_rejection_cycle.jsonl` | Full lifecycle replay stream including one review-rejection round-trip (`planned → claimed → in_progress → for_review → in_review → planned → claimed → in_progress → for_review → in_review → approved`). |

Sibling missions cite these by manifest id when authoring regression
tests.

### Cross-references

- Mirror section: `src/spec_kitty_events/status.py` module docstring —
  "Review-Rejection Transition Family".
- Pydantic model: `StatusTransitionPayload`.
- Mission-level rollback event: `ReviewRollbackPayload`
  (`src/spec_kitty_events/lifecycle.py`).
- Planning issue: `Priivacy-ai/spec-kitty-planning#16`.
