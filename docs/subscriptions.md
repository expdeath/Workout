# COACH Pro — setup

COACH Pro ($9.99 a month or $59.99 a year, 7-day free trial) runs the AI
coach on COACH's server with your Gemini key. Everything else stays free.
Every country has its own price: [pro-prices.md](pro-prices.md).

Since 2027-01-01 no app offers the “your own Gemini key” option, so Pro is
the only way a new account gets the AI coach. Invited accounts still share
your key (`config/shared`), and a key someone saved earlier keeps working.
To bring the option back, set `OWN_KEY_FORM` to true in
`src/utils/storage.js` and `sync/Cloud.kt`, and `ownKeyForm` in
`Sync/Cloud.swift`.

## How it fits together

```
iPhone ── App Store purchase ──┐                    ┌── entitlements/{accountId}
                               ├── RevenueCat ── webhook ──▶ functions: revenuecat ─┤   (written only by the server)
Website ── Stripe checkout ────┘                    └── refreshPro (right after a purchase)

App/website ── AI request + sign-in token ──▶ functions: coach ── checks Pro, consent, daily limits ──▶ Gemini (your key)
```

- **Server**: `functions/index.js` (Firebase Functions, London `europe-west2`).
  `coach` forwards AI requests (only the app's own models, so many a day and
  so long: [the limits](#the-limits-and-the-model)); `revenuecat` is the
  webhook; `refreshPro` is called by the apps after a purchase.
  `npm run test:server` tests `coach` in the emulator.
- **Apps**: an account with active Pro sends every AI request to `coach`
  with its sign-in token instead of calling Google with a key
  (`geminiFetch` in `src/api/gemini.js`, `Gemini.post` on iOS). Pro is read
  from `entitlements/{accountId}`, which the database rules let only the
  server write.
- **Purchases**: RevenueCat, customer ID = the COACH account ID, one
  entitlement `pro` for both stores. iOS: `Account/Subscriptions.swift`,
  `Screens/ProView.swift`. Web: `src/screens/Pro.jsx`
  (`@revenuecat/purchases-js`, loaded only when the offer shows).
- **Prices**: the offer has a yearly plan, picked at first, and a monthly
  one. Once Pro is on sale it shows the store's own prices; until then the
  planned ones from `src/pricing/pro-prices.json`, which the website and
  both apps share.
- **Switched off** until the keys below are filled in: the website and the
  apps show “Coming soon”, and new accounts have no AI coach.

## Your steps

### 1. Firebase pay-as-you-go plan
Firebase console → Usage and billing → upgrade project `heath-9a322` to
**Blaze**. Functions need it, and it lifts the 50,000 reads/day cap.
Set a budget alert (Google Cloud → Billing → Budgets) — e.g. $20/month.

### 2. A paid Gemini key for the server
In Google AI Studio, create a key in a project **with billing enabled**
(paid tier: Google doesn't use the requests to improve its products —
the privacy policy promises this). Keep it out of the apps.

### 3. RevenueCat
1. Create a RevenueCat project “COACH”.
2. **App Store** (needs the Apple Developer Program): in App Store Connect
   sign the Paid Apps agreement, add banking and tax, and join the App
   Store Small Business Program (15% commission instead of 30%). Create a
   subscription group “COACH Pro” with two products at the same level,
   `coach_pro_yearly` and `coach_pro_monthly`, each with the introductory
   offer **1 week free**. Enter the US price, let Apple fill in the other
   countries, then correct the ones in [pro-prices.md](pro-prices.md).
   Connect the app to RevenueCat (bundle ID `com.expdeath.CoachApp`,
   In-App Purchase key).
3. **Google Play**: [play-store.md](play-store.md), step 5.
4. **Web Billing**: connect your Stripe account in RevenueCat → Web
   Billing; create a yearly and a monthly product with a 7-day trial and a
   price in every currency on the list. RevenueCat picks the currency from
   the customer's country.
   A product has one price per currency, so each of the two lower US-dollar
   prices (US$4.99 and US$7 a month) needs two more products, in an offering
   of its own: `lower-5` and `lower-7`. Show each with a Targeting rule:
   *Last seen app* is the website and *Last seen country* is one of those
   the list gives that price on the website.
5. Entitlement **`pro`** → attach every product. Offering **`default`** →
   the *Annual* and *Monthly* packages, each with its product from every
   store; `lower-5` and `lower-7` the same, each with its two products.
6. Integrations → **Webhooks**: URL
   `https://europe-west2-heath-9a322.cloudfunctions.net/revenuecat`,
   Authorization header `Bearer <a long random string you make up>`.
7. Copy the keys: the **secret** API key (`sk_…`), the **Apple** public key
   (`appl_…`) and the **Web Billing** public key (`rcb_…`).

### 4. Put the keys in place
Secrets (server only — never in the apps):
```sh
npx firebase-tools login
npx firebase-tools functions:secrets:set GEMINI_API_KEY          # step 2
npx firebase-tools functions:secrets:set REVENUECAT_SECRET_KEY   # sk_…
npx firebase-tools functions:secrets:set REVENUECAT_WEBHOOK_AUTH # the random string, without "Bearer "
```
Public keys (safe in the apps):
- `src/db/cloud.js` → `REVENUECAT_WEB_KEY = 'rcb_…'`
- `ios/CoachApp/CoachApp/Account/Subscriptions.swift` → `appleAPIKey = "appl_…"`

### 5. Deploy
```sh
npx firebase-tools deploy --only functions,firestore:rules
```
(from the repo root — `firebase.json` and `.firebaserc` are set up). Then
push the website and build the app as usual.

### 6. Test before going live
Use Stripe test mode and App Store sandbox testers: buy, check that
Settings shows “Pro · free trial”, plan a session, cancel,
let it expire, restore on iPhone.

## The limits and the model
What one account gets a day, set in `functions/index.js`:

| | A day | |
|---|---|---|
| New session | 3 | one, and two redos |
| “Build with coach” | 3 | one program, and two redos |
| “Make it harder” | 5 | |
| All of these and chat answers together | 20 | `DAILY_LIMIT` |
| Debrief, weekly review, monthly report | 5 | on top of the 20: the app asks for them by itself |

The day ends at the customer's own midnight. A request that Gemini doesn't
answer isn't counted. Starting a saved workout asks the coach too, for the
weights, and counts as a session; after the third it starts as written.
Swapping an exercise doesn't use the AI, so it has no limit. Neither have the
accounts you invited: they share your key and don't go through the server.

The coach runs on `gemini-3.5-flash-lite`, on `gemini-3.1-flash-lite` when that
is busy, and for a session plan on `gemini-3.6-flash` (three to six times the
price) when both are. Google switches `gemini-3.1-flash-lite` off on 7 May 2027.

- **To change a limit**: `DAILY_LIMIT` or `KINDS` in `functions/index.js`,
  then deploy (step 5). Customers read the 20 in the offer: `PRO_PLAN` in
  `src/db/cloud.js`, `SettingsScreen.kt` (Android) and `ProView.swift`
  (iPhone). All four numbers are in `public/terms.html`.
- **To change the model**: `MODELS` in `functions/index.js`, then deploy. Apps
  already out there that ask for one you took off the list get the first on it.
  Then the same list in `src/api/gemini.js`, `ai/Gemini.kt` and
  `AI/GeminiClient.swift`, for new versions and the accounts you invited.

`npm run test:server` checks the limits, and that the website's offer and the
terms promise the same 20.

## Keeping the prices right
Apple doesn't change subscription prices by itself when exchange rates move,
and Google Play only when you ask it to. Every few months:

1. `npm run prices` compares every price with today's exchange rates and
   names the ones that have moved too far.
2. `npm run prices -- --write` updates those in the website, both apps and
   the list.
3. Change them in App Store Connect, Google Play and RevenueCat too. The
   stores can keep the old price for people who already subscribe.

## Costs to expect
- Gemini, estimated from the size of real requests: a session plan 0.4 cents,
  a program from a photo 0.5, “Make it harder” 0.2, a chat answer 0.1. Someone
  who trains four times a week and asks a few questions costs about 10 cents a
  month, someone who uses up every limit every day about $1.30. Compare that
  with the real usage in Google AI Studio after the first weeks.
- Firebase Functions: free allowance covers millions of calls/month.
- Apple keeps 15% (Small Business Program), Stripe ~2.9% + 30¢,
  RevenueCat is free until $2.5k/month in revenue.
