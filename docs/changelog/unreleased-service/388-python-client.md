---
section: Added
---

- Each release publishes a Python client generated from each service contract, as a wheel with its `.sha256` (#388,
  Operator decision of 2026-12-24): `openkitty_events_mission_status_client-<version>-py3-none-any.whl` and
  `openkitty_events_mission_write_client-<version>-py3-none-any.whl` (distributions
  `openkitty-events-mission-status-client`, `openkitty-events-mission-write-client`), and the launch client of
  #436's `service-launch` entry. Core installs them in place of its hand-written `write_service_protocol.py` shapes
  ([ADR-0002](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0002-events-domain-owns-its-services.md),
  amended 2026-12-24). Consumer guide:
  [Python client of the services](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/guides/python-client.md).
  The wheels are on no package index and never on PyPI.
  - A wheel is versioned with its contract's `info.version` in PEP 440 form, which is the release version
    (`13.0.0-rc.1` is `13.0.0rc1`). The asset table of
    [ADR-0003](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0003-gradle-build-and-service-release-line.md)
    lists them; `SHA256SUMS`, the attestation and the publish job cover them as every other asset.
  - A wheel's name does not identify its bytes. They depend on the contract and also on the generator pin, the
    templates and model view in `contracts/build.gradle`, the generator options, the packer and `LICENSE`. Identify
    a client by the release tag and the wheel's sha256, and reinstall when the pin moves
    (`pip install --force-reinstall` or a fresh virtual environment). Within one commit the build is reproducible:
    CI packs the wheels twice on Linux and requires the same bytes; that is not guaranteed across generator
    versions.
  - A release refuses any contract whose `info.version` ends in `-SNAPSHOT`, with `SNAPSHOT_RELEASE_REFUSED`, in
    the gate of the tag run and the rehearsal before anything is built, and again when the assets are assembled
    (Operator decision of 2026-12-24, "Finalise contracts on release"), so a snapshot's wheel is never published.
  - Generated from the released bundle by `./gradlew :contracts:pythonClient_<module>` with the
    openapi-generator Gradle pins and Charter's Python options, and packed with the standard library only by
    `scripts/release/python-client-wheel.py`. What the clients refuse and keep (closed forms and enums refused,
    open objects and open enums kept) is #436's entry and the guide's.
  - No generated type name is numbered: each titled object schema of the bundle is one class named after its
    title. The generator is given a model view of the bundle (`pythonClientView_<module>`) with each such schema
    once under its title; two occurrences that differ in substance fail the build until the contract gives one a
    distinct title. The packer refuses a client with a model class whose name ends in a digit
    (`NUMBERED_MODEL_NAME`).
  - `service.yml`'s `gradle` job generates the clients twice and requires the same wheel bytes, installs them
    offline over hashed, pinned requirements (`scripts/ci/python-client/requirements.txt`) and drives the jars it
    built through them (`scripts/ci/python-client/check.sh`). `scripts/release/service-release-assets.sh` runs
    `python-client-wheel.py verify` on each wheel for its bundle's version: its file name and version, METADATA
    and WHEEL, a self-consistent RECORD and no numbered class name. That the wheel was generated from the bundle
    rests on the release run's artifacts and attestation.
