# Pulse Coach

An Android fitness coach for the **Polar Verity Sense** optical heart-rate sensor. Pulse Coach combines live heart-rate data with a manual body log (weight, body fat, tape measurements, progress photos) and a **rule-based Coach** that reads your own data and history to suggest goals and next steps. No LLM and no cloud: everything runs and stays on the phone.

Pulse Coach is built on the [Polar BLE SDK](README-SDK.md). This repository is a fork of the SDK. The app lives inside the SDK's Android example as its own product flavor, so it builds against the same SDK sources and sample code.

---

## Contents

- [Features](#features)
- [Status](#status)
- [How it works](#how-it-works)
- [Building and running](#building-and-running)
- [Admin access to raw sensor data](#admin-access-to-raw-sensor-data)
- [Project layout](#project-layout)
- [Data and privacy](#data-and-privacy)
- [License](#license)

---

## Features

| Tab | What it does |
|---|---|
| **Today** | Live heart rate, the Coach's top insight, daily stat tiles and time in HR zones. |
| **Heart** | Day / week / month HR charts, zones and a 2-minute HRV check. |
| **Sessions** | Record workouts with the Verity Sense and browse your history. |
| **Body** | Weigh-ins with body fat, BMI, fat and lean mass, a tape-measurement body map with waist-to-hip ratio, and progress photos (front / side / back) on a schedule you choose. |
| **Coach** | A rule-based agent that checks new data against your profile, rolling baselines and past entries, and answers questions in a chat. |
| **Goals** | Weekly goals (sessions, minutes in a zone) and target goals (weight, body fat, waist, resting HR) with progress, deadlines, pace projections and Coach suggestions. |

Also included:
- Local accounts with log in and register.
- A profile with height, weight, age, body fat and max HR. Max HR is estimated with Tanaka (208 − 0.7 × age) unless you set it, and HR zones are 50/60/70/80/90 % of max HR.
- Settings, including consent for Coach to read your data.
- Reminders for the morning HRV check, weigh-ins (on days you pick) and progress photos (when due), each at a time you choose and skipped when already done that day. Tapping one opens the right tab.
- Backup and export: save everything (optionally with progress photos) to one zip file wherever you choose, restore it on this or another phone, or export weight, measurements, sessions and HRV checks as CSV.

## Status

Work in progress, built step by step.

| Part | State |
|---|---|
| Scaffold, theme, bottom navigation | Done |
| Accounts, profile, settings, admin role | Done (local accounts) |
| Verity Sense device layer | Done: pairing, auto-reconnect, live HR and PPI, recording, background logging. Tested with a real sensor |
| Sensor screen (Settings) | Done |
| Body | Done |
| Goals | Done |
| Coach | Done (rule-based, uses body, goal and heart data) |
| Today | Done, including phone step counting |
| Heart | Done, including the 2-minute HRV check |
| Sessions and Workout | Done |
| Backup, restore and CSV export | Done |
| Reminders | Done (unit-tested; notifications not yet checked on the phone) |

Every tab has been checked on a Pixel 9 with a Verity Sense, including the HRV check, a workout recorded in the background, and a backup restored on the phone.

Log in and register run locally for now. The account layer sits behind an `AuthRepository` interface so a server can replace it later.

## How it works

- **Device.** The app uses the Polar BLE SDK coroutines API with a single shared `PolarBleApi` instance, as the [SDK guidelines](AGENTS.md) require. It waits for `bleSdkFeatureReady` before calling a feature and serialises calls to the device.
- **Coach.** The Coach is deliberately **not** an LLM. It is a set of rules over a context built from your profile, body log, goals and (with the device layer) HR, HRV, zone and session data. Each rule compares new data with patterns and your earlier data (for example the 7-day against the 28-day weight average, pace toward a goal, or waist-to-height ratio) and returns an insight with the numbers behind it. Chat questions are matched to topics by keywords and answered from templates filled with your own values.
- **Goals.** Progress is calculated from where a goal started to its target, in either direction. Weight goals project an arrival date from a least-squares trend of the last four weeks of weigh-ins. Coach suggestions:
  - BMI of 25 or more: a 5 % weight-loss target.
  - Waist at half your height or more: a waist target.
  - Otherwise: three sessions a week.

  "Not now" hides a suggestion for 14 days.

## Building and running

Requirements:
- Android Studio, with the Android SDK installed.
- **JDK 21.** Android Studio's bundled Java 25 fails with `Unsupported class file major version 69`.
- An Android phone with Bluetooth LE (Android 8.0, API 26, or newer), plus a Polar Verity Sense for heart-rate features.

From `examples/example-android/polar-sensor-data-collector`, in PowerShell:

```powershell
$env:JAVA_HOME="C:\path\to\jdk-21"
```

```powershell
.\gradlew installPulsecoachDebug
```

Run the unit tests:

```powershell
.\gradlew testPulsecoachDebugUnitTest
```

The app installs as **Pulse Coach** (`com.polar.polarsensordatacollector.pulsecoach`). It can sit next to the original Polar Sensor Data Collector app, which is the `psdc` flavor (`.\gradlew installPsdcDebug`).

> Two `ZipCompressionHelperTest` tests from the upstream example fail. They fail upstream too and are not related to Pulse Coach.

## Admin access to raw sensor data

Admins get a **Developer tools** card in Settings. It has a *Raw data access* switch and opens the original Polar Sensor Data Collector screens for streaming and logging raw sensor data.

Admin accounts are set at build time from a Gradle property. Keep the real addresses out of the repository, in `~/.gradle/gradle.properties`:

```properties
pulseAdminEmails=admin@example.com,other-admin@example.com
```

An account whose email is in this list gets the admin role when it signs in.

## Project layout

```
examples/example-android/polar-sensor-data-collector/app/src/
├── main/                 # Polar Sensor Data Collector (shared code, SDK wiring)
├── pulsecoach/           # Pulse Coach flavor
│   └── java/com/polar/pulsecoach/
│       ├── account/      # accounts, profile, HR zones, password hashing
│       ├── body/         # body log models, stats, photo store, repository
│       ├── goals/        # goal models, progress maths, suggestion rules, repository
│       ├── data/         # Room database (pulse_coach.db) and DAOs
│       ├── di/           # Hilt modules
│       └── ui/           # Compose screens: auth, profile, settings, body, goals, …
└── testPulsecoach/       # unit tests for the flavor
```

The rest of the repository is the Polar BLE SDK: `sources/`, `documentation/`, the other examples and demos. See [README-SDK.md](README-SDK.md) for its documentation.

## Data and privacy

All data stays on the phone, in the app's private storage:

| Data | Storage |
|---|---|
| Accounts, password hashes (salted PBKDF2-HMAC-SHA256), profile | `EncryptedSharedPreferences` (AES-256) |
| Body log, goals, HR samples, sessions, workout details, daily steps | Room / SQLite database `pulse_coach.db`, one owner per row |
| HRV check results, sensor pairing | Private `SharedPreferences`, per account |
| Progress photos | JPEG files in the app's private `files/` folder |

Several accounts can share one phone; each sees only its own data. Android's automatic cloud backup is turned off, so uninstalling the app deletes everything unless you saved a backup in **Settings → Backup & export**. That file is a zip with a JSON file and, optionally, the photos. It is not encrypted, so keep it somewhere private. Restoring replaces the signed-in account's data in one transaction; a broken file changes nothing. Coach uses your data only after you allow it in Settings.

## License

Pulse Coach is built on the Polar BLE SDK, which is distributed under the [Polar SDK License](Polar_SDK_License.txt). Third-party components are listed in [ThirdPartySoftwareListing.txt](ThirdPartySoftwareListing.txt).
