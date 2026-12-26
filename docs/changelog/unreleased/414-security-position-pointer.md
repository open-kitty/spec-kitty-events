---
section: Changed
---

- `SECURITY-POSITION.md` no longer copies Spec Kitty Core's security position, which
  described Core and presented `spec-kitty-orchestrator` as an optional provider (#414).
  It points to Core's file and states this repository's own surface: a library with no
  network surface, and two services bound to `127.0.0.1` only, the write service behind
  a bearer token.
