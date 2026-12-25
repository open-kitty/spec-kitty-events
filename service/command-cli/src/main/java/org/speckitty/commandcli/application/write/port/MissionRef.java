package org.speckitty.commandcli.application.write.port;

/** The Mission a request names and its directory, the real path relative to the root's real path, where its status log is. */
public record MissionRef(String missionId, String directory) {}
