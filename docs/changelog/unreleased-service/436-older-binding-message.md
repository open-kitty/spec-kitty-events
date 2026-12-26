---
section: Fixed
---

- A state directory bound by a development build before #434 (`binding.json` with a root and a storage directory but no service) still exits 3 with `STATE_DIR_ROOT_MISMATCH`, but now says so and advises removing the stale state directory or pointing `--state-dir` at a new one; before, it advised starting again with the same flags, which cannot succeed (#436, from the review of #442). Nothing migrates such a binding.
