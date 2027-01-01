// ── Gemini API integration ───────────────────────────────────────
import { parsePlan } from '../utils/parser.js';
import { getApiKey, getAISettings, hasAIConsent } from '../utils/storage.js';
import { todayStr, setLogged, fmtSet, forCoach, MAX_WEIGHT_KG } from '../utils/helpers.js';
import { buildLongTermSummary } from '../utils/aiContext.js';
import {
  progressionTargets,
  healthBaseline,
  parseHealthNumbers,
  fmtHealthLine,
  deloadSignal,
  fatigueSignal,
  lastPerformance,
  healthTrend,
  muscleGapNote,
} from '../utils/stats.js';
import { logEvent, getAllHealth } from '../db/db.js';
import { workoutBrief } from '../utils/workouts.js';
import { cloudProActive, cloudIdToken, FUNCTIONS_BASE } from '../db/cloud.js';

// ── Consent ──────────────────────────────────────────────────────
// Nothing goes to Google Gemini until the athlete has said yes on the
// consent screen (App Store guideline 5.1.2(i); screens/AIConsent.jsx).

export class AIConsentError extends Error {
  constructor() {
    super('The AI coach is off — turn it on in Settings → AI Coach. Your data only goes to Google Gemini with your OK.');
    this.code = 'AI_CONSENT';
  }
}

function requireAIConsent() {
  if (!hasAIConsent()) throw new AIConsentError();
}

const NEEDS_PRO = 'The AI coach needs COACH Pro — see Settings → COACH Pro.';

/** An Error another model won't change: the callers' model fallback stops at it. */
const finalError = (message) => Object.assign(new Error(message), { final: true });

/**
 * One Gemini request. COACH Pro → the COACH server (functions/index.js),
 * which adds the owner's key; otherwise straight to Google with the
 * account's saved key (already in init.headers). `kind` is what it's for —
 * plan, build, harder, chat or note — because the server's daily limits
 * differ per kind. A refused key and the server's own refusals (not Pro,
 * consent off, today's limit) come back as a final Error, so the callers'
 * model fallback doesn't retry them.
 */
async function geminiFetch(kind, model, init) {
  const pro = cloudProActive();
  const r = pro
    ? await fetch(`${FUNCTIONS_BASE}/coach`, {
        method: 'POST',
        signal: init.signal,
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${await cloudIdToken()}` },
        body: JSON.stringify({ kind, day: todayStr(), model, body: JSON.parse(init.body) }),
      })
    : await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`, init);
  if (![400, 401, 402, 403].includes(r.status)) return r;
  const msg = (await r.clone().json().catch(() => ({})))?.error?.message;
  // Google refused the key itself (invalid, expired, leaked). The app has no
  // form to change it, so don't pass on "use a valid API key" — docs/accounts.md
  if (/api key/i.test(msg)) throw finalError('The AI coach can’t answer: Google Gemini turned it down. Let us know in Settings → Send feedback.');
  if (pro && r.status !== 400) throw finalError(msg || 'COACH Pro couldn’t answer — try again.');
  return r;
}

// ── Workout database ─────────────────────────────────────────────
// A MENU, not a script: each day lists staples plus a rotation pool.
// The AI picks 4-6, keeps staples most weeks, and rotates pool picks
// so sessions stay fresh without losing progression continuity.
const WORKOUT_DB = `
Exercise menu — staples exist ONLY to anchor long-term progression tracking on a couple of numbers per split, not to be run unchanged every time. Per session, keep AT MOST 1-2 staples (whichever the athlete is actively progressing) and fill the remaining slots from that day's pool — favor picks not seen in the last 2-3 sessions of the same split. Respect equipment limits. 1-2 core finishers may be appended to any lifting day.

PUSH DAY — Warm-up: 15min Stairmaster OR light warm-up sets of the first press.
Staples:
- Flat Dumbbell Press 3x10-12 (alt: Seated Chest Press Machine, Barbell Bench Press)
- Incline Dumbbell Press 3x10-12 (alt: Incline Machine Press, Low-to-High Cable Fly)
- Machine Shoulder Press 3x10-12 (alt: Seated Dumbbell Shoulder Press)
- Cable Lateral Raise 3x12-15 (alt: Dumbbell Lateral Raise)
- Rope Tricep Pushdown 3x12-15 (alt: Straight-Bar Pushdown)
Pool: Pec Deck Fly 3x12-15 · Cable Crossover 3x12-15 · Machine Dips 3x8-10 (alt: Bench Dips) · Overhead Rope Tricep Extension 3x10-12 · Skull Crushers 3x10-12 · Close-Grip Bench Press 3x8-10 · Arnold Press 3x10-12 · Push-Ups 3xAMRAP (finisher)
Cooldown: doorway chest stretch, overhead tricep stretch.

PULL DAY — Warm-up: 15min stationary bike OR light first-row sets.
Staples:
- Chest Supported Row 3x8-10 (alt: Seated Cable Row)
- Lat Pulldown 3x8-10 (alt: Assisted Pull-Up, Neutral-Grip Pulldown)
- Machine Rear Delt Fly 3x12-15 (alt: Face Pull)
- Cable Curl 3x10-12 (alt: Dumbbell Curl)
Pool: One-Arm Dumbbell Row 3x8-10/side · Straight-Arm Pulldown 3x12-15 · Barbell Row 3x8-10 · Hammer Curl 3x10-12 · Incline Dumbbell Curl 3x10-12 · Preacher Curl 3x10-12 · Dumbbell Shrug 3x12-15 · Back Extension 3x12 · Romanian Deadlift 3x8-10 (also fits Legs)
Cooldown: lat stretch, bicep stretch.

LEG DAY — Warm-up: 15min stationary bike + bodyweight squats x10.
Staples:
- Leg Press 3x10-12 (alt: Hack Squat, Goblet Squat)
- Seated Leg Curl 3x10-12 (alt: Lying Leg Curl, Romanian Deadlift)
- Leg Extension 3x12-15
- Calf Press 3x15 (alt: Standing Calf Raise)
Pool: Bulgarian Split Squat 3x8-10/side · Walking Lunges 3x10/side · Dumbbell Step-Ups 3x10/side · Hip Thrust 3x10-12 · Adductor Machine 3x12-15 · Abductor Machine 3x12-15 · Single-Leg Press 3x10/side · Smith Machine Squat 3x8-10
Cooldown: quad stretch, hamstring stretch.

CORE FINISHERS (append 1-2 to any day): Plank 3x45s · Side Plank 2x30s/side · Cable Crunch 3x12-15 · Hanging Knee Raise 3x10-12 · Pallof Press 3x10/side · Dead Bug 3x10/side · Russian Twist 3x20 · Ab Wheel Rollout 3x8-10

CORE DAY (standalone session) — Warm-up: 5min easy bike + cat-cow x10.
Staples:
- Hanging Leg Raise 3x10-12 (alt: Hanging Knee Raise, Captain's Chair Knee Raise)
- Cable Crunch 3x12-15 (alt: Weighted Sit-Up)
- Pallof Press 3x10/side (alt: Standing Cable Woodchop)
Pool: Weighted Plank 3x45-60s · Side Plank 2x30-45s/side · Ab Wheel Rollout 3x8-10 · Dead Bug 3x10/side · Russian Twist 3x20 · Hollow Hold 3x20-30s · Back Extension 3x12 (anti-extension balance) · Farmer's Carry 3x40m (anti-lateral flexion)
Cooldown: cobra stretch, seated spinal twist.

ACTIVE RECOVERY — Option 1: 30min stationary bike or incline walk, zone 2.
Option 2: 3 rounds — dead bugs x10/side, bird dog x10/side, plank 45s, side plank 30s/side, hollow hold 20-30s.
Option 3: 20min easy swim or rowing machine + 10min stretching.

CARDIO DAY — Option 1: 35-45min zone 2 — stationary bike, incline treadmill walk, stairmaster, rowing machine, or easy run.
Option 2: intervals — 10min easy bike, then 8 × (1min hard / 2min easy), 5min cooldown walk.
Option 3: 25-30min run or 5k treadmill at steady pace.
Option 4: 3 rounds — 500m row, 1min jump rope, 10 kettlebell swings, 1min rest.
Finish: 5min full-body stretch.

STRETCH & MOBILITY DAY — 10min easy bike, then 2 rounds: cat-cow x10, world's greatest stretch x5/side, 90/90 hip switches x10/side, couch stretch 45s/side, hamstring floss x10/side, thoracic wall opener 45s/side, doorway chest stretch 45s/side, deep squat hold 30s. Optional extras: pigeon pose 45s/side, child's pose 60s, band shoulder dislocates x10, calf stretch 45s/side.

FULL BODY MIX (fun day) — pick 5-6, 2 sets each, moderate load, superset pairs, 60s rests: leg press, goblet squat, chest press machine, chest supported row, lat pulldown, hip thrust, cable lateral raise, cable curl, rope pushdown, kettlebell swing, plank 45s.
`;

// ── Coaching system prompt ───────────────────────────────────────
// The personal profile is user-editable in Settings (kept out of the
// public repo); this neutral default applies until one is saved.
const DEFAULT_PROFILE =
  'Recreational lifter, trains Push/Pull/Legs at a commercial gym. Goals: strength, muscle, sustainable habits. Sessions 45-75 min, 4-5 per week.';

function coachRules() {
  const profile = (getAISettings().profile || '').trim() || DEFAULT_PROFILE;
  return `You are this person's long-term strength coach. PROFILE: ${profile}
Don't prohibit exercises; prefer supported/machine variations when appropriate, add technique cues. Adapt to today's check-in (soreness, tightness, energy).
Progression: recommend small weight increases, extra reps, or holding, based on logged history. NEVER increase load if recovery looks poor. If returning from 1+ week break: reduce volume, avoid failure, reduce weights, expect DOMS.
Logged sets may carry the athlete's own effort tag — (easy) = clear room to progress, (good) = about right, (grind) = near-failure. Never add load to a lift whose last sets were grinds; treat all-easy sets as a green light for a bigger jump.
Rotate exercises HARD — before picking, find the most recent session of the SAME split in the TRAINING LOG and compare exercise-by-exercise: if 3+ names match, that's a repeat, not a plan. The workout database separates STAPLES (keep AT MOST 1-2 per session — only the ones you're actively tracking numeric progress on) from a rotation POOL: fill every other slot from the pool, preferring picks not used in that split's last 2-3 sessions. Never send out the exact same exercise list two sessions running for the same split. Do not invent history that isn't in the log. Occasionally append a core finisher to a lifting day when time allows.
VARIETY: training is NOT a rigid Push/Pull/Legs loop. Read the history — after 3+ consecutive lifting days, or when no cardio or mobility day appears in the last 7-10 days, schedule a Cardio or Stretch & Mobility day (recovery quality decides which). If the MUSCLE BALANCE note flags Core as untrained 10+ days, schedule a standalone Core day from the CORE DAY block instead of just appending a finisher — it needs to compete for a rotation slot like Cardio/Stretch do, not stay an afterthought. A Full Body mix day is a good occasional change of pace. If the check-in states a session preference, honor it — it overrides the rotation. Use the LONG-TERM TRAINING SUMMARY for progression decisions and split balance; the recent TRAINING LOG shows exact numbers for the last sessions.
Be direct and analytical. No hype. State uncertainty when the data is thin.`;
}

// ── Semantic rules for the plan JSON ─────────────────────────────
// Structure is enforced by responseSchema; this carries only what the
// schema can't express: length limits, content rules, superset logic.
const JSON_SPEC = `BE EXTREMELY CONCISE in every string; total response must stay under 900 tokens. Field rules:
{"sessionType":"Push|Pull|Legs|Full Body|Core|Cardio|Stretch & Mobility|Active Recovery|Rest Day",
"title":"max 6 words",
"recoveryScore":0-100,
"reasoning":"max 2 short sentences",
"warmup":["max 3 items, max 8 words each"],
"exercises":[{"name":"","sets":3,"reps":"10-12","rpe":"7-8","rest":"90s","notes":"max 10 words or empty","alt":"max 5 words or empty","suggestedWeight":"e.g. 24kg or empty","superset":"A/B or empty"}],
"cardio":{"desc":"max 8 words","duration":"e.g. 15min"} or null,
"cooldown":["max 3 items, max 6 words each"],
"estTimeMin":number including 24min walking,
"concerns":"max 12 words or empty"}
Max 6 exercises. If Rest Day, exercises=[]. For Cardio, Stretch & Mobility, Active Recovery, or Core put the circuit/intervals/stretches/core-moves in exercises (sets=rounds, reps=duration or count, weight empty).
Supersets: when time is tight or two accessories pair well (non-competing muscles), give BOTH exercises the same "superset" letter and place them adjacently — the athlete alternates sets and shares the rest. Never superset heavy compounds.`;

// Enforced at the API level — malformed/truncated JSON can't happen
const PLAN_SCHEMA = {
  type: 'OBJECT',
  properties: {
    sessionType: {
      type: 'STRING',
      enum: ['Push', 'Pull', 'Legs', 'Full Body', 'Core', 'Cardio', 'Stretch & Mobility', 'Active Recovery', 'Rest Day'],
    },
    title: { type: 'STRING' },
    recoveryScore: { type: 'INTEGER' },
    reasoning: { type: 'STRING' },
    warmup: { type: 'ARRAY', items: { type: 'STRING' } },
    exercises: {
      type: 'ARRAY',
      items: {
        type: 'OBJECT',
        properties: {
          name: { type: 'STRING' },
          sets: { type: 'INTEGER' },
          reps: { type: 'STRING' },
          rpe: { type: 'STRING' },
          rest: { type: 'STRING' },
          notes: { type: 'STRING' },
          alt: { type: 'STRING' },
          suggestedWeight: { type: 'STRING' },
          superset: { type: 'STRING' },
        },
        required: ['name', 'sets', 'reps'],
      },
    },
    cardio: {
      type: 'OBJECT',
      nullable: true,
      properties: { desc: { type: 'STRING' }, duration: { type: 'STRING' } },
    },
    cooldown: { type: 'ARRAY', items: { type: 'STRING' } },
    estTimeMin: { type: 'INTEGER' },
    concerns: { type: 'STRING' },
  },
  required: ['sessionType', 'exercises', 'estTimeMin'],
};

/**
 * Deterministic guardrails on the model's plan: suggested weights stay
 * within a plausible jump from logged history, session fits the time.
 */
const MAX_JUMP_FACTOR = 1.15; // suggested load ≤ 15% over last logged
const MIN_JUMP_KG = 2.5; // …but always allow one small plate step
const PLATE_STEP_KG = 2.5; // capped suggestions round to this

function capSuggestedWeight(ex, history) {
  const m = /([\d.]+)/.exec(String(ex.suggestedWeight || ''));
  if (!m) return false;
  const w = parseFloat(m[1]);
  const lp = lastPerformance(history, ex.name);
  const lastW = lp
    ? Math.max(...lp.sets.map((s) => parseFloat(s.weight)).filter((n) => !Number.isNaN(n)), 0)
    : 0;
  const cap = lastW
    ? Math.min(Math.max(lastW * MAX_JUMP_FACTOR, lastW + MIN_JUMP_KG), MAX_WEIGHT_KG)
    : MAX_WEIGHT_KG;
  if (w <= cap) return false;
  ex.suggestedWeight = `${Math.round(cap / PLATE_STEP_KG) * PLATE_STEP_KG}kg`;
  return true;
}

export function sanitizePlan(plan, history, checkin) {
  let changed = false;
  if ((plan.exercises || []).length > 6) {
    plan.exercises = plan.exercises.slice(0, 6);
    changed = true;
  }
  for (const ex of plan.exercises || []) {
    if (capSuggestedWeight(ex, history)) changed = true;
  }
  const avail = parseInt(checkin?.timeAvail, 10) || 60;
  if (plan.estTimeMin > avail + 24 + 10) {
    plan.estTimeMin = avail + 24;
    changed = true;
  }
  if (changed) logEvent('plan_sanitized', { sessionType: plan.sessionType });
  return plan;
}

/**
 * Build the user message from check-in data and history.
 */
// Check-in "today's vibe" → an instruction the model must honor
const WISH = {
  lift: 'The athlete wants to LIFT today — pick the right strength session for the split balance.',
  cardio: 'The athlete asked for a CARDIO day — build it around conditioning (bike/stairs/incline walk/intervals), no lifting session.',
  stretch: 'The athlete asked for a STRETCH & MOBILITY day — a full mobility/flexibility session, no heavy lifting.',
  core: 'The athlete asked for a CORE day — build a standalone core session from the CORE DAY block, no other lifting.',
  surprise: 'The athlete asked you to SURPRISE them — build something genuinely different from the recent sessions (mixed circuit, superset full-body, conditioning + core, new variations). Keep it safe and equipment-realistic, but make it fun.',
};

/** Baseline-vs-today comparison lines for every Watch signal we track. */
function baselineComparison(checkin, history, healthLog) {
  if (!checkin.health) return '';
  const today = parseHealthNumbers(checkin.health);
  const base = healthBaseline(history, healthLog);
  const lines = [];
  if (today.hrv && base.hrv) {
    const d = Math.round(((today.hrv - base.hrv) / base.hrv) * 100);
    lines.push(`HRV ${today.hrv} vs 30-day avg ${base.hrv} (${d >= 0 ? '+' : ''}${d}%)${d <= -10 ? ' — recovery below normal' : ''}`);
  }
  if (today.rhr && base.rhr) {
    const d = Math.round(((today.rhr - base.rhr) / base.rhr) * 100);
    lines.push(`RHR ${today.rhr} vs 30-day avg ${base.rhr} (${d >= 0 ? '+' : ''}${d}%)${d >= 7 ? ' — elevated, possible fatigue/illness' : ''}`);
  }
  if (today.sleepH && base.sleepH) {
    const d = Math.round(((today.sleepH - base.sleepH) / base.sleepH) * 100);
    lines.push(`Sleep ${today.sleepH}h vs 30-day avg ${base.sleepH}h${d <= -20 ? ' — clearly short, reduce intensity' : ''}`);
  }
  if (today.respRate && base.respRate) {
    const d = Math.round(((today.respRate - base.respRate) / base.respRate) * 100);
    lines.push(`Respiratory rate ${today.respRate} vs avg ${base.respRate}${d >= 10 ? ' — elevated, possible illness' : ''}`);
  }
  if (today.wristC && base.wristC) {
    const d = Math.round((today.wristC - base.wristC) * 10) / 10;
    lines.push(`Wrist temp ${today.wristC}°C vs avg ${base.wristC}°C${d >= 0.4 ? ` (+${d}°C — possible illness/strain, be conservative)` : ''}`);
  }
  return lines.length ? 'Baseline comparison (computed): ' + lines.join('; ') : '';
}

/** One history session → one training-log line with logged sets. */
function sessionLogLine(h) {
  const exercises = (h.plan.exercises || [])
    .map((ex, i) => {
      const sets = (h.log?.[i] || [])
        .filter(setLogged)
        .map((s) => `${fmtSet(s)}${s.effort ? `(${s.effort})` : ''}`)
        .join(', ');
      return `${ex.name} [${sets || 'no sets logged'}]`;
    })
    .join('; ');
  const outcome = h.finished
    ? ` | session RPE ${h.fin?.rpe ?? '?'}${h.durationMin ? ` | took ${h.durationMin}min` : ''}${h.fin?.pain ? ' | pain: ' + h.fin.pain : ''}${h.fin?.feedback ? ' | notes: ' + h.fin.feedback : ''}`
    : ' | NOT COMPLETED';
  return `${h.date} — ${h.plan.sessionType}: ${exercises}${outcome}`;
}

// exported for prompt inspection/testing — the app calls it via generateWorkoutPlan
export function buildUserMessage(checkin, history, healthLog = []) {
  const settings = getAISettings();
  const recent = forCoach(history).slice(-6);
  const histText = recent.length
    ? recent.map(sessionLogLine).join('\n')
    : 'No logged sessions yet in this app. Treat as a fresh start — use the base workout database, moderate volume, and ask nothing (choose sensibly).';
  const daysSince = recent.length
    ? Math.round(
        (new Date(todayStr()) - new Date(recent[recent.length - 1].date)) / 86400000
      )
    : null;
  const lastDebrief = recent.length ? recent[recent.length - 1].debrief : '';

  const normalized = checkin.health
    ? fmtHealthLine(parseHealthNumbers(checkin.health))
    : '';
  const trend = healthTrend(healthLog);
  const baselines = baselineComparison(checkin, history, healthLog);
  const deload = deloadSignal(history);
  const muscleGap = muscleGapNote(history);
  const goals = (settings.goals || '').trim();
  const equipment = (settings.equipment || '').trim();
  const cueLines = Object.entries(settings.cueNotes || {})
    .slice(0, 15)
    .map(([n, txt]) => `- ${n}: ${txt}`)
    .join('\n');

  return `
TODAY: ${todayStr()} (${new Date().toLocaleDateString(undefined, { weekday: 'long' })})

CHECK-IN:
- Energy: ${checkin.energy}/10
- Sleep last night: ${checkin.sleep}
- Soreness: ${checkin.soreness}${checkin.soreAreas ? ' (' + checkin.soreAreas + ')' : ''}
- Lower back tight today: ${checkin.backTight ? 'YES — adapt exercise selection' : 'no'}
- Time available today (gym time, walking excluded): ${checkin.timeAvail} min
${WISH[checkin.wish] ? '- SESSION PREFERENCE (honor this): ' + WISH[checkin.wish] : ''}
${checkin.prioritizeMuscle ? `- Athlete asked to prioritize ${checkin.prioritizeMuscle} today (untrained 10+ days) — bias exercise selection and/or session type toward this group if recovery allows.` : ''}
${parseFloat(checkin.bodyKg) ? `- Body weight today: ${checkin.bodyKg}kg` : ''}
${checkin.notes ? '- Other notes: ' + checkin.notes : ''}

APPLE HEALTH DATA (raw Watch payload, may be empty):
${checkin.health || 'None provided today — rely on check-in + history.'}
${normalized ? `Normalized by app (sleep deduped to hours — trust these units): ${normalized}` : ''}
${trend ? `WATCH DATA TREND (daily, most recent last):\n${trend}` : ''}
${baselines}
${deload ? `\nDELOAD WATCH (computed): ${deload.reason} Honor this unless today's readiness is clearly excellent.` : ''}
${muscleGap ? `\n${muscleGap}` : ''}
${goals ? `\nATHLETE'S STATED GOALS (steer selection and progression toward these):\n${goals}` : ''}
${equipment ? `\nGYM EQUIPMENT & LIMITS (HARD CONSTRAINT — never prescribe anything unavailable; respect load limits):\n${equipment}` : ''}
${cueLines ? `\nATHLETE'S OWN EXERCISE NOTES (persistent cue cards — respect them when picking/prescribing):\n${cueLines}` : ''}

PROGRESSION TARGETS (computed deterministically from the logs — anchor suggestedWeight on these):
${progressionTargets(history) || 'No logged sets yet.'}

LONG-TERM TRAINING SUMMARY (compressed from full history):
${buildLongTermSummary(history) || 'Not enough history yet — rely on the recent log below.'}

TRAINING LOG (last sessions in detail, most recent last):
${histText}
${daysSince !== null ? `Days since last logged session: ${daysSince}${daysSince >= 7 ? ' — RETURNING FROM BREAK, apply reduced-volume rules.' : ''}` : ''}
${lastDebrief ? `\nYOUR OWN COACHING NOTE AFTER THE LAST SESSION (follow through on it): ${lastDebrief}` : ''}

${checkin.template ? templateInstruction(checkin.template) : 'Decide the right session for today and build it.'} ${JSON_SPEC}`;
}

/** The athlete picked one of their saved workouts (their own or their
 *  trainer's). Keep-exact mode: the coach only fills weights and cues,
 *  and src/utils/workouts.js enforceExact() holds it to that. */
function templateInstruction(w) {
  const brief = workoutBrief(w);
  if (!w.adapt) {
    return `TODAY THE ATHLETE IS DOING THEIR SAVED WORKOUT — ${brief}

Use EXACTLY these exercises, in this order, with these sets and reps — do not add, remove, reorder or swap anything (a trainer wrote it; respect it). Where a weight is given, keep it. Where none is given, fill suggestedWeight from PROGRESSION TARGETS / the training log. Add short form cues in notes only when useful. Set sessionType to the closest match and title to the workout's name. If today's recovery data or check-in is worrying, say so in "concerns" — but still keep the workout as written.`;
  }
  return `TODAY THE ATHLETE WANTS TO DO THEIR SAVED WORKOUT, ADAPTED TO TODAY — ${brief}

Use it as the base and keep its intent and exercise choices. Adapt only where today's check-in, recovery data, soreness, pain or time make it sensible: fewer sets or lighter loads on a poor day, a safer swap for something that would aggravate soreness, trimming to fit the time. Fill suggestedWeight from the training log where none is given. In "reasoning", say plainly what you changed from the saved workout and why (or that you kept it as written).`;
}

/** System instruction for plan generation only: coaching rules + the
 *  exercise menu. Kept out of coachRules() so chat/debrief/review
 *  calls don't pay the menu's token cost. */
function planSystem() {
  return `${coachRules()}

BASE WORKOUT DATABASE:
${(getAISettings().routine || '').trim() || WORKOUT_DB}`;
}

// Models to try in order — if one is overloaded, try the next. The full 3.6
// costs three to six times as much as the lite ones, so it only steps in for a
// session plan when both are busy. Same list: functions/index.js.
const MODELS = [
  'gemini-3.5-flash-lite',
  'gemini-3.1-flash-lite',
  'gemini-3.6-flash',
];

// 3.5+ Flash models take thinkingLevel. Left to themselves the full ones think
// at length (medium), which burns tokens and used to truncate responses, and
// the lite ones hardly at all (minimal), which is little for a session plan.
const supportsThinkingLevel = (model) => /^gemini-3\.[5-9]-flash(-lite)?$/.test(model);

/**
 * Call Google Gemini API to generate a workout plan.
 */
async function callGemini(checkin, history, model = MODELS[0], healthLog = []) {
  requireAIConsent();
  const apiKey = getApiKey();
  if (!apiKey && !cloudProActive()) throw new Error(NEEDS_PRO);

  const userMsg = buildUserMessage(checkin, history, healthLog);

  const startedAt = Date.now();
  logEvent('ai_request', { model });

  let response;
  try {
    console.log(`[COACH] Calling Gemini API (model: ${model})...`);
    response = await geminiFetch('plan', model,
      {
        method: 'POST',
        signal: AbortSignal.timeout(60000),
        headers: {
          'Content-Type': 'application/json',
          'X-goog-api-key': apiKey,
        },
        body: JSON.stringify({
          system_instruction: {
            parts: [{ text: planSystem() }],
          },
          contents: [
            {
              role: 'user',
              parts: [{ text: userMsg }],
            },
          ],
          generationConfig: {
            maxOutputTokens: 4000,
            // steadier progression decisions — but let "surprise me" be creative.
            // Numeric weight suggestions stay safe regardless (capSuggestedWeight
            // clamps them post-hoc), so this only affects exercise-selection variety.
            temperature: checkin.wish === 'surprise' ? 0.9 : 0.65,
            responseMimeType: 'application/json',
            responseSchema: PLAN_SCHEMA,
            // "low" buys planning quality without the medium-default
            // token burn that used to truncate responses
            ...(supportsThinkingLevel(model)
              ? { thinkingConfig: { thinkingLevel: 'low' } }
              : {}),
          },
        }),
      }
    );
    console.log('[COACH] Got response:', response.status);
  } catch (fetchErr) {
    logEvent('ai_error', { model, kind: fetchErr.name, message: fetchErr.message });
    if (fetchErr.final) throw fetchErr; // a refusal, not a network problem
    // AbortSignal.timeout rejects with TimeoutError (AbortError kept for older engines)
    if (fetchErr.name === 'TimeoutError' || fetchErr.name === 'AbortError') {
      throw new Error('Request timed out after 60 seconds. The AI might be overloaded — try again.');
    }
    throw new Error(`Network error: ${fetchErr.message}`);
  }

  if (!response.ok) {
    logEvent('ai_error', { model, status: response.status, latencyMs: Date.now() - startedAt });
  }

  // Handle rate limiting
  if (response.status === 429) {
    let errData;
    try {
      errData = await response.json();
    } catch {
      errData = {};
    }
    const msg = errData?.error?.message || '';

    // Permanent quota block (limit: 0 = the key is blocked, e.g. an old
    // standard key since June 2026): a new key fixes it — docs/accounts.md
    if (msg.includes('limit: 0')) {
      throw new Error('The AI coach can’t answer: Google Gemini gives it no quota (limit: 0). Let us know in Settings → Send feedback.');
    }

    // Temporary rate limit — extract retry delay
    let retryDelay = 45;
    const match = msg.match(/retry in ([\d.]+)s/i);
    if (match) retryDelay = Math.ceil(parseFloat(match[1]));
    retryDelay = Math.min(retryDelay, 90);

    const err = new Error(`RATE_LIMIT:${retryDelay}`);
    err.retryDelay = retryDelay;
    throw err;
  }

  // Handle 503 overloaded — mark for model fallback
  if (response.status === 503) {
    const err = new Error(`MODEL_OVERLOADED:${model}`);
    err.overloaded = true;
    throw err;
  }

  if (!response.ok) {
    let errMsg;
    try {
      const errData = await response.json();
      errMsg = errData?.error?.message || JSON.stringify(errData);
    } catch {
      errMsg = await response.text().catch(() => 'Unknown error');
    }
    throw new Error(`Gemini API error (${response.status}): ${errMsg}`);
  }

  const data = await response.json();

  // Check if the response was blocked by safety filters
  if (data.promptFeedback?.blockReason) {
    throw new Error(`Request blocked by Gemini: ${data.promptFeedback.blockReason}`);
  }

  const candidate = data.candidates?.[0];
  if (!candidate) {
    throw new Error('No candidates in Gemini response — the request may have been filtered.');
  }

  if (candidate.finishReason === 'SAFETY') {
    throw new Error('Response blocked by Gemini safety filters. Try again.');
  }

  // Extract text from Gemini response
  const text = candidate.content?.parts
    ?.filter((p) => p.text)
    .map((p) => p.text)
    .join('\n');

  if (!text) {
    throw new Error(`Empty response from Gemini. Finish reason: ${candidate.finishReason || 'unknown'}`);
  }

  logEvent('ai_response', {
    model,
    status: response.status,
    latencyMs: Date.now() - startedAt,
    chars: text.length,
    raw: text,
  });

  return sanitizePlan(parsePlan(text), history, checkin);
}

/**
 * Sleep helper
 */
function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

// ── Small plain-text calls (debrief, weekly review) ──────────────
// Non-critical: single attempt + one model fallback, 20s timeout. The app
// asks for these by itself, so the server counts them apart ("note").

async function callGeminiText(userMsg, maxTokens, eventType) {
  requireAIConsent();
  const apiKey = getApiKey();
  if (!apiKey && !cloudProActive()) throw new Error(NEEDS_PRO);

  let lastErr;
  for (const model of MODELS.slice(0, 2)) {
    const startedAt = Date.now();
    try {
      const response = await geminiFetch('note', model,
        {
          method: 'POST',
          signal: AbortSignal.timeout(20000),
          headers: {
            'Content-Type': 'application/json',
            'X-goog-api-key': apiKey,
          },
          body: JSON.stringify({
            system_instruction: { parts: [{ text: coachRules() }] },
            contents: [{ role: 'user', parts: [{ text: userMsg }] }],
            generationConfig: {
              maxOutputTokens: maxTokens + 1000, // headroom for thinking models
              temperature: 0.6,
              ...(supportsThinkingLevel(model)
                ? { thinkingConfig: { thinkingLevel: 'minimal' } }
                : {}),
            },
          }),
        }
      );
      if (!response.ok) throw new Error(`status ${response.status}`);
      const data = await response.json();
      const text = data.candidates?.[0]?.content?.parts
        ?.filter((p) => p.text)
        .map((p) => p.text)
        .join(' ')
        .trim();
      if (!text) throw new Error('empty response');
      logEvent(eventType, { model, latencyMs: Date.now() - startedAt, raw: text });
      return text;
    } catch (e) {
      if (e.final) throw e;
      lastErr = e;
    }
  }
  throw lastErr;
}

// One logged session flattened for the chat context — exercises with
// their logged sets, plus how the athlete rated and debriefed it.
function sessionDetail(s) {
  const lines = (s.plan?.exercises || []).map((ex, i) => {
    const sets = (s.log?.[i] || [])
      .filter(setLogged)
      .map(fmtSet)
      .join(' ');
    return `${ex.name}: ${sets || '—'}`;
  });
  return [
    `${s.date} ${s.plan?.sessionType || ''}${s.durationMin ? ` · ${s.durationMin}min` : ''}`,
    ...lines,
    s.fin
      ? `RPE ${s.fin.rpe}/10${s.fin.pain ? ` · pain: ${s.fin.pain}` : ''}${s.fin.feedback ? ` · feedback: ${s.fin.feedback}` : ''}`
      : '',
    s.debrief ? `Debrief already given: ${s.debrief}` : '',
  ].filter(Boolean).join('\n');
}

/**
 * Multi-turn "ask the coach" chat. messages: [{ role: 'user'|'coach', text }].
 * Pass focusSession to scope the chat to one logged session (History detail).
 * Returns the coach's reply as plain text.
 */
export async function askCoach(messages, { history = [], todayPlan = null, healthLog = [], focusSession = null } = {}) {
  requireAIConsent();
  const apiKey = getApiKey();
  if (!apiKey && !cloudProActive()) throw new Error(NEEDS_PRO);

  const recent = forCoach(history)
    .slice(-3)
    .map((h) => `${h.date} ${h.plan?.sessionType} RPE ${h.fin?.rpe ?? '?'}${h.fin?.pain ? ' pain: ' + h.fin.pain : ''}`)
    .join('; ');
  const plan = todayPlan?.plan
    ? `${todayPlan.plan.sessionType} — ${(todayPlan.plan.exercises || []).map((e) => e.name).join(', ')}${todayPlan.finished ? ' (finished)' : ' (in progress)'}`
    : 'none generated yet';
  const trend = healthTrend(healthLog, 4);

  const system = `${coachRules()}
You are now CHATTING with the athlete (often mid-workout, phone in hand). Answer in 2-5 short sentences, plain text, no markdown, immediately practical. If they mention pain, be conservative and suggest the safe variation.
CONTEXT — today's session: ${plan}. Recent: ${recent || 'no logged sessions'}.${trend ? `\nWatch data:\n${trend}` : ''}${focusSession ? `\nFOCUS — the athlete is viewing this logged session and asking about it:\n${sessionDetail(focusSession)}` : ''}`;

  const contents = messages.slice(-12).map((m) => ({
    role: m.role === 'user' ? 'user' : 'model',
    parts: [{ text: m.text }],
  }));

  let lastErr;
  for (const model of MODELS.slice(0, 2)) {
    try {
      const response = await geminiFetch('chat', model,
        {
          method: 'POST',
          signal: AbortSignal.timeout(25000),
          headers: { 'Content-Type': 'application/json', 'X-goog-api-key': apiKey },
          body: JSON.stringify({
            system_instruction: { parts: [{ text: system }] },
            contents,
            generationConfig: {
              maxOutputTokens: 1500,
              temperature: 0.6,
              ...(supportsThinkingLevel(model)
                ? { thinkingConfig: { thinkingLevel: 'minimal' } }
                : {}),
            },
          }),
        }
      );
      if (!response.ok) throw new Error(`status ${response.status}`);
      const data = await response.json();
      const text = data.candidates?.[0]?.content?.parts
        ?.filter((p) => p.text)
        .map((p) => p.text)
        .join(' ')
        .trim();
      if (!text) throw new Error('empty response');
      logEvent('coach_chat', { model, chars: text.length });
      return text;
    } catch (e) {
      if (e.final) throw e;
      lastErr = e;
    }
  }
  throw lastErr;
}

// ── "Make it harder" — mid-session intensity upgrades ────────────

const INTENSIFY_EXERCISE = {
  type: 'OBJECT',
  nullable: true,
  properties: {
    name: { type: 'STRING' },
    sets: { type: 'INTEGER' },
    reps: { type: 'STRING' },
    rpe: { type: 'STRING' },
    rest: { type: 'STRING' },
    notes: { type: 'STRING' },
    alt: { type: 'STRING' },
    suggestedWeight: { type: 'STRING' },
  },
  required: ['name', 'sets', 'reps'],
};

const INTENSIFY_SCHEMA = {
  type: 'OBJECT',
  properties: {
    note: { type: 'STRING' },
    options: {
      type: 'ARRAY',
      items: {
        type: 'OBJECT',
        properties: {
          kind: { type: 'STRING', enum: ['add', 'extraSet', 'replace'] },
          target: { type: 'STRING' },
          why: { type: 'STRING' },
          exercise: INTENSIFY_EXERCISE,
        },
        required: ['kind', 'why'],
      },
    },
  },
  required: ['options'],
};

/**
 * The athlete feels strong mid-session and wants more. Returns
 * { note, options: [{ kind: 'add'|'extraSet'|'replace', target, why, exercise }] }.
 * The note is a gentle recovery reminder (empty when recovery looks fine),
 * grounded in the same history + sleep/HRV data the plan was built from.
 */
export async function intensifyWorkout(today, history, healthLog = []) {
  requireAIConsent();
  const apiKey = getApiKey();
  if (!apiKey && !cloudProActive()) throw new Error(NEEDS_PRO);

  const p = today.plan || {};
  const checkin = today.checkin || {};
  const progress = (p.exercises || [])
    .map((ex, i) => {
      const done = (today.log?.[i] || [])
        .filter(setLogged)
        .map(fmtSet)
        .join(', ');
      return `${i + 1}. ${ex.name} ${ex.sets}×${ex.reps}${ex.suggestedWeight ? ` @${ex.suggestedWeight}` : ''} — sets logged: ${done || 'none yet'}`;
    })
    .join('\n');

  const recovery = [];
  const t = healthTrend(healthLog, 5);
  if (t) recovery.push(`Watch data trend:\n${t}`);
  const todayNums = parseHealthNumbers(checkin.health);
  const base = healthBaseline(history, healthLog);
  if (todayNums.hrv && base.hrv) {
    const d = Math.round(((todayNums.hrv - base.hrv) / base.hrv) * 100);
    recovery.push(`HRV today ${todayNums.hrv} vs 30-day avg ${base.hrv} (${d >= 0 ? '+' : ''}${d}%)`);
  }
  if (todayNums.rhr && base.rhr) {
    const d = Math.round(((todayNums.rhr - base.rhr) / base.rhr) * 100);
    recovery.push(`RHR today ${todayNums.rhr} vs 30-day avg ${base.rhr} (${d >= 0 ? '+' : ''}${d}%)`);
  }
  const fatigue = fatigueSignal(history);
  if (fatigue) recovery.push(fatigue);

  const recent = forCoach(history)
    .slice(-3)
    .map((h) => `${h.date} ${h.plan?.sessionType} RPE ${h.fin?.rpe ?? '?'}`)
    .join('; ');

  const userMsg = `The athlete is mid-session TODAY and feels strong — they tapped "make it harder" and want to extend this workout.

TODAY (${today.date}) — ${p.sessionType}, plan with live progress:
${progress}
Time budget: ${checkin.timeAvail || '60'} min gym time. Check-in this morning: energy ${checkin.energy}/10, sleep ${checkin.sleep}, soreness ${checkin.soreness}${checkin.soreAreas ? ' (' + checkin.soreAreas + ')' : ''}.

RECOVERY DATA (today vs their own history):
${recovery.join('\n') || 'No watch data available — rely on check-in and training log.'}

PROGRESSION TARGETS (from logged history):
${progressionTargets(history) || 'No logged sets yet.'}
RECENT SESSIONS: ${recent || 'none logged'}
${(() => {
  const eq = (getAISettings().equipment || '').trim();
  return eq ? `GYM EQUIPMENT & LIMITS (never suggest anything unavailable):\n${eq}` : '';
})()}

Offer 2-3 concrete ways to make today harder — AT MOST ONE of each kind:
- "add": ONE new exercise that fits the ${p.sessionType || 'current'} split and the remaining time ("exercise" required, sets 2-3).
- "extraSet": one extra set on the existing exercise that would benefit most ("target" = its exact name from the plan).
- "replace": swap an exercise with NO sets logged yet for a harder variation ("target" = exact name of the exercise being replaced, "exercise" = the harder one). Skip this kind if everything is already started.
Keep "why" under 10 words. Anchor any suggestedWeight on the logged history — no big jumps.
"note": ONLY IF the recovery data above (sleep, HRV vs baseline, RHR, fatigue trend) suggests today isn't ideal for extra load, write ONE gentle supportive sentence reminding them of that specific data point — a soft nudge, never a prohibition, no scolding. If recovery looks fine, use an empty string.`;

  let lastErr;
  for (const model of MODELS.slice(0, 2)) {
    const startedAt = Date.now();
    try {
      const response = await geminiFetch('harder', model,
        {
          method: 'POST',
          signal: AbortSignal.timeout(25000),
          headers: { 'Content-Type': 'application/json', 'X-goog-api-key': apiKey },
          body: JSON.stringify({
            system_instruction: { parts: [{ text: coachRules() }] },
            contents: [{ role: 'user', parts: [{ text: userMsg }] }],
            generationConfig: {
              maxOutputTokens: 2000,
              temperature: 0.5,
              responseMimeType: 'application/json',
              responseSchema: INTENSIFY_SCHEMA,
              ...(supportsThinkingLevel(model)
                ? { thinkingConfig: { thinkingLevel: 'low' } }
                : {}),
            },
          }),
        }
      );
      if (!response.ok) throw new Error(`status ${response.status}`);
      const data = await response.json();
      const text = data.candidates?.[0]?.content?.parts
        ?.filter((pt) => pt.text)
        .map((pt) => pt.text)
        .join('')
        .trim();
      if (!text) throw new Error('empty response');
      const parsed = JSON.parse(text);
      const names = new Set(
        (p.exercises || []).map((e) => e?.name?.trim().toLowerCase())
      );
      parsed.options = (parsed.options || [])
        .filter((o) =>
          o.kind === 'add'
            ? o.exercise?.name
            : o.kind === 'replace'
            ? o.exercise?.name && names.has(o.target?.trim().toLowerCase())
            : o.kind === 'extraSet' && names.has(o.target?.trim().toLowerCase())
        )
        .slice(0, 3);
      for (const o of parsed.options) {
        if (!o.exercise) continue;
        o.exercise.rpe ||= '7-8';
        o.exercise.rest ||= '90s';
        capSuggestedWeight(o.exercise, history);
      }
      logEvent('ai_intensify', {
        model,
        latencyMs: Date.now() - startedAt,
        options: parsed.options.map((o) => o.kind),
        hasNote: !!parsed.note,
      });
      return parsed;
    } catch (e) {
      if (e.final) throw e;
      lastErr = e;
    }
  }
  throw lastErr;
}

/**
 * Two-sentence post-session debrief from the coach.
 */
export function generateDebrief(session, history) {
  const sets = (session.plan?.exercises || [])
    .map((ex, i) => {
      const done = (session.log?.[i] || [])
        .filter(setLogged)
        .map(fmtSet)
        .join(', ');
      return `${ex.name} [${done || 'skipped'}]`;
    })
    .join('; ');
  const prev = forCoach(history)
    .slice(-3)
    .map((h) => `${h.date} ${h.plan?.sessionType} RPE ${h.fin?.rpe ?? '?'}`)
    .join('; ');

  return callGeminiText(
    `The athlete just finished today's session. Give a debrief: EXACTLY 2 short sentences — one on what went well, one on what you'll adjust next time. Plain text, no markdown, max 45 words total. Direct, no hype.

TODAY (${session.date}, ${session.plan?.sessionType}): ${sets}
Session RPE ${session.fin?.rpe}${session.fin?.pain ? ' | pain: ' + session.fin.pain : ''}${session.fin?.feedback ? ' | athlete says: ' + session.fin.feedback : ''}
RECENT: ${prev || 'first logged session'}`,
    120,
    'ai_debrief'
  );
}

/**
 * Short weekly review: what happened + a nudge for the coming week.
 */
export function generateWeeklyReview(summary) {
  return callGeminiText(
    `Write the athlete's weekly review: EXACTLY 2-3 short sentences — how the week went (sessions, progressions) and one concrete nudge for next week. Plain text, no markdown, max 55 words. Direct, no hype.

THIS WEEK: ${summary.count} sessions
${summary.lines}
LIFTS THAT MOVED UP: ${summary.progressions}`,
    140,
    'ai_weekly_review'
  );
}

/** Monthly "what changed" report — richer than the weekly, uses Watch data. */
export function generateMonthlyReport(s) {
  const line = (label, cur, prev, unit = '') =>
    cur ? `${label}: ${cur}${unit}${prev ? ` (prior month ${prev}${unit})` : ''}` : '';
  return callGeminiText(
    `Write the athlete's MONTHLY report for ${s.month}: EXACTLY 3-5 short sentences, plain text, max 90 words. Cover: how the month went (sessions, volume, lifts that moved), what the recovery data says (sleep/RHR/VO2max trends if present), and ONE concrete focus for next month. Honest and specific, no hype, no markdown.

FACTS:
Sessions: ${s.count}${s.prevCount ? ` (prior month ${s.prevCount})` : ''} — split: ${s.split}
Total volume: ${s.volume}kg${s.prevVolume ? ` (prior ${s.prevVolume}kg)` : ''}
Lifts that moved up: ${s.progressions}
${line('Avg session RPE', s.avgRpe)}
${line('Avg sleep', s.sleepAvg, s.sleepPrev, 'h')}
${line('Avg resting HR', s.rhrAvg, s.rhrPrev)}
${line('Avg HRV', s.hrvAvg, null, 'ms')}
${line('VO2max', s.vo2Avg, s.vo2Prev)}
${s.weightStart && s.weightEnd ? `Bodyweight: ${s.weightStart} → ${s.weightEnd}kg` : ''}`,
    220,
    'ai_monthly_report'
  );
}

/**
 * Generate a workout plan with automatic retry for rate limits.
 * @param {object} checkin - Check-in data
 * @param {Array} history - Session history
 * @param {function} onStatus - Optional callback for status messages
 */
export async function generateWorkoutPlan(checkin, history, onStatus) {
  requireAIConsent(); // before the model ladder — no point trying another model
  const healthLog = await getAllHealth().catch(() => []);
  // Errors from models we fell back past — surfaced with the final error so
  // a failing fallback (e.g. a retired model's 404) can't hide the real cause.
  const failures = [];
  // Try each model in order — fallback on overload/503
  for (let mi = 0; mi < MODELS.length; mi++) {
    const model = MODELS[mi];
    try {
      if (onStatus && mi > 0) onStatus(`Trying ${model}…`);
      return await callGemini(checkin, history, model, healthLog);
    } catch (err) {
      if (err.final) throw err; // the COACH server said no — another model won't change that
      // Model overloaded — try next model
      if (err.overloaded && mi < MODELS.length - 1) {
        failures.push(`${model}: overloaded`);
        console.warn(`[COACH] ${model} overloaded, trying next model`);
        if (onStatus) onStatus(`${model} is busy — switching model…`);
        await sleep(1000);
        continue;
      }

      // Rate limited — each model has its own quota, so switch first;
      // only the last model waits and retries
      if (err.message?.startsWith('RATE_LIMIT:') && mi < MODELS.length - 1) {
        failures.push(`${model}: rate limited`);
        console.warn(`[COACH] ${model} rate limited, trying next model`);
        if (onStatus) onStatus(`${model} is at its limit — switching model…`);
        continue;
      }
      if (err.message?.startsWith('RATE_LIMIT:')) {
        const waitSec = err.retryDelay || 45;
        if (onStatus) onStatus(`Rate limited — waiting ${waitSec}s…`);
        for (let s = waitSec; s > 0; s--) {
          if (onStatus) onStatus(`Rate limited — retrying in ${s}s…`);
          await sleep(1000);
        }
        // Retry same model once after waiting
        try {
          return await callGemini(checkin, history, model, healthLog);
        } catch (retryErr) {
          if (retryErr.overloaded && mi < MODELS.length - 1) continue;
          if (retryErr.message?.startsWith('RATE_LIMIT:')) {
            throw new Error('Rate limit hit twice. Wait a minute and try again.');
          }
          throw retryErr;
        }
      }

      // Other errors — try next model on first failure
      if (mi < MODELS.length - 1) {
        failures.push(`${model}: ${err.message}`);
        console.warn(`[COACH] ${model} failed, trying next`, err);
        continue;
      }

      if (failures.length) {
        throw new Error(`${model}: ${err.message}\n\nEarlier attempts — ${failures.join(' · ')}`);
      }
      throw err;
    }
  }
}


// ── Saved workouts: build them from a trainer's program, a photo of
//    one, or a plain description ───────────────────────────────────

const WORKOUTS_SCHEMA = {
  type: 'OBJECT',
  properties: {
    workouts: {
      type: 'ARRAY',
      items: {
        type: 'OBJECT',
        properties: {
          name: { type: 'STRING' },
          kind: { type: 'STRING', enum: ['session', 'addon'] },
          days: { type: 'ARRAY', items: { type: 'STRING', enum: ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'] } },
          notes: { type: 'STRING' },
          exercises: {
            type: 'ARRAY',
            items: {
              type: 'OBJECT',
              properties: {
                name: { type: 'STRING' },
                sets: { type: 'INTEGER' },
                reps: { type: 'STRING' },
                weight: { type: 'STRING' },
                rest: { type: 'STRING' },
                notes: { type: 'STRING' },
              },
              required: ['name', 'sets', 'reps'],
            },
          },
        },
        required: ['name', 'kind', 'exercises'],
      },
    },
    message: { type: 'STRING' },
  },
  required: ['workouts'],
};

/**
 * Turn what the athlete gave us — a trainer's written program (pasted
 * text and/or a photo of it) or a description of what they want — into
 * saved-workout drafts for them to review. Nothing is saved here.
 * `image` = { mimeType, data (base64) }.
 * → { workouts: [{ name, kind, days: [0-6], notes, exercises }], message }
 */
export async function buildWorkouts({ text = '', image = null, source = 'me', history = [] }) {
  requireAIConsent();
  const apiKey = getApiKey();
  if (!apiKey && !cloudProActive()) throw new Error('Building workouts uses the AI coach, which needs COACH Pro — see Settings → COACH Pro.');
  const settings = getAISettings();
  const known = [...new Set(history.flatMap((s) => (s.plan?.exercises || []).map((e) => e?.name?.trim()).filter(Boolean)))].slice(0, 80);

  const userMsg = `Turn the athlete's input into saved workouts for their training app.

${source === 'trainer' ? "This is a program the athlete's personal trainer wrote. Transcribe it faithfully: keep every exercise, set, rep, weight, rest and note exactly as written — never add, drop or 'improve' anything. If something is illegible or ambiguous, make the most likely reading and mention it in \"message\"." : "If this is a written program, transcribe it faithfully. If it's a description of what they want (e.g. '20 minutes of core every day', 'upper body with dumbbells, 45 min'), design it: sensible exercises, sets, reps and rest for their goals, equipment and history."}

Rules:
- One workout per training day. A multi-day program (Day A/B/C, Monday/Wednesday…) becomes several workouts; put the weekdays in "days" ONLY when the input names them (or says "every day" → all seven).
- kind "addon" for a short routine meant to be added on top of sessions (core finisher, stretching, mobility, warm-up, "every day" habit); otherwise "session".
- name: short, e.g. "Upper A", "Leg day", "Daily core". Use the input's own day names when it has them.
- Exercise names: common English gym names. When the exercise is one of the athlete's KNOWN EXERCISES below, use that exact name so their progress links up. Expand abbreviations (DB → Dumbbell, BB → Barbell, RDL → Romanian Deadlift).
- reps: as written, e.g. "8-10", "12", "45s", "AMRAP". weight: as written, e.g. "20kg", "bodyweight", or "" if none. rest: e.g. "90s", "2 min", or "".
- notes: tempo, cues or instructions from the input, else "".
- "message": one short sentence for the athlete — what you built, plus anything you had to guess.

KNOWN EXERCISES: ${known.join(', ') || 'none yet'}
${(settings.equipment || '').trim() ? `EQUIPMENT & LIMITS: ${settings.equipment.trim()}` : ''}
${(settings.goals || '').trim() ? `GOALS: ${settings.goals.trim()}` : ''}

ATHLETE'S INPUT:
${text.trim() || '(see the attached photo)'}`;

  const parts = [{ text: userMsg }];
  if (image) parts.push({ inline_data: { mime_type: image.mimeType, data: image.data } });

  let lastErr;
  for (const model of MODELS.slice(0, 2)) {
    const startedAt = Date.now();
    try {
      const response = await geminiFetch('build', model, {
        method: 'POST',
        signal: AbortSignal.timeout(60000),
        headers: { 'Content-Type': 'application/json', 'X-goog-api-key': apiKey },
        body: JSON.stringify({
          system_instruction: { parts: [{ text: coachRules() }] },
          contents: [{ role: 'user', parts }],
          generationConfig: {
            maxOutputTokens: 6000,
            temperature: source === 'trainer' ? 0.2 : 0.6,
            responseMimeType: 'application/json',
            responseSchema: WORKOUTS_SCHEMA,
            ...(supportsThinkingLevel(model) ? { thinkingConfig: { thinkingLevel: 'low' } } : {}),
          },
        }),
      });
      if (!response.ok) {
        const body = await response.json().catch(() => ({}));
        throw new Error(body?.error?.message ? `Gemini (${response.status}): ${body.error.message}` : `status ${response.status}`);
      }
      const data = await response.json();
      const out = data.candidates?.[0]?.content?.parts?.filter((pt) => pt.text).map((pt) => pt.text).join('').trim();
      if (!out) throw new Error('The coach returned nothing — try again.');
      const parsed = JSON.parse(out);
      const DAYS = { Sun: 0, Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6 };
      const workouts = (parsed.workouts || [])
        .filter((w) => w?.exercises?.length)
        .map((w) => ({
          name: w.name || 'Workout',
          kind: w.kind === 'addon' ? 'addon' : 'session',
          days: (w.days || []).map((d) => DAYS[d]).filter((d) => d != null),
          notes: w.notes || '',
          exercises: w.exercises.map((e) => ({
            name: e.name || '',
            sets: Math.min(Math.max(parseInt(e.sets, 10) || 3, 1), 10),
            reps: String(e.reps || ''),
            weight: e.weight || '',
            rest: e.rest || '',
            notes: e.notes || '',
          })),
        }));
      if (!workouts.length) throw new Error(parsed.message || "The coach couldn't find a workout in that — add a bit more detail.");
      logEvent('ai_build_workouts', { model, source, image: !!image, latencyMs: Date.now() - startedAt, workouts: workouts.length });
      return { workouts, message: parsed.message || '' };
    } catch (e) {
      if (e.final) throw e;
      lastErr = e;
    }
  }
  throw lastErr;
}
