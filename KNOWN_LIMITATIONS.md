# Known limitations

- Android 17 emulator tests verify app workflows and database upgrades. Physical biometric availability, alarm timing, Photo Picker compatibility and battery use differ across devices.
- Notification filtering uses both Android's notification redaction and LifeOS heuristics. It cannot guarantee recognition of every sensitive message.
- Users select Latin, Hindi or Telugu OCR for new imports and retries. Telugu uses Tesseract with the bundled `tel` model. Tests cover clear synthetic text, and mixed-script OCR, photographed documents, and localized app strings require more validation.
- Portable backup restores captures, tasks and optional attachments. Portable backup also restores events. It skips duplicates and leaves reminder scheduling, conversations, settings and automation rules out of restore. Bundles are limited to 36 MiB. Full backup fidelity remains open.
- Windows Bridge uses one active Windows session with manual pairing. Automatic discovery, restart-persistent credentials, resumable transfers, and multiple trusted devices remain open. Android↔Windows pairing and transfer were tested with an emulator and a Windows TLS fixture.
- Voice recording stores audio. Transcription remains open. PDF processing is bounded to eight pages, with a text-layer path available on Android 15 and later.
- LifeAI currently uses ranked local search and deterministic offline answers. Semantic embeddings remain open. Gemini Nano needs supported hardware and an available Android AICore model. LifeOS uses opt-in HTTPS for remote providers and needs separately configured services.
- Interface language applies to the main navigation, dashboard labels and greetings. Many secondary screens still use English.
- AutoLife supports capture, approved notifications, task completion, due-soon, daily checks and manual runs. It creates suggested tasks or records insights. Hardware, location and exact-time automation triggers remain open.
