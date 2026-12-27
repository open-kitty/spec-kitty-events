.DEFAULT_GOAL := help

.PHONY: help test-fast test-full test-floor test-gradle lint

help: ## Show available targets
	@grep -E '^[a-zA-Z_-]+:.*?## .*$$' $(MAKEFILE_LIST) | \
	  awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-20s\033[0m %s\n", $$1, $$2}'

# The Python here is development tooling only (#436, ADR-0011): the contract tools, the docs, changelog and release
# scripts and their tests. The suite is small, so no subset split is worth having.
test-fast: ## Run the tooling tests (the implementer blast-radius run)
	uv run pytest -q $(ARGS)

# test-floor runs the tooling tests on the declared tooling floor (`requires-python = ">=3.10"`): the release scripts
# run on runners whose python3 may be older than the default interpreter (scripts/release/python-client-wheel.py reads
# TOML through tomli below 3.11, #447). It uses its own UV_PROJECT_ENVIRONMENT (.venv-floor) so it never replaces the
# default-interpreter `.venv` (squad finding on PR #130).
test-floor: ## Run the tooling tests on the declared tooling floor (Python 3.10)
	UV_PROJECT_ENVIRONMENT=.venv-floor uv run --python 3.10.21 pytest -q $(ARGS)

test-full: test-floor lint test-gradle ## Run everything ci.yml's suite runs: the tooling tests on the floor and the default interpreter, lint and every Gradle module
	uv run pytest -q $(ARGS)

lint: ## Run the pinned ruff check gate, the formatter check, the changelog fragment checks and the generated-index check
	uv run ruff check .
	uv run ruff format --check .
	uv run python scripts/changelog.py check
	uv run python scripts/changelog.py guard
	uv run python scripts/docs_index.py --check
	uv run python scripts/schema_pages.py --check

# The whole Gradle build: `./gradlew verifyAll` over the services (service/) and the contracts
# (contracts/), as service.yml's gradle job runs it (#147, runbook section 5). scripts/verify_all.sh first writes the
# contract bundle outside the repository with contracts/tools/bundle.py --bundle-only and exports CONTRACT_BUNDLE and
# CONTRACT_BUNDLE_SHA256 (LC_ALL=C.UTF-8), which :mission-status-api's bundleContract requires, then runs verifyAll
# with the JDK from scripts/ensure_jdk25.sh. Part of test-full, so the CI suite covers the services and the contracts.
test-gradle: ## Build and test every Gradle module (verifyAll) with the contract bundle (JDK 25, fetched if absent)
	scripts/verify_all.sh
