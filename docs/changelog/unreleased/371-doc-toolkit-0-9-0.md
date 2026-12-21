---
section: Changed
---

- The docs site builds on `@open-kitty/doc-toolkit` 0.9.0 (was 0.8.2), with `astro` 7.4.13
  (the toolkit's new peer floor, which leaves out the Vite releases of the dev-server advisory)
  and Node 22.23 in the `docs-build` job (#371). Each Markdown docs page now links its source file on
  GitHub, and each authored page an "Edit page" view; the schema pages that
  `scripts/schema_pages.py` generates carry `editUrl: false` and have no edit link. `llms.txt`
  opens with a version stance (the site documents `main`; where the package and service releases
  are), and `llms.txt` and `api/index.json` name the doc-kitty MCP server
  (`@open-kitty/doc-kitty-mcp`), with a note in `docs/guides/docsite.md`.
