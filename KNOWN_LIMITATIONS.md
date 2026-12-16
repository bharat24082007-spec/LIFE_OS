# Known limitations

- Android 17 emulator tests verify app workflows and database upgrades. Physical biometric availability, alarm timing, Photo Picker compatibility and battery use differ across devices.
- Notification filtering uses both Android's notification redaction and LifeOS heuristics. It cannot guarantee recognition of every sensitive message.
- Screenshot OCR currently uses the bundled Latin recognizer. Telugu and other unsupported scripts need an explicitly verified engine.
- The Windows companion, portable encrypted restore and the full V2 feature set remain tracked as independent roadmap work.
