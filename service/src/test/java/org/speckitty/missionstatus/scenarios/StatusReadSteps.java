package org.speckitty.missionstatus.scenarios;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.domain.wire.EventIds;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import org.speckitty.missionstatus.testsupport.http.SseClient;
import org.speckitty.missionstatus.testsupport.http.StreamRig;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Cucumber-JVM steps of {@code tests/scenarios/status-read/} (#436, landing review; the {@code :mission-status-api} runner of
 * {@code tests/scenarios/jvm-runners.json}): the read service over HTTP on port 0, over a storage directory holding one Mission whose
 * work-package ledger a scenario fills with stored transition lines. Every answer is validated against the read contract.
 */
public class StatusReadSteps {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();
  private static final Duration BOUND = StreamRig.BOUND;
  /** Each work package moves through these states, entering from none. */
  private static final List<String> STATES = List.of("claimed", "in_progress", "for_review", "approved", "done");

  private StreamRig rig;
  private final List<String> ids = new ArrayList<>();
  private final List<String> lastStates = new ArrayList<>();
  private JsonNode overview;
  private final List<String> served = new ArrayList<>();
  private int pages;

  @After
  public void stopTheService() {
    if (rig != null) rig.close();
  }

  @Given("a Mission whose work-package ledger holds {int} transitions of {int} work packages")
  public void aMissionWithTransitions(int transitions, int workPackages) {
    assertThat(transitions).as("transitions").isPositive();
    assertThat(workPackages).as("work packages").isBetween(1, transitions);
    StringBuilder ledger = new StringBuilder();
    int[] moves = new int[workPackages];
    for (int index = 0; index < transitions; index++) {
      int wp = index % workPackages;
      String from = moves[wp] == 0 ? null : STATES.get(moves[wp] - 1);
      String to = STATES.get(moves[wp]);
      moves[wp]++;
      String id = Rows.id(index + 1);
      ids.add(id);
      ledger.append(Rows.status(id, "2026-09-01T10:00:00+00:00", wpId(wp), from, to));
    }
    for (int wp = 0; wp < workPackages; wp++) lastStates.add(STATES.get(moves[wp] - 1));
    rig = StreamRig.of(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, ledger.toString())),
        StreamRig.NO_HEARTBEAT);
  }

  private static String wpId(int index) {
    return String.format("WP%02d", index + 1);
  }

  @When("the Mission's overview is read")
  public void theOverviewIsRead() {
    HttpHarness.Response response = rig.http.get("/api/v1/missions/" + Rows.ALPHA_ID);
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    assertThat(CONTRACT.validate(CONTRACT.responseSchema("/missions/{missionId}", "200", "application/json"), response.text())).isEmpty();
    overview = JSON.readTree(response.text());
  }

  @When("the history of {string} is read {int} records a page")
  public void theHistoryIsPaged(String wp, int limit) {
    String after = null;
    do {
      String query = "/api/v1/missions/" + Rows.ALPHA_ID + "/work-packages/" + wp + "/history?limit=" + limit
          + (after == null ? "" : "&after=" + after);
      HttpHarness.Response response = rig.http.get(query);
      assertThat(response.status()).as(response.text()).isEqualTo(200);
      assertThat(CONTRACT.validateWorkPackageHistory(response.text())).isEmpty();
      JsonNode page = JSON.readTree(response.text());
      assertThat(page.get("rows").size()).as("a page holds at most its limit").isLessThanOrEqualTo(limit);
      page.get("rows").forEach(item -> served.add(item.get("event_id").asString()));
      after = page.get("next").isNull() ? null : page.get("next").asString();
      pages++;
      assertThat(pages).as("the paging ends").isLessThan(1000);
    } while (after != null);
  }

  @When("the Mission's event stream is resumed from the all-zero ULID")
  public void theStreamIsResumedFromZero() {
    try (SseClient client = rig.scopedFrom(Rows.ALPHA_ID, EventIds.ZERO)) {
      assertThat(client.status()).isEqualTo(200);
      for (SseClient.Event event : client.events(ids.size(), BOUND)) {
        assertThat(event.name()).isEqualTo("row");
        assertThat(CONTRACT.validateEventData(event.name(), event.data())).isEmpty();
        served.add(event.id());
      }
      assertThat(client.next(StreamRig.QUIET)).as("no event beyond the ledger's rows").isNull();
    }
  }

  @Then("the overview counts {int} work packages and {int} transitions")
  public void theOverviewCounts(int workPackages, int transitions) {
    assertThat(overview.get("wpTotal").asInt()).isEqualTo(workPackages);
    assertThat(overview.get("transitionCount").asInt()).isEqualTo(transitions);
    int counted = 0;
    for (var count : overview.get("stateCounts").properties()) counted += count.getValue().asInt();
    assertThat(counted).as("every work package is counted in the state it holds").isEqualTo(workPackages);
    for (String state : lastStates) assertThat(overview.get("stateCounts").get(state)).as(state).isNotNull();
  }

  @Then("its stream cursor is the event_id of the ledger's last line")
  public void itsStreamCursorIsTheLastId() {
    assertThat(overview.get("streamCursor").asString()).isEqualTo(ids.getLast());
  }

  @Then("every record of {string} is served once, in event_id order, over {int} pages")
  public void everyRecordOnce(String wp, int expectedPages) {
    List<String> expected = new ArrayList<>();
    int workPackages = lastStates.size();
    for (int index = 0; index < ids.size(); index++) {
      if (wpId(index % workPackages).equals(wp)) expected.add(ids.get(index));
    }
    assertThat(expected).as("the work package's records").isNotEmpty();
    assertThat(served).containsExactlyElementsOf(expected);
    assertThat(pages).isEqualTo(expectedPages);
  }

  @Then("every row of the ledger is served once, from the first, in ledger order")
  public void everyRowFromTheFirst() {
    assertThat(served).containsExactlyElementsOf(ids);
  }
}
