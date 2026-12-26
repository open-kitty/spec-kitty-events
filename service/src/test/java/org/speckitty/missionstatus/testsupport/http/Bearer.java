package org.speckitty.missionstatus.testsupport.http;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The bearer token of each read service a test started, by its port (spec-kitty-events#434: every route takes the token of the endpoint
 * file). The harness registers the token when the server is bound and forgets it at close; the test clients add
 * {@code Authorization: Bearer <token>} to a request to that port unless the request carries an Authorization header of its own, so the
 * suites written before the token keep their requests as they were, and a test of the token itself sends its own header.
 */
public final class Bearer {

  private static final Map<Integer, String> TOKENS = new ConcurrentHashMap<>();

  private Bearer() {}

  public static void register(int port, String token) {
    TOKENS.put(port, token);
  }

  public static void forget(int port) {
    TOKENS.remove(port);
  }

  /** The token of the service on {@code port}, when a test started one there. */
  public static Optional<String> token(int port) {
    return Optional.ofNullable(TOKENS.get(port));
  }

  /** The header value for the service on {@code port}, when it has a token. */
  public static Optional<String> header(int port) {
    return token(port).map(token -> "Bearer " + token);
  }

  /**
   * The literal request with the Authorization header line inserted after its request line, when the service on {@code port} has a token
   * and the request carries no Authorization header and has a request line ending in CRLF.
   */
  public static String withToken(int port, String requestBytes) {
    Optional<String> header = header(port);
    int end = requestBytes.indexOf("\r\n");
    if (header.isEmpty() || end < 0 || requestBytes.toLowerCase(Locale.ROOT).contains("\nauthorization:")) {
      return requestBytes;
    }
    return requestBytes.substring(0, end + 2) + "Authorization: " + header.get() + "\r\n" + requestBytes.substring(end + 2);
  }
}
