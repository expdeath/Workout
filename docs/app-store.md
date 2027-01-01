# Releasing COACH on the App Store

What the app already does for App Review, and the steps that need you
(the paid developer account, consoles, the store listing).

## Done in the code

| Requirement | Where |
|---|---|
| **4.8 Login services** — a privacy-friendly option next to Google | Sign in with Apple: `Account/AppleSignIn.swift`, `Cloud.signInWithApple`, Login button. **Built but switched off** until the steps below. |
| **5.1.1(v) Account deletion** in the app | Settings → Delete account (iOS + web). Re-confirms the sign-in, deletes every document of the account, the account, the allowlist entry and the Firebase sign-in; an Apple sign-in's token is revoked. Rules: `firestore.rules`. |
| **5.1.2(i) Consent before sharing with third-party AI** | First launch asks before anything goes to Google Gemini (`AIConsentView.swift`, `src/screens/AIConsent.jsx`). Every Gemini request checks it (`Gemini.post`, `requireAIConsent`). Settings → AI Coach turns it on/off. Account state `aiConsent`. |
| **Privacy policy + terms** | `public/privacy.html`, `public/terms.html` → https://expdeath.github.io/Workout/privacy.html and /terms.html; linked from Login, the consent screen, Settings → About and the Pro paywall. |
| **3.1.2 Subscriptions** | COACH Pro paywall (`Screens/ProView.swift`): price, period, free trial, auto-renew wording, Restore purchases, Terms and Privacy links. Setup: docs/subscriptions.md. |
| **Export compliance** | `ITSAppUsesNonExemptEncryption = NO` in Info.plist |
| **Privacy manifest** | `ios/CoachApp/CoachApp/PrivacyInfo.xcprivacy` — UserDefaults (reason CA92.1), no tracking, the collected data types, anonymous crash data. |
| **Crash reports** | Firebase Crashlytics, anonymous, on by default; Settings → Privacy turns them off (`App/Diagnostics.swift`). Release builds upload the dSYM. |
| **App Check** | App Attest in release builds, the debug provider in debug (`App/Diagnostics.swift`). **Not enforced yet** — see step 6. |
| **2.5.4 background modes** | None declared (the unused `fetch` mode was removed). |
| **No dead end without the AI** | New users land on Today; reaching for the coach without Pro opens the Pro sheet. Saved workouts run as written without AI. |
| **Design** | iOS 26 minimum, Liquid Glass throughout: native tab bar, glass toolbars and sheets, native search (`App/Navigation.swift`). |
| **Store build contents** | GitHub backup compiled into Debug only (`GITHUB_BACKUP`). The Apple Watch app is held for 1.1 (not embedded; `WATCH_APP` flag). |

## Your steps

### 1. Apple Developer Program
Join at developer.apple.com/programs ($99/year). Then in
`ios/CoachApp/project.yml` replace `DEVELOPMENT_TEAM: WFR2GPT97L`
(the free Personal Team) with the new team ID.

### 2. Switch on Sign in with Apple
1. `project.yml`: uncomment `com.apple.developer.applesignin: [Default]`
   and the `SWIFT_ACTIVE_COMPILATION_CONDITIONS … APPLE_SIGN_IN` line,
   then `xcodegen generate`.
2. developer.apple.com → Identifiers → `com.expdeath.CoachApp` → enable
   *Sign in with Apple*.
3. For the website and for token revocation: create a **Services ID**
   (e.g. `com.expdeath.coach.web`), set its return URL to
   `https://heath-9a322.firebaseapp.com/__/auth/handler`, and create a
   **Sign in with Apple key** (download the .p8 once).
4. Firebase console → Authentication → Sign-in method → **Apple** →
   enable; fill in the Services ID, Team ID, Key ID and private key.
5. Website: set `APPLE_SIGN_IN = true` in `src/db/cloud.js`.

The same person signing in with Apple and with Google gets two separate
accounts (different emails, often a private-relay one from Apple).

### 2b. Switch on App Attest
`project.yml`: uncomment `com.apple.developer.devicecheck.appattest-environment: production`,
`xcodegen generate`. developer.apple.com → Identifiers → `com.expdeath.CoachApp`
→ enable *App Attest*. Firebase console → App Check → Apps → iOS → App Attest
→ register (needs your Team ID).

### 3. Firestore rules
Paste the current `firestore.rules` into Firebase console → Firestore →
Rules → Publish. Account deletion needs them.

### 4. Privacy policy and terms
Done: https://expdeath.github.io/Workout/privacy.html and /terms.html.
Before submitting, read them through and add your name (or business
name) and a contact email — they currently point people to Settings →
Send feedback. The terms assume the laws of England and Wales.

### 4b. App icon for Liquid Glass
The current icon is one flat 1024px PNG. Make a layered icon in Icon Composer
(Xcode → Open Developer Tool → Icon Composer): background (#161920), the amber
line, the white C as separate layers, so iOS 26 can render its dark, clear and
tinted variants. Save it as `AppIcon.icon` next to `Assets.xcassets` and set
`ASSETSCATALOG_COMPILER_APPICON_NAME: AppIcon` (unchanged). Same for the Watch in 1.1.

### 5. App Store Connect
- **App Privacy** answers matching the manifest: Contact info (email,
  name), Health & Fitness, User ID, Photos, User Content, Product
  Interaction, Purchases — all *linked to the user*, *not used for
  tracking*, purpose *App Functionality*; plus Diagnostics → Crash Data,
  *not linked*, *not tracking*, App Functionality.
- **COACH Pro**: the two subscription products and a sandbox tester for the
  reviewer (docs/subscriptions.md).
- **Review notes**: a demo Google account with a few logged sessions and
  COACH Pro active (sandbox tester), so the reviewer can use the AI coach;
  note that without Pro the coach offers Pro, and everything else is free.
- Screenshots (6.9" and 6.5" iPhone), description, keywords, support
  URL, privacy policy URL, age rating.
- Export compliance is answered in the app already
  (`ITSAppUsesNonExemptEncryption = NO`: standard HTTPS only).

### 6. Turn on App Check enforcement
After a release build has been used for a few days, check Firebase console →
App Check → Firestore / Functions: once nearly all requests are "verified",
press **Enforce** for each. Register the debug token (printed in Xcode's
console) for your debug builds first, or they'll be refused.

### Before launch
- **COACH Pro** setup (server keys, RevenueCat, App Store product):
  docs/subscriptions.md. Needed before you submit: Pro is the only way a
  new user gets the AI coach, and a paywall that says “Coming soon”
  risks a rejection (guideline 2.1). It also moves Firebase to the pay-as-you-go plan,
  which lifts the free plan's 50,000 reads/day cap.
