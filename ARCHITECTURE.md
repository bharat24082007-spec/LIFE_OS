# LifeOS architecture

Android uses Compose, Hilt and coroutine-based repositories. Room stores captures, tasks, alarms, events, automation rules/history, relationships and AI conversations in a SQLCipher database. Android Keystore protects its device-bound key. The schema 7 to 8 migration adds defaulted geofence, schedule and battery-threshold fields to automation rules.

The capture pipeline validates and bounds user-selected inputs before copying them into the encrypted vault. WorkManager extracts PDF text, OCR and barcodes and runs periodic work. User-initiated speech transcription reads a saved audio attachment via the private content provider and saves recognized text through the capture processing path. The notification listener checks effective permission and the selected-package allowlist before ingesting content.

Memory combines indexed SQLite FTS and a bounded regional matching path with normalized concept vectors. The optional EmbeddingGemma path streams baseline results first and reranks a limited set of captures in memory when a compatible model is available. AI retrieval shares local search and applies its own source and notification checks before network review. AI providers, local retrieval, conversation storage and transport have independent interfaces.

Portable backup writes an authenticated ZIP archive with stable JSON fields. Version 2 adds links, reminders, chats/citations, rules/history and selected preferences. Restore merges Room rows transactionally using capture, task, event, conversation and rule ID mapping. The attachment vault re-encrypts imported originals. A private journal tracks originals during restore so the next launch can reclaim unreferenced files after a process interruption. Selected device-side effects run after the Room transaction.

Events store UTC intervals and check overlaps before save. AutoLife executes bounded, deduplicated suggestions inside a transaction. Google Play services delivers opt-in region transitions to a private receiver. Rule evaluation rechecks enabled state, transition and the configured time window. WorkManager samples power state only while matching checks are scheduled.

The Windows companion is a separate Python/Tk process. It offers pinned TLS pairing with a one-time code and revocable token, bounded integrity-checked transfers and a user-enabled Ollama loopback proxy. Windows packaging is independent of Android.
