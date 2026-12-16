# Physical-device and integration checks

Run on a test device with synthetic notes and notifications. Keep the verified MVP APK and a backup of real records separate from the test environment.

- [ ] Enroll fingerprint or face unlock, enable app lock, verify cold start and background lock, and check the system-credential fallback and recent-apps visibility.
- [ ] Grant and revoke notification listener access. Toggle allowed apps and verify that ordinary notices can appear and mock OTP and financial notices are excluded.
- [ ] Schedule one-time and repeating reminders, force the phone into its normal battery-saving modes, reboot, and check delay and snooze behavior. Also verify notification permission denial.
- [ ] Import mixed-size screenshots through Photo Picker and share multiple images, documents, and text from another app.
- [ ] Photograph a document, deny and re-enable microphone access, make a voice note, and verify the recording closes when LifeOS leaves the foreground.
- [ ] Pin all four widgets in the device launcher. Resize them, check light and dark colors, and verify that the lock screen hides private details.
- [ ] Verify background automation with an allowed notification and a task deadline while the app is backgrounded. Check execution limits, repeat suppression, and timing under battery restrictions.
- [ ] Measure Telugu OCR accuracy on synthetic printed and low-contrast photos using the bundled Telugu model.
- [ ] Restore an encrypted backup on a second device and verify interruption handling and duplicate reporting with the encrypted backup option.
- [ ] Verify original screenshot, PDF and audio attachments before and after an encrypted attachment migration from a V1 installation.
- [ ] Pair Android with the Windows companion on a test network with the Windows executable. Reject a wrong code and certificate, revoke the device, and retry access.
- [ ] Transfer multiple files across both devices, interrupt an active transfer, compare integrity hashes, and verify duplicate filenames.
- [ ] On a compatible device, verify Gemini Nano availability, explicitly download the model if offered, and generate a cited answer with networking off. Check rule-based fallback on an unsupported phone.
- [ ] Check a configured Ollama server for model discovery, timeout and interrupted streaming. Keep the service authenticated and HTTPS protected.
- [ ] Switch Android interface language between English, Hindi, Telugu and system. Inspect all screens, permission flows, TalkBack and large text. Check that user-entered text and original captures stay intact.
- [ ] Search for Hindi and Telugu equivalents of an English concept. On an AICore Developer Preview device, enable EmbeddingGemma and verify a paraphrase search, cancellation, and unsupported-device fallback.
- [ ] Record English and Hindi audio, approve on-device transcription and search for the saved transcript. Exercise unsupported format, missing model, airplane mode and source retention.
- [ ] Configure separate low-battery and charging rules, set weekday and time windows, and allow the normal WorkManager interval. Check that the rules do not run outside their windows, then turn them off and check that polling stops.
- [ ] Create a geofence with a synthetic coordinate before granting location. Verify disabled state, then enable precise and background location separately. Exercise enter, leave, disable, permission revocation, reboot, and Android battery restrictions.
- [ ] Export and restore captures with originals, linked events and tasks, reminders, chat citations, automation history and preferences. Restore twice and confirm existing records and disabled imported rules are preserved. Repeat with restoration choices off and with an older V2 archive.
- [ ] Verify that a failed HTTPS provider request falls back without silently sending personal context to another service. Confirm AI task, note and event drafts save only after review. Verify an AI event draft uses the same overlap check as a capture-sourced draft.
- [ ] In a physical Windows pairing, test clipboard both ways, link confirmation, battery when available, free storage, paired time, and display after Windows closes.
- [ ] Use the app over a normal day to check battery use during capture, reminders, OCR, networking and background work.
