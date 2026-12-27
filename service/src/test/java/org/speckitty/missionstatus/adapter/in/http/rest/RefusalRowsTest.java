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

  private static final org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator CONTRACT =
      org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator.fromClasspath();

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
      JsonNode alpha = RouteSupport.tree(response).get("items").valueStream().filter(i -> i.get("missionId").asString().equals(Rows.ALPHA_ID)).findFirst().orElseThrow();
      assertThat(alpha.get("wpTotal").asInt()).isZero();
      // the listing serves no work packages: GET /missions/{missionId} does
      assertThat(alpha.get("workPackages").isNull()).isTrue();
      assertThat(alpha.get("unparseableLines").isNull()).isTrue();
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
      JsonNode alpha = RouteSupport.tree(response).get("items").valueStream().filter(i -> i.get("missionId").asString().equals(Rows.ALPHA_ID)).findFirst().orElseThrow();
      assertThat(alpha.get("wpTotal").isNull()).as("nothing was read, so nothing stands in for it").isTrue();
      assertThat(alpha.get("ledger").asString()).isEqualTo("unreadable");
      assertThat(built.diagnostics()).anyMatch(d -> d.code() == DiagnosticCode.LEDGER_UNREADABLE && d.mid8().equals(ALPHA_MID8));
    }
  }

  @Test
  void l3aABadLedgerLineIsA409OnTheRoutesThatReadTheLedgerWithLedgerUnparseable() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 2) + "this is not json\n"));
    try (HttpHarness server = HttpHarness.start(built)) {
      // F0, FR-030: the same rule the write service refuses the ledger by (409 LEDGER_UNPARSEABLE)
      for (String path : new String[] {"/work-packages/WP01", "/work-packages/WP01/history", "/work-packages/history"}) {
        RouteSupport.assertProblem(server.get("/api/v1/missions/" + Rows.ALPHA_ID + path), 409, "ledger_unparseable", built);
      }
    }
  }

  @Test
  void l3bTheSameBadLineIsListedUnparseableWhicheverPageIsAsked() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 2) + "[1,2,3]\n"));
    try (HttpHarness server = HttpHarness.start(built)) {
      assertThat(server.get("/api/v1/missions?pageSize=1").status()).isEqualTo(200);
      JsonNode alpha = alpha(server.get("/api/v1/missions"));
      assertThat(alpha.get("ledger").asString()).isEqualTo("unparseable");
      assertThat(alpha.get("stateCounts").isNull()).isTrue();
      assertThat(server.get("/api/v1/missions/" + Rows.ALPHA_ID).status()).isEqualTo(200);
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
    String row = Rows.status(Rows.id(9), "2026-09-01T10:10:00+00:00", "WP09", null, "claimed");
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
    return RouteSupport.tree(response).get("items").valueStream().filter(i -> i.get("missionId").asString().equals(Rows.ALPHA_ID)).findFirst().orElseThrow();
  }

  @Test
  void l6AMissionThatVanishedIsOmittedWithOneDiagnosticAndTheCountsAgree() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 1)));
    built.handles().allowlistRecorder().failWhen(a -> a.pathClass() == PathClass.MISSION_DIR && a.mode() == OpenMode.STAT && a.path().contains(Rows.ALPHA_ID), () -> new NoSuchFileException("injected"));
    try (HttpHarness server = HttpHarness.start(built)) {
      JsonNode page = RouteSupport.tree(server.get("/api/v1/missions"));
      assertThat(page.get("items").size()).isEqualTo(1);
      assertThat(built.diagnostics()).anyMatch(d -> d.code() == DiagnosticCode.MISSION_VANISHED);
    }
  }

  @Test
  void l11AnUnlistableStorageDirectoryIsA500OnBothRoutes() {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 1)));
    built.handles().allowlistRecorder().failWhen(a -> a.pathClass() == PathClass.STORAGE_DIR && a.mode() == OpenMode.LIST, () -> new AccessDeniedException("injected"));
    try (HttpHarness server = HttpHarness.start(built)) {
      RouteSupport.assertProblem(server.get("/api/v1/missions?pageSize=1"), 500, "mission_dir_unreadable", built);
      RouteSupport.assertProblem(server.get("/api/v1/missions"), 500, "mission_dir_unreadable", built);
    }
  }

  /**
   * L11 for one Mission folder (#384, the Operator's ruling Q-19): a folder that cannot be resolved is listed with both ledgers
   * {@code unreadable} and nothing of them served, and the readable Mission beside it is served. The body, on the first page and on a one-item
   * page, is the golden {@code listing-goldens/one-unreadable-mission.json} and conforms to the contract; one {@code mission_dir_unreadable}
   * diagnostic names the folder's mid8.
   */
  @Test
  void l11AMissionFolderThatCannotBeResolvedIsListedAsUnreadableAndTheOtherIsServed() throws IOException {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 1)));
    built.handles().allowlistRecorder().failWhen(a -> a.pathClass() == PathClass.MISSION_DIR && a.mode() == OpenMode.REALPATH && a.path().contains(Rows.ALPHA_ID), () -> new AccessDeniedException("injected"));
    JsonNode golden = RouteSupport.JSON.readTree(new String(
        java.util.Objects.requireNonNull(RefusalRowsTest.class.getResourceAsStream("/listing-goldens/one-unreadable-mission.json"), "the golden").readAllBytes(),
        java.nio.charset.StandardCharsets.UTF_8));
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response whole = server.get("/api/v1/missions");
      assertThat(whole.status()).isEqualTo(200);
      assertThat(CONTRACT.validateMissions(new String(whole.body(), java.nio.charset.StandardCharsets.UTF_8))).isEmpty();
      assertThat(RouteSupport.tree(whole)).isEqualTo(golden);
      HttpHarness.Response first = server.get("/api/v1/missions?pageSize=1");
      assertThat(first.status()).isEqualTo(200);
      assertThat(RouteSupport.tree(first).get("items").get(0)).isEqualTo(golden.get("items").get(0));
      assertThat(RouteSupport.tree(first).get("pageInfo").get("hasNextPage").asBoolean()).isTrue();
    }
    assertThat(built.diagnostics()).isNotEmpty().allMatch(d -> d.code() == DiagnosticCode.MISSION_DIR_UNREADABLE && d.mid8().equals(ALPHA_MID8));
  }

  /**
   * L11 at the listing itself (#384, Q-19): a Mission folder the service cannot search (mode {@code 000}, or read without execute) fails the
   * stat by which the listing finds the folder's ledgers, with {@code EACCES}. The folder is still listed as a Mission whose ledgers are
   * {@code unreadable}, the readable Mission beside it is served, and the body is the same golden as a folder that cannot be resolved. The
   * diagnostics name the ledgers that could not be read, of that folder only.
   */
  @Test
  void l11AMissionFolderThatCannotBeSearchedIsListedAsUnreadableAndTheOtherIsServed() throws IOException {
    FilesystemFixtureFactory.Built built = recorded(pairSpec(RouteSupport.moves(1, 1)));
    built.handles().allowlistRecorder().failWhen(a -> (a.pathClass() == PathClass.LEDGER || a.pathClass() == PathClass.MISSION_LEDGER)
        && a.mode() == OpenMode.STAT && a.path().contains(Rows.ALPHA_ID), () -> new AccessDeniedException("injected"));
    JsonNode golden = RouteSupport.JSON.readTree(new String(
        java.util.Objects.requireNonNull(RefusalRowsTest.class.getResourceAsStream("/listing-goldens/one-unreadable-mission.json"), "the golden").readAllBytes(),
        java.nio.charset.StandardCharsets.UTF_8));
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response whole = server.get("/api/v1/missions");
      assertThat(whole.status()).as(new String(whole.body(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(200);
      assertThat(CONTRACT.validateMissions(new String(whole.body(), java.nio.charset.StandardCharsets.UTF_8))).isEmpty();
      assertThat(RouteSupport.tree(whole)).isEqualTo(golden);
      HttpHarness.Response first = server.get("/api/v1/missions?pageSize=1");
      assertThat(first.status()).isEqualTo(200);
      assertThat(RouteSupport.tree(first).get("items").get(0)).isEqualTo(golden.get("items").get(0));
    }
    assertThat(built.diagnostics()).isNotEmpty().allMatch(d -> d.code() == DiagnosticCode.LEDGER_UNREADABLE && d.mid8().equals(ALPHA_MID8));
  }

  @Test
  void anUnexpectedExceptionIsAGeneric500ProblemWithoutDetail() {
    FilesystemFixtureFactory.Built base = recorded(pairSpec(RouteSupport.moves(1, 1)));
    org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery boom =
        new org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery() {
          public org.speckitty.missionstatus.domain.readmodel.overview.MissionPage missions(org.speckitty.missionstatus.application.query.port.in.dto.PageRequest request) {
            throw new IllegalStateException(HOME_PATH + " boom");
          }

          public org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview mission(String missionId) {
            throw new IllegalStateException(HOME_PATH + " boom");
          }

          public org.speckitty.missionstatus.domain.fold.WorkPackageProjection workPackage(String missionId, String wpId) {
            throw new IllegalStateException(HOME_PATH + " boom");
          }

          public org.speckitty.missionstatus.domain.readmodel.paging.HistoryPage workPackageHistory(String missionId, String wpId,
              org.speckitty.missionstatus.application.query.port.in.dto.HistoryRequest request) {
            throw new IllegalStateException(HOME_PATH + " boom");
          }

          public org.speckitty.missionstatus.domain.readmodel.paging.HistoryPage missionHistory(String missionId,
              org.speckitty.missionstatus.application.query.port.in.dto.HistoryRequest request) {
            throw new IllegalStateException(HOME_PATH + " boom");
          }

          public org.speckitty.missionstatus.application.query.port.in.dto.ChangeBatch changesSince(
              org.speckitty.missionstatus.application.query.port.in.dto.StreamScope scope, java.util.Optional<String> cursor) {
            throw new UnsupportedOperationException();
          }

          public org.speckitty.missionstatus.application.query.port.in.Subscription subscribe(
              org.speckitty.missionstatus.application.query.port.in.dto.StreamScope scope, java.util.Optional<String> cursor) {
            throw new UnsupportedOperationException();
          }
        };
    FilesystemFixtureFactory.Built built = new FilesystemFixtureFactory.Built(boom, base.source(), base.handles(), base.root());
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response response = server.get("/api/v1/missions");
      RouteSupport.assertProblem(response, 500, null, built);
      // #440, the read side: a defect is a 500 that says nothing about its cause, never a refusal of the ledger
      for (String path : new String[] {"/history", "/work-packages/WP01", "/work-packages/WP01/history"}) {
        RouteSupport.assertProblem(server.get("/api/v1/missions/" + org.speckitty.missionstatus.domain.readmodel.overview.Fixtures.ulid(1) + path), 500,
            "internal_error", built);
      }
      assertThat(response.text()).doesNotContain("secret").doesNotContain("boom");
      assertThat(RouteSupport.tree(response).has("detail")).isFalse();
    }
  }
}
