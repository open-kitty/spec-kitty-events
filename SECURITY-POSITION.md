# Security Position

This file used to hold a copy of Spec Kitty Core's security position (last
updated 2026-02-18). That text describes Core, not Events, and it presented
`spec-kitty-orchestrator` as an optional external provider. The Orchestrator is
leaving the maintained Open Kitty portfolio, and Core is withdrawing the
`orchestrator-api` it used
([open-kitty/spec-kitty#8569](https://github.com/open-kitty/spec-kitty/issues/8569)).

- **Spec Kitty Core's position:**
  [open-kitty/spec-kitty `SECURITY-POSITION.md`](https://github.com/open-kitty/spec-kitty/blob/main/SECURITY-POSITION.md).
  On 2026-12-26 that file still carried the text quoted above, from before Core's
  withdrawal of `orchestrator-api`; Core maintains it.
- **This repository:** the `spec-kitty-events` package is a library with no network
  surface. Its two services bind `127.0.0.1` only and answer to no other address;
  the write service also requires a bearer token. See the [README](README.md) and
  [`docs/api/services.md`](docs/api/services.md).

The file is kept because the local test image's `Dockerfile` copies it.
