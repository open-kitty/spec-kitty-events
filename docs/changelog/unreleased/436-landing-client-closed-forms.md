---
section: Fixed
---

- The generated `mission-write` Python client now refuses an undeclared member on `StoredWorkPackageRow` and
  `StoredMissionRow`, as on every other closed form (#436, landing review M2). No operation reaches these two forms,
  and the generator left them open: it read their OpenAPI 3.1 `additionalProperties: false` as "any member" and kept
  unknown members in `additional_properties`. The model view in `contracts/build.gradle` now drops a closed form's
  `additionalProperties: false`, which the `disallowAdditionalPropertiesIfNotPresent` option already closes.
- Every generated client's `from_dict` now refuses an explicit `null` for an optional member the contract does not
  make nullable (an annotation's or a step's `authority`, `guard_outcomes`, a stored row's `idempotency_key`, among
  others) instead of taking it and dropping it in `to_dict` (#436, landing review). `scripts/ci/python-client/exercise.py`
  probes both.
