# Rise

![Release](https://img.shields.io/github/v/release/barrosw5/rise?label=Release&color=5FD97E)
![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B-3DDC84?logo=android&logoColor=white)
![UI](https://img.shields.io/badge/UI-Kotlin%20%2B%20Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Core](https://img.shields.io/badge/Core-Rust%20%2B%20UniFFI-DEA584?logo=rust&logoColor=black)
![DB](https://img.shields.io/badge/DB-SQLite-003B57?logo=sqlite&logoColor=white)
![Mode](https://img.shields.io/badge/Mode-Offline--first-444)
![License](https://img.shields.io/badge/License-MIT-green)

**English** · [Português](README.pt.md)

An offline-first workout app for Android. Pick a routine, follow it one exercise at a time, rest with a live timer, and watch your records grow. Everything stays on your phone: no account, no server.

**Download:** [latest release](https://github.com/barrosw5/rise/releases/latest) (APK for Android 7.0 or newer; see [Install](#install))

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/tour-dark-en.png">
  <img src="docs/screenshots/tour-light-en.png" alt="A tour of the app: home, a routine, a workout in progress and the stats" width="100%">
</picture>

## Screens

| Home | Workouts | A routine |
| --- | --- | --- |
| <img src="docs/screenshots/home-dark-en.png" alt="Home: favourite routine, this week, weekly goal and strength level" width="260"> | <img src="docs/screenshots/workouts-light-en.png" alt="Workouts: your routines, with favourites and drag to reorder" width="260"> | <img src="docs/screenshots/routine-dark-en.png" alt="An open routine: exercises with sets, reps and last weight" width="260"> |

| An exercise | Stats | Workout in progress |
| --- | --- | --- |
| <img src="docs/screenshots/exercise-light-en.png" alt="An exercise: pictures, the next suggestion and your records" width="260"> | <img src="docs/screenshots/stats-dark-en.png" alt="Stats: workouts, sets, time, strength level and workouts per week" width="260"> | <img src="docs/screenshots/workout-dark-en.png" alt="Workout in progress: the current set and one big button to finish it" width="260"> |

## Why

In a workout app, the network is not always there, and you should not need an account to log a set. Rise keeps everything on your phone and works without Internet, with the records, the stats and the suggestions coming from your own workouts.

It also started as a learning project (of Rust and Kotlin), built one small step at a time: see the [roadmap](ROADMAP.md).

## What it does

- **Exercise catalogue**: 870+ exercises with search and filters (muscle, equipment, force, level, mechanic, category). Swipe through the pictures, read the instructions, and add your own exercises with your own photos.
- **Routines**: build your own, mark favourites, drag to reorder, and open one to see what is in it (sets, reps and last weight) before you start. You can share a routine as a `.workout` file.
- **One exercise at a time**: the workout shows the set you are on (2/3) and a single big button to finish it, then moves to the next exercise. Want more than planned? "One more set" adds one, and the three dots show the whole workout so you can jump between exercises.
- **Rest timer**: a countdown ring in real time with a +30 s button, plus a notification when the rest ends, even with the phone locked.
- **Smart defaults**: each set starts with what you did last time; a progression hint suggests when to add weight; warm-up sets are kept out of your records.
- **Workout summary**: when you finish, you see the time, the exercises, the sets, the records you broke and what you did in each exercise.
- **Calendar**: tap a day of the week on Home to see the workout you did, or expand the month calendar and browse back in time.
- **Last workouts**: look back at every set you did and repeat a workout with one tap.
- **Stats**: personal records, estimated 1RM, strength level, progress per exercise, weekly volume, sets per muscle group and body weight over time.
- **Your data is yours**: export everything to a JSON file and import it back. The import is checked before anything is replaced.
- **Themes**: light, dark or system, five accent colours including a black and white mode.
- **Two languages**: English and European Portuguese, including the exercise names and instructions.
- **Updates itself**: the app tells you when there is a new version and installs it without losing your data.

## For developers

- **Rules in Rust, screens in Kotlin:** Kotlin never writes SQL and Rust knows nothing about screens. Records, 1RM, progression and strength levels are Rust rules, with tests.
- **Safe import:** the file is validated before a single row is written, and the write is one transaction: if anything fails, the database stays exactly as it was.
- **A timer that does not lie:** it stores *when it ends*, not a counter, so it stays correct if the app is closed. An alarm sends the notification.
- **Really offline:** no account, no server, no analytics. The Internet is only used for app updates, and the app works without it.
- **Motion with a purpose:** the durations and springs live in one file (`Motion.kt`); pages come in whole from the right, and the back gesture carries the page along with your finger (and it goes back to its place if you cancel). Motion is short and never blocks a tap.
- **Tested:** `cargo test` on the rules and the database; GitHub Actions runs `fmt`, `clippy`, the Rust tests, lint and the APK build; the UI tests run on an emulator (`.\ui-tests.ps1`).
- **Pictures made by a robot:** the screenshots above come from `.\screenshots.ps1`, which opens each screen on an emulator with demo data, in light and dark, in English and Portuguese.

```mermaid
flowchart LR
  ui["Compose (screens)"] -- events --> vm["ViewModel"]
  vm -- state --> ui
  vm -- off the UI thread --> bindings["UniFFI bindings"]
  bindings --> core["Rust: rules + rusqlite"]
  core --> db[("rise.db")]
```

- **Compose** only draws. **ViewModels** hold the state of each screen. **Rust** owns the rules and the database.

## Install

1. Open the [latest release](https://github.com/barrosw5/rise/releases/latest) and download `rise-<version>.apk`.
2. On your phone, allow installing apps from your browser or file manager when Android asks ("install unknown apps").
3. Open the APK and tap **Install**. To update, install the new APK over the old one: your data is kept.
4. If Google Play Protect warns that the app is unknown or not analysed, tap **More details → Install anyway**. The app is not on the Play Store, so Play Protect has not seen it before. The code is public in this repository.

Requirements: Android 7.0 (API 24) or newer on a 64-bit ARM phone (`arm64-v8a`), which is almost every phone made in the last years.

## Tech stack

| Part | Technology |
| --- | --- |
| UI | Kotlin 2.2, Jetpack Compose (Material 3 components, own design system), Navigation Compose, Coil |
| Core | Rust (edition 2024), `rusqlite` (bundled SQLite), `serde`, `thiserror` |
| Bridge | [UniFFI](https://mozilla.github.io/uniffi-rs/) 0.33 |
| Build | Android Gradle Plugin 9, `cargo-ndk` |
| Tests | `cargo test` (Rust), Compose UI tests on an emulator, GitHub Actions |

## Project structure

```
rise/
├── app/                   # Android app (Kotlin + Compose)
│   └── src/androidTest/   # UI tests and the screenshots robot
├── rust/                  # rise-core crate
│   ├── data/              # exercise catalogue (JSON)
│   ├── migrations/        # SQLite schema
│   └── src/               # model, db, rules, stats, progress, backup...
├── docs/screenshots/      # the pictures in this README
├── build-rust.ps1         # builds the Rust library and the Kotlin bindings
├── ui-tests.ps1           # runs the UI tests on the emulator
├── screenshots.ps1        # takes the screenshots on the emulator
├── ROADMAP.md             # plan and progress (English)
└── ROADMAP.pt.md          # plan and progress (Portuguese)
```

## Development

The scripts are for Windows (PowerShell). For the phone only `arm64-v8a` is built, so test on a physical phone. For the emulator (UI tests and screenshots), the script also builds `x86_64` with `-Emulator`.

**Requirements**

- [Android Studio](https://developer.android.com/studio) with the **NDK (Side by side)** and **Command-line Tools** (SDK Manager > SDK Tools)
- [Rust](https://rustup.rs) with the Android targets and `cargo-ndk`:

```powershell
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk
```

**Steps**

```powershell
git clone https://github.com/barrosw5/rise.git
cd rise
.\build-rust.ps1      # builds the Rust library and generates the Kotlin bindings
```

Then open the folder in Android Studio and press **Run** with your phone connected (USB debugging on). After changing Rust, run `.\build-rust.ps1` again; after changing only Kotlin, just Run.

**Tests**

```powershell
cd rust
cargo test            # Rust rules and database
cd ..
.\ui-tests.ps1        # UI tests on the emulator (it starts it if needed)
```

The UI tests use demo data (`DemoData.kt`) and never touch the data on your phone.

**Screenshots**

```powershell
.\screenshots.ps1     # photographs the screens on the emulator, light and dark, EN and PT
.\readme-images.ps1   # makes the pictures of this README (the script above already runs it)
```

**Signed release APK**

Add your keystore to `~/.gradle/gradle.properties` (never commit it), with forward slashes in the path and `rise` as the key alias:

```properties
RISE_STORE_FILE=C:/path/to/your-keystore.jks
RISE_STORE_PASSWORD=your-password
```

```powershell
.\gradlew.bat :app:assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`.

## Privacy

- No account, no server, no analytics. Your workouts, weights and settings never leave your phone.
- The exercise pictures are included in the app, so they work without Internet. The Internet is only used to check for a new version and to download it, when you ask.
- Android Auto Backup is turned off on purpose. Your backup is the file you export yourself.

## Documentation

- [Roadmap](ROADMAP.md)

## Credits

- Exercise data from [free-exercise-db](https://github.com/yuhonas/free-exercise-db) (Unlicense). The pictures come from the same project and are included in the app (`app/src/main/assets/exercises`, about 100 MB), so they show at once and work offline. There is an [open question about their copyright](https://github.com/yuhonas/free-exercise-db/issues/13), which is still unresolved.

## License

[MIT](LICENSE)
