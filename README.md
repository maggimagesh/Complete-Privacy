# Complete Privacy

An Android app (Material 3) that keeps the **microphone, camera and location** locked for Meta apps (Facebook, Instagram, WhatsApp, Messenger, Threads) and other social apps. The mic only works when **you** hand it over, and the app locks it again on its own after a few minutes.

- **Lock social apps**: one tap removes mic, camera and location from every social app.
- **Lock all**: the same for every app you installed. System apps such as the phone dialer are left alone.
- **Allow 15m**: need to send a WhatsApp voice note or take a call? This gives that one app mic and camera back for 15 minutes, then locks it again. Location stays off.
- **No prompts after a lock**: the permission is marked *user-fixed*, so Android refuses the app's own "allow microphone?" requests by itself.
- **No internet permission.** Complete Privacy can't send anything anywhere.

## Install

1. Download `app-debug.apk` from [Releases](../../releases) and install it. Android will ask you to allow installs from your browser or file manager.
2. Install **[Shizuku](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api)** (free, no root). It's what lets one app change another app's permissions.
3. Start Shizuku: open it → *Start via Wireless debugging* → follow the pairing steps (Android 11+). On Android 10 or older, start it once from a PC with `adb`.
4. Open Complete Privacy → **Grant access** → **Lock social apps**.

Without Shizuku the app still lists who can use your mic. Tap any app to open its Android permission page and switch the mic off there.

> Shizuku stops when the phone restarts (unless it's rooted), so start it again after a reboot. If a 15-minute allowance was running during a restart, the app locks that app again the next time you open it.

## Check that it's working

- **Green dot** in the top corner: Android 12+ shows it whenever *any* app is using the mic or camera. No dot means nothing is listening.
- **Privacy dashboard** (Settings → Security & privacy → Privacy dashboard): shows which app used the mic and when.
- **Quick Settings → Microphone access** (Android 12+): one switch that turns the mic off for every app at once.

## iPhone

There's no iOS version, because iOS doesn't let any app change another app's permissions. iPhone already has the same controls built in:

- Settings → Privacy & Security → **Microphone**: switch off Facebook, Instagram, WhatsApp and the rest.
- Do the same under **Camera** and **Location Services** (set to *Never*).
- Settings → Privacy & Security → **App Privacy Report**: turn it on to see every time an app used the mic.
- An **orange dot** in the status bar means the mic is in use right now.

## Build

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest
```

JDK 17 and Android SDK 35 are needed. All the code is in `app/src/main/java/com/completeprivacy/MainActivity.kt`.
