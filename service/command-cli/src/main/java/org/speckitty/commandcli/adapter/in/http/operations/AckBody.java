package org.speckitty.commandcli.adapter.in.http.operations;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.speckitty.commandcli.application.write.WriteOutcome;
import tools.jackson.databind.json.JsonMapper;

/**
 * The acknowledgement bodies (DurabilityAck, BatchDurabilityAck) as ordered maps, avoiding bean introspection in native images. They carry
 * the ids only, so the first answer, the answer completing a write cut short and the answer to a retry are byte-identical (FR-037).
 */
public final class AckBody {
  private AckBody() {}

  public static byte[] bytes(WriteOutcome.Acked ack, JsonMapper mapper) {
    return (mapper.writeValueAsString(members(ack)) + "\n").getBytes(StandardCharsets.UTF_8);
  }

  static Map<String, Object> members(WriteOutcome.Acked ack) {
    if (!ack.batch()) return unit(ack.units().getFirst());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("units", ack.units().stream().map(AckBody::unit).toList());
    return body;
  }

  private static Map<String, Object> unit(WriteOutcome.UnitAck ack) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("eventIds", List.copyOf(ack.eventIds()));
    return body;
  }
}
