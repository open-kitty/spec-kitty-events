# Maintainer notes (not part of the behaviour description):
# - FR-037 and SC-012 on the Mission route (#436, WP08): a keyed write is recognised from the ledger alone.
# - Bound by Cucumber-JVM alone (@jvm-only): MissionRowSteps.java in service/command-cli, against the write service over
#   HTTP. Promises are indexed in tests/scenarios/mission-rows/PROMISES.md.

Feature: A keyed Mission write is recorded once, however often it is retried
  As Core, which may lose the answer to a write and send it again
  I want a retry under the same Idempotency-Key to find the write it repeats
  So that each row of one logical write is recorded exactly once

  @promise:PR-EVENTS-MISSION-ROWS-004 @jvm-only
  Scenario: A retry after a lost response is answered as the first write was
    Given a Mission write of two rows acknowledged under an Idempotency-Key
    When the same rows are written again under the same key
    Then the answer is the first acknowledgement, byte for byte
    And nothing is appended to the Mission's ledger

  @promise:PR-EVENTS-MISSION-ROWS-005 @jvm-only
  Scenario: The same key with other rows is refused
    Given a Mission write of two rows acknowledged under an Idempotency-Key
    When other rows are written under the same key
    Then the write is refused with IDEMPOTENCY_KEY_REUSED
    And nothing is appended to the Mission's ledger
