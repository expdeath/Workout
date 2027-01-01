// End-to-end test of the website: every main flow on a phone-sized screen,
// then the desktop layout, against local Firebase emulators (nothing touches
// the real project) with Gemini mocked.
//
//   npm run e2e            (needs Java for the Firestore emulator, and Chrome)
//
// It starts the Auth + Firestore emulators and the dev server itself, signs
// up a fresh account each run (the ?emu hook in src/db/cloud.js), and writes
// a screenshot per step to e2e-results/. Exit code 1 if any step fails.
import { spawn } from 'node:child_process';
import { mkdirSync, readFileSync, rmSync } from 'node:fs';
import { chromium } from 'playwright-core';

const S = 'e2e-results';
const PORT = 5199;
const URL = `http://localhost:${PORT}/?emu`;
rmSync(S, { recursive: true, force: true });
mkdirSync(S, { recursive: true });

const procs = [];
function start(cmd, args, ready) {
  return new Promise((resolve, reject) => {
    const p = spawn(cmd, args, { stdio: ['ignore', 'pipe', 'pipe'], detached: true });
    procs.push(p);
    const timer = setTimeout(() => reject(new Error(`${cmd} ${args.join(' ')} didn't start`)), 120_000);
    const check = (d) => { if (ready.test(String(d))) { clearTimeout(timer); resolve(); } };
    p.stdout.on('data', check);
    p.stderr.on('data', check);
    p.on('exit', (code) => reject(new Error(`${cmd} exited (${code})`)));
  });
}
const stopAll = () => procs.forEach((p) => { try { process.kill(-p.pid); } catch {} });
process.on('exit', stopAll);
process.on('SIGINT', () => { stopAll(); process.exit(130); });

console.log('starting the Firebase emulators and the dev server…');
await start('npx', ['-y', 'firebase-tools@14', 'emulators:start', '--only', 'auth,firestore', '--project', 'heath-9a322'], /All emulators ready/);
await start('npx', ['vite', '--port', String(PORT), '--strictPort', '--no-open'], /Local:/);

const results = [];
const consoleErrors = [];
let n = 0;
const browser = await chromium.launch({ channel: 'chrome' });
const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
const page = await ctx.newPage();
page.setDefaultTimeout(10000);
page.on('console', (m) => { if (m.type() === 'error') consoleErrors.push(m.text().slice(0, 200)); });
page.on('pageerror', (e) => consoleErrors.push('PAGEERROR ' + e.message.slice(0, 200)));

// Gemini, mocked: a plan for workout generation, a plain answer for everything
// else — straight to Google, or through the COACH server with COACH Pro
let geminiCalls = 0;
let serverCallCount = 0;
const serverCalls = []; // …what the app told the COACH server: { kind, day, model, body }
let refusal = ''; // what the COACH server answers instead, e.g. at the daily limit
let recoveryScore = 72; // undefined = the coach left it out
await page.route(/generativelanguage\.googleapis\.com|cloudfunctions\.net\/coach$/, async (route) => {
  const body = route.request().postData() || '';
  if (route.request().url().endsWith('/coach')) {
    serverCallCount++;
    serverCalls.push(JSON.parse(body));
    if (refusal) return route.fulfill({ status: 403, json: { error: { code: 403, message: refusal } } });
  } else geminiCalls++;
  const plan = { sessionType: 'Pull', title: 'Back & biceps', recoveryScore, reasoning: 'Mock plan from the test.',
    warmup: ['5 min row'], cooldown: ['hang 30s'], estTimeMin: 45, concerns: '',
    exercises: [{ name: 'Lat Pulldown', sets: 3, reps: '8-10', rpe: '8', rest: '90s', suggestedWeight: '50kg', notes: '' },
                { name: 'Seated Row', sets: 3, reps: '10', rpe: '8', rest: '90s', suggestedWeight: '45kg', notes: '' }] };
  const isPlan = /sessionType/.test(body) && /exercises/.test(body);
  const text = isPlan ? JSON.stringify(plan) : 'Mock coach: warm up with 2 light sets.';
  await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text }] }, finishReason: 'STOP' }] }) });
});

const shot = async (name) => { n++; await page.screenshot({ path: `${S}/e2e-${String(n).padStart(2, '0')}-${name}.png` }); };
async function step(name, fn) {
  try { await fn(); results.push(['PASS', name]); await shot(name); }
  catch (e) { results.push(['FAIL', name, e.message.replace(/\s+/g, ' ').slice(0, 420)]); await shot('FAIL-' + name).catch(() => {}); }
}
const btn = (re) => page.getByRole('button', { name: re }).filter({ visible: true }).first();
const aria = (l) => page.locator(`button:visible[aria-label^="${l}"]`).first();
const tab = (label) => page.locator('.tab-bar__item', { hasText: label });
const mark = (re) => page.getByRole('img', { name: re }).filter({ visible: true }).first(); // a row's tick or amber mark
const see = async (re, t = 8000) => page.getByText(re).first().waitFor({ state: 'visible', timeout: t });
/** Set fields the app itself doesn't write, straight in the emulator. */
const emuSet = async (path, fields) => {
  const mask = Object.keys(fields).map((f) => `updateMask.fieldPaths=${f}`).join('&');
  const r = await fetch(`http://127.0.0.1:8085/v1/projects/heath-9a322/databases/(default)/documents/${path}?${mask}`, {
    method: 'PATCH', headers: { Authorization: 'Bearer owner', 'Content-Type': 'application/json' }, body: JSON.stringify({ fields }) });
  if (!r.ok) throw new Error(`emulator ${r.status} ${await r.text()}`);
};
/** "Your own Gemini key" is hidden: nothing on the page may offer or mention it, not even folded away. */
const noKeyOffered = async () => {
  const m = (await page.evaluate(() => document.body.innerHTML)).match(/.{0,60}(api key|own (gemini )?key|gemini key|no key|AIzaSy).{0,60}/i);
  if (m) throw new Error('a key is mentioned: ' + m[0]);
};
/** Ask the coach something in the chat sheet, which stays open. */
const ask = async (question) => {
  await aria('Ask the coach').click(); await page.waitForTimeout(600);
  const inp = page.locator('.chat-sheet input, .chat-sheet textarea').first();
  await inp.fill(question); await inp.press('Enter');
};
const closeSheet = async () => { await page.locator('.chat-sheet-backdrop').first().click({ position: { x: 20, y: 20 } }); await page.waitForTimeout(400); };

let uid;
await step('sign-up + consent screen', async () => {
  await page.goto(URL); await page.waitForTimeout(2000);
  uid = await page.evaluate(() => window.__emuSignIn(`tester-${Date.now()}@example.com`).then((c) => c.user.uid));
  await page.waitForTimeout(1200); await page.reload(); await see(/your ai coach/i, 15000); await noKeyOffered();
});
await step('allow AI → lands on Today (not Settings)', async () => {
  await btn(/allow the ai coach/i).click(); await btn(/start workout/i).waitFor(); await tab('Today').waitFor();
  if (await page.locator('.settings-row').count()) throw new Error('Settings opened');
});
await step('glass chrome present', async () => {
  const r = await page.evaluate(() => {
    const tb = getComputedStyle(document.querySelector('.tab-bar'));
    const hd = getComputedStyle(document.querySelector('.tab-header'));
    return { tabRadius: tb.borderRadius, tabBlur: tb.backdropFilter || tb.webkitBackdropFilter, headerPos: hd.position };
  });
  if (!r.tabRadius.startsWith('999') || !/blur/.test(r.tabBlur) || r.headerPos !== 'sticky') throw new Error(JSON.stringify(r));
});
await step('Start workout without AI → Pro sheet', async () => {
  await btn(/start workout/i).click(); await see(/coach pro/i); await noKeyOffered(); await closeSheet();
});
await step('chat without AI → Pro sheet', async () => {
  await aria('Ask the coach').click(); await see(/coach pro/i); await closeSheet();
});
await step('Pro offer: yearly first, at the price for the country', async () => {
  const regions = JSON.parse(readFileSync('src/pricing/pro-prices.json', 'utf8'));
  const cdp = await ctx.newCDPSession(page);
  for (const [timezoneId, country, sign] of [
    ['America/New_York', 'US', '$'], ['Europe/Berlin', 'DE', '€'], ['Asia/Kolkata', 'IN', '₹'],
    ['Asia/Dhaka', 'BD', '$'], // a lower-income country that pays in dollars
    ['Asia/Tokyo', 'JP', 'jp¥'], ['Europe/London', 'GB', '£'],
  ]) {
    await cdp.send('Emulation.setTimezoneOverride', { timezoneId });
    if (await page.locator('.pro-offer').count()) await closeSheet();
    await aria('Ask the coach').click(); await see(/coach pro/i);
    const { yearly, monthly } = regions.find((r) => r.countries.includes(country)) || regions[0];
    const cards = (await page.locator('.pro-plan').allInnerTexts()).map((t) => t.replace(/\s+/g, ' ').toLowerCase().replaceAll('us$', '$')); // a British browser writes US$
    const aMonth = Number(cards[0]?.match(/([\d,.]+) a month/)?.[1].replaceAll(',', ''));
    if (!cards[0]?.startsWith(`yearly ${sign}${yearly.toLocaleString('en')} ${sign}`) || !cards[0].endsWith(`save ${Math.round((1 - yearly / monthly / 12) * 100)}%`) || Math.abs(aMonth * 12 / yearly - 1) > 0.02 ||
      cards[1] !== `monthly ${sign}${monthly.toLocaleString('en')} a month`) throw new Error(`${timezoneId}: ${cards.join(' | ')}`);
  }
  await see('£5 a month'); await see(/save 50%/i); await see('Free for 7 days, then £59.99 a year.');
  await page.getByRole('radio', { name: /monthly/i }).check(); await see('Free for 7 days, then £9.99 a month.');
  await page.getByRole('radio', { name: /yearly/i }).check();
  await cdp.send('Emulation.setTimezoneOverride', { timezoneId: '' }); await cdp.detach();
});
await closeSheet();
await step('Pro on sale: the store’s own prices, and the picked plan is bought', async () => {
  const shop = await ctx.newPage();
  try {
    // as if the RevenueCat key were filled in, with a stand-in for its library
    await shop.route('**/src/db/cloud.js*', async (route) => {
      const response = await route.fetch();
      await route.fulfill({ response, body: (await response.text()).replace("REVENUECAT_WEB_KEY = ''", "REVENUECAT_WEB_KEY = 'rcb_test'") });
    });
    await shop.route(/@revenuecat_purchases-js\.js/, (route) => route.fulfill({ contentType: 'text/javascript', body: `
      const pkg = (identifier, amount, freeTrialPhase) => ({ identifier, webBillingProduct: { freeTrialPhase,
        price: { amountMicros: amount * 1e6, currency: 'SEK', formattedPrice: amount + ' kr' } } });
      export class Purchases {
        static configure() { return new Purchases(); }
        async getOfferings() { return { current: { annual: pkg('yearly', 799, { period: { number: 1, unit: 'week' } }), monthly: pkg('monthly', 139, null) } }; }
        async purchase({ rcPackage }) { window.bought = rcPackage.identifier; }
      }` }));
    await shop.route('**/refreshPro', (route) => route.fulfill({ json: {} }));
    await shop.goto(URL); await shop.locator('button:visible[aria-label^="Ask the coach"]').first().click();
    const offer = shop.locator('.panel-sheet');
    await offer.getByText('799 kr', { exact: true }).waitFor(); await offer.getByText(/save 52%/i).waitFor();
    await offer.getByText('Free for 7 days, then 799 kr a year.').waitFor();
    await offer.getByRole('button', { name: /start 7-day free trial/i }).waitFor();
    await offer.getByRole('radio', { name: /monthly/i }).check();
    if (await offer.getByText(/free (for|trial)/i).count()) throw new Error('a free trial this customer can’t have');
    await shop.screenshot({ path: `${S}/e2e-pro-on-sale.png` });
    await offer.getByRole('button', { name: 'Subscribe for 139 kr a month' }).click(); await offer.getByText('Welcome to COACH Pro!').waitFor();
    if (await shop.evaluate(() => window.bought) !== 'monthly') throw new Error('bought the other plan');
  } finally { await shop.close(); }
});
await step('Workouts: build a saved workout by hand', async () => {
  await aria('My workouts').click(); await see(/a photo of a program/i);
  await btn(/^new/i).click();
  await page.getByPlaceholder('Name, e.g. Leg day').fill('Upper A');
  await page.getByPlaceholder('Exercise').first().fill('Bench Press');
  await page.getByPlaceholder('8-10').first().fill('8');
  await page.getByPlaceholder('auto').first().fill('60');
  // the picture follows the name: a bench press lights the chest
  if (!(await page.locator('.wk-row .ex-pic svg').count())) throw new Error('no muscle picture beside the exercise');
  await btn(/^save/i).click(); await see('Upper A');
});
await step('start saved workout (no AI) → check-in', async () => {
  await btn(/^start/i).click(); await see(/start upper a/i, 8000);
});
await step('runs as written → workout screen', async () => {
  await btn(/start upper a/i).click(); await see(/bench press/i, 15000);
  await page.locator('.set-chk').first().waitFor();
  if (await page.getByText(/coach unavailable/i).isVisible()) throw new Error('no-AI saved workout shows a failure warning');
});
await step('log set 1 → glass rest timer', async () => {
  const inputs = page.locator('.set-input');
  await inputs.nth(0).fill('60'); await inputs.nth(1).fill('8');
  await page.locator('.set-chk').first().click();
  await page.locator('.rest-bar').waitFor({ timeout: 5000 });
  const r = await page.evaluate(() => getComputedStyle(document.querySelector('.rest-bar')).borderRadius);
  if (!r.startsWith('999')) throw new Error('rest bar radius ' + r);
});
await step('log remaining sets', async () => {
  const chks = page.locator('.set-chk:not(.set-chk-on)');
  let c = await chks.count();
  for (let i = 0; i < c; i++) {
    const inputs = page.locator('.set-row').filter({ has: page.locator('.set-chk:not(.set-chk-on)') }).first().locator('.set-input');
    if (await inputs.count() >= 2) {
      // typed key by key: a sync echo of "62" must not eat the ".5"
      await inputs.nth(0).pressSequentially('62.5', { delay: 60 }); await inputs.nth(1).fill('8');
      const typed = await inputs.nth(0).inputValue();
      if (typed !== '62.5') throw new Error(`typed 62.5, the field says ${typed}`);
    }
    await page.locator('.set-chk:not(.set-chk-on)').first().click(); await page.waitForTimeout(200);
  }
  if (await page.locator('.set-chk:not(.set-chk-on)').count()) throw new Error('sets left');
});
await step('finish → save session → Today shows done', async () => {
  await btn(/finish session/i).scrollIntoViewIfNeeded(); await btn(/finish session/i).click();
  await btn(/save session/i).waitFor(); await btn(/save session/i).click();
  await page.getByRole('img', { name: 'Completed' }).filter({ visible: true }).first().waitFor();
  // what was really lifted (60 × 8, then 62.5 × 8 twice), not the plan's target
  await page.getByRole('img', { name: 'Lifted 1.5k kg' }).filter({ visible: true }).first().waitFor();
  if (await page.getByRole('img', { name: /^Target load/ }).count()) throw new Error('the finished card still shows the target load');
});
await step('Log tab lists the session', async () => {
  await tab('Log').click(); await see(/bench press/i);
});
await step('history detail opens and goes back', async () => {
  await page.locator('.session-card, .card').filter({ hasText: /bench press/i }).first().click().catch(() => page.getByText(/bench press/i).first().click());
  await page.waitForTimeout(800);
  const back = page.getByRole('button', { name: /back/i }).first();
  if (await back.isVisible()) await back.click(); else await page.goBack();
  await tab('Log').waitFor();
});
await step('add a past workout', async () => {
  await btn(/add past workout|log workout/i).click(); await page.waitForTimeout(600);
  await page.getByPlaceholder('Exercise').first().fill('Squat');
  await page.getByPlaceholder('kg').first().fill('80'); await page.getByPlaceholder('reps').first().fill('5');
  await btn(/^save|log it|save workout/i).click(); await page.waitForTimeout(1200);
  await tab('Log').click(); await see(/squat/i);
});
await step('Records shows the PRs', async () => {
  await tab('Records').click(); await see(/bench press/i); await see(/squat/i);
});
await step('Progress has charts (2 sessions)', async () => {
  await tab('Progress').click(); await page.waitForTimeout(800);
  if (await page.getByText(/two sessions unlock/i).first().isVisible()) throw new Error('still locked');
  await page.getByRole('img', { name: 'Muscle balance' }).filter({ visible: true }).waitFor();
});
await step('Settings: the AI coach needs Pro, and no key is asked for', async () => {
  await tab('Settings').click(); await mark(/not set up — needs coach pro/i).waitFor();
  await page.getByText(/^ai coach$/i).first().click(); await btn(/^get coach pro$/i).waitFor(); await noKeyOffered();
});
await step('a key saved before the form was hidden still works', async () => {
  await emuSet(`accounts/${uid}`, { geminiKey: { stringValue: 'AIzaFAKE-test-key' } });
  // the coach is on: the Pro offer goes and the status line updates
  await btn(/^get coach pro$/i).waitFor({ state: 'detached' }); await noKeyOffered();
  await page.locator('.panel-sheet .icon-btn').first().click(); await page.waitForTimeout(400);
  await mark(/^ready/i).waitFor();
});
await step('coach chat answers (mock Gemini)', async () => {
  await ask('how heavy should warm-ups be?');
  await see(/mock coach: warm up/i, 15000); await closeSheet();
});
await step('AI plan generation (mock Gemini) → workout', async () => {
  await tab('Today').click(); await page.waitForTimeout(500);
  await btn(/plan another session|start workout/i).click(); await page.waitForTimeout(800);
  await aria('Coach plans it').click();
  await btn(/build session/i).scrollIntoViewIfNeeded(); await btn(/build session/i).click();
  await see(/lat pulldown/i, 20000); await see(/seated row/i);
  await page.getByRole('img', { name: 'Recovery 72' }).waitFor();
});
await step('cancel the AI session', async () => {
  await aria('Cancel this session').click();
  await page.getByRole('button', { name: /^discard/i }).filter({ visible: true }).last().click(); await btn(/plan another session|start workout/i).waitFor();
});
await step('a plan without a recovery score shows none', async () => {
  recoveryScore = undefined;
  await btn(/plan another session|start workout/i).click(); await page.waitForTimeout(800);
  await aria('Coach plans it').click(); await btn(/build session/i).scrollIntoViewIfNeeded(); await btn(/build session/i).click();
  await see(/lat pulldown/i, 20000);
  if (await page.getByRole('img', { name: /^Recovery/ }).filter({ visible: true }).count()) throw new Error('a made-up recovery score');
  await aria('Cancel this session').click();
  await page.getByRole('button', { name: /^discard/i }).filter({ visible: true }).last().click(); await btn(/plan another session|start workout/i).waitFor();
});
await step('search finds the exercise', async () => {
  await aria('Search').click(); await page.waitForTimeout(400);
  await page.locator('.panel-sheet input').fill('squat');
  await page.locator('.panel-sheet').getByText(/80 kg × 5/i).waitFor();
  await page.keyboard.press('Escape'); await page.locator('.panel-sheet').waitFor({ state: 'detached', timeout: 3000 });
});
await step('notifications sheet', async () => {
  await aria('Notifications').click(); await page.locator('.panel-sheet').waitFor();
  await page.locator('.panel-sheet [aria-label="Close"]').click(); await page.locator('.panel-sheet').waitFor({ state: 'detached', timeout: 3000 });
});
await step('profile: rename shows in header', async () => {
  await aria('Profile').click(); await page.waitForTimeout(500);
  const name = page.locator('.panel-sheet input').first(); await name.fill('Abhi Test');
  await page.locator('.panel-sheet').getByRole('button', { name: /^save/i }).click(); await page.waitForTimeout(800);
  if ((await page.locator('.tab-header__me .avatar').first().innerText()) !== 'AT') throw new Error('the initials did not change');
});
await step('restores a backup of 60 workouts, some from Apple Health', async () => {
  const day = (n) => new Date(Date.now() - n * 86400000).toLocaleDateString('en-CA');
  const sessions = Array.from({ length: 60 }, (_, i) => (i % 5 === 0
    ? { id: `${day(i + 1)}#r${i}`, date: day(i + 1), finished: true, origin: 'health', originName: 'Apple Watch', durationMin: 30, kcal: 321, avgHr: 148,
        plan: { sessionType: 'Cardio', title: '5.2km run', exercises: [{ name: 'Running', sets: 1, reps: '30 min' }] }, log: [[{ done: true, time: '30', dist: '5.2' }]] }
    : i === 1 ? { id: `${day(2)}#w1`, date: day(2), finished: true, origin: 'health', originName: 'Apple Watch', durationMin: 52, kcal: 310, avgHr: 118,
        plan: { sessionType: 'Strength', title: 'Strength training', exercises: [{ name: 'Strength training', sets: 1, reps: '' }] }, log: [[{ done: true, time: '52', dist: '' }]] }
    : { id: `${day(i + 1)}#s${i}`, date: day(i + 1), finished: true, durationMin: 50,
        plan: { sessionType: 'Pull', title: 'Pull day', exercises: [{ name: 'Deadlift', sets: 2, reps: '5' }] }, log: [[{ weight: '100', reps: '5', done: true }, { weight: '100', reps: '5', done: true }]], fin: { rpe: 7 } }));
  const health = Array.from({ length: 40 }, (_, i) => ({ date: day(i), hrv: 55 + (i % 7), rhr: 57, sleepH: 7.2, steps: 8000 }));
  await tab('Settings').click(); await page.locator('.settings-row', { hasText: 'Export workout log' }).click();
  await page.locator('input[type=file][accept*="json"]').setInputFiles({ name: 'backup.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ app: 'coach', sessions, health, events: [], deletedIds: [] })) });
  await see(/restored 60 sessions/i, 20000);
  await page.locator('.panel-sheet [aria-label="Close"]').click();
  await page.locator('.settings-row', { hasText: 'Watch & Health' }).click();
  await page.getByRole('img', { name: /from apple health or health connect: 13/i }).waitFor();
  await page.locator('.panel-sheet [aria-label="Close"]').click();
});
await step('a run from Health: heart mark, measured calories, heart rate', async () => {
  await tab('Log').click(); await page.getByRole('img', { name: 'From Health' }).filter({ visible: true }).first().waitFor();
  await page.locator('.card--tappable').filter({ hasText: 'Running' }).first().click();
  await page.getByRole('img', { name: 'Calories 321 cal' }).waitFor(); await page.getByRole('img', { name: 'Average heart rate 148' }).waitFor();
  await page.locator('.icon-btn--back').click(); await tab('Today').click();
});
await step('a gym session only the watch recorded: its minutes, never "0 kg"', async () => {
  await tab('Log').click();
  const card = page.locator('.card--tappable').filter({ hasText: 'Strength' }).first();
  await card.getByRole('img', { name: 'Time 52 min' }).waitFor(); await card.locator('.ex-pic').first().waitFor();
  if (/kg/.test(await card.textContent()) || await card.getByRole('img', { name: /^Sets/ }).count()) throw new Error(await card.textContent());
  await tab('Today').click();
});
await step('with COACH Pro the coach answers through the COACH server', async () => {
  await emuSet(`entitlements/${uid}`, { pro: { booleanValue: true } });
  await tab('Settings').click(); await mark(/^ready · coach pro/i).waitFor();
  await page.getByText(/^ai coach$/i).first().click(); await see(/included in coach pro/i); await noKeyOffered();
  await page.locator('.panel-sheet .icon-btn').first().click(); await page.waitForTimeout(400);
  const direct = geminiCalls;
  await ask('and the cool-down?');
  await page.getByText(/mock coach: warm up/i).nth(1).waitFor(); await closeSheet();
  const told = serverCalls.map(({ kind, day, model }) => [kind, day, model].join(' '));
  const today = new Date().toLocaleDateString('en-CA'); // the customer's date: their day ends at their midnight
  if (told.join() !== `chat ${today} gemini-3.5-flash-lite` || geminiCalls !== direct) throw new Error(`server: ${told}, straight to Google ${geminiCalls - direct}`);
});
await step('at the daily limit the coach says so, once, and a saved workout still starts', async () => {
  refusal = 'You’ve used today’s 20 coach requests. You get 20 new ones after midnight.';
  const said = async (kinds) => {
    await see(refusal);
    const { y, height } = await page.getByText(refusal).first().boundingBox();
    if (y < 0 || y + height > page.viewportSize().height) throw new Error(`${kinds}: the reason is out of sight (${Math.round(y)} px down)`);
    const asked = serverCalls.splice(0).map((c) => c.kind).join();
    if (asked !== kinds) throw new Error(`asked the server for ${asked}, expected ${kinds}`);
  };
  const errorsBefore = consoleErrors.length;
  serverCalls.length = 0;
  await ask('one more thing?'); await said('chat'); await closeSheet();
  await tab('Today').click(); await btn(/plan another session|start workout/i).click(); await page.waitForTimeout(800);
  await aria('Coach plans it').click(); await btn(/build session/i).scrollIntoViewIfNeeded(); await btn(/build session/i).click();
  await said('plan'); await page.waitForTimeout(500); await page.screenshot({ path: `${S}/e2e-limit-session.png` });
  await aria('Upper A').click(); await btn(/start upper a/i).scrollIntoViewIfNeeded(); await btn(/start upper a/i).click();
  await page.locator('.set-chk').first().waitFor({ timeout: 15000 });
  if (serverCalls.splice(0).map((c) => c.kind).join() !== 'plan') throw new Error('the saved workout asked more than once');
  await aria('Make it harder').scrollIntoViewIfNeeded(); await aria('Make it harder').click(); await said('harder');
  await aria('Cancel this session').click();
  await page.getByRole('button', { name: /^discard/i }).filter({ visible: true }).last().click(); await btn(/plan another session|start workout/i).waitFor();
  refusal = '';
  // the browser reports each refusal as an error: those are expected, anything else isn't
  consoleErrors.push(...consoleErrors.splice(errorsBefore).filter((t) => !/status of 403|20 coach requests/.test(t)));
});
await step('desktop layout (1440px)', async () => {
  await page.setViewportSize({ width: 1440, height: 900 }); await page.waitForTimeout(800);
  for (const t of ['Today', 'Log', 'Workouts', 'Progress', 'Records', 'Settings']) {
    await page.locator('.tab-header__link', { hasText: t }).first().click(); await page.waitForTimeout(700);
    await page.screenshot({ path: `${S}/e2e-desk-${t}.png` });
  }
  await noKeyOffered(); // Settings, every section open
  const pos = await page.evaluate(() => getComputedStyle(document.querySelector('.tab-header')).backdropFilter);
  if (!/blur/.test(pos)) throw new Error('desktop nav not glass: ' + pos);
});
const failed = results.filter((r) => r[0] === 'FAIL').length;
console.log(results.map((r) => r.join('  ')).join('\n'));
console.log(`\n${results.length - failed}/${results.length} steps passed · gemini calls: ${geminiCalls} straight, ${serverCallCount} through the server`);
console.log('console errors:', consoleErrors.length ? '\n  ' + [...new Set(consoleErrors)].join('\n  ') : 'none');
console.log(`screenshots: ${S}/`);
await browser.close();
stopAll();
process.exit(failed || consoleErrors.length ? 1 : 0);
