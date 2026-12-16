# LifeOS architecture

The Android app uses Compose and feature ViewModels over coroutine-based repositories. Hilt wires application dependencies. Room stores captures, tasks, alarms and AI conversations in one SQLCipher database, with a device-bound key protected by Android Keystore. Exported Room schemas and explicit migrations preserve existing records.

The capture pipeline copies bounded user-selected inputs into app-private storage. WorkManager handles extraction and retention. The notification listener uses an application allowlist and screens delivered fields before recording content. Android alarm APIs handle reminders and DayBrief delivery.

LifeAI separates local retrieval, offline responses, network transport, encrypted provider settings and conversation persistence. The network provider receives only reviewed request context. Settings and keys are scoped to the selected destination. The app always offers deterministic offline answers.

Bridge has an Android client and a separate native Tk companion. The transfer service pins the Windows TLS certificate, issues an expiring single-use pairing code, and authorizes the paired device with a separately generated token. The Ollama proxy uses Windows loopback and launches only on user-enabled routes. Windows tooling is independent of the Android build.

Planning stores event intervals in UTC and enforces source relationships using Room. It checks overlaps before user confirmation. AutoLife writes suggestions and execution history in one transaction and deduplicates repeated events by rule and event key.
