# LifeOS verification

## V2.1 feature freeze

Android build 2.1.0 (version code 3) targets API 36 and supports API 26+. The Gradle build, unit suite and lint ran from the offline dependency cache. Android instrumentation ran on the dedicated Android 17/API 37 emulator with airplane mode enabled and no default network. It used synthetic records.

| Check | Final result |
| --- | --- |
| Android debug and instrumentation APKs | Built and installed successfully |
| JVM regression tests | 20 passed |
| Offline Android instrumentation | 27 passed. The runner reported 28 tests because it included the Bridge fixture's expected assumption skip |
| Windows TLS interoperability | 1 Android instrumentation test passed separately with an authenticated Windows fixture over ADB local forwarding |
| Windows protocol regressions | 5 passed, including intentional connection interruption, authentication, revocation, integrity and mocked Ollama streaming |
| Android Lint | 0 errors, 13 warnings and 1 hint. Warnings concern target API, Gradle or dependency versions. The hint concerns Compose numeric state boxing |
| Package checks | Android debug signature and 16 KiB ZIP alignment passed. All 18 arm64/x86_64 native libraries had 16 KiB ELF load alignment. The unsigned Windows x64 executable passed its startup and TLS certificate self-test |

New fixtures cover cross-language concept ranking, bounded geofence inputs, scheduled power-rule limits, encrypted V1-format restore, V2 original and record transfer, ID remapping, duplicate import and interrupted-restore cleanup. Existing coverage includes SQLCipher data migration, offline OCR and capture, regional resources, task and event flows, notification filtering, reminders, provider fallback and Windows file/clipboard exchange.

An earlier UI test attempt did not reach Capture Details after a search-result click. The complete suite passed on the final build with that test included. The development emulator had an intermediate unreleased Room schema. Only synthetic app data on the dedicated test emulator was reset. The released-schema migration fixture remained in the full suite.

| Artifact | SHA-256 |
| --- | --- |
| `app/build/outputs/apk/debug/app-debug.apk` | `0657e56085aa51bb5d76200025d8e5398ea0a0d290b347abc21d5e661e1018b9` |
| `bridge/dist/LifeOSBridge.exe` | `8f9397b741bf46efdf0cc8f868c877c2a9242f7962962e63669730463085dd7c` |

Open physical-device and live-provider checks are listed in [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md).

## V1 checkpoint

The published source checkpoint is `06c85f3`, tagged `v1-mvp-verified`. A fresh debug APK, JVM test run and Android Lint run succeeded using the Gradle wrapper in offline mode. The build ran 12 JVM tests with no failures. Lint reported 0 errors and 11 warnings. The remaining warnings concern the target API, Kotlin extension suggestions and redundant checks.

All 11 Android tests passed on the isolated Android 17 emulator `LifeOS_V2`. The suite covered shared text, the offline OCR fixture, search, tasks, notifications, reminder posting, ZIP export and migration from plaintext SQLite to SQLCipher. The existing emulator and its app data were kept separate from the test instance.

## V2 provider milestone

The debug APK and test APK built successfully. All 12 JVM tests and 13 Android tests passed on the dedicated API 37 emulator without a default network. Android Lint reported zero errors. Added coverage for the version 3→4 migration, durable conversation creation, renaming and deletion, protocol parsing, and rejection of unsafe provider addresses. Live third-party endpoints were not contacted.

## V2 memory, commitment and multilingual milestone

The debug APK and lint run succeeded with zero lint errors. All 16 JVM tests and 14 Android tests passed on the isolated offline emulator. The Android suite exercised the schema 3→4→5 upgrade and recognized synthetic Hindi and Telugu screenshots using the bundled engines. JVM fixtures covered transcript-safe commitment detection, relative dates, title resemblance and conflicting deadlines. Field accuracy on physical-device photography remains open.

## V2 planning, automation and privacy milestone

The app and test APKs built successfully. All 16 JVM tests and 18 Android tests passed on the isolated Android 17 emulator without a default network. Android Lint reported zero errors. New tests covered rule execution and deduplication, rollout migration through Room schema 6, attachment conversion and tamper detection, backup authentication, restore to a separate database and duplicate skipping.

## V2 Bridge and capture milestone

The Android debug APK built, verified with `apksigner`, passed ZIP alignment checks and installed on the dedicated Android 17 emulator. All 18 JVM tests passed. The offline suite passed all 22 non-Bridge Android tests. The remaining Android test passed separately against the Windows TLS fixture with local ADB forwarding and no default internet route. This fixture authenticated both endpoints, copied synthetic clipboard text, and transferred and verified files in both directions. Android Lint reported zero errors, 20 warnings and one hint.

Four Windows tests passed, covering certificate validation, single-use pairing, revocation, file integrity and names, interrupted uploads, and Ollama proxy availability. The packaged x64 executable initialized Tk and generated and loaded its TLS certificate in a launch smoke test. Physical-device camera and audio checks, third-party AI credentials, and real Ollama hardware remain outside this verification.

## V2 preview build

The final Android build is version 0.2.0, targeting API 36 with a minimum of API 26. All 18 JVM tests passed, along with 24 offline Android tests and one Android-to-Windows TLS integration test run separately against the Windows fixture. The Android suite verified language-specific resources, regional OCR and search, the unavailable Gemini Nano fallback, and Room upgrades from the MVP. Live Gemini Nano generation needs supported hardware. Android Lint reported 0 errors, 23 warnings and 1 hint.

The Windows suite passed five tests, including an authenticated streaming Ollama fixture. The unsigned Windows x64 package passed its isolated startup and certificate smoke test. The signed Android debug APK passed signature and ZIP alignment checks. The arm64 and x86_64 native load segments also have at least 16 KiB ELF alignment.

| Artifact | SHA-256 |
| --- | --- |
| `app/build/outputs/apk/debug/app-debug.apk` | `ed69d687603392c40645bdff09d46441ada7e131941595dad93533880f5e1f90` |
| `bridge/dist/LifeOSBridge.exe` | `beb131271bf9ff91b8ee3511d7b1d96b8d34fd16e5349a6393295e2298045a17` |

