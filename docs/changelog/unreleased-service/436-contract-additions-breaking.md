---
section: Breaking
---

- **A state name is at most 64 code points and compared by code point** (#436, WP09; #386 item 2, Operator ruling Q-10; [`contracts/mission-write/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/CHANGELOG.md)). `StateName` (a transition's `to_lane`, a subtask status, a progression's `from_state` and `transition.to`) and `TransitionRow`'s `from_lane` take `maxLength: 64`, counted in Unicode code points. The write service refuses a longer name (`400 REQUEST_MALFORMED`), and both services read a stored line holding one as unparseable (`409 LEDGER_UNPARSEABLE`, `ledger_unparseable`). Names are equal exactly when their code points are: no Unicode normalisation, no case folding. No state name Core writes today is longer than 13 characters.
