---
section: Changed
---

- The contract tools now run in CI under the required `service-gate` (#436, landing review M4): a new
  `contract-tools` job of `service.yml` runs `example_check`, `layout_check`, `structure_check`, `leak_scan`,
  `enum_pin_check`, `provisional_check`, `cloudevents_check`, `gradle_pin_check`, `lint_check` (vacuum, as
  `pins.json` pins it) over the bundles, and every planted negative case (`run_negative_cases`, with the JDK, the
  pinned Gradle, vacuum and oasdiff, so none is skipped). Two baseline failures are fixed: `StatusLogRepairAck`'s
  conditional `quarantinedFile` refinements carry a description, and the `gradle_pin_check` fixtures hold the
  verification metadata where the root build keeps it. `verify_pins` is not run: it judges core's `contracts*.yml`
  workflows, which this repository does not have; `contracts/README.md` now describes what runs.
