# LifeOS implementation plan

## V2.1 feature freeze

See [FEATURE_AUDIT.md](FEATURE_AUDIT.md) for the original requirement matrix and [TEST_REPORT.md](TEST_REPORT.md) for verification. Feature work pauses after the milestone tag until the [manual checks](MANUAL_TEST_CHECKLIST.md) are complete. The MVP entries below are historical snapshots.

## V2 development checklist

- [x] **A — Baseline.** Rerun the MVP APK, JVM and isolated emulator tests, including the SQLCipher upgrade fixture. Tag the verified commit. Review lint, replayability and public repository contents.
- [x] **B — Personal intelligence milestone.** Add opt-in AI providers, encrypted credentials, local retrieval, per-request review, streaming, conversation persistence, memory filters, related captures, commitments, and Hindi and Telugu OCR.
- [x] Add a guarded Gemini Nano integration and independent English, Hindi and Telugu localization for primary navigation and dashboard labels.
- [x] Add hybrid ranking, offline multilingual concept embeddings and optional EmbeddingGemma capture search.
- [x] Expand English, Hindi and Telugu Android screen resources.
- [ ] Verify translations on physical devices and close remaining platform and generated-text language gaps. Richer AI action proposals and custom collections remain open.
- [x] **C — Daily productivity milestone.** Add camera and voice capture, PDF text extraction with OCR fallback, QR/barcode capture, date-grouped planning, events and overlap reviews, AutoLife rules, and summary widgets.
- [x] Add opt-in enter/exit geofences, sampled battery and charging rules, and local weekday and time conditions.
- [ ] Complete device verification for location and scheduled background work. Network conditions and the expanded action catalogue remain open.
- [x] **D — Privacy milestone.** Encrypt original attachments and migrate existing data safely. Add a portable encrypted restore with integrity checks for captures, tasks and events.
- [x] Extend encrypted restore to reminders, links, conversations and citations, automations, execution history and selected settings.
- [ ] Add non-secret connection history and a durable privacy and consent audit.
- [x] **E — Windows milestone.** Build Windows Bridge with manual one-use pairing, TLS certificate pinning, client authentication, revocation, file integrity, clipboard and link exchange, and a guarded loopback Ollama proxy.
- [ ] Add discovery, multiple trusted devices, restart-persistent pairing, and resumable transfers.
- [x] **F — Build verification.** Generate Android and Windows development artifacts and verify offline Android workflows and cross-platform transfer fixtures.
- [ ] Complete physical and hardware-specific checks in [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md).

## MVP checkpoints

Each phase ends with an APK build, relevant tests, workflow checks and a record of any limits.

## Phase 1 — Foundation

- [x] Initialize the Gradle wrapper and native Compose application. Set up Hilt, Navigation Compose, Room, coroutines, a schema export and DataStore preferences.
- [x] Model durable captures and tasks with indexed states and source references. Implement repository mutations and observable screen data.
- [x] Build the Today, Inbox, Memory, Actions and Settings surfaces. Connect quick capture, note editing, favorites, archive, deletion with undo, and task creation and state changes.
- [x] Build the debug APK and verify repository operations and Android navigation.

The Phase 1 APK installed and launched on an Android 17 emulator. Both JVM tests and all four connected tests passed. The Today layout was inspected on the emulator in light mode. Theme preferences are persisted with DataStore.

## Phase 2 — Smart Capture

- [x] Accept system shares and Photo Picker images. Bound and validate capture inputs, preserve originals, and record processing outcomes.
- [x] Run bundled ML Kit OCR through restartable processing. Classify captures and produce evidence-linked, reviewable suggestions.
- [x] Add SQLite full-text indexing, source browsing, document extraction and tags. Verify suggestion duplicate and ambiguous-date behavior.

The Phase 2 APK built successfully. Five JVM tests and six connected tests passed on Android 17. Bundled OCR on a synthetic image also passed with emulator Wi-Fi and mobile data disabled. Import support covers text, links, common screenshots, PDF, UTF-8 text documents and audio files. PDF text extraction uses OCR on the first eight pages. Audio is saved as an attachment. Original source text remains available for suggestion review.

## Phase 3 — Notifications and briefings

- [x] Add opt-in notification access, a deny-by-default allowlist, sensitive-content exclusion and duplicate suppression.
- [x] Add reminder scheduling, snooze and boot recovery. Schedule configurable morning and evening briefings around Android delivery constraints.
- [x] Verify listener allowlisting, sensitive-content exclusion, permission revocation and reminder posting in Android emulator tests.

The Phase 3 APK built and passed nine JVM and six connected tests on Android 17. Notification capture is opt-in and starts with an empty app allowlist. Sensitive-content filtering is heuristic. Reminder and briefing delivery use inexact alarms, which Android may delay. Multiple reminders per task, permanent completion-history events, notification read tracking and standalone events or commitments remain open.

## Phase 4 — Personal intelligence

- [x] Add local retrieval and an offline provider with clickable evidence, an extensible provider boundary and explicit confirmation flows.
- [ ] Add local relationship suggestions and extension points for on-device AI, optional cloud AI and a paired desktop provider.
- [x] Verify grounded answers, handling of provider failure and ambiguous dates.

The Phase 4 APK built and passed twelve JVM and six connected tests on Android 17. The offline provider can find captures, list tasks and summarize matching notifications with links to saved sources. AI conversations live in the current app session. Additional providers, durable conversations and saved context relationships remain open.

## Phase 5 — Quality and security

- [x] Add privacy controls, retention, export and deletion, biometric app lock and encrypted Room storage. Verify data preservation in the plaintext-to-encrypted database upgrade.
- [x] Build and verify a signed debug APK. Add JVM, Room, OCR, migration, export, reminder and UI workflow tests.
- [ ] Test biometric authentication, alarm delivery under Doze and Photo Picker imports across Android versions and physical devices.
- [ ] Add broader document and audio intelligence, subtasks, manual events and commitments, restore from export, and app-level encryption of original attachments.
- [ ] Assess Context Engine, AutoLife and Bridge after the core workflows pass.

The final APK installed and cold-launched on the Android 17 emulator. All 12 JVM tests and 11 connected tests passed with emulator Wi-Fi and mobile data disabled. Android Lint reported zero errors and 12 warnings. The tested paths include shared-text intake, offline OCR, full-text search, suggestion creation, task completion, deletion undo, listener revocation and sensitive-notification exclusion, encrypted database migration, ZIP export, and reminder posting and snooze.

The debug MVP targets API 36, runs on API 26 and later, and was tested on an API 37 emulator. Because the database encryption key is device-bound, LifeOS disables Android app backup and device transfer. The user-generated ZIP is portable and unencrypted. Retention applies to captures and attached originals. Reminder and briefing alarms can be delayed by Android. The reminder test exercises schedule registration and calls the delivery path directly. It verifies Android notification posting and snooze without depending on the emulator's alarm batching. The only LifeAI provider in this build is the offline rules provider.
