---
section: Fixed
---

- `service/command-cli/README.md` ("How core binds it") now gives core's binary resolution order
  as core implements it at `75752b6`: the explicit path, then the pinned native (cache, offline
  asset directory or download), then the jar on Java 25, then a refusal. It no longer lists the
  `spec_kitty.service_binaries` entry point that core removed (open-kitty/spec-kitty#8366). The
  section also states that core pins only the read service today (#361).
