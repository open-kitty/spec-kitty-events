// @ts-check
import { defineConfig } from 'astro/config';
import { defineDocKittyIntegrations } from '@open-kitty/doc-toolkit/config';
import { openKittyTheme } from '@open-kitty/design/doc-kitty';
import starlightOpenAPI from 'starlight-openapi';

// The docs tree lives at the repository root (../docs); this site/ project only
// renders it. GitHub Pages serves a project site under /<repo>, so BASE is that
// path. SITE and BASE can be overridden for a local preview at the domain root.
const SITE = process.env.DK_SITE ?? 'https://open-kitty.github.io';
const BASE = process.env.DK_BASE ?? '/spec-kitty-events';

export default defineConfig({
  site: SITE,
  base: BASE,
  integrations: defineDocKittyIntegrations({
    title: 'spec-kitty-events',
    description: 'The Spec Kitty event vocabulary: CloudEvents envelopes, the status-diary reducer, producer row schemas and the total order.',
    // MUST equal the site `base` above.
    base: BASE,
    // MUST equal the loader `base` in src/content.config.ts. Without it the toolkit
    // looks for site/docs and lists drafts in the sitemap.
    docsDir: '../docs',
    // docs/changelog/unreleased/ and unreleased-service/ hold changelog fragments, not pages (ADR 0005;
    // both fold into one section of CHANGELOG.md on the one v* line, #436): excluded from the
    // loader, routes, sidebar, search, sitemap, rss, llms.txt, agent API and ADR hub (toolkit ADR-0070).
    // The local gates skip them via --exclude in the validate script. Replaces the docs-site.yml rm stopgap (#181).
    exclude: ['changelog/unreleased', 'changelog/unreleased-service'],
    // The service contracts (the two ledger contracts and service-launch, #436) as API reference pages at <base>/reference/api/<label>/, each from the
    // single-file bundle staged by scripts/stage-docs-inputs.mjs (#194). Both are unreleased until the
    // first final v* tag of the line, v13.0.0; the flip rule lives in docs/api/services.md (FR-009).
    openapi: {
      renderer: starlightOpenAPI,
      specs: [
        { path: 'openapi/mission-status.yaml', label: 'mission-status', released: false },
        { path: 'openapi/mission-write.yaml', label: 'mission-write', released: false },
        { path: 'openapi/service-launch.yaml', label: 'service-launch', released: false },
      ],
    },
    // The Open Kitty look (@open-kitty/design): the shield as logo and favicon, and its typefaces.
    theme: openKittyTheme,
    markua: true,
    // Diagrams render at build time (doc-toolkit 0.6.0): Mermaid through a Playwright
    // Chromium, PlantUML through DK_PLANTUML_SERVER_URL — the mode CI builds in
    // (docs-site.yml guards it). Lacking a Chromium the toolkit falls back to client
    // rendering; see docs/guides/docsite.md for the local full-parity recipe.
    diagrams: true,
    // MUST match the loader in src/content.config.ts.
    indexBasename: ['README'],
    // A `source` link on each page to its file on GitHub. siteDir makes the ../docs
    // paths resolve to docs/… in the repository (doc-toolkit >= 0.9.0, #371).
    repository: { provider: 'github', repo: 'open-kitty/spec-kitty-events', branch: 'main', siteDir: 'site' },
    starlight: {
      // Ends in the site folder: a page's ../docs/… path then leads to docs/…. The pages
      // scripts/schema_pages.py generates opt out with `editUrl: false`.
      editLink: { baseUrl: 'https://github.com/open-kitty/spec-kitty-events/edit/main/site/' },
    },
  }),
});
