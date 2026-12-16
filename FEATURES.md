# LifeOS features

See [FEATURE_AUDIT.md](FEATURE_AUDIT.md) for coverage against the original specifications, [TEST_REPORT.md](TEST_REPORT.md) for regression results, and [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md) for pending physical checks.

| Feature | What ships in V2.1 |
| --- | --- |
| Capture and OCR | Notes, links, Sharesheet, camera, bulk photos, PDFs, voice, QR/barcodes and offline Latin/Hindi/Telugu OCR. |
| Search | SQLite FTS, regional text and fuzzy title matching, cross-language concepts, optional local EmbeddingGemma capture ranking, date/type/category/source/tag filters. |
| Resurfacing | Today surfaces saved sources for deadlines, unfinished commitments and upcoming events. Turn it off in Settings. |
| LifeAI | Source citations, durable conversations, offline rules, configurable Gemini/OpenAI/compatible/Ollama, Windows Ollama and guarded Gemini Nano. Remote requests and task, note and event drafts require review. |
| Planning | Due-date groups, priority, events and overlap warnings, reminders and snooze, DayBrief and focus timer. |
| AutoLife | Supported capture, notification, task, periodic, battery/charging and geofence triggers with optional weekday/time conditions. Rules produce suggested tasks or execution history. |
| Windows Bridge | Authenticated TLS pairing, file and link exchange, clipboard in both directions, device status and optional Ollama. |
| Interface | English, Hindi and Telugu selection independent of system locale and OCR language. See [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md) for remaining English strings and platform surfaces. |
| Backup and privacy | Encrypted originals and portable backup for core records, joins, history, rules and selected preferences. Reminders and preference import require a separate choice on preview. |
