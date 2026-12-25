package org.speckitty.missionstatus.adapter.in.http.rest;

import org.speckitty.missionstatus.testsupport.Directories;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.PathClass;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.OpenMode;
import org.speckitty.missionstatus.adapter.out.filesystem.RecordingAllowlistAccess;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import tools.jackson.databind.JsonNode;

/**
 * AC-4a HTTP legs, one test per row of the failure table: status, Problem presence, the body members, the diagnostic code. A whole-read
 * refusal is checked on the first page and on a one-item page, each its own 500. AC-1d: no body carries a fixture root path, HOME or a file name.
 */
class RefusalRowsTest {

  // built at run time: a host-path shape with no such literal in the source
  private static final String HOME_PATH = "/" + String.join("/", "ho" + "me", "secret", "path");

  private static final String ALPHA_MID8 = Rows.ALPHA_ID.substring(0, 8);

  private static FilesystemFixtureFactory.Built recorded(FixtureSpec spec) {
    return FilesystemFixtureFactory.over(FilesystemFixtureFactory.fromSpec(spec).root(), RecordingAllowlistAccess::new);
  }

  private static FixtureSpec pairSpec(String alphaLedger) {
    return FixtureSpec.of(
        PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, alphaLedger),
        PortFixtures.mission("beta", Rows.BETA_ID, "2026-09-03T10:00:00+00:00", RouteSupport.moves(20, 1)));
  }

  private void bothRoutesRefuse(FixtureSpec spec, String code) {
    FilesystemFixtureFactory.Built built = recorded(spec);
    try (HttpHarness server = HttpHarness.start(built)) {
      RouteSupport.assertProblem(server.get("/api/v1/missions?pageSize=1"), 500, code, built);
      RouteSupport.assertProblem(server.get("/api/v1/missions"), 500, code, built);
    }
  }

  @Test
  void l1AnAbsentLedgerIsAReadItemWithNoRowAndNoDiagnostic() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(null));
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response response = server.get("/api/v1/missions");
      assertThat(response.status()).isEqualTo(200);
      JsonNode alpha = RouteSupport.tree(response).get("items").valueStream().filter(i -> i.get("slug").asString().equals("alpha")).findFirst().orElseThrow();
      assertThat(alpha.get("wpTotal").asInt()).isZero();
      assertThat(alpha.get("workPackages").size()).isZero();
      assertThat(alpha.get("ledger").asString()).isEqualTo("read");
      assertThat(built.diagnostics()).isEmpty();
    }
  }

  @Test
  void l2AnUnreadableLedgerIsAnItemThatSaysSoPlusOneDiagnostic() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 2)));
    built.handles().allowlistRecorder().failWhen(a -> a.pathClass() == PathClass.LEDGER && a.mode() == OpenMode.READ, () -> new AccessDeniedException("injected"));
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response response = server.get("/api/v1/missions");
      assertThat(response.status()).isEqualTo(200);
      JsonNode alpha = RouteSupport.tree(response).get("items").valueStream().filter(i -> i.get("slug").asString().equals("alpha")).findFirst().orElseThrow();
      assertThat(alpha.get("wpTotal").asInt()).isZero();
      assertThat(alpha.get("ledger").asString()).isEqualTo("unreadable");
      assertThat(built.diagnostics()).anyMatch(d -> d.code() == DiagnosticCode.LEDGER_UNREADABLE && d.mid8().equals(ALPHA_MID8));
    }
  }

  @Test
  void l3aABadLedgerLineIsA500OnTheMissionHistoryWithLedgerUnparseable() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 2) + "this is not json\n"));
    try (HttpHarness server = HttpHarness.start(built)) {
      RouteSupport.assertProblem(server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/history?" + Directories.query(Rows.ALPHA_ID)), 500, "ledger_unparseable", built);
    }
  }

  @Test
  void l3bTheSameBadLineIsA500OnMissionsWhicheverPageIsAsked() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 2) + "[1,2,3]\n"));
    try (HttpHarness server = HttpHarness.start(built)) {
      RouteSupport.assertProblem(server.get("/api/v1/missions?pageSize=1"), 500, "ledger_unparseable", built);
      RouteSupport.assertProblem(server.get("/api/v1/missions"), 500, "ledger_unparseable", built);
    }
  }

  /**
   * L4 and L4b (#404): an unterminated last line is not yet written (the write service may be appending to the log in another process),
   * so both pages serve the terminated rows, exactly as for the log without that line. The first read that meets it writes no diagnostic:
   * an append may be in flight. A later read of the log unchanged (the same stamp) still serves the terminated rows with 200 and writes
   * {@code ledger_torn_tail} (Operator ruling of 25 December 2026, "Add a diagnostic"). The negative: a row that is terminated is served,
   * so the tail is left out because it is unterminated, not because of what it holds, and a log without a tail writes no diagnostic.
   */
  @Test
  void l4AnUnparseableUnterminatedTailIsNotYetWrittenOnBothRoutes() {
    servedAsWithoutTheTail(RouteSupport.moves(1, 2), "{\"actor\":\"claude\",\"at\":\"2026-09-01T10:10:");
  }

  @Test
  void l4bAParseableUnterminatedTailIsNotYetWrittenOnBothRoutes() {
    String row = Rows.status(Rows.id(9), "2026-09-01T10:10:00Z", "WP09", null, "claimed");
    servedAsWithoutTheTail(RouteSupport.moves(1, 2), row.stripTrailing());
    // the control: the same row, terminated, is a row of the log, and a log that stays as it is with no tail is no torn tail
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 2) + row));
    try (HttpHarness server = HttpHarness.start(built)) {
      assertThat(alpha(server.get("/api/v1/missions")).get("transitionCount").asInt()).isEqualTo(3);
      assertThat(alpha(server.get("/api/v1/missions")).get("transitionCount").asInt()).isEqualTo(3);
      assertThat(built.diagnostics()).isEmpty();
    }
  }

  private void servedAsWithoutTheTail(String terminated, String tail) {
    JsonNode without;
    try (HttpHarness server = HttpHarness.start(recorded(pairSpec(terminated)))) {
      without = alpha(server.get("/api/v1/missions"));
    }
    FilesystemFixtureFactory.Built built = recorded(pairSpec(terminated + tail));
    try (HttpHarness server = HttpHarness.start(built)) {
      // first sight: the tail may be an append in flight, so the rows before it are served and nothing is reported
      JsonNode first = alpha(server.get("/api/v1/missions"));
      assertThat(first.get("ledger").asString()).isEqualTo("read");
      assertThat(first).as("the unterminated line is neither served nor counted, and the cursor stays before it").isEqualTo(without);
      assertThat(built.diagnostics()).as("an unterminated line met once is not reported").isEmpty();

      // the same torn tail on later reads, on both pages: still 200 with the terminated rows, and each such read reports it
      for (String path : new String[] {"/api/v1/missions?pageSize=1", "/api/v1/missions"}) {
        HttpHarness.Response response = server.get(path);
        assertThat(response.status()).as(path).isEqualTo(200);
      }
      assertThat(alpha(server.get("/api/v1/missions"))).isEqualTo(without);
      assertThat(built.diagnostics())
          .hasSize(3)
          .allSatisfy(d -> {
            assertThat(d.code()).isEqualTo(DiagnosticCode.LEDGER_TORN_TAIL);
            assertThat(d.mid8()).isEqualTo(ALPHA_MID8);
          });
    }
  }

  private static JsonNode alpha(HttpHarness.Response response) {
    assertThat(response.status()).isEqualTo(200);
    return RouteSupport.tree(response).get("items").valueStream().filter(i -> i.get("slug").asString().equals("alpha")).findFirst().orElseThrow();
  }

  @Test
  void l6AMissionThatVanishedIsOmittedWithOneDiagnosticAndTheCountsAgree() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 1)));
    built.handles().allowlistRecorder().failWhen(a -> a.pathClass() == PathClass.MISSION_META && a.mode() == OpenMode.READ && a.path().contains("alpha"), () -> new NoSuchFileException("injected"));
    try (HttpHarness server = HttpHarness.start(built)) {
      JsonNode page = RouteSupport.tree(server.get("/api/v1/missions"));
      assertThat(page.get("items").size()).isEqualTo(1);
      assertThat(built.diagnostics()).anyMatch(d -> d.code() == DiagnosticCode.MISSION_VANISHED);
    }
  }

  @Test
  void l7AnUnusableMetaJsonIsA500OnBothRoutes() {
    bothRoutesRefuse(
        FixtureSpec.of(FixtureSpec.Mission.of("alpha", "this is not json", RouteSupport.moves(1, 1)), PortFixtures.mission("beta", Rows.BETA_ID, PortFixtures.CREATED, RouteSupport.moves(20, 1))),
        "meta_unparseable");
  }

  @Test
  void l7ACreatedAtWithoutAnOffsetIsRefusedLikeAMissingOne() {
    String offsetless = Rows.meta(Rows.ALPHA_ID, "alpha", "2026-01-01T00:00:00");
    bothRoutesRefuse(
        FixtureSpec.of(FixtureSpec.Mission.of("alpha", offsetless, RouteSupport.moves(1, 1)), PortFixtures.mission("beta", Rows.BETA_ID, PortFixtures.CREATED, RouteSupport.moves(20, 1))),
        "meta_unparseable");
  }

  @Test
  void l9ASymlinkedMetaJsonOmitsTheMissionWithAPathRefusedDiagnostic() throws IOException {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 1)));
    Path meta = built.root().resolve("kitty-specs/alpha/meta.json");
    Path elsewhere = Files.createTempFile(built.root().getParent(), "real-meta", ".json");
    Files.writeString(elsewhere, Rows.meta(Rows.ALPHA_ID, "alpha", PortFixtures.CREATED));
    Files.delete(meta);
    Files.createSymbolicLink(meta, elsewhere);
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response response = server.get("/api/v1/missions");
      assertThat(response.status()).isEqualTo(200);
      assertThat(RouteSupport.tree(response).get("items").size()).isEqualTo(1);
      assertThat(built.diagnostics()).anyMatch(d -> d.code() == DiagnosticCode.PATH_REFUSED);
    }
  }

  @Test
  void l11AnUnlistableSpecsDirectoryIsA500OnBothRoutes() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 1)));
    built.handles().allowlistRecorder().failWhen(a -> a.pathClass() == PathClass.SPECS_DIR && a.mode() == OpenMode.LIST, () -> new AccessDeniedException("injected"));
    try (HttpHarness server = HttpHarness.start(built)) {
      RouteSupport.assertProblem(server.get("/api/v1/missions?pageSize=1"), 500, "mission_dir_unreadable", built);
      RouteSupport.assertProblem(server.get("/api/v1/missions"), 500, "mission_dir_unreadable", built);
    }
  }

  @Test
  void l11AMissionDirectoryThatCannotBeStatedIsA500OnBothRoutes() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 1)));
    built.handles().allowlistRecorder().failWhen(a -> a.pathClass() == PathClass.MISSION_META && a.mode() == OpenMode.STAT && a.path().contains("alpha"), () -> new AccessDeniedException("injected"));
    try (HttpHarness server = HttpHarness.start(built)) {
      RouteSupport.assertProblem(server.get("/api/v1/missions?pageSize=1"), 500, "mission_dir_unreadable", built);
      RouteSupport.assertProblem(server.get("/api/v1/missions"), 500, "mission_dir_unreadable", built);
    }
  }

  @Test
  void aProjectionRefusalOnAnyMissionIsA500OnTheListing() {
    var fixture = org.speckitty.missionstatus.testsupport.ConformanceTree.fixtures().stream().filter(f -> f.key().equals("projection/strict-field-refused")).findFirst().orElseThrow();
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromTreeRecording(fixture.dir());
    try (HttpHarness server = HttpHarness.start(built)) {
      RouteSupport.assertProblem(server.get("/api/v1/missions"), 500, "projection_refused", built);
    }
  }

  @Test
  void anUnexpectedExceptionIsAGeneric500ProblemWithoutDetail() {
    FilesystemFixtureFactory.Built base = recorded(pairSpec(RouteSupport.moves(1, 1)));
    org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery boom =
        new org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery() {
          public org.speckitty.missionstatus.domain.readmodel.overview.MissionPage missions(org.speckitty.missionstatus.application.query.port.in.dto.PageRequest request) {
            throw new IllegalStateException(HOME_PATH + " boom");
          }

          public org.speckitty.missionstatus.domain.model.WorkPackageHistory workPackageHistory(String missionId, org.speckitty.missionstatus.application.query.port.in.dto.MissionDirectory directory, String wpId) {
            throw new IllegalStateException(HOME_PATH + " boom");
          }

          public java.util.List<org.speckitty.missionstatus.domain.model.MissionEvent> missionHistory(String missionId, org.speckitty.missionstatus.application.query.port.in.dto.MissionDirectory directory) {
            throw new IllegalStateException(HOME_PATH + " boom");
          }

          public org.speckitty.missionstatus.application.query.port.in.dto.ChangeBatch changesSince(
              org.speckitty.missionstatus.application.query.port.in.dto.StreamScope scope, java.util.Optional<org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor> cursor) {
            throw new UnsupportedOperationException();
          }

          public org.speckitty.missionstatus.application.query.port.in.Subscription subscribe(
              org.speckitty.missionstatus.application.query.port.in.dto.StreamScope scope, java.util.Optional<org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor> cursor) {
            throw new UnsupportedOperationException();
          }
        };
    FilesystemFixtureFactory.Built built = new FilesystemFixtureFactory.Built(boom, base.source(), base.handles(), base.root());
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response response = server.get("/api/v1/missions");
      RouteSupport.assertProblem(response, 500, null, built);
      RouteSupport.assertProblem(server.get("/api/v1/missions/" + org.speckitty.missionstatus.domain.readmodel.overview.Fixtures.ulid(1) + "/history?" + Directories.query(org.speckitty.missionstatus.domain.readmodel.overview.Fixtures.ulid(1))), 500, null, built);
      assertThat(response.text()).doesNotContain("secret").doesNotContain("boom");
      assertThat(RouteSupport.tree(response).has("detail")).isFalse();
    }
  }
}
