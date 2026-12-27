# Maintainer notes (not part of the behaviour description):
# - Bound by Cucumber-JVM alone (@jvm-only): StatusReadSteps.java in service/ (the :mission-status-api runner), against the
#   read service over HTTP. Promises are indexed in tests/scenarios/status-read/PROMISES.md.

Feature: The overview of a Mission is folded from its work-package ledger
  As Core, which reads where a Mission's work packages stand
  I want the overview to count the work packages by the state their rows fold to, and to name where the stream resumes
  So that I can show the Mission's progress and follow it from there

  @promise:PR-EVENTS-STATUS-READ-001 @jvm-only
  Scenario: The overview counts the work packages and names the last line as the stream cursor
    Given a Mission whose work-package ledger holds 5 transitions of 2 work packages
    When the Mission's overview is read
    Then the overview counts 2 work packages and 5 transitions
    And its stream cursor is the event_id of the ledger's last line
