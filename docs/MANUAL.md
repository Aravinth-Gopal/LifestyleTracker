# User manual

For version 1.17 beta. All pictures show made-up data.

## 1. Install and first start

1. Open the `.apk` file on your phone and allow the installation. **On a Samsung phone,** Auto Blocker may stop the installation. Turn it off under Settings → Security and privacy → Auto Blocker, install the app, then turn it on again.
2. Choose what you'd like to use. You can change it later.
3. On Home, follow **battery setup**. Without it, many phones delay check-ins and alarms.
4. Try the test at the bottom of that page: lock your phone and see if the notification comes after a minute.

<img src="images/welcome.png" width="220" alt="Welcome page">

## 2. The five pages

| Page | What it's for |
|---|---|
| **Notes** | Write, record or photograph |
| **Tasks** | Everything to do, with or without a time |
| **Home** | Now: how you are, what's next, how the day is going |
| **Today** | The diary of your day. **Day before** goes back |
| **Settings** | Everything you can change, in groups |

The small sliders icon on a page or card opens the settings for exactly that part.

## 3. Home

<img src="images/home.png" width="220" alt="Home page"> <img src="images/feeling.png" width="220" alt="Suggestions after a feeling">

- **How are you?** Tap a feeling or type it. It's saved with the time, and you get a few suggestions. **I'm fine** closes them.
- **Quick buttons** log a tea, coffee or water with one tap. You can correct it later on the Today page.
- **Need quiet time?** pauses the questions for an hour or until tomorrow. Your own reminders still come.

### Goals

<img src="images/goals.png" width="220" alt="Goals page">

Tap **Set a goal** on Home, then pick an idea or tap **Add**.

- **How it counts:** yes or no, a number such as 10 pages, or something the app counts itself: steps, sleep, screen time or water.
- **How often:** some days a week, certain days, or once a week.
- **Ask me:** a notification at your time. For yes or no, you can answer right there.

Tap the circle when you've done it. Finished goals move down, dimmed and crossed out, and start fresh the next day. The ring shows how much of today is done.

Tap a goal to correct a day, or to change its colour, picture or time. **Goals history** shows what you finished on earlier days. **End goal** stops the questions and keeps the history.

## 4. Check-ins

At 11 AM, 3 PM, 7 PM and 11 PM, you're asked what you're doing, your energy, your mood, and whether it was planned. It takes about 20 seconds. Change the times under **Settings → Home, check-ins and feelings**.

## 5. Tasks

<img src="images/tasks.png" width="220" alt="Tasks">

Tap **Add** and choose what the task depends on:

- **Any time**
- **At a time:** you get a reminder, once or repeating
- **By a day:** a due date without a reminder
- **When I have the energy:** offered when it fits

Tick the box when it's done. A repeating task comes back for its next time. **It takes a while** adds a Start button.

## 6. Notes, voice and photos

<img src="images/notes.png" width="220" alt="Notes"> <img src="images/crop.png" width="220" alt="Crop and rotate a photo">

- Use `#tags` to group notes, and **Search** to find them. Search reads your words, not the text inside photos.
- After taking a photo, drag the corners to crop and use **Turn left** or **Turn right**.
- Photos taken in the app don't appear in your gallery.

**Record with the side button:** **first** switch it on under **Settings → Notes, voice and AI**. Only then does your phone list "LifestyleTracker voice note" under Digital assistant app, where you choose it. Holding the power button then starts a voice note, in place of Gemini or Bixby. Some phones use another setting for this button.

## 7. Naps

Choose a length and silence or music. The alarm rings on silent too. If you allow it, Do Not Disturb is on while you nap and goes off again when the alarm rings.

## 8. Health and phone use

- **Health:** open it from Home and follow the guide. Watch data can arrive late, so the app always shows the time of its numbers.
- **Phone use:** needs "Usage access". The comparison with your usual starts after 3 full days. A day begins at 4 AM unless you change it, so the numbers can differ from Digital Wellbeing, which counts from midnight.

## 9. Widget

<img src="images/widget.png" width="220" alt="Choosing the widget's icons">

**Settings → Home screen widget** adds it and lets you choose the icons and their order. To resize it, hold it on your home screen and drag its edges.

## Colours

**Settings → Look, lock and battery** has six themes in light and dark, and **Black**, which is made for OLED screens.

## Sounds

**Settings → Sounds** lets you choose the tone for check-ins, reminders, goals and the nap alarm.

## 10. AI (optional)

Everything else works without this. Download the files on a computer or phone, then import them under **Settings → Notes, voice and AI → AI models**.

| Model | What for | Size | Where |
|---|---|---|---|
| Whisper small.en | English speech to text | 0.4 GB | [three files](https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small.en): `small.en-encoder.int8.onnx`, `small.en-decoder.int8.onnx`, `small.en-tokens.txt` |
| Gemma 4 E2B | Neat notes, finding tasks | 2.5 GB | [one file](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm): `gemma-4-E2B-it.litertlm` |

Gemma needs a fast phone with about 8 GB of memory. The app accepts only the exact file versions it was tested with. If it says that a file isn't one of the model files, please report it.

The AI can be wrong. Your own words always stay beside its version, and nothing is added without your tap.

## 11. Backup and moving to a new phone

**Settings → Your data → Export a full backup** saves everything in one file, with photos and recordings. **Import a backup** brings it back. The file isn't encrypted, so keep it somewhere safe. Nobody else can restore your data, so do this now and then.

## 12. If something doesn't work

| Problem | Try this |
|---|---|
| Check-ins come late or not at all | Do the battery setup again, then its test |
| Nothing after a restart | Unlock the phone once and wait a minute |
| A switch in Android's settings is greyed out | Open the app's info page, tap the three dots, then **Allow restricted settings** |
| Steps or sleep are missing | Check that your health app shares them with Health Connect |
| Everything stopped | "Force stop" cancels all alarms. Open the app once |

Still stuck? **Settings → About and feedback → Send feedback**.
