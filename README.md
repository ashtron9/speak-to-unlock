# Speak to Unlock

Personal Android app. Chosen apps (WhatsApp, Instagram, ...) stay locked until you read an
AI-written article aloud. After that they stay open for 12 hours.

## Getting the APK
Every push to `main` builds the app on GitHub. Open the **Releases** page of this repo and
download `SpeakToUnlock.apk` on your phone.

## First-time setup on the phone
1. Install the APK (allow "install unknown apps" for your browser if asked).
2. Open the app and follow buttons 1-4. If Accessibility is greyed out, open App info, tap the
   three-dot menu and choose **Allow restricted settings**, then try again.
3. Choose the apps to lock, pick topics, paste your Anthropic API key, tap **Save and test AI**.

## How it works
- `BlockerService` (accessibility service) notices when a locked app comes to the front.
- `LockActivity` shows an article and listens with Android speech recognition. When about 85% of
  the words are matched in order, it saves a 12-hour unlock time.
- `ArticleRepo` keeps 5 AI articles ready so the lock screen opens instantly, with built-in
  fallback articles if there is no internet.
