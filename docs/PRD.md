# Product requirements: LifestyleTracker

| | |
|---|---|
| Status | Version 1 finished, now in beta (1.15) |
| Platform | Android 14 and newer |
| Built | December 2026 |

*This document was tidied up after version 1. It is based on the specification written before the first line of code, the design notes that followed, and the decisions made along the way.*

## 1. The problem

> "I wanted one platform to do multiple things for me, nothing more, nothing less. Every app out there had some features I wanted, and most features I did not."

Tracking health, tasks, reminders, alarms, calendar events and a journal meant relying on several apps. Things slipped through the gaps between them, and each app brought its own clutter. Putting something as personal as a diary into cloud services was a concern too.

## 2. Who it's for

Anyone who wants fewer distractions and more focus. The idea is an assistant who is always behind you, steps in at the right moment and nudges you towards better choices.

It suits people who:
- juggle study, work and daily life, and don't want to miss a thing
- lose time to their phone and want to notice it sooner
- want to keep a journal but rarely sit down to write one
- don't want their private notes on someone else's server

## 3. Goals

1. **One place** for the day: tasks, notes, health, naps, drinks and phone use.
2. **Less effort than forgetting.** A check-in takes under 20 seconds, and most things take one tap.
3. **An assistant that speaks first,** but knows when to be quiet.
4. **Complete privacy.** Nothing leaves the phone unless the user exports it.
5. **Honest numbers.** Late, missing or estimated data is labelled as such.

### Not goals

- Medical advice or diagnosis
- Counting calories or judging food
- Accounts, sharing or cloud sync
- Keeping people inside the app for longer

## 4. Requirements

**Must have**

| Area | Requirement |
|---|---|
| Check-ins | Short questions at chosen times about activity, energy and mood, with one follow-up |
| Feelings | One tap for how you are, then a suitable suggestion |
| Goals | Daily, on certain days or weekly, answered in one tap or counted by the app. No streaks and no guilt |
| Tasks | One list: at a time, by energy or any time. Only what needs it has a Start button |
| Notes | Typed, spoken or photographed, searchable, with tags |
| Naps | An alarm that rings on silent with the screen off |
| Phone use | Time per app, compared with the user's own usual at the same time of day, and a question in long sessions |
| Health | Steps, sleep and heart rate, always with the time they were measured |
| Weekly look back | What got better and what got worse, equally honestly |
| Data | Full backup, import and delete-all |

**Should have**

| Area | Requirement |
|---|---|
| Offline AI | Turns voice and rough notes into clean notes, and suggests tasks, reminders, alarms and events. Nothing is added without a tap |
| Widget | The user chooses the buttons, and the size decides the layout |

**Rules for everything**

- No internet permission. The build fails if a library adds it.
- Everything works without AI, and if a permission is refused.
- Every feature has its own switch. Settings stay out of the way, one tap from where they matter.
- At most 8 questions a day, 45 minutes apart, and none in quiet hours. These limits can be changed.
- AI may put numbers into words, but never calculates them.
- An update never deletes the user's data.

## 5. Decisions and why

| Decision | Why | What it costs |
|---|---|---|
| Offline AI instead of a cloud model | Diary entries, bills and health notes shouldn't leave the phone | Weaker results and a large download |
| Whisper for speech | It got 97% of the words right in tests with real recordings. The others got 75 to 81% | English only for now |
| Photo reading stays an experiment | On real handwriting it got 70% and 93% of the words right, and skipped notes at the side without saying so | Photos can be added to notes, but their text isn't searchable yet |
| Reminders became tasks | Two lists for "don't forget this" was one too many | Existing reminders had to be moved safely |
| The day doesn't start at midnight | A late evening belongs to the day before | Numbers can differ from other apps |
| Goals count days in a week, not streaks | One missed day shouldn't end a resolution | Less of the pull that streaks have |
| No "high heart rate" warning yet | Watch data can arrive late. First measure how late, then decide | The feature waits |
| Alarms and events go to the phone's own apps | They are more reliable there | One extra tap |

## 6. How we know it works

| Check | Result |
|---|---|
| Check-ins arrive on time | All four within 4 seconds on the day measured, after a night |
| Nap alarm on silent, screen off | Rang on time, on a virtual phone |
| Screen time compared with the phone's own record | Exact match |
| Steps compared with Samsung Health | Exact match on the day checked |
| Battery | About 0.1% of the power used, over 4.5 and 9 hours |
| No internet permission | Checked on every build |
| Automatic tests | 141 rule tests and 81 device tests |

So far, all of this comes from **one user and one phone**. The beta is there to find out what holds up elsewhere.

### Questions for the beta

1. Do people understand it within the first five minutes?
2. Do check-ins arrive on time on phones from other brands?
3. Which features are still used after two weeks?
4. Do the questions feel helpful, or annoying?

The app can't report usage, so the answers have to come from talking to testers. That's the price of the privacy promise.

## 7. What's next

- **Now:** beta with a small group, then fixes
- **Next:** better reading of handwriting and photos, food and drinks picked up from notes
- **Later:** Tamil speech, questions such as "When did I last sleep badly?", the Play Store
- **Waiting for data:** the optional stress check

## 8. Risks

| Risk | Answer |
|---|---|
| Phone brands stop apps in the background | A setup guide and a one-minute test in the app |
| The AI is confidently wrong | The original is always kept, and the user confirms everything |
| A lost phone means lost data | A full backup in one file, with a reminder on the welcome page |
| Google limits some of the permissions used | Start with GitHub, and review them before the Play Store |

## 9. Who did what

The idea, requirements, design decisions and testing on a real phone are mine. The code was written together with an AI assistant, Claude.
