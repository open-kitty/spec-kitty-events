---
section: Migration
---

- For Core's launcher and client (#404): stop passing `--git-common-dir` (#418's entry below gives the command line), compare the handshake's `repositoryId` with the SHA-256 of the root's real path, write every status row through the service (its lock is no longer Core's), and on `409 TRANSITION_REJECTED` (`stale_from_lane`) re-read the record and decide again. The Python write client loses `RequestContext.checkout`, `RequestContext.write_surface`, `RequestContext.destination_ref`, the `WriteSurface` class and `DurabilityAck.status_commit`.
