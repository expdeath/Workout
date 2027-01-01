// ── Cloud Firestore: the live database ───────────────────────────
// Every device signs in with Google; the allowlist maps the email to
// one account (a Google account's first sign-in creates its own), and that account's documents (schema: docs/firestore.md)
// are mirrored into memory here and kept live with snapshot listeners.
// The rest of the app reads that mirror synchronously (db.js,
// storage.js, healthIngest.js keep their old function names) and
// writes through it: the mirror updates at once, the Firestore write
// runs in the background — queued in the offline cache when there's
// no signal, so logging a set never waits on the network.

import { initializeApp } from 'firebase/app';
import {
  getAuth,
  onAuthStateChanged,
  GoogleAuthProvider,
  OAuthProvider,
  reauthenticateWithPopup,
  deleteUser,
  updateProfile,
  signInWithPopup,
  signInWithRedirect,
  getRedirectResult,
  signOut as fbSignOut,
  connectAuthEmulator,
  signInWithCredential,
} from 'firebase/auth';
import {
  initializeFirestore,
  persistentLocalCache,
  persistentMultipleTabManager,
  doc,
  collection,
  getDoc,
  getDocFromServer,
  getDocs,
  setDoc,
  updateDoc,
  deleteDoc,
  onSnapshot,
  writeBatch,
  getCountFromServer,
  terminate,
  clearIndexedDbPersistence,
  waitForPendingWrites,
  connectFirestoreEmulator,
} from 'firebase/firestore';
import { encodeValue, decodeValue, docId, eventDocId } from './firestoreCodec.js';

// ── COACH Pro ── server + payments (docs/subscriptions.md)
/** Firebase Functions (functions/index.js): the Pro AI proxy and refreshPro. */
export const FUNCTIONS_BASE = 'https://europe-west2-heath-9a322.cloudfunctions.net';
/** RevenueCat public Web Billing key — empty until RevenueCat is set up;
 *  then the website can sell Pro. (A public key: safe in the app.) */
export const REVENUECAT_WEB_KEY = '';
/** The prices themselves are in src/pricing/pro-prices.json. The daily limit
 *  is the one the server applies: DAILY_LIMIT in functions/index.js. */
export const PRO_PLAN = { trialDays: 7, dailyLimit: 20 };

// Public by design — access is enforced by firestore.rules + the allowlist.
const firebaseConfig = {
  apiKey: 'AIzaSyDE2zTvTacbQn2vgSTDY0LvHB-Gr7xAhec',
  authDomain: 'heath-9a322.firebaseapp.com',
  projectId: 'heath-9a322',
  storageBucket: 'heath-9a322.firebasestorage.app',
  messagingSenderId: '204447158862',
  appId: '1:204447158862:web:5c8b43f5e9e902f19e291f',
};

const app = initializeApp(firebaseConfig);
export const auth = getAuth(app);
export const db = initializeFirestore(app, {
  ignoreUndefinedProperties: true,
  // browsers keep an offline copy (IndexedDB); node (tests) stays in memory
  ...(typeof indexedDB !== 'undefined'
    ? { localCache: persistentLocalCache({ tabManager: persistentMultipleTabManager() }) }
    : {}),
});

// End-to-end tests (npm run e2e): the dev server with ?emu talks to the local
// Firebase emulators instead of the real project, and the test signs in
// through window.__emuSignIn. import.meta.env.DEV is false in builds, so
// none of this reaches the live site.
if (import.meta.env.DEV && new URLSearchParams(location.search).has('emu')) {
  connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
  connectFirestoreEmulator(db, '127.0.0.1', 8085);
  window.__emuSignIn = (email) =>
    signInWithCredential(auth, GoogleAuthProvider.credential(JSON.stringify({ sub: email, email, email_verified: true, name: 'Test User' })));
}

// ── Mirror ───────────────────────────────────────────────────────

const empty = () => ({
  sessions: new Map(), // id → session
  health: new Map(), // date → row
  deletedIds: new Map(), // id → at
  state: new Map(), // key → value (decoded)
  account: null, // accounts/{id} doc
  shared: {}, // config/shared
  pro: null, // entitlements/{id} — written only by the server
});

let mirror = empty();
let current = null; // { accountId, name, admin, selfServe, email, uid }
let unsubs = [];
const wroteAt = new Map(); // state key → `updatedAt` of this tab's newest write
const listeners = new Set();

/** Called with a reason string whenever the mirror changes. */
export function onCloudChange(fn) {
  listeners.add(fn);
  return () => listeners.delete(fn);
}
const notify = (why) => listeners.forEach((fn) => { try { fn(why); } catch (e) { console.warn(e); } });

export const currentAccount = () => current;
const acctPath = (...p) => ['accounts', current.accountId, ...p].join('/');

/** Background write: failures are logged (and reverted by the next
 *  snapshot), never thrown into the UI. Returns the promise for tests. */
function bg(promise, what) {
  return promise.catch((e) => console.warn(`[COACH] cloud write failed (${what})`, e));
}

export class AccountBlockedError extends Error {
  constructor(email) {
    super(`${email} has been turned off on COACH. Use Send feedback if that's a mistake.`);
    this.email = email;
  }
}

/** First sign-in of an email the owner didn't add: it gets its own
 *  empty account, keyed by the Firebase uid (the only shape the rules
 *  accept — never admin, never another account). */
async function signUp(user, email) {
  const now = Date.now();
  const entry = {
    accountId: user.uid,
    name: user.displayName || email.split('@')[0],
    admin: false,
    selfServe: true,
    createdAt: now,
  };
  const b = writeBatch(db);
  b.set(doc(db, 'allowlist', email), entry);
  b.set(doc(db, 'accounts', user.uid), { name: entry.name, createdAt: now });
  await b.commit();
  return entry;
}

/**
 * Bind the mirror to the signed-in user's account. Resolves once every
 * listener has delivered its first snapshot (from the offline cache
 * when there's no network), so the app can render real data at once.
 */
export async function startSession(user) {
  stopSession();
  const email = (user.email || '').toLowerCase();
  // throws offline (unless cached) → the login screen's "check your connection"
  const entryRef = doc(db, 'allowlist', email);
  let entrySnap = await getDoc(entryRef);
  // the offline cache can remember "missing": only sign up on the server's word
  if (!entrySnap.exists()) entrySnap = await getDocFromServer(entryRef);
  const entry = entrySnap.exists() ? entrySnap.data() : await signUp(user, email);
  if (entry.blocked) throw new AccountBlockedError(email);
  current = {
    accountId: entry.accountId,
    name: entry.name || '',
    admin: !!entry.admin,
    selfServe: !!entry.selfServe,
    email,
    uid: user.uid,
  };
  mirror = empty();

  const firsts = [];
  const watch = (ref, apply, label) => {
    let resolve;
    firsts.push(new Promise((r) => (resolve = r)));
    const isDoc = ref.type === 'document';
    unsubs.push(
      onSnapshot(
        ref,
        (snap) => {
          if (isDoc) apply(snap);
          else snap.docChanges().forEach((ch) => apply(ch));
          resolve();
          notify(label);
        },
        (err) => {
          console.warn(`[COACH] listener ${label} failed`, err);
          resolve();
        }
      )
    );
  };
  const col = (name) => collection(db, acctPath(name));

  watch(doc(db, acctPath()), (s) => { mirror.account = s.exists() ? s.data() : null; }, 'account');
  watch(doc(db, 'entitlements', current.accountId), (s) => { mirror.pro = s.exists() ? s.data() : null; }, 'pro');
  // the shared key is for invited accounts only
  if (!current.selfServe) watch(doc(db, 'config/shared'), (s) => { mirror.shared = s.exists() ? s.data() : {}; }, 'shared');
  watch(col('sessions'), (ch) => {
    const v = decodeValue(ch.doc.data());
    if (ch.type === 'removed') mirror.sessions.delete(v.id || ch.doc.id);
    else mirror.sessions.set(v.id || ch.doc.id, v);
  }, 'sessions');
  watch(col('health'), (ch) => {
    const v = decodeValue(ch.doc.data());
    if (ch.type === 'removed') mirror.health.delete(v.date);
    else mirror.health.set(v.date, v);
  }, 'health');
  watch(col('deletedIds'), (ch) => {
    const v = ch.doc.data();
    if (ch.type === 'removed') mirror.deletedIds.delete(v.id);
    else mirror.deletedIds.set(v.id, v.at || 0);
  }, 'deletedIds');
  watch(col('state'), (ch) => {
    const key = ch.doc.id;
    if (ch.type === 'removed') return void mirror.state.delete(key);
    const data = ch.doc.data();
    // cloudSetState already put our own writes in the mirror; the echo of one
    // can arrive after a newer one and undo it (typing "62.5" → "62")
    if (ch.doc.metadata.hasPendingWrites && data.updatedAt < wroteAt.get(key)) return;
    // aiSettings is stored as the object itself; every other key wraps it
    mirror.state.set(key, key === 'aiSettings' ? decodeValue(data) : decodeValue(data.value));
  }, 'state');

  await Promise.all(firsts);
  return current;
}

export function stopSession() {
  unsubs.forEach((u) => u());
  unsubs = [];
  current = null;
  mirror = empty();
  wroteAt.clear();
}

// ── Reads (synchronous, from the mirror) ─────────────────────────

export const cloudSessions = () => [...mirror.sessions.values()];
export const cloudHealth = () => [...mirror.health.values()];
export const cloudDeletedIds = () => [...mirror.deletedIds].map(([id, at]) => ({ id, at }));
export const cloudState = (key, fallback = null) => (mirror.state.has(key) ? mirror.state.get(key) : fallback);
export const cloudStateKeys = () => [...mirror.state.keys()];
export const cloudAccountDoc = () => mirror.account || {};
export const cloudShared = () => mirror.shared || {};
/** { pro, expiresAt, trial, willRenew, managementUrl, store } or null. */
export const cloudPro = () => mirror.pro;
export const cloudProActive = () => !!mirror.pro?.pro && (!mirror.pro.expiresAt || mirror.pro.expiresAt > Date.now());

/** A fresh Firebase ID token for the server. */
export const cloudIdToken = () => auth.currentUser?.getIdToken();

/** Ask the server to re-read the subscription now (right after a purchase). */
export async function cloudRefreshPro() {
  const r = await fetch(`${FUNCTIONS_BASE}/refreshPro`, { method: 'POST', headers: { Authorization: `Bearer ${await cloudIdToken()}` } });
  const status = await r.json();
  if (r.ok) {
    mirror.pro = status;
    notify('pro');
  }
  return status;
}

// ── Writes (mirror now, Firestore in the background) ─────────────

export function cloudPutSession(session) {
  if (!current) return Promise.resolve();
  mirror.sessions.set(session.id, session);
  notify('sessions');
  return bg(setDoc(doc(db, acctPath('sessions', docId(session.id))), encodeValue(session)), 'session');
}

/** Delete for real + permanent marker, atomically. */
export function cloudDeleteSession(id, at = Date.now()) {
  if (!current) return Promise.resolve();
  mirror.sessions.delete(id);
  mirror.deletedIds.set(id, at);
  notify('sessions');
  const b = writeBatch(db);
  b.set(doc(db, acctPath('deletedIds', docId(id))), { id, at });
  b.delete(doc(db, acctPath('sessions', docId(id))));
  return bg(b.commit(), 'delete session');
}

export function cloudPutHealth(row) {
  if (!current || !row?.date) return Promise.resolve();
  mirror.health.set(row.date, row);
  notify('health');
  return bg(setDoc(doc(db, acctPath('health', docId(row.date))), encodeValue(row)), 'health');
}

export function cloudSetState(key, value) {
  if (!current) return Promise.resolve();
  const ref = doc(db, acctPath('state', docId(key)));
  if (value === null || value === undefined) {
    mirror.state.delete(key);
    notify('state');
    return bg(deleteDoc(ref), `state ${key}`);
  }
  mirror.state.set(key, value);
  notify('state');
  const data = key === 'aiSettings' ? encodeValue(value) : { value: encodeValue(value), updatedAt: Date.now() };
  if (key !== 'aiSettings') wroteAt.set(key, data.updatedAt);
  return bg(setDoc(ref, data), `state ${key}`);
}

export function cloudLogEvent(event) {
  if (!current) return Promise.resolve();
  return bg(setDoc(doc(db, acctPath('events', eventDocId(event))), encodeValue(event)), 'event');
}

/** Patch accounts/{id}.github ({ repo, token, lastBackup… }). */
export function cloudUpdateGithub(patch) {
  if (!current) return Promise.resolve();
  const github = { ...(mirror.account?.github || {}), ...patch };
  mirror.account = { ...(mirror.account || {}), github };
  notify('account');
  return bg(updateDoc(doc(db, acctPath()), { github }), 'github settings');
}

/** Owner only (rules enforce it): the shared Gemini key. */
export function cloudSetSharedKey(geminiKey) {
  mirror.shared = { ...mirror.shared, geminiKey };
  notify('shared');
  return bg(setDoc(doc(db, 'config/shared'), { geminiKey }, { merge: true }), 'shared key');
}

/** Self-serve accounts: their own Gemini key, on accounts/{id}. */
export function cloudSetOwnKey(geminiKey) {
  if (!current) return Promise.resolve();
  mirror.account = { ...(mirror.account || {}), geminiKey };
  notify('account');
  return bg(updateDoc(doc(db, acctPath()), { geminiKey }), 'own key');
}

export function cloudSendFeedback(text) {
  const ref = doc(collection(db, acctPath('feedback')));
  // awaited: the user is told it was sent
  return setDoc(ref, { text, name: current?.name || '', email: current?.email || '', at: Date.now() });
}

// ── Whole-collection operations (export / import / clear) ───────

/** All events, fetched on demand (they're write-only otherwise). */
export async function cloudAllEvents() {
  if (!current) return [];
  const qs = await getDocs(collection(db, acctPath('events')));
  return qs.docs.map((d) => decodeValue(d.data()));
}

export async function cloudCountEvents() {
  if (!current) return 0;
  try {
    return (await getCountFromServer(collection(db, acctPath('events')))).data().count;
  } catch {
    return 0;
  }
}

/** Batched writes, ≤450 ops per batch (Firestore caps at 500). */
async function inBatches(ops, size = 450) {
  for (let i = 0; i < ops.length; i += size) {
    const b = writeBatch(db);
    for (const op of ops.slice(i, i + size)) op(b);
    await b.commit();
  }
}

/**
 * Make the account's sessions/health/deletedIds/events exactly match
 * `backup` (already normalized). Used by "Import backup". Awaited.
 */
export async function cloudReplaceData(backup) {
  if (!current) return;
  const ops = [];
  const keep = (map, key) => new Set(backup[key].map(map));
  const sessionIds = keep((s) => s.id, 'sessions');
  for (const id of mirror.sessions.keys()) {
    if (!sessionIds.has(id)) ops.push((b) => b.delete(doc(db, acctPath('sessions', docId(id)))));
  }
  const dates = keep((h) => h.date, 'health');
  for (const d of mirror.health.keys()) {
    if (!dates.has(d)) ops.push((b) => b.delete(doc(db, acctPath('health', docId(d)))));
  }
  // deletion markers are permanent — import only ever adds to them
  for (const d of backup.deletedIds) ops.push((b) => b.set(doc(db, acctPath('deletedIds', docId(d.id))), d));
  // the rules refuse older copies and deleted ids (newer wins, deletion
  // wins), and one refused write fails its whole batch — skip them here
  const deleted = new Set([...mirror.deletedIds.keys(), ...backup.deletedIds.map((d) => d.id)]);
  let skipped = 0;
  const sessionOps = [];
  for (const s of backup.sessions) {
    const cur = mirror.sessions.get(s.id);
    if (deleted.has(s.id) || (cur && (cur.updatedAt || 0) > (s.updatedAt || 0))) {
      skipped++;
      continue;
    }
    sessionOps.push((b) => b.set(doc(db, acctPath('sessions', docId(s.id))), encodeValue(s)));
  }
  for (const h of backup.health) ops.push((b) => b.set(doc(db, acctPath('health', docId(h.date))), encodeValue(h)));
  for (const e of backup.events) ops.push((b) => b.set(doc(db, acctPath('events', eventDocId(e))), encodeValue(e)));
  await inBatches(ops);
  // small batches: the rules look up each session's deletion marker, and
  // refuse a batch that needs more than 20 lookups
  await inBatches(sessionOps, 15);
  return { skipped };
}

/** "Clear all history": every session removed AND marked deleted, so
 *  no device that was offline can bring them back. */
export async function cloudClearSessions() {
  if (!current) return;
  const now = Date.now();
  const ids = [...mirror.sessions.keys()];
  for (const id of ids) {
    mirror.sessions.delete(id);
    mirror.deletedIds.set(id, now);
  }
  notify('sessions');
  await inBatches(
    ids.flatMap((id) => [
      (b) => b.set(doc(db, acctPath('deletedIds', docId(id))), { id, at: now }),
      (b) => b.delete(doc(db, acctPath('sessions', docId(id)))),
    ])
  );
}

// ── Auth ─────────────────────────────────────────────────────────

/** Resolves with the signed-in Firebase user, or null — once. */
export function currentUser() {
  return new Promise((resolve) => {
    const off = onAuthStateChanged(auth, (u) => {
      off();
      resolve(u);
    });
  });
}

/** Sign in with Apple — off until the Apple Developer Program is set up
 *  (an Apple Services ID + key in the Firebase console, Apple provider on);
 *  docs/app-store.md has the steps. Same accounts as the iOS app. */
export const APPLE_SIGN_IN = false;

const appleProvider = () => {
  const p = new OAuthProvider('apple.com');
  p.addScope('email');
  p.addScope('name');
  return p;
};

export async function signInWithApple() {
  const res = await signInWithPopup(auth, appleProvider());
  // Apple sends the name only on the very first sign-in — keep it
  const name = res._tokenResponse?.fullName || res._tokenResponse?.displayName;
  if (!res.user.displayName && name) await updateProfile(res.user, { displayName: name }).catch(() => {});
  return res.user;
}

export async function signInWithGoogle() {
  const provider = new GoogleAuthProvider();
  provider.setCustomParameters({ prompt: 'select_account' });
  try {
    return (await signInWithPopup(auth, provider)).user;
  } catch (e) {
    // home-screen apps / strict browsers can block the popup — fall back
    if (['auth/popup-blocked', 'auth/operation-not-supported-in-this-environment'].includes(e.code)) {
      await signInWithRedirect(auth, provider);
      return null; // page navigates away
    }
    throw e;
  }
}

/** Finishes a redirect sign-in on the page load after it (no-op otherwise). */
export const finishRedirectSignIn = () => getRedirectResult(auth).catch(() => null);

/** True once every write made on this device reached the server,
 *  waiting at most `ms` (false when offline). */
export async function cloudFlushWrites(ms = 8000) {
  if (!current) return true;
  return Promise.race([
    waitForPendingWrites(db).then(() => true, () => false),
    new Promise((r) => setTimeout(() => r(false), ms)),
  ]);
}

/**
 * Settings → Delete account. Proves it's really you first (Firebase only
 * deletes a sign-in made moments ago — so call this straight from the
 * button tap, or the browser blocks the popup), then deletes every
 * document of the account, the account itself, your allowlist entry and
 * finally the sign-in. Your GitHub backup repo is yours and is left alone.
 */
export async function cloudDeleteAccount() {
  const user = auth.currentUser;
  if (!user || !current) throw new Error('Not signed in.');
  const viaApple = user.providerData.some((p) => p.providerId === 'apple.com');
  const google = new GoogleAuthProvider();
  google.setCustomParameters({ login_hint: user.email || '' });
  await reauthenticateWithPopup(user, viaApple ? appleProvider() : google);

  const { accountId, email } = current;
  const ops = [];
  for (const name of ['sessions', 'health', 'deletedIds', 'events', 'state', 'feedback']) {
    const qs = await getDocs(collection(db, 'accounts', accountId, name));
    qs.docs.forEach((d) => ops.push((b) => b.delete(d.ref)));
  }
  await inBatches(ops);
  await deleteDoc(doc(db, 'accounts', accountId));
  await deleteDoc(doc(db, 'allowlist', email)); // last: the rules check it until here
  stopSession();
  await deleteUser(user);
  try {
    await terminate(db);
    await clearIndexedDbPersistence(db);
  } catch { /* already cleared */ }
}

/** Sign out and drop this device's offline copy of the account. */
export async function cloudSignOut() {
  stopSession();
  await fbSignOut(auth).catch(() => {});
  try {
    await terminate(db);
    await clearIndexedDbPersistence(db);
  } catch { /* already cleared / not persistent */ }
}
