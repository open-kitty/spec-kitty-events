# Maintainer notes (not part of the behaviour description):
# - Bound by Cucumber-JVM alone (@jvm-only): StatusReadSteps.java in service/ (the :mission-status-api runner), against the
#   read service over HTTP. Promises are indexed in tests/scenarios/status-read/PROMISES.md.

Feature: The event stream resumes from the point before every row
  As Core, which follows a Mission's rows as they are written
  I want a resume from the all-zero ULID to serve every row from the start
  So that a client with no cursor yet misses nothing

  @promise:PR-EVENTS-STATUS-READ-003 @jvm-only
  Scenario: A resume from the all-zero ULID serves every row of the ledger
    Given a Mission whose work-package ledger holds 4 transitions of 2 work packages
    When the Mission's event stream is resumed from the all-zero ULID
    Then every row of the ledger is served once, from the first, in ledger order
