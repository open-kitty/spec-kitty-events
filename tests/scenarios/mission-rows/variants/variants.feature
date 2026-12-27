# Maintainer notes (not part of the behaviour description):
# - Driven by the write contract's own examples: contracts/mission-write/examples/<Type>Row.*.yaml, one valid and at least
#   one invalid example per variant of MissionRow (FR-004, #436). A step names a class of example and never copies one.
# - Bound by Cucumber-JVM alone (@jvm-only): MissionRowSteps.java in service/command-cli, against the write service over
#   HTTP. Promises are indexed in tests/scenarios/mission-rows/PROMISES.md.

Feature: A Mission-level row is recorded as sent when it is of its variant's form, and refused otherwise
  As Core, which writes a Mission's rows through the Mission route
  I want every row of one of the 33 variants recorded unchanged and every other row refused
  So that the Mission's ledger holds only the rows the contract defines, as I sent them

  @promise:PR-EVENTS-MISSION-ROWS-001 @jvm-only
  Scenario: Every variant's valid example is recorded unchanged
    Given every valid example of a Mission row variant
    When each is written to its own new Mission through the Mission route
    Then every write is acknowledged with one minted event_id
    And every Mission ledger holds the row unchanged under row, beside that event_id

  @promise:PR-EVENTS-MISSION-ROWS-002 @jvm-only
  Scenario: Every variant's invalid example is refused
    Given every invalid example of a Mission row variant
    When each is written to its own new Mission through the Mission route
    Then every write is refused as malformed, naming its row
    And no Mission ledger is created

  @promise:PR-EVENTS-MISSION-ROWS-003 @jvm-only
  Scenario Outline: A retired or project-level type is no Mission row
    Given a valid Mission row whose event_type is "<type>"
    When each is written to its own new Mission through the Mission route
    Then every write is refused as malformed, naming its row
    And no Mission ledger is created

    Examples:
      | type               |
      | MissionNextInvoked |
      | ProjectInitialized |
