# Maintainer notes (not part of the behaviour description):
# - Bound by Cucumber-JVM alone (@jvm-only): StatusReadSteps.java in service/ (the :mission-status-api runner), against the
#   read service over HTTP. Promises are indexed in tests/scenarios/status-read/PROMISES.md.

Feature: A work package's history is paged by its event_id cursor
  As Core, which reads a work package's record a page at a time
  I want every record served once, in event_id order, whatever the page size
  So that following the next cursor never skips or repeats a record

  @promise:PR-EVENTS-STATUS-READ-002 @jvm-only
  Scenario: Paging a work package's history serves every record once
    Given a Mission whose work-package ledger holds 9 transitions of 2 work packages
    When the history of "WP01" is read 2 records a page
    Then every record of "WP01" is served once, in event_id order, over 3 pages
