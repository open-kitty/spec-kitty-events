---
section: Fixed
---

- The client-wheel packer (`scripts/release/python-client-wheel.py`) runs at the declared Python 3.10 floor: below 3.11 it reads TOML with `tomli`, declared as a dev dependency for those versions (#447). Its release-gate tests in `tests/test_service_workflows.py` and `tests/test_python_client_wheel.py` now run at the floor that `ci.yml`'s `suite` uses, where 18 had failed since 25 Dec 2026. The release workflows keep running it with the runner's Python 3.12, unchanged.
