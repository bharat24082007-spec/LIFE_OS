# Known limitations

- Android 17 emulator tests verify app workflows and database upgrades. Physical biometric availability, alarm timing, Photo Picker compatibility and battery use differ across devices.
- Notification filtering uses both Android's notification redaction and LifeOS heuristics. It cannot guarantee recognition of every sensitive message.
- Users select Latin, Hindi or Telugu OCR for new imports and retries. Telugu uses Tesseract with the bundled `tel` model. Tests cover clear synthetic text, and mixed-script OCR, photographed documents, and localized app strings require more validation.
- Portable backup restores captures, tasks and optional attachments. It skips duplicates and leaves reminder scheduling, conversations, settings and automation rules out of restore. Bundles are limited to 36 MiB. Full backup fidelity remains open.
- AutoLife supports capture, approved notifications, task completion, due-soon, daily checks and manual runs. It creates suggested tasks or records insights. Hardware, location and exact-time automation triggers remain open.
