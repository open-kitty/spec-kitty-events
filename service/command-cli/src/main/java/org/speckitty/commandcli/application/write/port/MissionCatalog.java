package org.speckitty.commandcli.application.write.port;

/** Resolves the Mission a write addresses, by its {@code meta.json} identity, without exposing host paths to the application. */
public interface MissionCatalog {
  sealed interface FindResult permits Found, NotFound, RootUnverifiable {}
  record Found(MissionRef mission) implements FindResult {}
  record NotFound() implements FindResult {}
  record RootUnverifiable() implements FindResult {}

  FindResult find(String missionId);

  boolean locationMatches(MissionRef mission, String checkout, String missionDirectory, String destinationRef);
}
