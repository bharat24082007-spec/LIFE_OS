# Physical-device and integration checks

Run on a test device with synthetic notes and notifications. Keep the verified MVP APK and a backup of real records separate from the test environment.

- [ ] Enroll fingerprint or face unlock, enable app lock, verify cold start and background lock, and check the system-credential fallback and recent-apps visibility.
- [ ] Grant and revoke notification listener access. Toggle allowed apps and verify that ordinary notices can appear and mock OTP and financial notices are excluded.
- [ ] Schedule one-time and repeating reminders, force the phone into its normal battery-saving modes, reboot, and check delay and snooze behavior. Also verify notification permission denial.
- [ ] Import mixed-size screenshots through Photo Picker and share multiple images, documents, and text from another app.
- [ ] Verify background automation with an allowed notification and a task deadline when the app is backgrounded. Check execution limits and repeat suppression.
- [ ] Measure Telugu OCR accuracy on synthetic printed and low-contrast photos once a Telugu OCR engine is available.
- [ ] Restore an encrypted backup on a second device and verify interruption handling and duplicate reporting when restore is available.
- [ ] Verify original screenshot, PDF and audio attachments before and after an encrypted attachment migration when that feature is available.
- [ ] Pair Android with the Windows companion on a test network when Bridge is available. Reject a wrong code and certificate, revoke the device, and retry access.
- [ ] Transfer multiple files across both devices, interrupt an active transfer, compare integrity hashes, and verify duplicate filenames.
- [ ] Check a configured Ollama server for model discovery, timeout and interrupted streaming. Keep the service authenticated and HTTPS protected.
- [ ] Use the app over a normal day to check battery use during capture, reminders, OCR, networking and background work.
