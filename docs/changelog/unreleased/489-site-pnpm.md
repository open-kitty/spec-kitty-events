---
section: Changed
---

- The docs site installs with pnpm instead of npm (#489). npm copied about 500 MB of libraries into every checkout
  that built the site; pnpm links them from one store on the machine, so a second checkout or worktree costs almost
  nothing. The lockfile is now `site/pnpm-lock.yaml`, with the same versions as before, and the pnpm version is the
  `packageManager` field of `site/package.json`. The services, the contracts and the published site are unchanged.
  **What to do:** only if you build the site: delete `site/node_modules`, then run `pnpm install --frozen-lockfile`
  in `site/`.
