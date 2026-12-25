---
section: Changed
---

- **The Mission Status API reads the scalars the Events contract types**
  ([#328](https://github.com/open-kitty/spec-kitty-events/issues/328), operator ruling "Read side
  follows"; #298). The ledger codec refuses a log holding a non-string annotation `wp_id`, a JSON
  float annotation `at`, or a `delta.release_runtime_claim` that is neither a boolean nor null, as the
  package's decoders do; the Mission is answered with `LEDGER_UNPARSEABLE`. Before, the service
  coerced or ignored these values and served it. A transition's non-string `wp_id` was already
  refused. Three fixtures pin the rules: `malformed-rows/non-string-annotation-wp-id`,
  `malformed-rows/non-boolean-release-claim` and `malformed-rows/float-annotation-at`. The release
  ships against package `13.0.0` (`conformance/manifest.json` and
  `StatusReducer.PORTED_EVENTS_VERSION`), and its goldens are the service's own output, checked
  against the package's `diary.reduce` (#380).
