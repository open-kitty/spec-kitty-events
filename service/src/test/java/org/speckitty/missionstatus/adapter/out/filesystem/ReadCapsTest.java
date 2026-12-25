package org.speckitty.missionstatus.adapter.out.filesystem;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault.Kind;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * Every read of the adapter is capped (pre-merge fold J2). A file the project owner does not control must not be able to exhaust the heap:
 * an oversize ledger is row L2. (No {@code meta.json} or {@code lanes.json} is read: spec-kitty-events#418.)
 */
class ReadCapsTest {

  private static final String NAME = AdapterServiceHarness.ALPHA;
  private static final String ID = Rows.ALPHA_ID;
  private static final int ONE_MIB = 1024 * 1024;

  @TempDir Path sandbox;
  Path root;

  @BeforeEach
  void setUp() throws IOException {
    root = Files.createDirectory(sandbox.resolve("project"));
  }

  private Path dir() {
    return root.resolve(ID);
  }

  private static byte[] padded(String json, int size) {
    byte[] bytes = Arrays.copyOf(json.getBytes(java.nio.charset.StandardCharsets.UTF_8), size);
    Arrays.fill(bytes, json.length(), size, (byte) ' ');
    return bytes;
  }

  @Test
  void anOversizeLedgerIsRowL2ForTheStampTheReadAndTheWindow() throws IOException {
    AdapterServiceHarness.mission(root, NAME, ID, "2026-09-01T09:00:00+00:00", AdapterServiceHarness.laneRow(1, "WP01", "planned", "claimed"));
    long size = Files.size(dir().resolve("status.events.jsonl"));
    MissionRef ref = new MissionRef(ID);

    FilesystemMissionEventSource atCap = new FilesystemMissionEventSource(root, AllowlistAccess.passThrough(), size);
    assertThat(atCap.readLedger(ref, atCap.stampLedger(ref)).lines()).hasSize(1);
    assertThat(atCap.readLedgerFrom(ref, 0).lines()).hasSize(1);

    FilesystemMissionEventSource below = new FilesystemMissionEventSource(root, AllowlistAccess.passThrough(), size - 1);
    assertThat(faultOf(() -> below.stampLedger(ref))).isEqualTo(Kind.LEDGER_UNREADABLE);
    assertThat(faultOf(() -> below.readLedger(ref, null))).isEqualTo(Kind.LEDGER_UNREADABLE);
    assertThat(faultOf(() -> below.readLedgerFrom(ref, 0))).isEqualTo(Kind.LEDGER_UNREADABLE);
  }

  @Test
  void theShippedLedgerCapIs64MiB() {
    assertThat(FilesystemMissionEventSourceLedger.MAX_BYTES).isEqualTo(64L * 1024 * 1024);
  }

  private static Kind faultOf(Runnable call) {
    try {
      call.run();
    } catch (SourceFault fault) {
      return fault.kind();
    }
    return null;
  }
}
