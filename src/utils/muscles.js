// ── The body picture: its shapes, and which muscles an exercise works ──
// One picture instead of a line of text. The iOS app's BodyMap.swift and
// Android's BodyMap.kt draw the same person from the same numbers, so a
// workout looks alike everywhere.
import { setLogged } from './helpers.js';
import { muscleGroupOf } from './stats.js';

/** What you'd say out loud — sore spots go to the coach as these words. */
const NAMES = {
  rearDelts: 'shoulders',
  shoulders: 'shoulders',
  traps: 'upper back',
  lats: 'back',
  lowerBack: 'lower back',
  obliques: 'sides',
};
export const spotName = (spot) => NAMES[spot] || spot;

// ── The drawing (100 wide, the body centred on x = 50) ──

const r2 = (n) => Math.round(n * 100) / 100;

/** A path is a list of [command, ...points]; `flip` mirrors it at x = 50. */
const toD = (cmds, flip) =>
  cmds
    .map(([c, ...pts]) => c + pts.map(([x, y]) => `${r2(flip ? 100 - x : x)} ${r2(y)}`).join(' '))
    .join('') + 'Z';

/** A closed smooth outline: (end point, control point) pairs. */
const shape = (start, curves) => [['M', start], ...curves.map(([end, control]) => ['Q', control, end])];

/** A limb: tapered, rounded at both ends, fuller on the way down. */
function limb(a, b, wa, wb, outer = 1.25, inner = 1.1) {
  const l = Math.hypot(b[0] - a[0], b[1] - a[1]);
  const d = [(b[0] - a[0]) / l, (b[1] - a[1]) / l];
  const n = [d[1], -d[0]]; // points outwards (x > 50 side)
  const m = [a[0] + (b[0] - a[0]) * 0.4, a[1] + (b[1] - a[1]) * 0.4];
  const wm = wa * 0.6 + wb * 0.4;
  const at = (o, w, along = 0) => [o[0] + n[0] * w + d[0] * along, o[1] + n[1] * w + d[1] * along];
  return [
    ['M', at(a, wa / 2)],
    ['Q', at(m, (wm / 2) * outer * 1.12), at(b, wb / 2)],
    ['Q', at(b, 0, wb * 0.55), at(b, -wb / 2)],
    ['Q', at(m, (-wm / 2) * inner * 1.12), at(a, -wa / 2)],
    ['Q', at(a, 0, -wa * 0.5), at(a, wa / 2)],
  ];
}

/** A circle or box as four curves, so mirroring stays one rule. */
const K = 0.5523;
const ellipse = (x, y, rx, ry) => [
  ['M', [x + rx, y]],
  ['C', [x + rx, y + ry * K], [x + rx * K, y + ry], [x, y + ry]],
  ['C', [x - rx * K, y + ry], [x - rx, y + ry * K], [x - rx, y]],
  ['C', [x - rx, y - ry * K], [x - rx * K, y - ry], [x, y - ry]],
  ['C', [x + rx * K, y - ry], [x + rx, y - ry * K], [x + rx, y]],
];
const box = (x, y, w, h, r) => [
  ['M', [x + r, y]],
  ['L', [x + w - r, y]],
  ['Q', [x + w, y], [x + w, y + r]],
  ['L', [x + w, y + h - r]],
  ['Q', [x + w, y + h], [x + w - r, y + h]],
  ['L', [x + r, y + h]],
  ['Q', [x, y + h], [x, y + h - r]],
  ['L', [x, y + r]],
  ['Q', [x, y], [x + r, y]],
];

const one = (spot, path, joint = false) => [{ spot, joint, d: toD(path) }];
/** Draws one side (x > 50) and mirrors it. */
const both = (spot, path, joint = false) => [
  { spot, joint, d: toD(path) },
  { spot, joint, d: toD(path, true) },
];

const head = one(null, ellipse(50, 13.5, 8.2, 10.5), true);
const neck = one('neck', shape([45.6, 23], [[[54.4, 23], [50, 26.5]], [[56.5, 31.5], [54.6, 29]], [[43.5, 31.5], [50, 34]], [[45.6, 23], [45.4, 29]]]), true);
const arm = [
  ...both('elbows', ellipse(79.8, 79, 3.7, 3.7), true),
  ...both('forearms', limb([80.2, 81], [85.4, 103.5], 7.8, 4.4, 1.75, 1.25)),
  ...both('wrists', limb([86.4, 107], [88, 115], 5.2, 3.4), true),
];
const deltoid = shape([66.2, 34.6], [[[79.4, 46], [78, 35]], [[76.6, 57], [80.4, 52.5]], [[69.6, 47], [71, 54]], [[66.2, 34.6], [67.4, 40]]]);
const upperArm = limb([74.4, 57.5], [79.2, 77], 8.2, 6.6, 1.5, 1.7);
const feet = both('ankles', shape([59, 191.4], [[[64.4, 191.4], [61.7, 190]], [[68.4, 199.6], [65.8, 196.6]], [[59.6, 200.6], [64.6, 202.4]], [[59, 191.4], [58.2, 196]]]), true);

export const FRONT = [
  ...head,
  ...neck,
  ...both('traps', shape([56, 29], [[[66, 33.6], [59.5, 32]], [[56, 34], [61, 33.4]], [[56, 29], [56.6, 31.5]]])),
  ...both('shoulders', deltoid),
  ...both('chest', shape([50.8, 37], [[[64.6, 36], [57.5, 34.2]], [[68.6, 48.4], [66.8, 41.4]], [[58, 57.2], [66.4, 56.8]], [[50.8, 53.8], [53, 57]], [[50.8, 37], [50.8, 45]]])),
  ...both('biceps', upperArm),
  ...arm,
  ...both('abs', box(50.8, 59, 7.4, 7.6, 2.2)),
  ...both('abs', box(50.8, 68, 7, 7.6, 2.2)),
  ...both('abs', shape([50.8, 77], [[[57.6, 77], [54.2, 76.4]], [[56.4, 91], [58, 85]], [[50.8, 96], [53.6, 95.6]], [[50.8, 77], [50.8, 86]]])),
  ...both('obliques', shape([59.6, 59.4], [[[67.6, 53], [64.4, 58]], [[65, 72], [67.4, 63]], [[67.2, 85], [64.8, 79]], [[58, 91], [62, 89.6]], [[59.6, 59.4], [59.6, 76]]])),
  ...both('hips', shape([57.6, 93], [[[68.4, 87], [64, 91.6]], [[70.4, 97], [70, 91.6]], [[52.2, 103.4], [60.4, 98.6]], [[57.6, 93], [55.6, 98]]]), true),
  ...both('quads', limb([65, 101.5], [65, 141.5], 11, 6.6, 1.75, 0.95)),
  ...both('quads', limb([55.6, 107], [58.2, 143.5], 8.2, 6.4, 0.95, 1.3)),
  ...both('knees', ellipse(61.7, 148.4, 4.6, 3.8), true),
  ...both('calves', shape([58, 154.6], [[[66, 154.6], [62, 152.6]], [[64.6, 187.4], [70.6, 167]], [[59.6, 187.4], [62, 189.4]], [[58, 154.6], [55.2, 168]]])),
  ...feet,
];

export const BACK = [
  ...head,
  ...neck,
  ...both('traps', shape([50.8, 30], [[[65.6, 34.6], [57, 33.6]], [[57.4, 44], [61, 39]], [[50.8, 62], [54.6, 52]], [[50.8, 30], [50.8, 46]]])),
  ...both('rearDelts', deltoid),
  ...both('triceps', upperArm),
  ...arm,
  ...both('lats', shape([59.6, 44.6], [[[68.6, 48.4], [64, 48.6]], [[65.8, 66], [70, 57]], [[57, 80.4], [63, 75]], [[52.4, 63.4], [53, 72]], [[59.6, 44.6], [56.6, 54]]])),
  ...both('lowerBack', shape([50.8, 66], [[[55.4, 81], [51.6, 74.4]], [[65, 77], [61, 80.6]], [[66.4, 86], [65, 82]], [[50.8, 91], [58, 87]], [[50.8, 66], [50.8, 78]]])),
  ...both('glutes', shape([50.8, 93.4], [[[66.8, 88.4], [58.6, 89]], [[70, 103], [71, 95]], [[58.4, 110.4], [67, 110.6]], [[50.8, 104], [52.4, 109.6]], [[50.8, 93.4], [50.8, 99]]])),
  ...both('hamstrings', limb([65, 113.4], [65.2, 142.5], 10, 6.2, 1.6, 0.95)),
  ...both('hamstrings', limb([56, 113.4], [58.4, 143.5], 7.6, 5.8, 0.95, 1.35)),
  ...both('knees', ellipse(61.7, 148.8, 4.4, 3), true),
  ...both('calves', limb([64.6, 155], [63.4, 177], 6.4, 3.6, 2.2, 0.95)),
  ...both('calves', limb([58.6, 155], [60, 175], 5.8, 3.6, 0.95, 1.9)),
  ...both('ankles', limb([61.8, 180], [61.8, 190], 5, 4), true),
  ...feet,
];

/** Which part of the drawing to show: [x, y, width, height]. */
export const WHOLE = [9, 1, 82, 202];

const FRONT_SPOTS = new Set(FRONT.map((p) => p.spot).filter(Boolean));

// ── Which muscles ──

const map = (side, main, helps = []) => ({ side, main, helps });

function work(name) {
  const n = String(name || '').toLowerCase();
  const has = (re) => re.test(n);
  switch (muscleGroupOf(name)) {
    case 'Chest':
      return map('front', ['chest'], ['shoulders']);
    case 'Shoulders':
      if (has(/rear|reverse/)) return map('back', ['rearDelts'], ['traps']);
      return map('front', ['shoulders'], has(/raise/) ? [] : ['traps']);
    case 'Back':
      if (has(/shrug/)) return map('back', ['traps']);
      if (has(/face pull/)) return map('back', ['rearDelts', 'traps']);
      if (has(/deadlift/)) return map('back', ['lowerBack', 'glutes'], ['hamstrings', 'traps', 'lats']);
      if (has(/back extension|hyperextension/)) return map('back', ['lowerBack'], ['glutes']);
      return map('back', ['lats'], ['traps', 'rearDelts']);
    case 'Legs':
      if (has(/calf|calves/)) return map('back', ['calves']);
      if (has(/curl|hamstring|nordic/)) return map('back', ['hamstrings']);
      if (has(/rdl|romanian|deadlift|swing/)) return map('back', ['hamstrings', 'glutes'], ['lowerBack']);
      if (has(/thrust|glute|bridge|abductor/)) return map('back', ['glutes'], ['hamstrings']);
      return map('front', ['quads'], has(/extension/) ? [] : ['calves']);
    case 'Core':
      return map('front', ['abs'], ['obliques']);
    case 'Arms':
      if (has(/tricep|pushdown|push[- ]?down|skull|kickback|extension/)) return map('back', ['triceps']);
      if (has(/forearm|wrist/)) return map('front', ['forearms']);
      return map('front', ['biceps'], ['forearms']);
    default:
      // the stats' rules only know a press by "bench" or "incline"; the
      // picture can still tell a flat, dumbbell or machine press
      if (has(/(flat|decline|dumbbell|db|barbell|machine|floor|smith).*press/)) return map('front', ['chest'], ['shoulders']);
      return null;
  }
}

const cache = new Map();

/** What an exercise works → { side, main, helps }; null for cardio and
 *  anything unknown (they get a figure). When the stats know the group
 *  that's the one used — the name only narrows it down within it, so a
 *  picture can't disagree with the charts. */
export function musclesOf(name) {
  const key = String(name || '');
  if (!cache.has(key)) {
    if (cache.size > 500) cache.clear();
    cache.set(key, work(key));
  }
  return cache.get(key);
}

/** What a session trained: once it's finished, only the exercises you logged
 *  (all of them when nothing was ticked); before that, the whole plan. */
export function trainedNames(s) {
  const all = (s.plan?.exercises || []).map((e) => e.name);
  const did = s.finished ? all.filter((_, i) => (s.log?.[i] || []).some(setLogged)) : [];
  return did.length ? did : all;
}

/** A whole session: everything its exercises work, on both sides. */
export function musclesOfSession(names) {
  const main = new Set();
  const helps = new Set();
  for (const n of names) {
    const m = musclesOf(n);
    if (!m) continue;
    m.main.forEach((s) => main.add(s));
    m.helps.forEach((s) => helps.add(s));
  }
  // the two shoulder drawings are the same muscle seen from each side
  if (main.has('shoulders') || main.has('rearDelts')) main.add('shoulders').add('rearDelts');
  return { main: [...main], helps: [...helps].filter((s) => !main.has(s)) };
}

const GROUPS = {
  Chest: ['chest'],
  Shoulders: ['shoulders', 'rearDelts'],
  Back: ['lats', 'traps', 'lowerBack'],
  Legs: ['quads', 'hamstrings', 'glutes', 'calves'],
  Core: ['abs', 'obliques'],
  Arms: ['biceps', 'triceps', 'forearms'],
};
/** The spots of one of the stats' seven groups. */
export const musclesOfGroup = (group) => GROUPS[group] || [];

/** The side that shows more of what a session works. */
export const betterSide = (main) => {
  const onFront = main.filter((s) => FRONT_SPOTS.has(s)).length;
  return main.length - onFront > onFront ? 'back' : 'front';
};

const LOWER = new Set(['quads', 'hamstrings', 'calves', 'glutes']);
/** Zoomed in on the half of the body that matters. */
export const cropFor = (m) => (m.main.every((s) => LOWER.has(s)) ? [0, 84, 100, 118] : [0, 1, 100, 108]);

const COLOR = 'var(--amber)';
/** What an exercise is for lit fully, what helps a darker step of the same
 *  colour (solid, so overlapping shapes leave no seam) → { spot: color }. */
export function litColors(main, helps = [], color = COLOR) {
  const out = {};
  for (const s of helps) out[s] = `color-mix(in srgb, var(--bg-input), ${color} 52%)`;
  for (const s of main) out[s] = color;
  return out;
}

/** Material Symbols' people, for what the body picture can't show. */
export function figureFor(name, sessionType) {
  const n = `${name || ''} ${sessionType || ''}`.toLowerCase();
  const has = (re) => re.test(n);
  if (has(/stretch|mobility|yoga|pose|pigeon|foam|cat[- ]?cow|opener|cobra/)) return 'self_improvement';
  if (has(/bike|cycl|\bride\b|spin/)) return 'directions_bike';
  if (has(/hik|ruck/)) return 'hiking';
  if (has(/walk/)) return 'directions_walk';
  if (has(/stair|step/)) return 'stairs';
  if (has(/elliptical|cross[- ]?trainer/)) return 'nordic_walking';
  if (has(/\brow|\berg\b/)) return 'rowing';
  if (has(/swim/)) return 'pool';
  if (has(/rope/)) return 'sports_gymnastics';
  if (has(/run|jog|sprint|treadmill/)) return 'directions_run';
  if (has(/cardio/)) return 'cardio_load';
  return 'exercise';
}

// ── Sore spots as words ("chest, lower back") ──

export const spotWords = (text) =>
  String(text || '')
    .split(',')
    .map((w) => w.trim().toLowerCase())
    .filter(Boolean);

export function toggleWord(word, text) {
  const w = spotWords(text);
  return (w.includes(word) ? w.filter((x) => x !== word) : [...w, word]).join(', ');
}
