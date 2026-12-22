# Op 01MAF962: align Events' issue labels with the shared five-repository taxonomy

Date: 22 Dec 2026. Authority: the Operator's five-repository label ruling (22 Dec), and his confirmation in the
triage session of the exact change list below. The shared set is the one in Core's
`docs/development/how-to/manage-issue-tracker.md` at fc3e523.

## Kind labels migrated to native issue types (56 issues, 0 failures)

| Label | Native type | Issues |
|---|---|---|
| `bug` | Bug | 7 |
| `type:fix` | Bug | 7 |
| `type:feature` | Feature | 23 |
| `type:finding` | Task | 10 |
| `enhancement` | Feature | 9 |

`status:claimed` was removed from closed #92 and not replaced. Before any definition was deleted, a full scan
confirmed that no issue or PR still carried a retired label.

## Definitions

- Deleted: `bug`, `enhancement`, `type:feature`, `type:finding`, `type:fix`, `status:claimed`.
- Created: `home:core`, `home:charter`, `home:open-packs`, `home:events`, `home:wayfinder`; the six `triage:*`;
  `status:deferred`; `pr:p0-repro`; `follow-up`.
- Aligned: the descriptions of `priority:P0`–`P3` and `status:triage`/`ready`/`blocked` now use Core's wording.
  Their colours, and that of `domain:events` (now 1D76DB), are taken from Open Packs, because Core's guide gives
  no colours.

## Untouched

- Labels the workflows and tests read: `pr:pause-ci`, `squad:passed`, `squad:exhausted`.
- All other Events-local labels.
- `documentation`, `duplicate`, `invalid`, `wontfix`, `question` and `help wanted`. Core's guide retires all of
  these except `duplicate`; they are listed for a later decision.

No workflow, test, doc or issue template referenced any label that was deleted.
