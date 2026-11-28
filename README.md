# Speak to Unlock

Personal Android app. Chosen apps (WhatsApp, Instagram, ...) stay locked until you read an
excerpt from your own document aloud. After that they stay open for 12 hours.

## Getting the APK
Every push to `main` builds the app on GitHub. Open the **Releases** page of this repo and
download `SpeakToUnlock.apk` on your phone.

## First-time setup on the phone
1. Install the APK (allow "install unknown apps"; turn Play Protect scanning off just for the install).
2. Open the app and follow buttons 1-4. If Accessibility is greyed out, open App info, tap the
   three-dot menu and choose **Allow restricted settings**, then try again.
3. Tap **Choose document** and pick a PDF, Word (.docx), EPUB or TXT file.
4. Choose the apps to lock.

## How it works
- `BlockerService` (accessibility service) notices when a locked app comes to the front.
- `DocRepo` reads your document once and cuts it into excerpts of about 90 words.
- `LockActivity` shows an excerpt and listens with Android speech recognition. When about 85% of
  the words are matched in order, it saves a 12-hour unlock time and moves to the next excerpt.
- The app has no internet permission. Your document never leaves the phone.
