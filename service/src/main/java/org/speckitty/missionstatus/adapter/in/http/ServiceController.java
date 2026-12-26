package org.speckitty.missionstatus.adapter.in.http;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Service operations of contracts/mission-status, the write service's three (spec-kitty-events#434): {@code GET /api/v1/handshake}
 * (what this service is), {@code GET /api/v1/health} (ready or draining) and {@code POST /api/v1/shutdown} (drain and exit;
 * LAUNCHER.md "Stop"), under the adapter's {@code /api/v1} prefix. The shutdown answers 202 at once and the drain finishes off the request thread, so the answer reaches the launcher
 * before the process exits; a shutdown while already draining is answered 202 and starts nothing new.
 */
@RestController
class ServiceController {

  private final ServiceControl control;

  ServiceController(ServiceControl control) {
    this.control = control;
  }

  @GetMapping(path = "/handshake", produces = MediaType.APPLICATION_JSON_VALUE)
  ServiceBodies.Handshake handshake() {
    return control.handshake();
  }

  @GetMapping(path = "/health", produces = MediaType.APPLICATION_JSON_VALUE)
  ServiceBodies.Health health() {
    return control.health();
  }

  @PostMapping(path = "/shutdown")
  ResponseEntity<Void> shutdown() {
    control.stop();
    return ResponseEntity.status(HttpStatus.ACCEPTED).build();
  }
}
