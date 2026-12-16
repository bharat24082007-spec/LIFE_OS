# LifeOS security

LifeOS treats captured files, notification text and provider output as untrusted. It uses Android's sandbox and SQLCipher for stored database records. Keystore protects the database key and the encrypted provider settings. Provider credentials are neither included in data export nor kept in Git.

Network AI is opt-in. Each request shows its destination and proposed text before sending. Compatible providers and Ollama require a valid HTTPS endpoint. LifeOS uses platform certificate validation and does not follow redirects with credentials. Notification excerpts are excluded unless the user enables them in provider settings. Sensitive text screening is heuristic. Review the preview before approving.

Ordinary V1 ZIP export is unencrypted. Original attachments currently rely on Android app-private storage protections. See the roadmap for app-level attachment encryption, portable restore and Bridge verification.

The Telugu OCR model is from [Tesseract tessdata_fast 4.1.0](https://github.com/tesseract-ocr/tessdata_fast/tree/4.1.0). The pinned model SHA-256 is `d10691fddd5b67802e1c12800ebb321d3b8bcd8d24a2ac3ff206f93188c04ab5`. Its license is packaged as an app asset.

Report a vulnerability using a private GitHub security advisory if available. Avoid including real personal captures, API keys or unredacted logs.
