// Tests the COACH server (functions/index.js): who may use the AI coach, on
// which model, and how often a day. It runs in the Firebase emulators with a
// stand-in for Gemini, so nothing touches the real project or costs anything.
//
//   npm run test:server    (needs Java; the first time: npm ci --prefix functions)
//
// Exit code 1 if any check fails.
import { spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { existsSync, readFileSync } from 'node:fs';

const PROJECT = 'demo-coach'; // a "demo-" project never reaches a real one
const KEY = 'the-owners-key';
const LITE = 'gemini-3.5-flash-lite';

// ── a stand-in for Gemini ──
const sent = []; // { model, key, body } of every request that got through
let gemini = { status: 200 }; // what it answers; { down: true } = no answer at all
const standIn = createServer((req, res) => {
  let text = '';
  req.on('data', (d) => { text += d; });
  req.on('end', () => {
    sent.push({ model: /models\/(.+):generateContent/.exec(req.url)?.[1], key: req.headers['x-goog-api-key'], body: JSON.parse(text) });
    if (gemini.down) return req.socket.destroy();
    res.writeHead(gemini.status, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify(gemini.status === 200
      ? { candidates: [{ content: { parts: [{ text: 'Stand-in answer' }] }, finishReason: 'STOP' }] }
      : { error: { code: gemini.status, message: 'stand-in refusal' } }));
  });
});
await new Promise((r) => standIn.listen(0, '127.0.0.1', r));

if (!existsSync('functions/node_modules')) throw new Error('first run: npm ci --prefix functions');
console.log('starting the Firebase emulators…');
const emulators = spawn('npx', ['-y', 'firebase-tools@14', 'emulators:start', '--only', 'auth,firestore,functions', '--project', PROJECT], {
  detached: true,
  stdio: ['ignore', 'pipe', 'pipe'],
  env: { ...process.env, GEMINI_BASE_URL: `http://127.0.0.1:${standIn.address().port}`, GEMINI_API_KEY: KEY },
});
const stop = () => { try { process.kill(-emulators.pid); } catch {} };
process.on('exit', stop);
process.on('SIGINT', () => process.exit(130));
let log = '';
await new Promise((resolve, reject) => {
  const timer = setTimeout(() => reject(new Error(`the emulators didn't start:\n${log}`)), 90_000);
  const read = (d) => { log += d; if (/All emulators ready/.test(log)) { clearTimeout(timer); resolve(); } };
  emulators.stdout.on('data', read);
  emulators.stderr.on('data', read);
  emulators.on('exit', () => reject(new Error(`the emulators stopped:\n${log}`)));
});

// ── accounts ──
const firestore = `http://127.0.0.1:8085/v1/projects/${PROJECT}/databases/(default)/documents`;
const owner = { Authorization: 'Bearer owner', 'Content-Type': 'application/json' };
const value = (v) => (typeof v === 'boolean' ? { booleanValue: v } : typeof v === 'number' ? { integerValue: v } : typeof v === 'string' ? { stringValue: v } : { mapValue: { fields: fields(v) } });
const fields = (o) => Object.fromEntries(Object.entries(o).map(([k, v]) => [k, value(v)]));
const put = async (path, data) => {
  const r = await fetch(`${firestore}/${path}`, { method: 'PATCH', headers: owner, body: JSON.stringify({ fields: fields(data) }) });
  if (!r.ok) throw new Error(`firestore ${r.status}: ${await r.text()}`);
};

const text = (t) => ({ text: t });
const photo = (mime_type = 'image/jpeg') => ({ inline_data: { mime_type, data: 'A'.repeat(400_000) } });
const wanted = (parts, config) => ({
  system_instruction: { parts: [text('You are a coach.')] },
  contents: [{ role: 'user', parts }],
  generationConfig: { maxOutputTokens: 1500, temperature: 0.6, ...config },
});

let n = 0;
/** A fresh account with Pro and consent → ask(kind, { day, model, body }) → { status, message }. */
async function account({ pro = { pro: true }, consent = true } = {}) {
  const id = `acct${++n}`;
  const email = `${id}@example.com`;
  const signIn = await fetch('http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=x', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      requestUri: 'http://localhost',
      returnSecureToken: true,
      postBody: `providerId=google.com&id_token=${encodeURIComponent(JSON.stringify({ sub: id, email, email_verified: true }))}`,
    }),
  });
  const { idToken } = await signIn.json();
  await put(`allowlist/${email}`, { accountId: id, name: 'Test' });
  if (pro) await put(`entitlements/${id}`, pro);
  await put(`accounts/${id}/state/aiConsent`, { value: { allowed: consent } });
  const ask = async (kind, { day = today(), model = LITE, body = wanted([text('Hello')]), token = idToken } = {}) => {
    const r = await fetch(`http://127.0.0.1:5001/${PROJECT}/europe-west2/coach`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ kind, day, model, body }),
    });
    const a = await r.json();
    return { status: r.status, message: a.error?.message || a.candidates[0].content.parts[0].text };
  };
  ask.times = async (count, kind, opt) => { let last; for (let i = 0; i < count; i++) last = await ask(kind, opt); return last; };
  return ask;
}
const dateAt = (hours) => new Date(Date.now() + hours * 3600e3).toISOString().slice(0, 10);
const today = () => dateAt(0);

// ── checks ──
const results = [];
const same = (got, want, what = '') => {
  if (JSON.stringify(got) !== JSON.stringify(want)) throw new Error(`${what} got ${JSON.stringify(got)}, wanted ${JSON.stringify(want)}`);
};
const answered = (r, what) => same(r, { status: 200, message: 'Stand-in answer' }, what);
const refused = (r, message, status = 403) => {
  if (r.status !== status || !message.test(r.message)) throw new Error(`got ${r.status} "${r.message}", wanted ${status} ${message}`);
};
async function check(name, fn) {
  gemini = { status: 200 };
  sent.length = 0;
  try { await fn(); results.push(`PASS  ${name}`); } catch (e) { results.push(`FAIL  ${name}: ${e.message}`); }
}

await check('only for accounts with Pro that allowed the AI coach', async () => {
  refused(await (await account())('chat', { token: 'made-up' }), /sign-in expired/, 401);
  refused(await (await account({ pro: null }))('chat'), /isn’t active/, 402);
  refused(await (await account({ pro: { pro: true, expiresAt: Date.now() - 1000 } }))('chat'), /isn’t active/, 402);
  refused(await (await account({ consent: false }))('chat'), /coach is off/);
  same(sent.length, 0, 'requests to Gemini');
  answered(await (await account())('chat'));
});
await check('goes out on the cheap model, with the owner’s key and nothing the apps don’t use', async () => {
  const ask = await account();
  const body = { ...wanted([text('A program'), photo()], { maxOutputTokens: 99_999, candidateCount: 8 }), tools: [{ google_search: {} }], cachedContent: 'x' };
  answered(await ask('build', { body }));
  const [{ model, key, body: out }] = sent;
  same([model, key], [LITE, KEY]);
  same(Object.keys(out), ['system_instruction', 'contents', 'generationConfig']);
  same(out.contents, body.contents, 'the text and the photo');
  same(out.generationConfig, { temperature: 0.6, maxOutputTokens: 6000 });
});
await check('falls back to the models the apps name, and to the cheap one for any other', async () => {
  const ask = await account();
  for (const model of ['gemini-3.1-flash-lite', 'gemini-3.6-flash', 'gemini-3.5-flash', 'some-expensive-model']) answered(await ask('chat', { model }));
  same(sent.map((s) => s.model), ['gemini-3.1-flash-lite', 'gemini-3.6-flash', LITE, LITE]);
});
await check('a day: 3 sessions, 3 programs, 5 × harder, 20 in all; the app’s own notes apart', async () => {
  const ask = await account();
  answered(await ask.times(3, 'plan'));
  refused(await ask('plan'), /built 3 sessions for you today.*Saved workouts still start/);
  answered(await ask.times(3, 'build'));
  refused(await ask('build'), /built workouts for you 3 times today/);
  answered(await ask.times(5, 'harder'));
  refused(await ask('harder'), /harder workout 5 times today/);
  answered(await ask.times(4, 'note'));
  answered(await ask.times(9, 'chat'));
  refused(await ask('chat'), /used today’s 20 coach requests.*after midnight/);
  refused(await ask('plan'), /used today’s 20 coach requests/); // the day's total comes first
  answered(await ask('note'), 'a note after the 20 are used:');
  refused(await ask('note'), /No more notes/);
  same(sent.length, 25, 'requests to Gemini');
});
await check('only answers count: Gemini busy, broken or unreachable', async () => {
  const ask = await account();
  for (const status of [429, 503, 500, 404]) {
    gemini = { status };
    same((await ask.times(2, 'plan')).status, status, 'passed on to the app:');
  }
  gemini = { down: true };
  refused(await ask('plan'), /timed out/, 504);
  gemini = { status: 200 };
  answered(await ask.times(3, 'plan'));
  refused(await ask('plan'), /built 3 sessions/);
  answered(await ask.times(17, 'chat'));
  refused(await ask('chat'), /used today’s 20/);
});
await check('20 a day even when they all arrive at once', async () => {
  const ask = await account();
  const all = await Promise.all(Array.from({ length: 30 }, () => ask('chat')));
  same([200, 403].map((s) => all.filter((r) => r.status === s).length), [20, 10]);
  same(sent.length, 20, 'requests to Gemini');
});
await check('a day is the customer’s own, and a made-up date isn’t a new one', async () => {
  const ask = await account();
  const dates = [...new Set([dateAt(-12), today(), dateAt(14)])]; // every date it is somewhere on Earth right now
  for (const day of dates) {
    answered(await ask.times(3, 'plan', { day }), day);
    refused(await ask('plan', { day }), /built 3 sessions/);
  }
  for (const day of ['2020-02-02', `${today()}x`, dateAt(72), 'x/y', undefined, null, 5, {}]) refused(await ask('plan', { day }), /built 3 sessions/);
});
await check('nothing that would cost more than a normal request', async () => {
  const ask = await account();
  refused(await ask('build', { body: wanted([text('x'.repeat(61_000))]) }), /more than the coach can read/);
  refused(await ask('build', { body: wanted([text('Two pages'), photo(), photo()]) }), /more than the coach can read/);
  refused(await ask('chat', { body: wanted([text('Hi')], { responseSchema: { description: 'x'.repeat(61_000) } }) }), /more than the coach can read/);
  for (const body of [wanted([photo('application/pdf')]), wanted([{ file_data: { file_uri: 'https://example.com/film' } }]), { contents: [] }, null, 'x']) refused(await ask('chat', { body }), /Unsupported/, 400);
  for (const kind of [undefined, 'else', 'constructor', '__proto__']) refused(await ask(kind), /Unsupported/, 400);
  same(sent.length, 0, 'requests to Gemini');
  answered(await ask.times(20, 'chat'), 'none of those counted:');
});
await check('the offer and the terms promise what the server gives', async () => {
  const server = Number(/DAILY_LIMIT = (\d+)/.exec(readFileSync('functions/index.js', 'utf8'))[1]);
  const offer = Number(/dailyLimit: (\d+)/.exec(readFileSync('src/db/cloud.js', 'utf8'))[1]);
  const terms = Number(/up to (\d+) coach requests a day/.exec(readFileSync('public/terms.html', 'utf8'))[1]);
  same({ offer, terms }, { offer: server, terms: server });
});

const failed = results.filter((r) => r.startsWith('FAIL')).length;
console.log(results.join('\n'));
console.log(`\n${results.length - failed}/${results.length} checks passed`);
if (failed) console.log(log.split('\n').filter((l) => l.startsWith('> ')).slice(-20).join('\n')); // what the server itself printed
process.exit(failed ? 1 : 0);
