# WP01 spike findings: generator, stored rows, retry, tolerance, native

WP01 of Mission `events-13-full-cut-01MASNQX` (#436), revision 2 (T001-T005, T063-T066). This note
settles the eight points of the WP prompt. The spike code lived on the throwaway branch
`spike/events-13-generator` (commit `7cb0f47d`, deleted after this note). Nothing of it is on the
Mission branch.

## How the spike ran

- **Contract.** A throwaway module, `contracts/spike-events13/`, was written by a script into split
  files and bundled with `contracts/tools/bundle.py --module spike-events13 --bundle-only` (9 path
  items, 217 schema files). It holds:
  - the 32 Mission variants;
  - the 3-way `kind` union;
  - both `fact_type` forms;
  - the five stored-row candidates;
  - `Actor`, the open enums, `AnnotationDelta`, and the transition-plus-claim unit;
  - `type: [X, 'null']` everywhere a member is nullable.
- **Instances.** One instances file served every check: 359 valid, 8 open (unknown enum values, unknown
  members, unknown `fact_type`) and 24 invalid.
- **Python.** Clients came from the pinned generator (7.25.0) through `contracts/build.gradle`'s
  `pythonClient_<module>` task, with spike switches added on the spike branch. Each case went through
  `from_json`, then `to_json`, and the input and output were compared as **JCS bytes** (`rfc8785`), not
  as objects. Results by client configuration (counts over all 391 cases):

| Client | Configuration | OK | LOSSY | FAIL | invalid accepted |
|---|---|---|---|---|---|
| baseline | today's `build.gradle` (normalizer, enum check deleted) | 43 | 87 | 237 | 9 |
| A | normalizer removed, enum check kept, `_missing_` and `from_dict` templates, hoisting of enums and `oneOf`s | 198 | 66 | 103 | 9 |
| B | A + discriminator derived from `const` | 195 | 66 | 106 | 13 |
| C | B + `useOneOfDiscriminatorLookup=true` | 195 | 66 | 106 | 13 |
| D | C without the `from_dict` template change | 102 | 159 | 106 | 13 |
| **E** | **C + `disallowAdditionalPropertiesIfNotPresent=true`** | **195** | **64** | **108** | **4** |

  In A to E, every remaining FAIL and LOSSY comes from a candidate rejected below (`allOf` stored rows,
  `unevaluatedProperties`, `readOnly`) or from an `open/` case discussed in point 6. The families the
  recommended shape uses all round-trip byte-identically in E:
  - `mission` 34/34;
  - nested stored Mission rows 64/64 (with and without `idempotency_key`);
  - `wp` and `wp-nested` 9/9 each;
  - nested stored work-package rows 5/5;
  - `unit` 4/4.
- **JVM.** A standalone Gradle build (`spike/jvm`) ran networknt `json-schema-validator` 3.0.8 (the
  version already in `gradle/libs.versions.toml`), Jackson 3.1.5, and two JCS implementations over
  the same instances. It also generated the Spring stub. The native images were built with GraalVM CE
  25.0.2 and Native Build Tools 1.1.8, the plugin version command-cli uses.
- **Retry and claim.** A stand-in write route (Python, *not* the Java service) implemented the proposed
  idempotency rule and was driven through client E's generated `DefaultApi`. It validates each body
  against the bundle with `jsonschema` 2020-12.

Commands (from the spike worktree; `OUT` is a directory outside the repository):

```
uv run python spike/gen_contract.py && uv run python spike/instances.py $OUT/instances.json
uv run python contracts/tools/bundle.py --root contracts --module spike-events13 --out $OUT --bundle-only
spike/gen_python.sh E -PspikeNormalizer=false -PspikeTemplates=open -PspikeHoist=true \
    -PspikeDiscriminator=true -PspikeLookup=true -PspikeStrict=true      # ./gradlew -p contracts :contracts:pythonClient_spike-events13
python -I spike/roundtrip.py $OUT/clients/E $OUT/instances.json           # JCS byte comparison per case
python -I spike/claim_journey.py $OUT/clients/E $OUT/bundle-schemas.json  # T064
./gradlew -p spike/jvm run --args=$OUT/jvmdata                            # validator + JCS on the JVM
GRAALVM_HOME=… spike/native_build.sh $OUT/native Main true|false          # nativeCompile, then run the binary on the same data
./gradlew -p spike/jvm compileStubJava -PstubSpec=<bundle|model view> -PstubOneOfInterfaces=false|true
```

## 1. Schema style and simplifications (T066)

**Settled:**
- Each variant states its tag once, as `{type: string, const: <value>}`.
- The split contract carries **no `discriminator` keyword**. `contract_resolver.py` refuses it
  (`UNSUPPORTED_KEYWORDS`), and there is no need to teach it.
- The Python model view (`pythonClientView`) **derives** each `discriminator` and its `mapping` from
  the variants' constants. It hoists titled enums and titled `oneOf`s, as well as titled objects, so
  that every mapping can point at a hoisted component.

The `const` is the single representation of the tag; the discriminator is generated from it.

**Evidence:**
- **`const` needs `type: string`.** Without it, the generator types the member `Optional[Any]`. Nothing
  then checks the tag, and every 32-way parse fails with "Multiple matches" (first run: FAIL on all 32
  Mission rows). With the type set and the enum check kept, the `const` becomes a checked one-value
  enum, and all 32 variants resolve uniquely, in A as well as in C.
- **Today's configuration cannot carry the cut.** The baseline client:
  - matches 34/34 Mission rows "multiply";
  - turns absent members into `null` (87 LOSSY);
  - fails every row with a `\p{…}` pattern.
- **`\p{Cc}` breaks the Python client.** Python's `re` has no `\p`, so the proposal's lane pattern
  `^[^\s\p{Cc}]+$` makes every transition fail with `bad escape \p`. WP03 writes control characters as
  explicit ranges: `^[^\s\u0000-\u001f\u007f-\u009f]+$` was used here and works in Python, in networknt
  and in the native image.
- **Spring stub.** It is generated as `service/build.gradle.kts` generates it today (`spring`,
  `interfaceOnly`, `openApiNullable=false`).
  - From the **model view** it compiles: 215 models, `@JsonTypeInfo`/`@JsonSubTypes` on `event_type`.
  - From the raw bundle it also compiles, but numbers types (`MissionRow1`, `DefinitionReference1`).
  - `useOneOfInterfaces=true` fails to compile, but only on the rejected `allOf`/`unevaluatedProperties`
    candidates.
  - WP03 generates any Spring models from the same model view as the Python client. The services keep
    validating raw JSON with the schema validator and mapping rows by hand (no generated row binding).

| Construction | Kept? | Consumer need, or why dropped |
|---|---|---|
| 32-way Mission `oneOf` on `event_type`, one level | **Kept** | Core reads each Mission row type with its own typed payload. With the derived discriminator and lookup, a parse is a dictionary lookup (0.11 ms/row), not 32 trials. No simpler shape gives typed payloads. A single envelope with an untyped `payload` loses the types, and nesting families adds a level for nothing. |
| 3-way `kind` `oneOf` | **Kept** | Core writes and reads three row kinds. |
| `fact_type` as `if`/`then` | **Dropped** | The client types `payload` as `Dict[str, Any]` and enforces nothing: a landing fact with an admission payload is accepted, and so is a progression outcome without `definition`. |
| `fact_type` as a nested discriminated `oneOf` inside `payload` | **Kept** (point 2) | Typed fact payloads, enforced by the client and by networknt. |
| Stored row as `allOf` over the request `oneOf` | **Dropped** (point 3) | Fails everywhere. |
| `Actor` string-or-object `oneOf` | **Kept** | Round-trips in both forms, and the empty string is refused. |
| `FollowUp` commit/pr `oneOf` (#432) | **Kept** | Typed, and enforced on both sides. |
| `discriminator` written in the contract | **Not used** | Derived in the view from `const` (one representation, no resolver change). |

## 2. `fact_type` mechanism

**Settled:** a **nested discriminated `oneOf`**.
- `OperationalFactRow.payload` is `OperationalFactPayload`: a `oneOf` of `AdmissionFact`,
  `ContributionBoundaryFact`, `LandingFact` and `ProgressionOutcomeFact`.
- Each of these carries `fact_type: {type: string, const: …}` plus its payload members.
- Results:
  - Client: 9/9 round-trips.
  - Client and JVM: a mismatched payload is refused.
- **`definition` for `progression_outcome`.** It stays on the row as an optional member, and only the
  service checks that it is required for that fact type. The alternative is to move `definition` into
  `ProgressionOutcomeFact`, where the schema expresses the requirement itself. That is the simpler rule,
  and it is recommended to WP03.
- **Consequence (point 6):** `fact_type` is a discriminator value, so it cannot be an open enum. An
  unknown fact type has no variant to land in.

## 3. One definition for request and stored rows (T063, FR-006, SC-010)

**Reproduced:** the `allOf` of a closed request `oneOf` and the service's members refuses every stored
row:
- networknt (JVM and native): 0/32 Mission rows and 0/9 work-package rows validate ("must be valid to
  one and only one schema, but 0 are valid");
- the Python client merges the variants into one model: 32/32 FAIL.

| Candidate | networknt (JVM, native) | Python client | Verdict |
|---|---|---|---|
| `allOf` [closed request `oneOf`, stored members] | stored rows refused | fails | rejected |
| `unevaluatedProperties: false` over open bodies | correct: request refuses `event_id`, stored accepts it, undeclared members refused | broken: 32/32 FAIL (`no attribute 'payload'`) | rejected (the generator cannot read it) |
| one flat schema, `event_id`/`idempotency_key` `readOnly` | stored accepted, but **a request carrying `event_id` passes** (validators do not enforce `readOnly`) | `to_dict` **drops** the `readOnly` members: 64/64 LOSSY | rejected |
| per-variant stored copies | correct | correct | rejected: a second copy of every definition (SC-010 forbids hand-copied stored schemas) |
| **nested: `{event_id, idempotency_key?, row: <request row>}`, closed** | **correct**, both forms, JVM and native | **correct**: 64/64 Mission and 5/5 WP round-trips, with and without the key | **chosen** |

**Settled:** `StoredMissionRow = {event_id, idempotency_key?, row: MissionRow}` and
`StoredWorkPackageRow = {event_id, idempotency_key?, row: WorkPackageRow}`, both closed.
- The request row is defined once, and the stored form references it unchanged.
- A request row carrying `event_id` is refused by the closed request schema. The nested check
  `bad/nested-row-carries-event-id` is refused by networknt.
- The Spring stub generates it as a plain class (`StoredMissionRowNested { eventId, idempotencyKey,
  row }`).
- The history item becomes `{seq, event_id, idempotency_key?, row}`, the stored form plus `seq`, with
  no further wrapper.

**What WP03 and WP08 must take on:**
- **The stored line is no longer flat.** The ledger line is the JCS form of
  `{"event_id":…,"idempotency_key":…,"row":{…}}`. This changes FR-006's wording ("request row plus
  `event_id`") from a flat to a nested reading.
- **It also gives request equivalence for free (point 7).** The `row` members under a key *are* the
  request rows, so equivalence is a JCS comparison of `row`s, with no side table.

## 4. `useOneOfDiscriminatorLookup`

**Settled: on**, with the discriminator derived as in point 1.
- **Correctness.** Results are the same with lookup on and off (B and C differ only in error text), so
  correctness does not depend on it.
- **Speed.** `MissionRow.from_json` takes 0.69 ms/row with no discriminator, 0.60 ms with a
  discriminator but no lookup, and **0.11 ms with lookup** (640 parses over the 32 variants).
- **Errors.** With lookup they name the variant's own failure (`1 validation error for
  MissionCreatedPayload`) instead of 32 trial failures, and an unknown tag reads "Failed to lookup data
  type from the field `event_type`".

## 5. Validator, JCS and native configuration

**Validator: networknt `json-schema-validator` 3.0.8**, as already pinned, with Draft 2020-12 as the
default dialect and format assertions on.
- **Bundle use.** Each titled schema is taken from the inlined bundle and compiled, as the existing
  `ContractValidator` does.
- **Results.** Over the 391 instances, every valid case of the kept shapes passes and every invalid
  case is refused, except the `readOnly` one (point 3). The JVM and the native image give
  **byte-identical** results.
- **Native configuration.** The jar ships `META-INF/native-image/…/reflect-config.json` and
  `resource-config.json` (meta-schemas `draft/.*`, `ucd/.*`, messages). An image built with
  `metadataRepository` disabled validates all 391 instances identically.
- **One exception, `format: date-time`.** Its `ethlo` ITU parser needs `leap_second_dates.csv`, which
  only the GraalVM reachability metadata repository adds:
  - with the repository **off**, the first date-time check throws `ExceptionInInitializerError`;
  - with it **on** (Native Build Tools' default, and command-cli's), it works.
  
  WP03 keeps `metadataRepository` enabled, or adds `resource-config` for `leap_second_dates.csv`. Since
  `Instant` is a `pattern`, the simplest course is not to rely on `format` assertions.
- **Native image size** (GraalVM CE 25.0.2, linux-x64, no Spring):
  - baseline (`Hello`): 14.4 MB;
  - with validator + Jackson 3 + JCS: 33.3 MB, so **about +19 MB**.
- **Start-up to a first validation and canonicalisation:** about 10 ms native against 454 ms on the
  JVM. A whole process run is 15-30 ms (Hello: 5-8 ms).
- **The 391-instance run:** 191 ms native, 801 ms on the JVM (first run).
- **In the Spring service.** The services' deltas will be smaller in relative terms, since Jackson 3 is
  already in them. This was not measured inside the Spring images (see "Not exercised").

**JCS: an in-repo writer over the strict Jackson 3 tree.** It sorts members by `String.compareTo`
(UTF-16 code units), escapes only `"`, `\` and control characters (`\b \f \n \r \t`, otherwise
`\u00xx`), and formats numbers in ES6 shortest form. Number formatting uses
`io.github.erdtman:java-json-canonicalization:1.1`'s `NumberToJSON`, or the in-repo formatter as the
fallback.

Evidence, JVM and native identical:

| Check | in-repo writer | library (`JsonCanonicalizer`) |
|---|---|---|
| RFC 8785 / cyberphone vectors (arrays, french, structures, unicode, values, weird) | 6/6 | 6/6 |
| ES6 `Number::toString`, 200,000 binary64 values (Node 22 as reference; random bit patterns, short decimals, edge values) | 0 mismatches *after a fix*; before it, 2 (`Double.MIN_VALUE` as `4.9e-324`, not `5e-324`) | 0 mismatches |
| duplicate member, `NaN`, `Infinity`, `-Infinity`, trailing tokens | all refused (Jackson `STRICT_DUPLICATE_DETECTION`, `FAIL_ON_TRAILING_TOKENS`) | all refused |

- **Why the library's number formatting.** The in-repo formatter depends on a subtle property of the
  JDK: `Double.toString` always shows two digits where the shortest form has one. The 2018 library,
  10 classes with no dependencies, passed everything first time. The structure writer stays in-repo:
  about 60 lines, a single parse, and the strictness owned by the service's own Jackson.
- **For WP03, two observations:**
  - Jackson accepts an unpaired-surrogate escape (`"\ud800"`), so the I-JSON refusal of §2 needs an
    explicit check in the line reader.
  - `9007199254740993` canonicalises to `9007199254740992` (binary64, as RFC 8785 requires), so every
    `integer` member needs `minimum`/`maximum` of ±(2^53−1) in the schema, or the JCS line changes the
    value.

## 6. Tolerance list (T065, FR-039, SC-013)

**Agreement found.** Three sides were checked against the same instances:
- the contract marking;
- networknt (JVM and native);
- generated client E.

| Location | Contract | JVM validator | Client E | Reason it is open |
|---|---|---|---|---|
| `WriteRefusalCode`, `WriteRefusalReason` (and the read refusal codes) | `x-enum-open: true` | refuses an unknown value: these are written by the service, which never writes one | **keeps** it (`WriteRefusalCode.UNKNOWN: 'LEDGER_FROM_THE_FUTURE'`, re-serialised as written) | A client must route a code it does not know (generic handling) when a newer service adds one. |
| Fact payload values (`decision`, `result`, guard `result`) | `x-enum-open: true` | refused on write | kept | **None found.** Facts have no consumer (enablers). **Flag for WP03:** close them, or give the reason. |
| `FoldAnomalyReason`, `AuthorityBasis` | `x-enum-open: true` (proposal) | not exercised | the same mechanism | Anomaly reasons: a reader shows an anomaly it does not know. `AuthorityBasis`: **no reason found, flag for WP03.** |
| `OperationalFactType` | listed as an open enum in FR-029 | refused | **cannot be kept**: as a discriminator value (point 2), an unknown fact type has no variant, so the row fails to parse | **Remove from FR-029's open list.** The same holds for `kind` and `event_type`: a new row type is a new variant. |
| `policy_metadata`, `evidence`, `review_result`, `review`, `policy_source`, `cleared_merge`, `significance_score`, `actual_participants` items | `x-open: writer-vocabulary` | any members accepted | every member kept, nested values included (all round-trips OK) | Writer vocabulary that Events does not interpret. |
| Every other object | `additionalProperties: false` | unknown member refused | E: **refused** (`Error due to additional fields`); **today's option (`disallowAdditionalPropertiesIfNotPresent=false`) silently DROPS it** (LOSSY) | Closed by FR-039. |

- **How the open enums are kept.** By a `model_enum.mustache` override for `x-enum-open` enums: a
  `_missing_` that returns a pseudo-member named `UNKNOWN` holding the raw value. A closed enum still
  refuses an unknown value. `enumUnknownDefaultCase=true` still adds a literal
  `UNKNOWN_DEFAULT_OPEN_API` member and an `unknown_default_open_api` value to inline one-value enums.
  `_missing_` supersedes it, so **WP03 drops `enumUnknownDefaultCase`.**
- **To agree with FR-039, the client option flips to the generator's default,
  `disallowAdditionalPropertiesIfNotPresent=true`.** `docs/guides/python-client.md` gives the opposite
  reason today ("a member a later minor adds is kept"), and the observed behaviour is a silent drop,
  not a keep. Consequence: a member added to any served closed form breaks every older client.
  Under FR-039 such an addition is a major change, unless it goes into an open object. This is raised
  as a question below.
- **The read side (F13).** networknt enforces `enum` and does not know `x-enum-open`. So the strict
  schema serves the *write* gate. A reader of stored lines must not refuse an open-enum value that a
  newer writer stored. WP04 parses stored lines without enum checks at those locations, or runs the
  validator with a keyword that relaxes `enum` where `x-enum-open` is set.

## 7. Transition plus claim; lost response and retry (T064, FR-037, FR-038, SC-012, SC-014)

**The shape that makes RC9's contradiction impossible:**
`TransitionUnitRequest = {transition: TransitionRow, annotation?: AnnotationDelta}`, closed. The
service writes the transition row, then an annotation row with the transition's `mission_id`, `wp_id`,
`at` and `actor`.
- `TransitionRow` has no claim member. The claim triple and `implementer` exist only on
  `AnnotationDelta`.
- The fold reads claim slots from annotation rows only, which settles FR-038.
- Claim words inside `policy_metadata` are recorded as the writer's vocabulary and never read as a
  claim (exercised). `policy_metadata` keeps no `propertyNames` restriction. Such a restriction was
  tried and dropped as a retired rule in the contract.

Journey through client E's `DefaultApi.record_transition_unit`, with an `Idempotency-Key`, against the
stand-in route. **17/17 checks passed:**

| Step | Outcome |
|---|---|
| Normal | One acknowledgement, two minted `event_id`s; claim projected from the annotation. |
| Response lost after the append | Client gets `TRANSPORT ProtocolError` (urllib3 does not retry a POST). The retry with the same key gets the **same two ids**, appends nothing, and a further retry returns the identical acknowledgement. |
| Request lost before the append | The retry appends once. |
| Service stopped after the transition line, before the annotation | The transition is durable alone, and the claim is still the previous annotation's. The retry **completes the unit**: it appends only the annotation, keeps the first id and answers both. A further retry replays. |
| Same key, different request | `422 IDEMPOTENCY_KEY_REUSED`, nothing appended. |
| No key, response lost | The retry appends a **second copy** (shown as the hazard). |
| Claim member on the transition row | A raw request is refused `400 REQUEST_MALFORMED` by the closed schema. Client E refuses to build it (`additional fields … agent`). Today's client option would silently drop it. Never recorded. |
| Stored rows read back | Byte-identical through `StoredWorkPackageRowNested`. |
| Release with `null` | Clears the slots; `implementer` stays. |

**Retry mechanism for WP03 and WP08 (and ADR-0010 D-4):**
- **An all-or-nothing append alone is not enough.** A crash can leave the unit's first line complete
  and the second torn; the torn tail is repaired away, and the first line stays. So the retry must
  **complete a unit cut short under its key**. The rule decided from the ledger, with no side table:
  - Take the rows stored under the key, in order. Their `row` members are compared, as JCS, with the
    rows the request makes.
  - **Equal and complete:** append nothing, and answer their ids.
  - **A strict prefix:** append the missing rows only, minting ids for them alone, and answer all the
    ids.
  - **Anything else:** `422 IDEMPOTENCY_KEY_REUSED`.
- **The nested stored form (point 3) is what makes this exact.** The request rows are stored unchanged.
- **Proposed text for ADR-0010 D-4:** "A keyed write is recognised from the ledger. Request equivalence
  compares the stored `row`s under the key with the request's rows as JCS; service-minted members never
  take part. Equal: no append, the first ids. Prefix: the remainder is appended once. Otherwise: 422."
- **Three follow-ups:**
  - **Drop `replayed` from the acknowledgement** (or any other per-answer flag). The completing answer
    and the replay differed only by it. "One consistent acknowledgement" then means byte-identical:
    `{event_ids}`.
  - **Make `Idempotency-Key` required on the write routes,** since an unkeyed lost response cannot be
    retried safely. The generated client can also default it.
  - **A completed unit may not be contiguous.** If another write lands between the cut and the retry,
    the completed annotation sorts after it in `event_id` order. Its `at` is the transition's, so the
    projection is unaffected. It is recorded as expected behaviour.

## 8. Python fallback

**None needed.** With `type: string` on each `const`, the enum check kept, the derived discriminator
and lookup, the generated `oneOf` wrapper resolves all 32 + 3 + 4 + 2 unions exactly. The per-family
union fallback was not built.

### The Python generator change, as WP03 applies it (§7 of the proposal, amended)

1. Remove the `REMOVE_ANYOF_ONEOF_AND_KEEP_PROPERTIES_ONLY` normalizer, and keep the stock enum check
   (delete the deletion).
2. `model_enum.mustache`: `_missing_` for `x-enum-open` enums, anchored on `def from_json`.
3. **`model_generic.mustache`'s `from_dict`, not `to_dict`.** `to_dict` already honours
   `model_fields_set`. The defect is that `from_dict` passes `obj.get(k)` for every property, which
   marks absent members as set to `None`, so an absent member serialises as `null`: client D has 159
   LOSSY. The change filters the dict to the keys present in `obj`. With it, absent stays absent and
   `null` stays `null` (`delta: {"agent": null, "note": "n"}` round-trips exactly).
4. Model view:
   - hoist titled enums and titled `oneOf`s, including inside `allOf` parts;
   - derive the `discriminator` from the variants' `const`.
5. Options:
   - `useOneOfDiscriminatorLookup=true`;
   - `disallowAdditionalPropertiesIfNotPresent=true`;
   - drop `enumUnknownDefaultCase`.

## Not exercised

- **Running services.** The real Java services and their Spring native images. The JVM side here is a
  standalone validator/JCS program and a compiled Spring stub, not a running service. The size and
  start-up deltas inside the Spring images remain for WP03.
- **The real write route.** The retry and claim journey ran against a Python stand-in of the proposed
  rule, not the Java write service. SC-012 and SC-014 against running services stay with WP03 and
  WP08. The Mission route's retry was not exercised (WP08).
- **Platforms.** Native images on linux-arm64 and windows-x64; only linux-x64 was built.
- **Real payload member sets.** The 32 Mission payloads were simplified (shared generic members plus
  the specific ones in §3.4), not the real `.v2` member sets.
- **Remaining enums.** `FoldAnomalyReason` and `AuthorityBasis` were not modelled.
- **Wheel and smoke checks.** `client_smoke.py` and `scripts/ci/python-client/check.sh` (SC-006) were
  not run: no wheel was built.
- **Generated reflection configuration.** None was needed for the validator or JCS (the plain program
  used no reflection of its own). Generated Spring models in an image go through Spring AOT, as
  today; that was not tried in a native build.
