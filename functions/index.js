// ── COACH server (Firebase Functions, europe-west2) ─────────────────
// coach       — COACH Pro's AI: the apps send the Gemini request here
//               instead of straight to Google; this checks the
//               sign-in, Pro status, AI consent and the day's limits, then
//               forwards it with the owner's key (a secret — never in an app).
// revenuecat  — RevenueCat webhook: any purchase/renewal/expiry event
//               re-reads the subscriber from RevenueCat and writes
//               entitlements/{accountId} (the only writer of it).
// refreshPro  — the same re-read, asked for by the app right after a
//               purchase so Pro switches on without waiting for the webhook.
// Setup, deploy, and how to change the limits or the model:
// docs/subscriptions.md. Tests: npm run test:server.

const { onRequest } = require('firebase-functions/v2/https');
const { defineSecret } = require('firebase-functions/params');
const admin = require('firebase-admin');
const { FieldValue } = require('firebase-admin/firestore');

admin.initializeApp();
const db = admin.firestore();

const GEMINI_API_KEY = defineSecret('GEMINI_API_KEY');
const REVENUECAT_SECRET_KEY = defineSecret('REVENUECAT_SECRET_KEY');
const REVENUECAT_WEBHOOK_AUTH = defineSecret('REVENUECAT_WEBHOOK_AUTH');

const GEMINI_BASE = process.env.GEMINI_BASE_URL || 'https://generativelanguage.googleapis.com';
const REVENUECAT_BASE = process.env.REVENUECAT_BASE_URL || 'https://api.revenuecat.com';
const REGION = 'europe-west2';
const ORIGINS = [/^https:\/\/expdeath\.github\.io$/, /^http:\/\/localhost(:\d+)?$/];

/** The models the apps use, cheapest first — nothing else goes out on the
 *  owner's key. An app that asks for one that is no longer here gets the first. */
const MODELS = ['gemini-3.5-flash-lite', 'gemini-3.1-flash-lite', 'gemini-3.6-flash'];

/** Everything an account can ask the coach for in a day. */
const DAILY_LIMIT = 20;
const dayIsUsed = () => `You’ve used today’s ${DAILY_LIMIT} coach requests. You get ${DAILY_LIMIT} new ones after midnight.`;
/** …how much of that each kind may be (chat: all of it), and the longest answer
 *  it can get, the same as the apps ask for. One session and one program a day,
 *  each with two redos: a wrong tap or a lost connection mustn't cost someone
 *  their day. */
const KINDS = {
  plan: { perDay: 3, maxTokens: 4000, reached: (n) => `Your coach has built ${n} sessions for you today. You can get the next one after midnight. Saved workouts still start as written.` },
  build: { perDay: 3, maxTokens: 6000, reached: (n) => `Your coach has built workouts for you ${n} times today. You can do that again after midnight.` },
  harder: { perDay: 5, maxTokens: 2000, reached: (n) => `You’ve asked for a harder workout ${n} times today. You can do that again after midnight.` },
  chat: { perDay: DAILY_LIMIT, maxTokens: 1500, reached: dayIsUsed },
  // debrief, weekly review, monthly report: the app asks for these by itself,
  // so they don't use up the customer's requests
  note: { perDay: 5, maxTokens: 1300, unasked: true, reached: () => 'No more notes today.' },
};
/** The longest request, in characters. A session plan, the longest the apps
 *  send, is about 17,000 after a year of training. */
const MAX_LENGTH = 60000;
const ENTITLEMENT = 'pro';

const fail = (res, status, message) => res.status(status).json({ error: { code: status, message } });

/** Bearer Firebase ID token → { acct, email } of an allowed account, or throws [status, message]. */
async function accountOf(req) {
  const m = /^Bearer (.+)$/.exec(req.get('Authorization') || '');
  if (!m) throw [401, 'Sign in first.'];
  let tok;
  try {
    tok = await admin.auth().verifyIdToken(m[1]);
  } catch {
    throw [401, 'Your sign-in expired — open the app again.'];
  }
  if (!tok.email || tok.email_verified !== true) throw [401, 'Sign in with a verified email.'];
  const email = tok.email.toLowerCase();
  const entry = await db.doc(`allowlist/${email}`).get();
  if (!entry.exists || entry.get('blocked') === true) throw [403, 'This account is turned off.'];
  return { acct: entry.get('accountId'), email };
}

const proActive = (e) => !!e && e.pro === true && (!e.expiresAt || e.expiresAt > Date.now());

/** Re-read the subscriber from RevenueCat (the source of truth) and store it. */
async function syncEntitlement(acct, why) {
  const r = await fetch(`${REVENUECAT_BASE}/v1/subscribers/${encodeURIComponent(acct)}`, {
    headers: { Authorization: `Bearer ${REVENUECAT_SECRET_KEY.value()}` },
  });
  if (!r.ok) throw new Error(`RevenueCat ${r.status}`);
  const sub = (await r.json()).subscriber || {};
  const ent = sub.entitlements?.[ENTITLEMENT];
  const expiresAt = ent?.expires_date ? Date.parse(ent.expires_date) : null;
  const product = ent?.product_identifier ? sub.subscriptions?.[ent.product_identifier] : null;
  const status = {
    pro: !!ent && (expiresAt === null || expiresAt > Date.now()),
    expiresAt,
    productId: ent?.product_identifier || null,
    store: product?.store || null,
    trial: product?.period_type === 'trial',
    willRenew: product ? !product.unsubscribe_detected_at : false,
    managementUrl: sub.management_url || null,
    updatedAt: Date.now(),
    lastEvent: why,
  };
  await db.doc(`entitlements/${acct}`).set(status);
  return status;
}

/** The customer's own date, so their day ends at their midnight. Only a date
 *  that it is somewhere on Earth right now: another one would be a fresh
 *  allowance for anyone who changes their clock. */
function dayOf(day) {
  const [west, here, east] = [-12, 0, 14].map((h) => new Date(Date.now() + h * 3600e3).toISOString().slice(0, 10));
  return day === west || day === east ? day : here;
}

/** The request as the apps write it: text, at most one photo, and the form of
 *  the answer. Whatever else Gemini offers (search, files, video, several
 *  answers) costs extra and stays out. Throws if it isn't one of ours. */
function requestOf(body, maxTokens) {
  const photos = [];
  const part = (p) => {
    if (typeof p.text === 'string') return { text: p.text };
    const { mime_type, data } = p.inline_data;
    if (!mime_type.startsWith('image/')) throw new Error(mime_type);
    photos.push(data);
    return { inline_data: { mime_type, data } };
  };
  const { temperature, responseMimeType, responseSchema, thinkingConfig, maxOutputTokens } = body.generationConfig;
  const text = JSON.stringify({
    system_instruction: { parts: body.system_instruction.parts.map(part) },
    contents: body.contents.map((c) => ({ role: c.role, parts: c.parts.map(part) })),
    generationConfig: { temperature, responseMimeType, responseSchema, thinkingConfig, maxOutputTokens: Math.min(maxOutputTokens || maxTokens, maxTokens) },
  });
  return { text, tooLong: photos.length > 1 || text.length - photos.join('').length > MAX_LENGTH };
}

exports.coach = onRequest(
  { region: REGION, cors: ORIGINS, secrets: [GEMINI_API_KEY], timeoutSeconds: 90, maxInstances: 20, memory: '256MiB' },
  async (req, res) => {
    if (req.method !== 'POST') return fail(res, 405, 'POST only.');
    let who;
    try {
      who = await accountOf(req);
    } catch ([status, message]) {
      return fail(res, status, message);
    }
    const { acct } = who;
    const [ent, consent] = await Promise.all([
      db.doc(`entitlements/${acct}`).get(),
      db.doc(`accounts/${acct}/state/aiConsent`).get(),
    ]);
    if (!proActive(ent.data())) return fail(res, 402, 'COACH Pro isn’t active on this account.');
    // the same consent the apps ask for (guideline 5.1.2(i)) — checked here too
    if (consent.get('value')?.allowed !== true) return fail(res, 403, 'The AI coach is off — turn it on in Settings → AI Coach.');

    const { kind, day, model, body } = req.body || {};
    if (!Object.hasOwn(KINDS, kind)) return fail(res, 400, 'Unsupported request.');
    const { perDay, maxTokens, unasked, reached } = KINDS[kind];
    let request;
    try {
      request = requestOf(body, maxTokens);
    } catch {
      return fail(res, 400, 'Unsupported request.');
    }
    // 403 for these, not 413 or 429: the apps show a 403's message as it is,
    // and take a 429 for "this model is busy, try another"
    if (request.tooLong) return fail(res, 403, 'That’s more than the coach can read at once. Try a shorter part of it.');

    // the day's limits, counted atomically before the request goes out…
    const date = dayOf(day);
    const usageRef = db.doc(`usage/${acct}_${date}`);
    const refusal = await db.runTransaction(async (tx) => {
      const used = (await tx.get(usageRef)).data() || {};
      if (!unasked && (used.count || 0) >= DAILY_LIMIT) return dayIsUsed();
      if ((used[kind] || 0) >= perDay) return reached(perDay);
      tx.set(usageRef, { ...used, acct, day: date, count: (used.count || 0) + (unasked ? 0 : 1), [kind]: (used[kind] || 0) + 1, at: Date.now() });
      return null;
    });
    if (refusal) return fail(res, 403, refusal);

    let r;
    let answer;
    try {
      r = await fetch(`${GEMINI_BASE}/v1beta/models/${MODELS.includes(model) ? model : MODELS[0]}:generateContent`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'X-goog-api-key': GEMINI_API_KEY.value() },
        body: request.text,
        signal: AbortSignal.timeout(80000),
      });
      answer = await r.text();
    } catch (e) {
      console.error('Gemini unreachable', e);
    }
    // …and given back when Gemini didn't answer: Google doesn't charge for that
    if (!r?.ok || !answer) {
      await usageRef.update({ count: FieldValue.increment(unasked ? 0 : -1), [kind]: FieldValue.increment(-1) })
        .catch((e) => console.error('usage not given back', e));
    }
    if (!answer) return fail(res, 504, 'The coach timed out — try again.');
    // pass Gemini's answer (and its status: 429/503 drive the apps' model fallback) straight back
    res.status(r.status).type('application/json').send(answer);
  }
);

exports.refreshPro = onRequest(
  { region: REGION, cors: ORIGINS, secrets: [REVENUECAT_SECRET_KEY], maxInstances: 10, memory: '256MiB' },
  async (req, res) => {
    if (req.method !== 'POST') return fail(res, 405, 'POST only.');
    try {
      const { acct } = await accountOf(req);
      res.json(await syncEntitlement(acct, 'refresh'));
    } catch (e) {
      if (Array.isArray(e)) return fail(res, e[0], e[1]);
      fail(res, 502, "Couldn't reach the subscription service — try again.");
    }
  }
);

exports.revenuecat = onRequest(
  { region: REGION, secrets: [REVENUECAT_SECRET_KEY, REVENUECAT_WEBHOOK_AUTH], maxInstances: 10, memory: '256MiB' },
  async (req, res) => {
    if (req.get('Authorization') !== `Bearer ${REVENUECAT_WEBHOOK_AUTH.value()}`) return fail(res, 401, 'Unauthorized.');
    const ev = req.body?.event;
    const acct = ev?.app_user_id;
    // the apps log in to RevenueCat with the COACH account id — anything else isn't ours
    if (!acct || acct.startsWith('$RCAnonymousID')) return res.json({ ok: true, ignored: true });
    try {
      await syncEntitlement(acct, ev.type || 'webhook');
      res.json({ ok: true });
    } catch (e) {
      fail(res, 500, e.message); // RevenueCat retries failed webhooks
    }
  }
);
