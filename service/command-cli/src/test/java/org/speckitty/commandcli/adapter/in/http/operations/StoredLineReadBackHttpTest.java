package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import org.speckitty.missionstatus.domain.fold.LineDecoder;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import tools.jackson.databind.json.JsonMapper;

/**
 * No accepted write stores a line its own ledger's reader refuses (the landing review's M1): the service nests each row one level deeper
 * when it stores it ({@code {"row": ...}}), and a transition unit's annotation delta moves from the body's top into the stored row, so a body
 * the request reader accepts can make a line deeper than the line reader's nesting limit. Such a write is refused 400 REQUEST_MALFORMED and
 * appends nothing; every write accepted leaves a ledger both services read, and the next write is accepted.
 *
 * <p>The depths are the body's deepest nesting, an open member ({@code x-open}) carrying the rest, around the reader's limit. A batch
 * unit and a Mission-level row are stored shallower than they are sent, so only the standalone annotation, the operational fact and the
 * transition unit's annotation can reach past the limit; the read-back rule is the same for every route.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StoredLineReadBackHttpTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  /** The deepest body the request reader accepts; a stored line of the same depth is still read. */
  private static final int LIMIT = 500;

  private WriteRig server;

  @BeforeAll
  void start() {
    server = WriteRig.start();
  }

  @AfterAll
  void stop() throws Exception {
    server.close();
  }

  /** {@code depth} nested objects around a number: the value's own nesting depth. */
  private static String nested(int depth) {
    return "{\"a\":".repeat(depth) + "1" + "}".repeat(depth);
  }

  /** A standalone annotation whose body is {@code depth} deep: the row (1), its delta (2) and the review's own nesting. */
  private static String annotation(int depth) {
    return WriteRig.annotationRow("x", "WP01", "n").replace("{\"note\":\"n\"}", "{\"review\":" + nested(depth - 2) + "}");
  }

  /** A transition unit whose annotation delta makes the body {@code depth} deep: the body (1), the delta (2) and the review's nesting. */
  private static String unit(int depth) {
    String claim = WriteRig.referencedRow("x", "WP01", "planned", "claimed", "2026-11-07T10:00:00+00:00", false);
    return WriteRig.unitWithAnnotation(claim, "{\"review\":" + nested(depth - 2) + "}");
  }

  @ParameterizedTest
  @ValueSource(ints = {LIMIT - 3, LIMIT - 2, LIMIT - 1, LIMIT})
  void aStandaloneAnnotationIsStoredOnlyWhereItsLineReadsBack(int depth) throws Exception {
    server.seedLog(WriteRig.priorPlannedLine());

    RawClient.Reply reply = server.post("annotation", annotation(depth));

    assertWorkPackageLedgerReadsBack(reply, depth);
  }

  @ParameterizedTest
  @ValueSource(ints = {LIMIT - 3, LIMIT - 2, LIMIT - 1, LIMIT})
  void aTransitionUnitIsStoredOnlyWhereItsLinesReadBack(int depth) throws Exception {
    server.seedLog(WriteRig.priorPlannedLine());

    RawClient.Reply reply = server.post("unit", unit(depth));

    assertWorkPackageLedgerReadsBack(reply, depth);
  }

  /**
   * A Mission-level row is stored shallower than it is sent ({@code rows[i]} becomes {@code row}), so every body the request reader
   * accepts is stored and read back, an open member at the limit included.
   */
  @ParameterizedTest
  @ValueSource(ints = {LIMIT - 1, LIMIT})
  void aMissionRowWithAnOpenMemberAtTheLimitIsStoredAndReadBack(int depth) throws Exception {
    // the body (1), rows (2), the row (3), its payload (4), significance_score (5) and its nesting
    var row = (tools.jackson.databind.node.ObjectNode) JSON.readTree(MissionRows.row("SignificanceEvaluated"));
    ((tools.jackson.databind.node.ObjectNode) row.get("payload")).set("significance_score", JSON.readTree("{\"s\":" + nested(depth - 5) + "}"));
    RawClient.Reply reply = server.post("mission-rows", MissionRows.body(JSON.writeValueAsString(row)));

    assertThat(reply.status()).as(reply.body()).isEqualTo(201);
    for (String line : Files.readAllLines(server.missionLedger(), StandardCharsets.UTF_8)) {
      assertThat(LineDecoder.mission(line.getBytes(StandardCharsets.UTF_8))).isInstanceOf(StoredLine.Stored.class);
    }
    assertThat(server.post("mission-rows", MissionRows.body(MissionRows.row("SignificanceEvaluated"))).status()).isEqualTo(201);
  }

  private void assertWorkPackageLedgerReadsBack(RawClient.Reply reply, int depth) throws Exception {
    String after = Files.readString(server.log());
    if (depth < LIMIT) {
      assertThat(reply.status()).as("a line one level deeper than the body still reads back: %s", reply.body()).isEqualTo(201);
    } else {
      assertThat(reply.status()).as("its stored line would be deeper than the line reader reads: %s", reply.body()).isEqualTo(400);
      assertThat(JSON.readTree(reply.body()).get("code").asString()).isEqualTo("REQUEST_MALFORMED");
      assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
      assertThat(after).as("nothing is appended").isEqualTo(WriteRig.priorPlannedLine());
    }
    List<String> lines = after.lines().toList();
    for (String line : lines) {
      assertThat(LineDecoder.workPackage(line.getBytes(StandardCharsets.UTF_8))).as("every stored line reads back").isInstanceOf(StoredLine.Stored.class);
    }
    assertThat(server.post("annotation", WriteRig.annotationRow("x", "WP01", "later")).status())
        .as("the ledger still takes writes").isEqualTo(201);
  }
}
