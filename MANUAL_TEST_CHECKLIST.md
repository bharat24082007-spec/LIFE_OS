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
- [ ] Use the app over a normal day to check battery use during capture, reminders, OCR, networking and background work.
