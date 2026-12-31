# LifestyleTracker (beta)

A private assistant for Android that notices things, asks short questions and shows you where your day goes. **It has no internet permission**, so what you write stays on your phone.

<p>
<img src="docs/images/home.png" width="200" alt="Home page with a quote, a water nudge, feelings and quick buttons">
<img src="docs/images/today.png" width="200" alt="Today page, a diary of the day with times">
<img src="docs/images/goals.png" width="200" alt="Goals with their progress this week">
<img src="docs/images/tasks.png" width="200" alt="Tasks sorted by time, energy and any time">
</p>

All pictures show made-up data.

## Why

Every app I tried had some features I wanted and most features I didn't. I wanted one assistant for health, tasks, reminders and a journal, with fewer distractions and without giving my diary to a cloud service. The full story, with the requirements and decisions, is in the [product requirements document](docs/PRD.md).

## What it does

- **Goals:** set a resolution, choose how it counts and when to be asked. A missed day is never held against you
- **Check-ins:** a few short questions a day about what you're doing, your energy and your mood
- **How are you?** One tap for a feeling, then a suggestion: a nap, water, music, an easy task or a breathing exercise
- **Tasks:** one list for things at a time, by energy or any time, with reminders
- **Notes:** typed, spoken or photographed, with crop and rotate
- **Naps:** an alarm that rings on silent, with Do Not Disturb while you sleep
- **Health:** steps, sleep and heart rate through Health Connect, read only
- **Phone use:** your screen time, compared with your own usual at the same time of day
- **Weekly look back:** better, worse and unchanged, worked out in code and never by the AI
- **Widget:** your choice of buttons on the home screen
- **Your look:** seven colour themes, one of them true black for OLED screens, and a colour and picture for each goal

## Try the beta

You need Android 14 or newer.

1. Download the newest `.apk` from [Releases](https://github.com/Aravinth-Gopal/lifestyletracker/releases).
2. Open it on your phone. Android warns about apps from outside the Play Store and asks you to allow this once. **On a Samsung phone,** Auto Blocker may stop the installation. Turn it off under Settings → Security and privacy → Auto Blocker, install the app, then turn it on again.
3. Read the short [user manual](docs/MANUAL.md).

It has been used daily on one phone, a Samsung Galaxy S23 FE. Other phones are untested, and that's where your help counts most.

**Please make a backup before every update:** Settings → Your data → Export a full backup.

## Feedback

Open an [Issue](https://github.com/Aravinth-Gopal/lifestyletracker/issues) here, or tap Settings → About and feedback → Send feedback in the app. The most useful things to tell me:

1. Your phone and Android version
2. What confused you in the first five minutes
3. Whether check-ins and alarms came on time
4. What would make you delete it

Issues are public, so leave out anything private.

## Privacy

The app can't go online: the build stops if any library adds the internet permission. Notes and entries are in an encrypted database, photos and recordings are encrypted files, and the key is protected by the phone's Android Keystore. Details are in [PRIVACY.md](PRIVACY.md).

## How it's built

Kotlin, Jetpack Compose, Room with SQLCipher, Health Connect, and optional on-device AI with LiteRT-LM (Gemma) and sherpa-onnx (Whisper). There are 144 rule tests and 83 device tests, including one for every database upgrade.

I designed and tested this app on my own phone, and wrote it together with an AI assistant, Claude.

<details><summary>Build it yourself</summary>

1. Install Android Studio with SDK 37.
2. Download `sherpa-onnx-static-link-onnxruntime-2.0.4.aar` from [sherpa-onnx 2.0.4](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4) into `app/libs`.
3. Run `./gradlew assembleRelease`. Without the project's own key, it is signed with your Android test key, so it can't update an app from the Releases page.

Run the device tests only on an emulator, never on a phone you use.
</details>

## Using the code

This project has no open-source licence. You are welcome to read the code and test the app, but please ask before you reuse or share any part of it. Parts made by others keep their own licences, see [THIRD_PARTY.md](THIRD_PARTY.md).

This is not a medical app. It doesn't diagnose anything, and its numbers can be wrong or late.
