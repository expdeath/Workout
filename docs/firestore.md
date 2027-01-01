# Cloud Firestore — schema, rules, migration

COACH's live database moves from one `coach-backup.json` per GitHub
repo to Cloud Firestore, shared by the web app and the iOS app. The
GitHub data repos stay as a backup that clients keep writing.

Decisions behind this (made 2026-10-07): Google sign-in now (Apple
later, once enrolled in the Apple Developer Program); an owner-managed
email allowlist instead of invite codes; one shared Gemini key in
`config/shared`; exercise photos/clips stay on the device; Watch data
moves to native HealthKit in the iOS app (the Shortcut → GitHub
`health-inbox/` pipeline keeps working until then).

## Schema

```
allowlist/{email}                  { accountId, name, admin, selfServe?, blocked?, createdAt? }
config/shared                      { geminiKey }                   read: invited accounts only
accounts/{accountId}               { name, backupMeta{app,version}, github{repo,token},
                                     geminiKey (self-serve, saved before 2027),
                                     migratedFrom{repo,at,inboxFiles}, createdAt }
accounts/{a}/sessions/{id}          one workout — same object as before. From a phone's Health app:
                                     origin "health", originName (the watch or app), and on any
                                     session kcal / avgHr as measured by a watch
accounts/{a}/health/{date}          one day of Watch data
accounts/{a}/deletedIds/{id}        { id, at } — permanent deletion marker
accounts/{a}/events/{iso|type}      one event-log entry (id = the merge dedupe key)
accounts/{a}/state/aiSettings       profile / routine / goals / equipment / cueNotes / barKg / plates
accounts/{a}/state/{key}            today · weeklyReview · monthlyReport · chat-YYYY-MM-DD ·
                                     healthText-YYYY-MM-DD   (formerly browser-only)
                                     healthArchive-YYYY: daily Health numbers older than a year
                                     (JSON text, one sorted list per year; the last 365 days are
                                     health/{date} documents)
accounts/{a}/feedback/{auto}        { text, name, at }
```

Account ids: `abhi` (owner/admin), `karan`, plus one per self-serve
sign-up, whose id is its Firebase uid. Keshav and Jake never used the
app; they were not migrated and their data repos are being deleted. Data is keyed by
account, not by Firebase user id, so one person can sign in with more
than one identity (e.g. Google now, Apple later) by adding a second
allowlist entry pointing at the same account.

### Encoding (`src/db/firestoreCodec.js`, iOS port to follow)

Firestore can't store an array directly inside an array, and every
session's `log` is `[[set, …], …]`. Values pass through
`encodeValue`/`decodeValue`: an inner array becomes `{ "__a": [...] }`,
and an object with a key Firestore can't hold (`""`, `__…`) becomes
`{ "__m": [{k, v}, …] }`. Lossless for any JSON value. Document ids
escape `/` and `%`; the real key is always also inside the document.

### Sign-up (added 2026-10-09)

Any Google account can sign in. On first sign-in the client
(`signUp` in `src/db/cloud.js` / `Cloud.swift`) writes, in one batch,
`allowlist/{email}` = `{ accountId: uid, name, admin: false,
selfServe: true, createdAt }` and `accounts/{uid}` = `{ name,
createdAt }`; the rules accept exactly that shape and nothing else.
Entries the owner adds by hand (no `selfServe`) are **invited**: they
read the shared Gemini key. Self-serve accounts never see it — they get
the AI coach with COACH Pro. One that saved a key of its own while the
apps still offered that (until 2027-01-01) keeps using it, from
`accounts/{id}.geminiKey`.
To turn an account off, set `blocked: true` on its allowlist entry
in the console (deleting the entry would just let it sign up again).

## Rules (`firestore.rules`)

- Signed in + verified email + on the allowlist (self-made or owner-made)
  and not blocked, or nothing.
- Users read/write only their own account. Since 2026-10-09 the owner
  (`admin: true`) **can't** read anyone's workouts, health data, check-ins
  or chats — only the allowlist (names/emails), `feedback`, and
  `entitlements` (COACH Pro status). The privacy policy promises this.
- `entitlements/{accountId}` (COACH Pro) and `usage/{acct}_{day}` (AI
  requests that day, by kind) are written only by the server (functions/,
  admin SDK); clients can't.
- **Deletion wins**: a session can't be written while a `deletedIds`
  marker exists for it.
- **Newer wins**: a session or `aiSettings` write with an older
  `updatedAt` than the stored copy is rejected (the old merge's
  `pickSession` / newest-settings rule).
- **Account deletion** (Settings → Delete account): the owner may
  delete every document of their account, the account doc and — last —
  their own allowlist entry (not a blocked one, so deleting can't undo a
  block). Steps and App Store notes: docs/app-store.md.
- `state/aiConsent` `{ allowed, at, version }`: whether this account
  allowed sending data to Google Gemini; both apps refuse every Gemini
  call without it.
- Clients can only create their own allowlist entry (never admin,
  never another account's id) and never change it afterwards; they
  can't edit an account's name/metadata.

## Migration (`scripts/migrate-to-firestore.js`)

Reads each account's `coach-backup.json` **and any undrained
`health-inbox/` files** from GitHub (read-only), normalizes them with
the apps' own `normalizeBackup`, converts to documents, checks every
document against Firestore's limits, and verifies the conversion round
trip. In live mode it writes, reads everything back from Firestore and
deep-compares again; any difference fails the run.

```sh
cp scripts/firestore-accounts.example.json scripts/firestore-accounts.json   # gitignored
# fill in projectId, emails, geminiKey
node scripts/migrate-to-firestore.js --dry-run
npm i --no-save firebase-admin
node scripts/migrate-to-firestore.js --key ~/coach-firebase.service-account.json
```

Migrated 2026-10-07 into project `heath-9a322`: 2,307 documents, read back
from Firestore and identical to the source:

| Account | Sessions | Events | Health days | Deletion markers |
|---|---|---|---|---|
| abhi | 39 | 1,594 | 166 (163 + 3 undrained inbox files) | 6 |
| karan | 31 | 469 | 0 | 0 |

Not migrated, by decision: data that only ever lived in one browser
(reports, chat, in-progress workout, media). The GitHub repos keep
their full git history, so the pre-migration state stays recoverable.

## Known data quirk (not fixed)

When the Watch sends `ExerciseMin:` with no value, `parseHealthNumbers`
reads the next metric's number (e.g. 2026-09-16 stored
`exerciseMin: 1.54`, which is actually `distKm`). Migrated as-is.

**Writing many sessions at once:** the session rule looks up each session's
deletion marker, and Firestore refuses a batch that needs more than 20
lookups. Send sessions in batches of 15 (restoring a backup, the Health sync).
