# Release-protection audit fixtures

Offline fixtures for `tests/test_release_protection_audit.py`. They are raw responses captured from the
GitHub REST API on 2026-11-11 for `spec-kitty/spec-kitty-events` (the repository's slug before its transfer to open-kitty). `env_service_release.json` was refreshed on
2026-12-13 for the sole-maintainer posture (#329); only `can_admins_bypass` and `prevent_self_review` changed, so
its ids and timestamps stay sanitised as before.

| File (under `live/`) | Endpoint |
|---|---|
| `environments.json` | `GET /repos/{repo}/environments` |
| `env_service_release.json` | `GET /repos/{repo}/environments/service-release` (reviewer objects lightly trimmed) |
| `deployment_branch_policies.json` | `GET /repos/{repo}/environments/service-release/deployment-branch-policies` |
| `rulesets_list.json` | `GET /repos/{repo}/rulesets` |
| `rs_main.json`, `rs_tags.json`, `rs_release_tags.json` | `GET /repos/{repo}/rulesets/{id}` |
| `releases.json` | `GET /repos/{repo}/releases?per_page=100`, reduced to `tag_name`, `prerelease`, `draft`, `author.login` and per asset `name`, `size`, `digest`, `uploader.login` |

**Not yet captured (2026-12-27, #436 WP07).** The one `v*` release line needs three settings acts the Operator
applies personally before the first `v13` tag (C-006, Q-28): a tag ruleset protecting `v*`, the `service-release`
environment's tag policy moved from `service-v*` to `v*`, and the deletion of the unused `pypi` and `testpypi`
environments. Until they are applied there is nothing to capture, so the fixtures carry them applied by hand to the
capture above: `rs_release_tags.json` is `rs_tags.json` with the name `release-tags`, the include `refs/tags/v*` and
the placeholder id `99999999` (also added to `rulesets_list.json`), `deployment_branch_policies.json` names `v*`, and
`environments.json` lists `github-pages` and `service-release` only. `release-protection-expected.json` was
regenerated from them through `normalise_settings`. The daily audit is red from the merge of #436 until the Operator
applies the three acts. Once they
are applied, refresh every file from the API as below (the ruleset's real id replaces the placeholder) and regenerate the
expected file; it must come out the same apart from that id, which it does not record.

The settings are what a `contents: read` `GITHUB_TOKEN` sees (spike runs 42997528378 and 42997732131): the
rulesets carry `bypass_actors: null`. The audit never records bypass lists, so an admin token's richer
response does not change the result.

## Refreshing

```bash
R=open-kitty/spec-kitty-events
gh api repos/$R/environments > live/environments.json
gh api repos/$R/environments/service-release > live/env_service_release.json
gh api repos/$R/environments/service-release/deployment-branch-policies > live/deployment_branch_policies.json
gh api repos/$R/rulesets > live/rulesets_list.json
gh api repos/$R/rulesets/<main-id> > live/rs_main.json
gh api repos/$R/rulesets/<tags-id> > live/rs_tags.json
gh api repos/$R/rulesets/<release-tags-id> > live/rs_release_tags.json
gh api "repos/$R/releases?per_page=100" > /tmp/releases-raw.json   # then reduce as described above
```

If an admin token returns `bypass_actors`, remove that key from the ruleset files. Regenerate
`scripts/release/release-protection-expected.json` from the refreshed files only through
`normalise_settings`; never edit it by hand. The fixtures contain no token or secret.
