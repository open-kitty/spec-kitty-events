package org.speckitty.commandcli.application.write;

import org.speckitty.commandcli.application.write.port.MissionDirectories;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.domain.service.RefusalCode;

/**
 * Resolves the Mission directory a request names inside the service's root (spec-kitty-events#404). The write and the status-log repair
 * share it, so the two refuse an unusable location identically. Whether the directory's log is the named Mission's is decided under the
 * ledger lock, from its rows ({@link org.speckitty.commandcli.domain.authority.LedgerIdentity}). No refusal detail carries a host path
 * or a value of the request.
 */
public final class WriteLocation {

  /** Either the Mission whose directory was resolved, or the refusal to answer. */
  public sealed interface Result permits Verified, Refused {}

  public record Verified(MissionRef mission) implements Result {}

  public record Refused(RefusalCode code, String detail) implements Result {}

  private WriteLocation() {}

  public static Result verify(MissionDirectories directories, String missionId, WriteRequest.Context context) {
    return switch (directories.resolve(missionId, context.missionDirectory())) {
      case MissionDirectories.Inside inside -> new Verified(inside.mission());
      case MissionDirectories.Absent absent -> new Refused(RefusalCode.MISSION_NOT_FOUND, "The Mission directory does not exist.");
      case MissionDirectories.Outside outside -> new Refused(RefusalCode.WRITE_LOCATION_UNVERIFIED,
          "The Mission directory is not a directory inside the service's root.");
    };
  }
}
