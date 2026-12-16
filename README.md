<div align="center">

# LifeOS

### Your life, intelligently connected.

**A privacy-first personal intelligence system for Android and Windows.**

Capture information. Remember what matters. Turn it into action.

![Version](https://img.shields.io/badge/version-2.1.0-6366f1?style=flat-square)
![Platform](https://img.shields.io/badge/platform-Android%20%7C%20Windows-2563eb?style=flat-square)
![Privacy](https://img.shields.io/badge/architecture-local--first-059669?style=flat-square)
![Status](https://img.shields.io/badge/status-feature%20freeze-f59e0b?style=flat-square)

[Explore features](#features) · [How it works](#how-it-works) · [Getting started](#getting-started) · [Project status](#project-status)

</div>

---

## What is LifeOS?

LifeOS brings the scattered pieces of your digital life into one intelligent workspace. Instead of manually organizing screenshots, messages, notes, links, commitments, and deadlines across multiple applications, LifeOS helps you understand, connect, search, and act on the information you choose to capture.

It is designed to be more than a task manager or an AI chatbot: it is a personal memory and action system that remains useful offline, keeps the user in control, and connects an Android phone with a Windows computer.

### Why LifeOS?

- **Capture once:** Save useful information from supported apps without retyping it.
- **Remember intelligently:** Find saved information by keywords or meaning.
- **Act on what matters:** Discover tasks, deadlines, commitments, and follow-ups.
- **Stay in control:** Review suggested actions and choose which data is processed.
- **Connect your devices:** Transfer files securely between Android and Windows.

## Features

| Module | What it does |
| --- | --- |
| 📥 **Smart Inbox** | Captures screenshots, shared content, notes, and links in a unified workspace. |
| 📸 **SnapMind** | Extracts text from screenshots offline, makes it searchable, and helps identify actionable information. |
| 🔔 **NotifyIQ** | Optional notification intelligence for important updates, deadlines, and follow-ups. |
| 🧠 **Recall** | Searchable personal memory with hybrid keyword and semantic search, related memories, and resurfacing. |
| ✨ **LifeAI** | Configurable AI providers, persistent conversations, and answers grounded in saved information with source references. |
| ✅ **Action Centre** | Source-linked task suggestions, reminders, snooze, and commitment management. |
| 📅 **DayBrief** | Daily briefings, event planning, and a view of upcoming priorities. |
| 🔗 **Context Engine** | Identifies related information and connects relevant memories. |
| ⚡ **AutoLife** | Configurable automation rules, including location and power-related triggers. |
| 💻 **Bridge** | Windows companion for secure cross-device file transfers. |
| 🎙️ **Audio & Language** | On-device audio transcription, Hindi and Telugu OCR, and expanding multilingual localization. |
| 🏠 **Widgets** | Convenient home-screen access to supported productivity features. |
| 🔐 **Privacy Centre** | App locking, retention controls, encrypted storage, export, restore, and bulk deletion. |

> Provider availability, accuracy, and hardware-dependent functionality vary by device. See [Feature Audit](FEATURE_AUDIT.md) and [Known Limitations](KNOWN_LIMITATIONS.md) for the precise implementation status.

## How it works

LifeOS follows a simple intelligence pipeline:

```mermaid
flowchart TD
    A["Capture: screenshots, shared content, notes, notifications"] --> B["Understand: OCR, text extraction, classification"]
    B --> C["Organize: encrypted local memory and search"]
    C --> D["Connect: related memories and relevant records"]
    D --> E["Suggest: tasks, events, priorities and follow-ups"]
    E --> F["Review and act: user-confirmed actions"]
    C --> G["LifeAI: grounded answers and citations"]
    C --> H["DayBrief: daily priorities"]
```

### Example: from screenshot to action

Imagine saving a hackathon poster with an upcoming registration deadline.

1. Share the screenshot to LifeOS.
2. The OCR engine extracts the visible information.
3. LifeOS indexes the text in your personal memory.
4. If it detects an actionable deadline, it suggests a task or reminder.
5. Review the suggestion and confirm or edit it.
6. Retrieve the original screenshot later through memory search.

The original information remains connected to the action, so you can inspect the source rather than relying on an unexplained AI suggestion.

### Example: personal intelligence

Ask LifeAI questions such as:

- What deadlines do I have this week?
- Which commitments are still pending?
- Find the cybersecurity hackathon poster I saved recently.
- Summarize the important information I captured today.

LifeAI is designed to retrieve relevant saved information and provide source references. If relevant information is unavailable, the assistant should communicate that instead of inventing a personal answer.

## Architecture

LifeOS is designed around a **local-first Android application**, a configurable intelligence layer, and a separately paired Windows companion.

```mermaid
flowchart LR
    subgraph Android["LifeOS Android"]
        UI["Native Android UI"] --> R["Data and action layer"]
        R --> DB["Encrypted local data"]
        R --> OCR["On-device OCR and transcription"]
        R --> S["Hybrid search"]
        R --> W["Reminders and automations"]
        S --> AI["Configurable AI layer"]
    end
    AI -. "Optional, user-configured" .-> P["AI provider"]
    R <-->|"Authenticated TLS connection"| PC["LifeOS Bridge for Windows"]
```

| Layer | Technology & approach |
| --- | --- |
| Android application | Kotlin, Jetpack Compose and Android platform APIs |
| Data storage | Local SQLite/Room-based design with encrypted storage |
| Intelligence | Offline extraction, configurable AI providers and optional on-device EmbeddingGemma ranking |
| Background processing | Android reminder, scheduling and background-work APIs |
| Security | Android Keystore-protected keys, encrypted attachments and portable encrypted backups |
| Windows companion | Standalone Windows x64 application and authenticated TLS transfers |

The diagrams describe the intended high-level architecture. Refer to [architecture documentation](ARCHITECTURE.md) and the source tree for the exact implementation and dependency versions.

## Getting started

### Android

**Prerequisites**

- Android Studio
- A compatible JDK and Android SDK (as specified by the project's Gradle configuration)
- An Android emulator or a physical Android device for testing

Clone the repository and check out the feature-freeze milestone:

```bash
git clone https://github.com/bharat24082007-spec/LIFE_OS.git
cd LIFE_OS
git checkout v2.1-feature-freeze
```

Open the project in Android Studio, sync Gradle, and run the app on a connected device or emulator. Alternatively, build the debug APK using the Gradle wrapper.

**Windows:**

```powershell
.\gradlew.bat :app:assembleDebug
```

**Linux/macOS:**

```bash
./gradlew :app:assembleDebug
```

Expected debug build output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

The APK is a **development build**, not a production-signed distribution. Only enable sideloading for an APK you have built yourself or obtained from a trusted source.

### Windows companion

The feature-freeze milestone also reports a Windows x64 development executable at:

```text
bridge/dist/LifeOSBridge.exe
```

The executable is an unsigned development build. Use the companion only from your own trusted build and follow the repository's Bridge setup instructions. Pair the phone and computer through the application before transferring files. Build artifacts may need to be generated locally; their presence on GitHub is not assumed.

### AI setup

LifeOS provides offline intelligence without requiring a cloud API key. Optional AI providers can be configured from the app.

- Choose a supported provider and model.
- Configure the provider connection or local endpoint.
- Review the data-access and privacy settings.
- Test the connection before using cloud-based intelligence.

Never commit API keys or private configuration files to GitHub. On-device model availability depends on the device and installed configuration.

## Privacy and security

LifeOS treats personal information as sensitive by design.

- Local-first storage and offline core functionality.
- Explicit opt-in for notification access.
- Encrypted database and original attachments.
- Android Keystore protection for device-bound encryption keys.
- Portable encrypted backup and restore.
- User-configurable data retention and deletion.
- Reviewable AI-generated note and event drafts.
- Authenticated, encrypted Android–Windows transfers.
- No need to bypass Android permissions or platform security restrictions.

Portable backups cover supported application records, attachments, reminders, AI conversations and citations, memory links, automation history, and selected settings. Device-bound credentials and permissions are intentionally excluded and must be configured again on a restored device.

These are implemented safeguards, not a guarantee that the project is free of vulnerabilities. Review [SECURITY.md](SECURITY.md) and complete the manual security checks before trusting the app with sensitive information.

## Project status

**Current milestone:** LifeOS 2.1.0 — Feature Freeze

| Milestone | Description |
| --- | --- |
| [V1 MVP](https://github.com/bharat24082007-spec/LIFE_OS/tree/v1-mvp-verified) | Initial Android MVP |
| [V2 preview](https://github.com/bharat24082007-spec/LIFE_OS/tree/v2) | Extended personal intelligence and cross-device ecosystem |
| [V2.1 feature freeze](https://github.com/bharat24082007-spec/LIFE_OS/tree/v2.1-feature-freeze) | Completion milestone before real-world testing |

Feature-freeze commit: `94b80a1`

### Verification

The development report for the freeze milestone records the following results:

| Test category | Result |
| --- | ---: |
| JVM tests | 20 passed |
| Offline Android tests | 27 passed |
| Android–Windows integration | 1 passed |
| Windows tests | 5 passed |
| **Total** | **53 passed** |
| Android Lint | 0 errors; 13 version advisories |

The Android APK passed signature and alignment checks, and the Windows executable passed its startup self-test. Cross-device transfer was verified through an integration test.

### What remains

LifeOS is a feature-frozen development preview, **not yet a production release**.

- Physical-device verification of transcription, geofences, and EmbeddingGemma.
- Everyday reminder delivery and background behavior under battery restrictions.
- Live AI provider and local device integration checks.
- Real-device backup/restore, biometric behavior, and broader reliability testing.
- Remaining localization diagnostics and specification gaps documented in the audit.

No additional feature development is planned until manual testing is complete. The next milestone focuses on reliability, security, performance, and bug fixes.

## Documentation

| Document | Purpose |
| --- | --- |
| [ROADMAP.md](ROADMAP.md) | Development milestones and progress |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Technical design |
| [FEATURE_AUDIT.md](FEATURE_AUDIT.md) | Specification coverage and remaining gaps |
| [SECURITY.md](SECURITY.md) | Privacy and security design |
| [TEST_REPORT.md](TEST_REPORT.md) | Automated verification results |
| [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md) | Post-freeze manual testing plan |
| [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md) | Current constraints and caveats |
| [CHANGELOG.md](CHANGELOG.md) | Version history |

## Feedback and contributions

During the feature freeze, issues are best focused on bugs, security, accessibility, performance, and reproducible test failures rather than new feature requests.

When reporting a problem, include the device/OS version, the LifeOS version, reproduction steps, and expected versus actual behavior. Remove credentials, private messages, and personal information from logs or screenshots before sharing them.

## Developer

**Desineedi Bharat Charan**  
B.Tech CSE (Cyber Security)

Built as a personal engineering project exploring Android development, artificial intelligence, privacy, cybersecurity, automation, and cross-platform connectivity.

[GitHub — bharat24082007-spec](https://github.com/bharat24082007-spec)

---

<div align="center">

**LifeOS — Less manual organization. More meaningful action.**

</div>
