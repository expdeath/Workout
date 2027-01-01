# Releasing COACH on Google Play

What the Android app already does for Play review, and the steps that need
you (the Play developer account, consoles, the store listing). The iPhone
twin of this page is docs/app-store.md.

## Done in the code (branch `android`)

| Requirement | Where |
|---|---|
| **Signed release build** | Upload key `~/.android-keys/coach-upload.jks`, password in the Keychain item `coach-android-upload-key` (android/README.md → Releasing). `./gradlew :app:bundleRelease` builds `app-release.aab`; R8 release build verified on the emulator. |
| **Target API** | targetSdk 36, compileSdk 37.2, minSdk 28. |
| **Account deletion** (in app + on the web) | Settings → Delete account; without the app: the website's Settings → Delete account. Policy anchor: https://expdeath.github.io/Workout/privacy.html#delete |
| **Health Connect** | Reads only what the coach uses (HRV, resting HR, steps, VO₂max, active energy, exercise and its heart rate, distance, respiratory rate, weight, SpO₂, sleep, skin temperature), for all the years there are (`READ_HEALTH_DATA_HISTORY`), and writes one thing: the workouts finished in COACH (`WRITE_EXERCISE`). The energy and heart-rate write permissions only the Wear OS app needs are gone until 1.1. Rationale screen + permission-usage activity are declared. |
| **AI consent** | Asked before anything goes to Gemini; Settings → AI Coach switches it off. |
| **Crash reports** | Crashlytics, anonymous, Settings → Privacy switch; release builds upload the R8 mapping. |
| **App Check** | Play Integrity in release, debug provider in debug. Not enforced yet (step 7). |
| **No dead end without the AI** | New users land on Today; reaching for the coach offers Pro. |
| **Icon** | Adaptive icon with a monochrome layer (themed icons). |
| **Store build contents** | GitHub backup is debug-only (`BuildConfig.GITHUB_BACKUP`); Wear OS app held for 1.1 (`BuildConfig.WATCH_APP`). |

## Your steps

1. **Play developer account** ($25, identity verification). A new personal
   account must run a **closed test with at least 12 testers for 14 days in
   a row** before it can publish to production — start this first.
2. **Create the app** in Play Console, package `com.expdeath.coach`. Enrol in
   **Play App Signing** and upload `app-release.aab` to the closed-testing track.
3. **Google sign-in for release builds**: Firebase console → Project settings →
   the Android app → *Add fingerprint*: the upload key SHA-1
   `E5:86:CC:34:EF:49:A7:F6:C9:BC:AB:BA:11:22:B1:97:24:54:8F:AD` **and** the app
   signing key SHA-1 from Play Console → App integrity. Download the new
   `google-services.json` into `android/app/`, rebuild. Without this, sign-in
   fails on every Play install.
4. **App content** in Play Console:
   - *Health apps* declaration + **Health Connect** permissions form (one line
     of justification per permission — the list above).
   - *Data safety*: Personal info (email, name, user ID), Health & fitness,
     Photos (program photo, not stored), App activity, Purchase history, Crash
     logs (not linked) — collected, not shared except Google Gemini with
     consent; encrypted in transit; deletion available (URL above).
   - Privacy policy URL, account-deletion URL, content rating, target
     audience (not children), ads: none.
5. **COACH Pro on Play** (needed before launch: Pro is the only way a new
   user gets the AI coach): create the subscription with a yearly and a
   monthly base plan, each with a 7-day free trial for new customers. Set
   the US price for every country, then correct the ones in
   [pro-prices.md](pro-prices.md). In RevenueCat, add both to the `pro`
   entitlement, and put its Google public key into
   `Subscriptions.googleAPIKey` (`android/.../account/Subscriptions.kt`).
6. **Listing**: 512px icon, 1024×500 feature graphic, phone screenshots,
   short + full description.
7. **App Check enforcement**: Firebase console → App Check → Apps → Android →
   Play Integrity → register (needs the app signing SHA-256). After the
   closed test shows nearly all requests verified, **Enforce** for Firestore
   and Functions. Register the debug token (logcat, `DebugAppCheckProvider`)
   for debug builds first.
8. Bump `versionCode` for every upload.

## Still open in code

- A Baseline Profile (`androidx.baselineprofile` + a macrobenchmark module)
  would cut cold start further; it has to be generated on a device.
- Wear OS app (1.1): test on a real watch, then flip `WATCH_APP`, restore the
  energy and heart-rate write permissions, and publish it as a Wear OS form
  factor in the same listing.
