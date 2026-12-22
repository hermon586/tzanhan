# צנחן (Tzanhan)

Standalone Hebrew/RTL Android client for Skydive (`io.github.hermon586.tzanhan`), forked from [Freefall](https://github.com/colonelpanic8/freefall) by Ivan Malison under the MIT License.

## Structure
- `app/src/main/java/io/github/colonelpanic8/freefall/` — Kotlin/Compose Android client (`ui/`, `skydive/`, `control/`, `data/`, `auth/`, `assistant/`, `notifications/`, `service/`).
- Built-in `FreefallAccessibilityService` (Android 11+, no external apps required) with automatic fallback order `shizuku -> accessibility -> portal`.
- `build.gradle.kts` wires native Rust `ktrs` (`ktlintCheck`, `ktlintFormat`) and `fastCheck` (`ktlintCheck` + `testDebugUnitTest`).

## Invariants
- Never commit signing keystores (`*.jks`, `*.keystore`, `keystore.properties`), OAuth data, raw traces, or recordings.
- Preserve `LICENSE` and MIT attribution to Ivan Malison / Freefall.
- Pair `transport.dcid = 0` with an ordered, pre-negotiated SCTP channel with ID 0 and an empty label.
- Never send an unsupported `"output"` field on `computer.text` command receipts.
- Keep unit tests offline and credential-free.

## Checks
```sh
./gradlew fastCheck
./gradlew ktlintCheck lintDebug testDebugUnitTest
./gradlew --stop
```
