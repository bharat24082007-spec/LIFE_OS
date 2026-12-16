# LifeOS

*Your life, intelligently connected.*

LifeOS V2.1 is a local-first Android app for saving information, finding it later, and turning it into tasks. It runs without an account, backend, or AI key. The current build uses Kotlin, Compose Material 3, Hilt, Room, SQLCipher, and Android Keystore.

## Install

Use the debug APK at `app/build/outputs/apk/debug/app-debug.apk` on Android 8.0 (API 26) or later. With Android Platform Tools and USB debugging enabled, you can install it with:

```text
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Use

- From Today or Inbox, tap **Capture** to write a note, select screenshots, or import a document or an audio file. LifeOS also appears in Android’s share menu for supported content.
- Use **Memory** or global search to find captures and tasks, including screenshot text. Review suggestions in **Actions**, where you can confirm them, change due dates, or schedule reminders.
- In **Settings**, open **NotifyIQ and app allowlist** to grant Android notification access and select apps. LifeOS begins with an empty allowlist. Open **DayBrief schedule** to choose when morning and evening summaries appear.
- Ask **AI** about saved information. The offline provider links answers to original captures and tasks. V2 can also use OpenAI, Gemini, OpenAI-compatible services or an HTTPS-protected Ollama endpoint. Select the provider in **AI settings**, save its credentials, test the saved connection, and select a model. Review the exact request before sending personal context.
- Select English, Hindi, or Telugu for the app interface in **Settings**. You can independently choose English, Hindi or Telugu OCR for screenshots and PDFs. Connected tests verify synthetic text in all three. Existing captures keep their originals.
- On compatible devices, select **Gemini Nano** in AI settings and check availability. If Android offers a model download, start it explicitly. Offline rules are available on unsupported devices.
- Search **Memory** by keyword or related meaning and filter by date, capture type, category, source or tag. Enable on-device EmbeddingGemma search on compatible hardware in **Settings**. Open a capture to review and connect related memories. Filter **Actions** to review commitments.
- Open **Plan** from Today for due-date groups, task priorities and events. LifeOS detects event overlaps when you save. Open AutoLife from Plan to create and test rules. Launcher widgets expose summary counts and quick actions.
- Quick Capture can photograph a document, record a voice note, or import screenshots and files. Capture scans supported QR/barcodes into searchable text and leaves any links unopened. On compatible devices, open a saved audio capture to transcribe it locally.
- Use **Windows Bridge** in Settings to pair and transfer files, links and clipboard text. Set up both sides with the [Windows companion guide](bridge/README.md).
- In **Privacy Centre**, enable app lock, manage retention, export or restore a password-protected library backup, export a plain ZIP, or delete saved data. LifeOS encrypts its database and original attachments at the app level.

## V2.1 workflows

- **Restore a library.** Open **Privacy Centre → Encrypted backup and restore**. Select the archive, enter its password and review the counts. Choose whether to schedule restored reminders or apply preferences. Review imported AutoLife rules before enabling them.
- **Transcribe a voice note.** Open the saved recording and choose **Transcribe on this device**. Select the spoken language. A compatible Android service may need to download the model. Search for the transcript in Memory after it saves.
- **Use a location rule.** Open **Plan → Automations** and create an enter or leave rule with coordinates and a radius. Grant precise location, then use Android settings to grant background location. Return to enable the rule. The app records rule executions.
- **Try neural search.** Enable on-device EmbeddingGemma in Settings on a compatible device. LifeOS shows local keyword and concept results while it ranks eligible capture text with the model. See [supported devices and model requirements](https://developers.google.com/ml-kit/genai/embedding/android).

## Build and test

Install Android Studio, Android SDK Platform 37, SDK Build Tools 36.0.0, and Platform Tools. Use a JDK supported by Gradle 9.7.1, such as JDK 17 or 25. Set `JAVA_HOME` and `ANDROID_HOME`, or let Android Studio configure the SDK path in `local.properties`. The first build needs network access for Gradle and dependencies.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
.\gradlew.bat :app:connectedDebugAndroidTest
```

Use `./gradlew` on macOS or Linux. Run connected tests against a dedicated emulator or test phone. The connected test suite uses synthetic records and Android test instrumentation. See the [feature audit](FEATURE_AUDIT.md), [automated test report](TEST_REPORT.md) and [manual checklist](MANUAL_TEST_CHECKLIST.md). Feature development is frozen after the V2.1 tag until manual testing is complete.
