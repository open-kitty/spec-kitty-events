package org.speckitty.missionstatus.adapter.out.filesystem.codec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.speckitty.missionstatus.domain.model.CanonicalKey;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.HistoryAnomaly;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MalformedReason;
import org.speckitty.missionstatus.domain.model.OperationalFact;
import org.speckitty.missionstatus.domain.model.OperationalFactReader;

/**
 * The operational-fact rows of the ledger ({@code kind: operational_fact}, spec-kitty-events#379), read tolerantly as the package's
 * {@code operational_fact.read_fact} reads them ({@link OperationalFactReader}), and the {@code definition} of a referenced row (#377,
 * {@code diary.DefinitionRef.from_dict}). A row the reader refuses is {@link MalformedReason#UNUSABLE_ROW}, so it makes the ledger
 * unreadable as an unknown or malformed row does. A row of an unknown {@code fact_type} is not recorded and is reported
 * ({@code fact_type_unknown}, with the row as written); an unknown closed text is reported ({@code value_unknown}) and the fact keeps it.
 *
 * <p>The decoded fact carries the row as the package records it; its {@code canonicalKey} and each report's are
 * {@code json.dumps(..., sort_keys=True)}, by which agreeing duplicates are one fact and reports are deduplicated and ordered. A structured
 * actor keeps its null members.
 */
final class OperationalFactRows {

  private static final LineKind.Malformed UNUSABLE_ROW = new LineKind.Malformed(MalformedReason.UNUSABLE_ROW);

  private OperationalFactRows() {}

  /**
   * The form the fact reader reads, from a row of the contract's {@code OperationalFactRow} (#436, FR-032): the {@code fact_type} and, on
   * a progression outcome, the {@code definition} its {@code payload} carries are read beside the payload's other members, as the reader
   * reads them until #436's WP04 replaces it. A row of another form is passed through, and the reader refuses it. A report keeps the row
   * as written.
   */
  private static Map<String, Object> readerForm(Map<String, Object> row) {
    if (!(row.get("payload") instanceof Map<?, ?> payload)) return row;
    Map<String, Object> form = new LinkedHashMap<>(row);
    Map<String, Object> members = new LinkedHashMap<>();
    payload.forEach((name, value) -> {
      if ("fact_type".equals(name) || "definition".equals(name)) form.put((String) name, value);
      else members.put((String) name, value);
    });
    form.put("payload", members);
    return form;
  }

  /** An operational-fact row as read, or {@link MalformedReason#UNUSABLE_ROW} when the package's reader refuses it. */
  static LineKind classify(Map<String, Object> row) {
    OperationalFactReader.Read read;
    try {
      read = OperationalFactReader.read(readerForm(row));
    } catch (OperationalFactReader.Unreadable refused) {
      return UNUSABLE_ROW;
    }
    if (!read.known()) {
      Map<String, Object> report = report(read, HistoryAnomaly.Reason.FACT_TYPE_UNKNOWN);
      report.put("row", row);
      return new LineKind.Fact(
          null,
          List.of(
              new HistoryAnomaly.FactReading(
                  HistoryAnomaly.Reason.FACT_TYPE_UNKNOWN, read.eventId(), read.wpId(), read.factType(), null, null, Collections.unmodifiableMap(row), CanonicalKey.dumps(report))));
    }
    Map<String, Object> dict = new LinkedHashMap<>();
    for (String key : List.of("kind", "event_id", "mission_id", "wp_id", "at")) {
      dict.put(key, row.get(key));
    }
    dict.put("actor", read.actor());
    dict.put("fact_type", read.factType());
    DefinitionRef definition = null;
    if (read.definition() != null) {
      definition = definitionRef(read.definition());
      dict.put("definition", read.definition());
    }
    dict.put("payload", read.payload());
    OperationalFact fact =
        new OperationalFact(read.eventId(), read.at(), read.wpId(), read.factType(), RowClassifier.actor(read.actor()), definition, read.payload(), CanonicalKey.dumps(dict));
    List<HistoryAnomaly.FactReading> reports = new ArrayList<>();
    for (OperationalFactReader.Unknown entry : read.unknown()) {
      Map<String, Object> report = report(read, HistoryAnomaly.Reason.VALUE_UNKNOWN);
      report.put("path", entry.path());
      report.put("value", entry.value());
      reports.add(
          new HistoryAnomaly.FactReading(
              HistoryAnomaly.Reason.VALUE_UNKNOWN, read.eventId(), read.wpId(), read.factType(), entry.path(), entry.value(), null, CanonicalKey.dumps(report)));
    }
    return new LineKind.Fact(fact, reports);
  }

  /** {@code DefinitionRef.from_dict}: exactly three definition strings ({@code DefinitionString}); null when it refuses. */
  static DefinitionRef definition(Object value) {
    try {
      return definitionRef(OperationalFactReader.definitionMembers(value));
    } catch (OperationalFactReader.Unreadable refused) {
      return null;
    }
  }

  private static DefinitionRef definitionRef(Map<String, Object> members) {
    return new DefinitionRef((String) members.get("lifecycle_id"), (String) members.get("definition_ref"), (String) members.get("revision"));
  }

  /** The members every report of {@code read_fact} carries. */
  private static Map<String, Object> report(OperationalFactReader.Read read, HistoryAnomaly.Reason reason) {
    Map<String, Object> report = new LinkedHashMap<>();
    report.put("event_id", read.eventId());
    report.put("wp_id", read.wpId());
    report.put("fact_type", read.factType());
    report.put("reason", reason.wire());
    return report;
  }
}
