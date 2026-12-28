# Local Voice

**Hungarian voice search for Android TV / Google TV.** Press the mic button on your remote, say what you want, and the words are typed into the search box on screen — Nuvio, Spotify, SmartTube, the Play Store, anything with a text field. Speech is recognized **online by [ElevenLabs](https://elevenlabs.io/speech-to-text) Scribe v3**, with your own API key.

> This is a Hungarian, online variant of [Local Voice](https://github.com/privatevoice/local-voice). The original recognizes English on the TV itself and sends nothing anywhere.

Built for people who turned off Google Assistant and lost their remote's mic button in the process.

## What it does

- **Remote mic button → text box.** Press the mic button (no need to hold it), speak, and when you stop talking (or press the button again) the text appears in whatever search box is on screen and the search is submitted.
- **Hungarian, with English titles.** Scribe v3 is told to expect Hungarian, with English as a second language.
- **Light.** No speech model runs on the TV, only a simple loudness check that notices when you stop talking. The app has no native libraries.
- **Sends audio only when you press the mic button.** That recording goes to ElevenLabs; nothing else does. No router changes or open ports are needed.
- **Usually works with Google's voice search still installed** — Local Voice takes over the mic button through its accessibility service. On some boxes Google's voice app has to be turned off first; see [below](#if-the-mic-button-opens-google-assistant).

## Compatibility

The original was tested on an **onn 4K Plus**, this variant on a **Thomson 270** (both Google TV, Android 14). It should work on other Android TV / Google TV devices running Android 7+, but that's untested — reports welcome (open an issue with your box and whether it worked).

Two things have to be true on your box:

- **The mic button has to reach apps.** Standard mic buttons (`SEARCH`, `VOICE_ASSIST`, `ASSIST` key codes) work automatically; for any other remote, use **Learn my mic button** on the setup screen. Fire TV's Alexa button is handled by Amazon's system and never reaches apps, so Fire TV won't work.
- **The remote's microphone has to switch on for apps.** Google TV devices (onn, Chromecast with Google TV, Google TV Streamer) do this; other boxes should, but haven't been tried.

One APK works on every box, 32-bit or 64-bit. It is **Local Voice Setup**, a small installer with Local Voice inside — see [Why is there a setup app?](#why-is-there-a-setup-app) The bare app is built too, for adb installs.

## API key

Create a key in your ElevenLabs account, restricted to speech-to-text if you can, and enter it in Local Voice under **ElevenLabs API key**. It is kept in the app's private storage on the TV. Your account's limits and prices apply.

Without a key or an internet connection, voice search doesn't work; Local Voice shows a message saying why.

## Install

> The Downloader codes and release links below are the **original English version**. For this variant, [build it from source](#build-from-source) and copy the setup APK to the TV, then continue from step 4.

### Option A — on the TV (no computer)

1. Install **Downloader** (by AFTVnews) from the Play Store.
2. Allow it to install apps: `Settings > Apps > Security & restrictions > Unknown sources > Downloader`.
3. In Downloader, enter the code or link for your box, install it, and choose **Open** (these always point to the newest version):
   - 32-bit (onn 4K / 4K Plus, most budget boxes): code **2007902**, or
     `github.com/privatevoice/local-voice/releases/latest/download/local-voice-armeabi-v7a.apk`
   - 64-bit (e.g. NVIDIA Shield):
     `github.com/privatevoice/local-voice/releases/latest/download/local-voice-arm64-v8a.apk`
4. That opens **Local Voice Setup** (if you see a mic checklist instead, you installed the bare app — see [Troubleshooting](#troubleshooting)). Follow it:
   1. **Allow installing** — turn on *Local Voice Setup* in the screen that opens, then go back.
   2. **Install Local Voice** and confirm. (Already installed Local Voice straight from Downloader before? It offers **Remove old copy** first.)
   3. **Open Local Voice.** Downloader may offer to delete the downloaded file; that's fine. You can also uninstall Local Voice Setup now.
5. In **Local Voice**, follow the checklist:
   1. **Allow microphone.**
   2. **Open accessibility settings**, scroll **all the way to the bottom** of the list, select *Local Voice* and turn it on.
   3. Enter your **ElevenLabs API key** and choose **Save key**.
   4. Only if pressing the mic button does nothing: choose **Learn my mic button** and press it.
6. Select the **Try it** box, press the remote's mic button, and speak.

**Updating:** enter the same code or link in Downloader to get the newest Setup, open it and press **Reinstall / update**. Your settings are kept. Don't install a new version by any other route, or Android blocks the accessibility service again.

### Option B — with adb (one command)

With [adb](https://developer.android.com/tools/adb) connected to the TV:

```sh
./scripts/setup.sh app/build/outputs/apk/release/app-release.apk
```

This installs the bare app (built from source, see below), allows the mic, turns on the accessibility service, and sets Local Voice as the system speech recognizer.

## Why is there a setup app?

Since Android 13, Android puts **"restricted settings"** on any app that's installed by opening a downloaded APK file — which is exactly what Downloader does. A restricted app can't turn on an accessibility service, and Local Voice needs one: it's how the app hears the remote's mic button and types into the search box.

On a phone you'd see a "Restricted setting" message and could lift it under the app's ⋮ menu. **Android TV has neither.** The accessibility switch turns on, Android asks "Use Local Voice?", and then the switch quietly flips back off. There's no message and no setting to fix it without a computer.

Apps installed *by another app* through Android's installer API — the way app stores install apps — don't get restricted. So Local Voice Setup carries the Local Voice APK and installs it that way. That's all it does:

- Its only permissions are installing and removing apps. It has **no internet permission**; the Local Voice inside it is the same file as the bare app.
- It doesn't change any Android security setting. Local Voice still asks for the microphone and you still turn on its accessibility service yourself.
- You can uninstall it once Local Voice is installed. Its source is in [`installer/`](installer/).

## Troubleshooting

- **The accessibility switch turns on, then flips back off by itself.** This copy of Local Voice was installed straight from a download (see [above](#why-is-there-a-setup-app)). Install **Local Voice Setup** with Downloader, open it and choose **Remove old copy**, then **Install Local Voice**.
- **Downloader opened Local Voice, not Local Voice Setup.** That's a download from before v0.1.3. Delete it in Downloader's **Files** tab and enter the code or link again.
- **I can't find Local Voice in accessibility settings.** Scroll all the way to the bottom of the list.
- **Pressing the mic button opens Google Assistant.** See [below](#if-the-mic-button-opens-google-assistant).
- **Pressing the mic button does nothing.** In Local Voice, choose **Learn my mic button** and press it. If no button is detected, your remote's button doesn't reach apps (see [Compatibility](#compatibility)).

## If the mic button opens Google Assistant

On some boxes Google's remote service handles the mic button over Bluetooth and hands it straight to Google Assistant, so Local Voice never sees it and **Learn my mic button** can't help. Seen on a Thomson 270 (Google TV, Android 14). Turning off Google's voice app makes the button reach Local Voice:

```sh
adb shell pm disable-user --user 0 com.google.android.katniss
```

This also turns off Google Assistant, "Hey Google" and Google's voice search. A system update may turn the app back on. Undo with `adb shell pm enable com.google.android.katniss`, then check that Google is selected as the assistant again.

## Known limitations

- **In-app mic buttons** (e.g. the microphone icon inside Nuvio's search screen) currently fail with "microphone permission required" on Android 14 because of how Android checks permissions for third-party recognizers. **Use the remote's mic button instead** — it works everywhere.
- It needs an internet connection and an ElevenLabs API key.
- A few apps ignore the automatic "Enter" after typing; in those, press Enter/Search on the keyboard yourself.
- Short titles are hard to recognize, so some will come out wrong.

## How it works

1. The accessibility service intercepts the remote's mic key (`KEYCODE_SEARCH`, `KEYCODE_VOICE_ASSIST`, `KEYCODE_ASSIST`, or the key learned on the setup screen). As a fallback the app also answers Android TV's `android.speech.action.WEB_SEARCH` intent.
2. It starts recording at once with the `VOICE_RECOGNITION` audio source — that's what tells Android TV to switch on the remote's microphone.
3. Whatever is playing is asked to pause while you speak. A loudness check, relative to background noise and to your own voice, notices when you stop talking; the recording is then sent to ElevenLabs over HTTPS and the text comes back.
4. The text is placed in the focused text field (or the first text field on screen) with an accessibility `SET_TEXT` action, followed by an IME "Enter" action.

The accessibility service only acts when you press the mic button. The app doesn't store what you say; ElevenLabs handles the recording under its own terms.

## Build from source

Requires JDK 17 and the Android SDK (platform 34).

```sh
./gradlew assembleRelease        # app: app/build/outputs/apk/release/, Setup: installer/build/outputs/apk/
```

Release builds are signed with the key described by the file at `$LOCAL_VOICE_SIGNING` (properties: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`); without one they fall back to the debug key.

## Credits & license

Local Voice is licensed under the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE).
