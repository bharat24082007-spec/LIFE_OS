# LifeOS security

LifeOS treats captured files, notification text and provider output as untrusted. It uses Android's sandbox and SQLCipher for stored database records. Keystore protects the database key and the encrypted provider settings. Provider credentials are neither included in data export nor kept in Git.

Network AI is opt-in. Each request shows its destination and proposed text before sending. Compatible providers and Ollama require a valid HTTPS endpoint. LifeOS uses platform certificate validation and does not follow redirects with credentials. Notification excerpts are excluded unless the user enables them in provider settings. Sensitive text screening is heuristic. Review the preview before approving.

Ordinary ZIP export is unencrypted. The encrypted backup option protects a portable ZIP payload with AES-256-GCM and PBKDF2-HMAC-SHA256 using a 128-bit random salt and 600,000 iterations. The encrypted restore checks authentication, format version, ZIP path names and size limits before restoring records. Restore merges captures, tasks, events, approved memory links, conversations and citations, automation definitions/history and optional originals in a Room transaction. It remaps references to the new local IDs. Reminders and selected settings require explicit restore choices. A private restore journal records newly written vault IDs until the transaction commits. Recovery checks live references before removing an original. New rules start disabled. Backup excludes Android grants, keys, credentials, provider connection settings and retention policy.

Original attachment records use AES-256-GCM with Android Keystore and a per-file nonce. A successful migration replaces existing plaintext with an authenticated file using atomic writes. External viewers receive only a read grant to an explicitly selected original.

The Telugu OCR model is from [Tesseract tessdata_fast 4.1.0](https://github.com/tesseract-ocr/tessdata_fast/tree/4.1.0). The pinned model SHA-256 is `d10691fddd5b67802e1c12800ebb321d3b8bcd8d24a2ac3ff206f93188c04ab5`. Its license is packaged as an app asset.

Geofence coordinates live in the encrypted database. Background location permissions are granted through Android, and the transition receiver is private. It checks the current permission and rule state. LifeOS records rule executions without storing live location samples. Speech recognition and optional embeddings use Android on-device services. LifeOS requests model downloads only after a user action.

Bridge authorizes transfers over pinned HTTPS. The certificate trust manager validates the exact paired leaf certificate digest and validity, with OkHttp hostname checking and redirects disabled. Windows issues a one-use random pairing payload and a separate revocable device token. Both apps bound transfer sizes and check SHA-256 before saving files. Windows rejects traversal and reserved filenames. Local-network availability depends on Windows Firewall and network configuration.

For platform and algorithm references, see [Android Auto Backup](https://developer.android.com/identity/data/autobackup) and the [OWASP PBKDF2 guidance](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html#pbkdf2).

Report a vulnerability using a private GitHub security advisory if available. Avoid including real personal captures, API keys or unredacted logs.
