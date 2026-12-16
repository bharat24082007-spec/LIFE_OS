# LifeOS architecture

The Android app uses Compose and feature ViewModels over coroutine-based repositories. Hilt wires application dependencies. Room stores captures, tasks, alarms and AI conversations in one SQLCipher database, with a device-bound key protected by Android Keystore. Exported Room schemas and explicit migrations preserve existing records.

The capture pipeline copies bounded user-selected inputs into app-private storage. WorkManager handles extraction and retention. The notification listener uses an application allowlist and screens delivered fields before recording content. Android alarm APIs handle reminders and DayBrief delivery.

LifeAI separates local retrieval, offline responses, network transport, encrypted provider settings and conversation persistence. The network provider receives only reviewed request context. Settings and keys are scoped to the selected destination. The app always offers deterministic offline answers.

Windows development has a separate boundary in the roadmap. Android build dependencies stay independent of Windows tooling.
