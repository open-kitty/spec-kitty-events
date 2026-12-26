"""Binds every ``mission-rows/`` feature (all ``@jvm-only``, skipped by pytest-bdd)."""

from pytest_bdd import scenarios

scenarios(".")
