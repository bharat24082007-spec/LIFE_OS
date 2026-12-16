# Known limitations

- Android 17 emulator tests verify app workflows and database upgrades. Physical biometric availability, alarm timing, Photo Picker compatibility and battery use differ across devices.
- Notification filtering uses both Android's notification redaction and LifeOS heuristics. It cannot guarantee recognition of every sensitive message.
- Users select Latin, Hindi or Telugu OCR for new imports and retries. Telugu uses Tesseract with the bundled `tel` model. Tests cover clear synthetic text, and mixed-script OCR, photographed documents, and localized app strings require more validation.
- The Windows companion, portable encrypted restore and the full V2 feature set remain tracked as independent roadmap work.
