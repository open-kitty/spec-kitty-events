---
section: Breaking
---

- Both services require `--storage-dir`, and neither has a default storage directory any more (#465). Until now they
  kept the ledgers in `<main working tree>/kitty-events`, where a branch switch in that checkout could take the
  ledgers away (`MISSION_LEDGER_NOT_FOUND` on the next write). A start without `--storage-dir` exits 2 and creates
  nothing. The recommended arrangement is a dedicated ledger worktree, which the launching client (Core) keeps open
  and commits and pushes independently of the rest of the checkout; any other directory works the same. Ledgers
  already in the old folder are not moved (ADR-0010, amendment of 2026-12-29).
