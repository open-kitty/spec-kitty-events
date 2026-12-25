package org.speckitty.missionstatus.adapter.in.http;

import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionDirectoryRefused;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.domain.readmodel.cursor.InvalidPageCursor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Maps every refusal of the inbound port to the contract's Problem. A body carries a stable {@code code}, a fixed title and, where the
 * contract requires one, a fixed detail: never a path, line text, operating-system message, exception text or enum name.
 */
public final class ProblemMapper {

  public static final MediaType PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON;

  static final String INVALID_PAGE_CURSOR = "invalid_page_cursor";
  static final String STREAM_CAPACITY = "stream_capacity_reached";
  static final String NOT_FOUND = "not_found";

  private ProblemMapper() {}

  /**
   * The whole-read rows and the projection refusal: 500 with the diagnostic code. A log written for Events 12 is no fault of the service: 422
   * {@code EVENTS_12_LOG}, with a fixed detail that says which release reads it.
   */
  public static ResponseEntity<ProblemBody> unavailable(MissionStatusUnavailable refusal) {
    if (refusal.code() == DiagnosticCode.EVENTS_12_LOG) {
      return respond(new ProblemBody(refusal.code().wire(), EVENTS_12_DETAIL, 422, "The Mission's status log was written for Events 12."));
    }
    return respond(new ProblemBody(refusal.code().wire(), null, 500, "The Mission status could not be read."));
  }

  /**
   * The package's message for {@code Events12LogError} (#396) without its row count and event id: a problem body carries no text read from
   * the log, and the {@code EVENTS_12_LOG} diagnostic names the first such line.
   */
  static final String EVENTS_12_DETAIL =
      "EVENTS_12_LOG: this log was written for Events 12: its status rows carry no definition. spec-kitty-events 13 reads only rows that carry definition; read this log with a spec-kitty-events 12.x release.";

  /** A forged, malformed or no-longer-valid page cursor: 400 {@code invalid_page_cursor}. */
  public static ResponseEntity<ProblemBody> pageCursor(InvalidPageCursor refusal) {
    return respond(new ProblemBody(INVALID_PAGE_CURSOR, "The page cursor is malformed, forged or no longer valid.", 400, "The page cursor was refused."));
  }

  /** A stream refusal; the status follows the kind. {@code detail} is the fixed text for the kind unless the caller passes its own. */
  public static ResponseEntity<ProblemBody> stream(StreamRefused refusal, String detail) {
    return respond(new ProblemBody(refusal.code(), detail != null ? detail : detailOf(refusal.kind()), statusOf(refusal.kind()), "The stream request was refused."));
  }

  public static ResponseEntity<ProblemBody> stream(StreamRefused refusal) {
    return stream(refusal, null);
  }

  /** The event-stream admission bound is used up: 503 with a fixed code and detail (the contract's {@code default} Problem response). */
  public static ResponseEntity<ProblemBody> streamCapacity() {
    return respond(new ProblemBody(STREAM_CAPACITY, "The service holds the most event streams it admits; close one and retry.", 503, "The stream capacity is used up."));
  }

  /**
   * A {@code missionDirectory} that is absent where it is required, given without a {@code missionId} on the stream, or not of the form: 400
   * {@code invalid_mission_directory}, with a fixed detail. Nothing of the value is echoed.
   */
  public static ResponseEntity<ProblemBody> missionDirectory() {
    return respond(
        new ProblemBody(
            MissionDirectoryRefused.CODE,
            "Name the Mission directory that holds the Mission's status log: a path relative to the project root, segments separated by '/', with no '.' or '..' segment, no backslash and no control character. On the event stream it goes with missionId.",
            400,
            "The Mission directory was refused."));
  }

  /** A work package history that is not there: 404 {@code not_found} with a fixed title and detail. */
  public static ResponseEntity<ProblemBody> historyNotFound() {
    return respond(new ProblemBody(NOT_FOUND, "No work package history with this identifier exists in the Mission.", 404, "The work package history was not found."));
  }

  /** A Mission history of a Mission that is not there: 404 {@code not_found} with a fixed title and detail. */
  public static ResponseEntity<ProblemBody> missionNotFound() {
    return respond(new ProblemBody(NOT_FOUND, "No Mission with this identifier exists.", 404, "The Mission was not found."));
  }

  /** Any other failure with a status: the status text and no code. */
  public static ResponseEntity<ProblemBody> status(HttpStatus status) {
    return respond(new ProblemBody(null, null, status.value(), status.getReasonPhrase()));
  }

  /** An unexpected failure: a generic 500 that says nothing about the cause. */
  public static ResponseEntity<ProblemBody> unexpected() {
    return respond(new ProblemBody("internal_error", null, 500, HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase()));
  }

  /** The status the contract fixes for each refusal kind. */
  private static int statusOf(StreamRefused.Kind kind) {
    return switch (kind) {
      case NEGATIVE, MISALIGNED, CURSOR_WITHOUT_MISSION -> 400;
      case OUT_OF_RANGE, CONTENT_MISMATCH -> 409;
      case UNKNOWN_MISSION -> 404;
    };
  }

  private static String detailOf(StreamRefused.Kind kind) {
    return switch (kind) {
      case NEGATIVE -> "The stream cursor offset is below zero.";
      case MISALIGNED -> "The stream cursor offset is not at the start of a line.";
      case CURSOR_WITHOUT_MISSION -> "A stream cursor needs a missionId.";
      case OUT_OF_RANGE -> "The stream cursor offset is beyond the end of the log.";
      case CONTENT_MISMATCH -> "The stream cursor digest does not match the log at that offset.";
      case UNKNOWN_MISSION -> "No Mission has that missionId.";
    };
  }

  private static ResponseEntity<ProblemBody> respond(ProblemBody body) {
    return ResponseEntity.status(body.status()).contentType(PROBLEM_JSON).body(body);
  }
}
