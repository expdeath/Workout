# COACH — native Android app

A native Kotlin + Jetpack Compose port of the iPhone app (`ios/CoachApp` on the
`ios` branch),
which is itself a port of the web app (`../src`). Same data (Cloud Firestore,
shared live with the web and iPhone apps), same Google sign-in, same Gemini AI
coach, same prompts. It's a from-scratch port, not a wrapper around the website.
When in doubt about what something should do, the answer is "whatever the
matching Swift file does", and behind that "whatever the matching JS file does".

## Status

| Area | Android file(s) | Ported from |
|---|---|---|
| Data models, lenient + lossless JSON | `models/` | `Models/` |
| Firestore codec (identical documents) | `sync/FirestoreCodec.kt` | `Sync/FirestoreCodec.swift` |
| Firestore + Google sign-in + allowlist | `sync/Cloud.kt`, `account/Account.kt` | `Sync/Cloud.swift`, `Account/Account.swift` |
| GitHub backup + Watch inbox drain | `sync/GitHubSync.kt` | `Sync/GitHubSync.swift` |
| Health data, workouts both ways | `sync/HealthConnectSync.kt`, `sync/HealthWorkouts.kt`, `sync/WorkoutMatch.kt` | `Sync/HealthKitSync.swift`, `Sync/HealthWorkouts.swift` |
| Stats / progression / dashboard / calories | `stats/` | `Stats/` |
| Gemini client + long-term context | `ai/` | `AI/` |
| COACH Pro (RevenueCat, Google Play) | `account/Subscriptions.kt` | `Account/Subscriptions.swift` |
| Sign in with Apple (built, switched off) | `account/Account.kt` (`AppleSignIn.enabled`) | `Account/AppleSignIn.swift` |
| App state machine | `app/AppState.kt` | `App/AppState.swift` |
| Every screen and sheet | `ui/screens/` | `Screens/` |
| Charts (line, bar, heatmap) | `ui/Charts.kt` (Canvas) | `Components/Charts.swift` (Swift Charts) |
| Pictures instead of words: body map, faces | `figure/` (shared with the watch), `ui/BodyMap.kt`, `ui/Pictures.kt` | `Components/BodyMap.swift`, `Components/Pictures.swift` |
| Rest-timer alerts | `app/RestAlarmReceiver.kt` | `UNUserNotificationCenter` in `WorkoutView.swift` |
| Debug seed (offline screenshots) | `app/DebugSeed.kt` | `App/DebugSeed.swift` |
| Unit tests | `app/src/test/` (JUnit, every iOS unit test ported) | `CoachAppTests/` |
| Watch app (Wear OS) + phone link | `wear/`, `watchlink/`, `app/WatchSync.kt`, `sync/WearBridge.kt` | `CoachWatch/`, `Shared/WatchLink.swift`, `Sync/WatchSync.swift` |

### Android differences, on purpose

- **Health Connect instead of HealthKit.** Same metrics, same per-day rows,
  same "HRVavg(ms): … SleepHrs: …" text. Two differences are forced by the
  platform: HRV is RMSSD (Health Connect has no SDNN), and there is no
  wrist-temperature reading. The watch's own app (Fitbit, Samsung Health,
  Garmin Connect, Pixel Watch…) has to share its data with Health Connect.
  Workouts go both ways like on the iPhone. Only the last 30 days are readable
  until the user also allows past data, which Health Connect asks on a second
  screen; the daily totals only count apps allowed on its own screen, so grant
  access by hand on an emulator (`adb pm grant` leaves them empty).
- **Credential Manager** for Google sign-in (the Android replacement for the
  Google Sign-In SDK).
- **Rest timer:** an `AlarmManager` alarm posts the "Rest over — GO"
  notification when the app is in the background. Exact alarms need the
  user's OK on Android 14+. Without it the alert can arrive a few seconds
  late. In the app, the rest bar buzzes and beeps itself.
- **COACH Pro** sells through Google Play via RevenueCat. Purchases on any
  store map to the same `pro` entitlement.
- **Share / export** use the Android share sheet. **Import** uses the system
  file picker.

## Wear OS watch app (`wear/`)

Log sets, run the rest timer and finish from the wrist; heart rate from the
watch. Spec and protocol: [`../docs/watch.md`](../docs/watch.md). The phone
owns the workout; the watch sends commands over the Wear OS Data Layer.

- Same application id as the phone app (`com.expdeath.coach`) and **the same
  signing key**, or the Data Layer won't connect them. Publish both from one
  Play listing (the watch build is uploaded as a Wear OS form factor).
- `watchlink/` is the protocol both apps share (pure Kotlin, JVM-tested);
  `figure/` the pictures they share.
- Filing a watch workout in Health Connect also takes the energy and
  heart-rate write permissions. Only debug builds declare them until 1.1;
  Play Console's Health Connect declaration needs them listed then.

```sh
./gradlew :wear:assembleDebug :watchlink:testDebugUnitTest
# Wear OS 6 emulator (AVD Wear_OS_6_Round), canned states without a phone:
# workout superset cardio check rest over all done idle start
adb shell am start -n com.expdeath.coach/com.expdeath.coach.wear.WatchActivity --es COACH_DEBUG_SEED workout
```

## Setup (one-time)

### 1. Firebase + Google sign-in

The app runs without `google-services.json`: `Cloud.configure()` falls back to
the web app's public Firebase settings. Google sign-in on Android also needs
an **Android OAuth client** in the `heath-9a322` project, matched to the app's
package name and signing-key fingerprint. Without it, Credential Manager
reports a developer-configuration error.

1. Firebase console → Project settings → *Add app* → Android.
   Package name `com.expdeath.coach`.
2. Add the debug signing SHA-1 (this Mac's `~/.android/debug.keystore`):
   `0A:4A:0D:A6:F7:A4:9E:51:B2:DB:76:71:73:2B:6D:DD:48:1F:A3:84`
   (Add the release key's SHA-1 too when there is one:
   `keytool -list -v -keystore <release.jks>`.)
3. `android/app/google-services.json` is in the repo (added 2026-10-10). Re-download
   it after adding a fingerprint: it then lists an Android OAuth client
   (`client_type: 1`). Without that client, Google sign-in is rejected.
4. Authentication → Sign-in method → Google must stay enabled. It already is
   for the web app.

`Cloud.WEB_CLIENT_ID` is the project's web OAuth client (the one Firebase's
Google provider uses), so the ID token Credential Manager returns is accepted
by Firebase Auth.

### 2. COACH Pro (optional)

Set `Subscriptions.googleAPIKey` to the RevenueCat public Google key
(`goog_…`). Pro stays off until then, exactly like the iPhone app
(see `../docs/subscriptions.md`).

## Dev workflow

```sh
# from android/
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:assembleDebug          # → app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest      # JUnit: models, codec, stats, sync merge, Gemini (stubbed), workouts
```

Or open `android/` in Android Studio and press Run.

See a screen that needs a signed-in account, without a real Google sign-in
(runs offline; nothing reaches Firestore; debug builds only):

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.expdeath.coach/.app.MainActivity \
  --es COACH_DEBUG_SEED 1 --es COACH_DEBUG_SCREEN workout \
  --es COACH_DEBUG_RICH 1 --es COACH_DEBUG_WORKOUTS 1
```

`COACH_DEBUG_SCREEN`: `checkIn | generating | workout | finish | history |
records | progress | settings | workouts`. `COACH_DEBUG_CONSENT=ask` shows the
AI-consent screen first.

## Releasing to Google Play

- **Upload key**: `~/.android-keys/coach-upload.jks` (alias `upload`, made
  2026-12-19, valid to 2054). Its password is in the macOS Keychain item
  `coach-android-upload-key` (or set `COACH_UPLOAD_PASSWORD`). Back the
  keystore and password up somewhere safe — Play App Signing can reset a
  lost upload key, but only through Play support.
  Upload key SHA-1: `E5:86:CC:34:EF:49:A7:F6:C9:BC:AB:BA:11:22:B1:97:24:54:8F:AD`.
- **Google sign-in in release builds** needs that SHA-1 *and* the Play app
  signing key's SHA-1 (Play Console → Test and release → App integrity)
  added to the Firebase Android app, then a fresh `google-services.json`.
- Build: `./gradlew :app:bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`.
  Bump `versionCode` in `app/build.gradle.kts` for every upload.
- Store builds (`release`) leave out GitHub backup (`BuildConfig.GITHUB_BACKUP`)
  and the Wear OS app's phone UI + its Health Connect write permissions
  (`BuildConfig.WATCH_APP`, 1.1). App Check uses Play Integrity in release,
  the debug provider in debug; Crashlytics uploads the R8 mapping on release builds.
- Look: Liquid Glass via Haze 2.3 (`ui/Glass.kt`, needs compileSdk 37.1+).

## Gotchas (same as iOS)

- **Lenient decoding is load-bearing.** Real synced data omits keys and mixes
  types. Every model decodes with the `lenient*` helpers in
  `models/JSONValue.kt`, which never throw.
- **Never drop fields.** Synced documents remember the JSON they came from
  (`models/RawPreserving.kt`) and write back only what changed. A new field
  goes in the model, its `fromJson`, and its `encodeKnown`/`toJson`.
- **Numbers are doubles**, as in JS. `JSONValue.Num(7.0)` is written to
  Firestore as the integer 7, exactly like the web SDK.
