package org.speckitty.missionstatus.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.speckitty.missionstatus.domain.wire.WireJson;
import org.speckitty.missionstatus.domain.wire.WireValues;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stored lines of a Mission's own ledger ({@code mission.events.jsonl}, #436): each row is the {@code mission-write} contract's own example
 * of its {@code event_type} (a valid {@code MissionRow}), with the Mission, the time and the payload members a test is about put in. The
 * line is the stored form {@code {event_id, row}} in JCS, as the write service writes it.
 */
public final class MissionRows {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private MissionRows() {}

  /** The stored line of a row of {@code type}, the example's payload with {@code payload}'s members put in (a null value kept as null). */
  public static String stored(String eventId, String type, String missionId, String at, Map<String, Object> payload) {
    Map<String, Object> row = example(type);
    row.put("mission_id", missionId);
    row.put("at", at);
    @SuppressWarnings("unchecked")
    Map<String, Object> merged = new LinkedHashMap<>((Map<String, Object>) row.get("payload"));
    merged.putAll(payload);
    row.put("payload", merged);
    Map<String, Object> stored = new LinkedHashMap<>();
    stored.put("event_id", eventId);
    stored.put("sent_at", Rows.SENT_AT);
    stored.put("row", row);
    return new String(WireValues.line(wire(stored)), StandardCharsets.UTF_8);
  }

  /** The contract's example row of {@code type}, as a mutable map. */
  @SuppressWarnings("unchecked")
  public static Map<String, Object> example(String type) {
    Path examples = Path.of(System.getProperty("missionStatus.contractRoot", "../contracts")).resolve("mission-write").resolve("examples");
    Path file = examples.resolve(type + "Row.row.yaml");
    if (!Files.exists(file)) file = examples.resolve(type + "Row.commit.yaml");
    try {
      Object loaded = new Yaml(new LoaderOptions()).load(Files.readString(file));
      return new LinkedHashMap<>((Map<String, Object>) loaded);
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> wire(Map<String, Object> value) {
    return (Map<String, Object>) WireValues.value(WireJson.parse(JSON.writeValueAsString(value)));
  }
}
