# Complete Privacy

An Android app for Android 13 and newer that tells you **the moment any app turns on your microphone**. It needs no root and no Shizuku.

## What it does

- **Mic guard**: switch it on once. Whenever any app opens the mic, even for a second, you get an alert, and the time, how long and what kind of use (call, voice typing, recording, "Hey Google" listening) are saved in the **Log**.
- **Names the app**: Android hides which app opened the mic from normal apps. If you allow **Usage access**, Complete Privacy names the app that was on screen at that moment. Since Android 9 apps can't record from the background, so that's the app using the mic almost every time. Without Usage access the alert says "An app", and you can tap Android's green dot to see the name.
- **Apps that can use your mic**: lists every app holding the mic permission (Meta and other social apps first). Tap one to open its Android settings and set the mic to "Ask every time" or "Don't allow".
- **One switch for every app**: a shortcut to Android's own **Microphone access** switch, which gives every app only silence until you turn it back on. Add its tile to Quick Settings for one tap.
- **Mic history**: a shortcut to Android's Privacy dashboard, which lists every app that used the mic and when.
- **Quick Settings tile**: "Mic guard" turns the guard on and off.
- **Restarts by itself** after the phone restarts or the app updates.
- **No internet permission, and no mic permission.** It can't listen and can't send anything anywhere. The build fails if either ever appears in the APK.

### Optional: one-tap lock with Shizuku

If you install the free [Shizuku](https://shizuku.rikka.app/) app, the Apps tab also shows **Lock** and **Allow 15m** buttons that change other apps' permissions for you. You don't need it for anything else.

## What no app can do on Android

A normal app can't take the mic permission away from another app or stop another app's recording. Only Android's own settings can, which is why the app opens them for you. What Android does on its own:

- Apps can't record while in the background (Android 9+).
- A **green dot** shows at the top whenever any app uses the mic (Android 12+).
- With the mic set to **"Ask every time"**, an app can use it only after you say yes.

## Install

1. Download `CompletePrivacy-x.y.z.apk` from [Releases](../../releases) on your phone and open it. Android asks once to allow installs from your browser.
2. Open Complete Privacy, switch on **Mic guard**, and allow notifications.
3. Tap **Allow usage access**, find Complete Privacy in the list and switch it on, so alerts can name the app.
4. Samsung: App info → Battery → **Unrestricted**, so the guard keeps running.

## Build

```sh
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest
```

JDK 17 and Android SDK 35 are needed. Every push to `main` is built, tested on Android 13 and Android 15 emulators (a fake recorder app opens the mic and the tests check the guard catches and names it), checked for permissions, and released with a new version number. `[minor]` or `[major]` in a commit's first line raises those numbers. See SIGNING.md to make updates install over the old app.
