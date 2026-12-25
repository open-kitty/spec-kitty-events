package org.speckitty.missionstatus.application.query.port.in.exceptions;

/**
 * A request whose {@code missionDirectory} is absent where it is required, present where it has no use, or not of the form
 * ({@link org.speckitty.missionstatus.application.query.port.in.dto.MissionDirectory}): 400 {@code invalid_mission_directory}, answered
 * before any file is touched. It carries nothing of the request.
 */
public final class MissionDirectoryRefused extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /** The stable code of the refusal. */
  public static final String CODE = "invalid_mission_directory";

  public MissionDirectoryRefused() {
    super(CODE, null, false, false);
  }
}
