---
section: Changed
---

- The docs site builds on `@open-kitty/doc-toolkit` 0.10.0 (was 0.9.1) and turns on page comments through the
  Open Kitty Discussions hub (#456). Its `validate` passes `--root ..`, since 0.10.0 keeps command paths inside
  the project root. Generated schema pages take no comments (`feedback: false`, written by
  `scripts/schema_pages.py`): a comment there could not reach the schema the page is rewritten from. The
  diagram cache key moves to 0.10.0 with the pin.
