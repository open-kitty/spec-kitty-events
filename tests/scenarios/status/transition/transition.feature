# Maintainer notes (not part of the behaviour description):
# - Driven by conformance/status_transition_parity/ (cases/, case.schema.json, unreachable.json).
# - TRANSITION-004 to -006 pinned the Python package's validate_transition edge graph against the
#   corpus; 13.0.0 removed validate_transition and the 12.x lane rules from the package (#394:
#   lane legality is core's and the Charter's), and those promises with it.
# - PR-EVENTS-STATUS-TRANSITION-007 applies a request to a prior log, which only the services
#   (service/command-cli, service/event-log) do, so it is JVM-only (operator ruling on #289): bound
#   by Cucumber-JVM against command-cli's authority (TransitionSteps.java; the :command-cli runner
#   of tests/scenarios/jvm-runners.json), over the domain-layer cases. The later-layer cases
#   (replay, log decoding, Mission discovery) need the HTTP service: ProtocolCorpusTest runs them.
# - Promises are indexed in tests/scenarios/status/PROMISES.md.

Feature: A status transition is acknowledged or refused as the parity corpus pins
  As a binding that writes status transitions
  I want the same acknowledgements and the same refusals as every other binding
  So that a transition one binding acknowledges is never refused by another

  @promise:PR-EVENTS-STATUS-TRANSITION-001
  Scenario: Every parity case is well formed
    Given every status-transition parity case
    Then every case conforms to the corpus case schema

  @promise:PR-EVENTS-STATUS-TRANSITION-002
  Scenario: Every refusal is named from the closed vocabularies
    Given every status-transition parity case the corpus pins as a refusal
    Then every refusal pins a write-refusal code and a reason from the closed vocabularies

  @promise:PR-EVENTS-STATUS-TRANSITION-003
  Scenario: Every refusal reason is reached or explained
    Given every status-transition parity case the corpus pins as a refusal
    Then every refusal reason is reached by a case or has its cause recorded as unreachable

  @promise:PR-EVENTS-STATUS-TRANSITION-007 @jvm-only
  Scenario: The services acknowledge or refuse every request as its case pins
    Given every domain-layer status-transition parity case
    When each case's request is applied to its prior log
    Then every outcome is the acknowledgement or refusal its case pins
