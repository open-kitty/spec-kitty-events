package org.speckitty.missionstatus.adapter.in.http;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Counts the requests in flight, the open event streams and the time of the last request (the drain waits for the first, the idle exit
 * reads all three; spec-kitty-events#434, the write service's activity count). It runs after the Host/Origin guard and the token, so a
 * refused stranger neither keeps the service alive nor delays its drain. A request that leaves an asynchronous response open (an event
 * stream) counts as a stream from then until the response completes, fails or times out.
 */
public class ActivityFilter extends OncePerRequestFilter {

  private final ServiceControl control;

  public ActivityFilter(ServiceControl control) {
    this.control = control;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
    control.requestStarted();
    try {
      chain.doFilter(request, response);
      if (request.isAsyncStarted()) {
        countStream(request);
      } else {
        response.flushBuffer(); // the answer is sent before the request leaves the count, so a drain that waited for it ends after it
      }
    } finally {
      control.requestEnded();
    }
  }

  private void countStream(HttpServletRequest request) {
    AtomicBoolean ended = new AtomicBoolean();
    control.streamStarted();
    request.getAsyncContext().addListener(new AsyncListener() {
      @Override
      public void onComplete(AsyncEvent event) {
        end();
      }

      @Override
      public void onTimeout(AsyncEvent event) {
        end();
      }

      @Override
      public void onError(AsyncEvent event) {
        end();
      }

      @Override
      public void onStartAsync(AsyncEvent event) {
        // the same response, restarted: still one stream
      }

      private void end() {
        if (ended.compareAndSet(false, true)) {
          control.streamEnded();
        }
      }
    });
  }
}
