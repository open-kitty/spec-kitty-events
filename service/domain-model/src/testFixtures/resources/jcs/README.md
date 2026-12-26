# JCS test data

- `in-*.json`, `out-*.json`: the RFC 8785 test vectors of
  [cyberphone/json-canonicalization](https://github.com/cyberphone/json-canonicalization/tree/master/testdata)
  (Apache License 2.0), copied unchanged: each input file canonicalises to its output file byte for byte.
- `es6-sample.csv`: 4,027 binary64 values (their bits in hex) with ECMAScript's `Number::toString` of each, written by
  `node es6-sample.js > es6-sample.csv` (Node 22): edge values, 3,000 random bit patterns and 1,000 short decimals, from a fixed seed.
