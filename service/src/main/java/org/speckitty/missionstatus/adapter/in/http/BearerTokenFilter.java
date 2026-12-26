package org.speckitty.missionstatus.adapter.in.http;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import org.speckitty.launcher.domain.ServiceToken;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * The bearer check, second after the Host/Origin guard, as in the write service (spec-kitty-events#434): every request, on every path (an
 * unknown path and the contract document included, so a caller without the token learns nothing about the routes), must carry exactly one
 * {@code Authorization: Bearer <token>} with this instance's token. Otherwise 401, the shared Problem {@code token_invalid}, with
 * {@code WWW-Authenticate: Bearer}. The presented value is compared in constant time and never logged or echoed.
 */
public class BearerTokenFilter extends OncePerRequestFilter {

  static final String SCHEME = "Bearer ";

  private final ServiceToken token;
  private final byte[] refusalBody;

  public BearerTokenFilter(ServiceToken token, JsonMapper mapper) {
    this.token = token;
    this.refusalBody =
        (mapper.writeValueAsString(new ProblemBody(TokenRefusal.CODE, "the bearer token of the endpoint file is required", TokenRefusal.STATUS, TokenRefusal.TITLE)) + "\n")
            .getBytes(StandardCharsets.UTF_8);
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
    if (authorized(request)) {
      chain.doFilter(request, response);
      return;
    }
    response.setStatus(TokenRefusal.STATUS);
    response.setHeader("WWW-Authenticate", "Bearer");
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setContentLength(refusalBody.length);
    response.getOutputStream().write(refusalBody);
    response.flushBuffer();
  }

  private boolean authorized(HttpServletRequest request) {
    List<String> values = Collections.list(request.getHeaders("Authorization"));
    if (values.size() != 1) {
      return false;
    }
    String value = values.get(0);
    // the scheme name is case-insensitive (RFC 9110 §11.1): "bearer" and "BEARER" are the same scheme; the token is compared as given
    if (!value.regionMatches(true, 0, SCHEME, 0, SCHEME.length())) {
      return false;
    }
    return token.matches(value.substring(SCHEME.length()));
  }

  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }
}
