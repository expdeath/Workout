import React, { useState, useEffect, useRef } from 'react';
import ActionSheet from '../components/ActionSheet';
import Icon from '../components/Icon';
import { BarIcon, Caption, Face, IconStat, InfoButton } from '../components/Pictures';
import { BodyWorks, ExercisePicture } from '../components/BodyMap';
import { figureFor } from '../utils/muscles';
import { fmtSet, setLogged, plateBreakdown, parsePlates, DEFAULT_BAR_KG } from '../utils/helpers';
import { lastPerformance, suggestNextWeight, recoveryCaution, logMode } from '../utils/stats';
import { intensifyWorkout } from '../api/gemini';
import { getAllHealth, getMedia, putMedia, deleteMedia } from '../db/db';
import { getAISettings, setAISettings, getPrefs } from '../utils/storage';

// per-set effort tap cycles through these; '' means not rated
const EFFORTS = ['', 'easy', 'good', 'grind'];
const EFFORT_MOOD = { easy: 1, good: 0, grind: -1 };

/** "90s" → 90 · "2min" → 120 · "1-2min" → 120 · fallback 90 */
function parseRestSeconds(rest) {
  const m = String(rest || '').match(/(\d+)(?:\s*-\s*(\d+))?\s*(s|sec|m|min)?/i);
  if (!m) return 90;
  const n = Number(m[2] || m[1]);
  const unit = (m[3] || 's').toLowerCase();
  const secs = unit.startsWith('m') ? n * 60 : n;
  return Math.min(Math.max(secs, 15), 600);
}

export default function Workout({ t, history = [], updateSet, swapExercise, renameExercise, applyHarder, removeExercise, adjustSets, onCancelSession, onCoach, onBack, onFinish }) {
  const p = t.plan;

  // per-exercise ⋯ menu, shown as a bottom action sheet:
  // null | { exI, mode: 'menu' | 'swap' | 'remove' }
  const [sheet, setSheet] = useState(null);
  // "discard the whole session?" confirm, opened from the header ✕ ('top')
  const [confirmCancel, setConfirmCancel] = useState(null);
  // exercises whose tip (last time + the coach's note) is open
  const [tips, setTips] = useState([]);

  const cancelConfirm = (
    <div className="remove-confirm" style={{ marginTop: 10 }}>
      <span>
        {t.log.some((ex) => ex.some(setLogged)) ? 'Discard it, with the sets you logged?' : 'Discard this session?'}
      </span>
      <button className="remove-confirm__yes" onClick={onCancelSession}>
        Discard
      </button>
      <button className="remove-confirm__no" onClick={() => setConfirmCancel(null)}>
        Keep
      </button>
    </div>
  );

  // index of the exercise with the plate breakdown open, or null
  const [platesFor, setPlatesFor] = useState(null);
  const gym = getAISettings();
  const barKg = Number(gym.barKg) || DEFAULT_BAR_KG;
  const plates = parsePlates(gym.plates) || undefined;

  // ── Cue notes: persistent per-exercise "note to self" cards ──
  // Keyed by lowercased exercise name; saved with the AI settings so
  // they survive re-planning, sync with backups, and reach the coach.
  const [cues, setCues] = useState(() => getAISettings().cueNotes || {});
  const [editingCue, setEditingCue] = useState(null); // exercise index or null
  const [cueDraft, setCueDraft] = useState('');
  const cueKey = (name) => String(name || '').trim().toLowerCase();
  const saveCue = (name) => {
    const next = { ...cues };
    const text = cueDraft.trim().slice(0, 200);
    if (text) next[cueKey(name)] = text;
    else delete next[cueKey(name)];
    setCues(next);
    setAISettings({ cueNotes: next });
    setEditingCue(null);
  };

  // ── Per-exercise form photo/clip (device-local, next to the cue) ──
  const [media, setMedia] = useState({}); // cueKey → { url, type }
  const [viewer, setViewer] = useState(null); // { url, type } or null
  const fileRef = useRef(null);
  const fileForRef = useRef(null); // exercise name awaiting a file pick
  useEffect(() => {
    let urls = [];
    let dead = false;
    (async () => {
      const next = {};
      for (const ex of p.exercises || []) {
        const rec = await getMedia(cueKey(ex.name)).catch(() => null);
        if (rec?.blob) {
          const url = URL.createObjectURL(rec.blob);
          urls.push(url);
          next[cueKey(ex.name)] = { url, type: rec.type || '' };
        }
      }
      if (!dead) setMedia(next);
    })();
    return () => {
      dead = true;
      urls.forEach((u) => URL.revokeObjectURL(u));
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [(p.exercises || []).map((e) => e.name).join('|')]);

  const onMediaFile = async (e) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    const name = fileForRef.current;
    if (!file || !name) return;
    if (file.size > 60 * 1024 * 1024) {
      alert('That file is over 60MB — record a shorter clip.');
      return;
    }
    const key = cueKey(name);
    await putMedia(key, file, file.type).catch(() => {});
    setMedia((m) => {
      if (m[key]?.url) URL.revokeObjectURL(m[key].url);
      return { ...m, [key]: { url: URL.createObjectURL(file), type: file.type } };
    });
  };

  const removeMedia = async (name) => {
    const key = cueKey(name);
    await deleteMedia(key).catch(() => {});
    setMedia((m) => {
      if (m[key]?.url) URL.revokeObjectURL(m[key].url);
      const next = { ...m };
      delete next[key];
      return next;
    });
  };

  // ── Custom swap: type what you actually did instead ──
  const [swapDraft, setSwapDraft] = useState('');
  const saveSwap = (exI) => {
    const name = swapDraft.trim();
    if (name) renameExercise?.(exI, name);
    setSheet(null);
  };

  // ── "Make it harder" panel ──
  // null = closed · {loading, caution} = fetching · {caution, options, applied, error}
  const [harder, setHarder] = useState(null);

  async function openHarder() {
    const healthLog = await getAllHealth().catch(() => []);
    // gentle data-driven reminder, shown instantly while the AI thinks
    const caution = recoveryCaution(t.checkin, history, healthLog);
    setHarder({ loading: true, caution });
    try {
      const res = await intensifyWorkout(t, history, healthLog);
      setHarder({
        caution: caution || res.note || null,
        options: res.options || [],
        applied: [],
      });
    } catch (e) {
      console.warn('[COACH] intensify failed', e);
      setHarder({
        caution,
        options: [],
        applied: [],
        error: e.final ? e.message : 'Couldn’t reach the coach — try again in a moment.',
      });
    }
  }

  const harderLabel = (o) => {
    const ex = o.exercise;
    if (o.kind === 'add') return `Add ${ex.name} — ${ex.sets}×${ex.reps}${ex.suggestedWeight ? ` @ ${ex.suggestedWeight}` : ''}`;
    if (o.kind === 'extraSet') return `One more set of ${o.target}`;
    return `Swap ${o.target} → ${ex.name} — ${ex.sets}×${ex.reps}${ex.suggestedWeight ? ` @ ${ex.suggestedWeight}` : ''}`;
  };
  const score = parseInt(p.recoveryScore, 10); // none when the coach didn't write it
  const scoreColor = score >= 70 ? 'var(--green)' : score >= 45 ? 'var(--amber-text)' : 'var(--red)';
  const totalSets = t.log.reduce((a, ex) => a + ex.length, 0);
  const doneSets = t.log.reduce(
    (a, ex) => a + ex.filter((s) => s.done).length,
    0
  );

  // ── Rest timer ──
  const [timer, setTimer] = useState(null); // { endsAt, total, exName }
  const [now, setNow] = useState(Date.now());
  const audioRef = useRef(null);
  const firedRef = useRef(false);
  const wakeRef = useRef(null);

  // Screen wake lock: a locked iPhone suspends web JS entirely, so we
  // keep the screen awake while a rest timer runs — the countdown and
  // buzz then always fire. Released as soon as the timer ends.
  const acquireWake = async () => {
    if (!getPrefs().keepAwake) return; // Settings → Alerts & reports
    try {
      wakeRef.current = await navigator.wakeLock?.request('screen');
    } catch { /* low battery / unsupported — timer still works on-screen */ }
  };
  const releaseWake = () => {
    try {
      wakeRef.current?.release();
    } catch { /* already released */ }
    wakeRef.current = null;
  };

  // wake locks drop when the app is hidden — re-grab on return if resting
  useEffect(() => {
    const onVisible = () => {
      if (document.visibilityState === 'visible' && timer) acquireWake();
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      document.removeEventListener('visibilitychange', onVisible);
      releaseWake();
    };
  }, [timer]);

  useEffect(() => {
    if (!timer) return;
    const iv = setInterval(() => setNow(Date.now()), 250);
    return () => clearInterval(iv);
  }, [timer]);

  const remaining = timer ? Math.ceil((timer.endsAt - now) / 1000) : 0;

  useEffect(() => {
    if (!timer || remaining > 0 || firedRef.current) return;
    firedRef.current = true;
    const prefs = getPrefs();
    try {
      if (prefs.restVibrate) navigator.vibrate?.([200, 100, 200]);
      const ctx = prefs.restSound ? audioRef.current : null;
      if (ctx) {
        [0, 0.25].forEach((delay) => {
          const osc = ctx.createOscillator();
          const gain = ctx.createGain();
          osc.frequency.value = 880;
          gain.gain.setValueAtTime(0.15, ctx.currentTime + delay);
          gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + delay + 0.18);
          osc.connect(gain).connect(ctx.destination);
          osc.start(ctx.currentTime + delay);
          osc.stop(ctx.currentTime + delay + 0.2);
        });
      }
    } catch { /* audio is best-effort */ }
    // switched to another app? send a real notification
    if (prefs.restNotify && document.hidden && typeof Notification !== 'undefined' && Notification.permission === 'granted') {
      navigator.serviceWorker?.ready
        .then((reg) => reg.showNotification('⏱ Rest over — GO', {
          body: `Next set: ${timer.exName}`,
          tag: 'rest-timer',
        }))
        .catch(() => {});
    }
    const clear = setTimeout(() => {
      setTimer(null);
      releaseWake();
    }, 4000);
    return () => clearTimeout(clear);
  }, [timer, remaining]);

  const toggleSet = (exI, setI, set) => {
    const turningOn = !set.done;
    updateSet(exI, setI, 'done', !set.done);
    if (!turningOn) return;
    // The tap is our user gesture — set up audio now so the buzz can play later
    try {
      if (!audioRef.current) {
        const Ctor = window.AudioContext || window.webkitAudioContext;
        if (Ctor) audioRef.current = new Ctor();
      }
      audioRef.current?.resume?.();
    } catch { /* no audio */ }
    const ex = p.exercises[exI];
    const secs = parseRestSeconds(ex?.rest);
    firedRef.current = false;
    setTimer({ endsAt: Date.now() + secs * 1000, total: secs, exName: ex?.name });
    acquireWake();
    // one-time ask, from this tap's user gesture (installed app only)
    if (getPrefs().restNotify && typeof Notification !== 'undefined' && Notification.permission === 'default') {
      Notification.requestPermission().catch(() => {});
    }
  };

  const fmtClock = (s) => `${Math.floor(Math.max(s, 0) / 60)}:${String(Math.max(s, 0) % 60).padStart(2, '0')}`;

  return (
    <div className="screen screen--slide-in">
      <header className="header" style={{ paddingBottom: 0 }}>
        <button className="icon-btn icon-btn--back" aria-label="Home" onClick={onBack}>
          <Icon name="back" size={24} />
        </button>
        <span className={'sets-counter' + (totalSets && doneSets === totalSets ? ' sets-counter--done' : '')}>
          {doneSets}/{totalSets} sets
        </span>
        <span style={{ display: 'flex' }}>
          <button className="icon-btn" aria-label="Ask the coach" onClick={onCoach}>
            <BarIcon icon="chat" word="Coach" />
          </button>
          <button
            className="icon-btn"
            aria-label="Cancel this session"
            onClick={() => setConfirmCancel(confirmCancel === 'top' ? null : 'top')}
          >
            <BarIcon icon="x" word="Cancel" />
          </button>
        </span>
      </header>

      {confirmCancel === 'top' && cancelConfirm}

      {/* what today is: its name, the muscles it works, how long and how
          recovered you are; the coach's reasoning waits behind the brain */}
      <div className="wo-overview">
        <div style={{ flex: 1, minWidth: 0 }}>
          <h1 className="h1 h1--accent">{p.sessionType.toUpperCase()}</h1>
          <div className="stats-wrap" style={{ marginTop: 6 }}>
            {score >= 0 && <IconStat icon="favorite" value={score} label="Recovery" word="recovery" tint={scoreColor} color={scoreColor} size={15} />}
            {p.estTimeMin > 0 && <IconStat icon="time" value={p.estTimeMin} label="Minutes" word="min" size={15} />}
            {p.reasoning && <InfoButton text={p.reasoning} label="Why this session" icon="coach" word="why" color="var(--amber-text)" />}
          </div>
        </div>
        <BodyWorks names={(p.exercises || []).map((e) => e.name)} height={124} />
      </div>

      {p.concerns && (
        <div className="card step-card">
          <Icon name="alert" size={22} fill style={{ color: 'var(--amber)' }} />
          <Clamped text={p.concerns} />
        </div>
      )}
      {p.warmup?.length > 0 && <Step figure={figureFor(p.warmup.join(' '), 'cardio')} lines={p.warmup} spoken="Warm-up" />}

      {(() => {
        // Per-exercise context: how it's logged (kg×reps / min·km /
        // tick-off), history, suggestions, plate-math target.
        const exMeta = (exI) => {
          const ex = p.exercises[exI];
          const mode = logMode(ex.name, p.sessionType);
          const lastPerf = lastPerformance(history, ex.name);
          const suggest = mode !== 'strength' ? null : suggestNextWeight(lastPerf, ex.reps);
          const sets = t.log[exI] || [];
          const typed = [...sets].reverse().find((s) => parseFloat(s.weight) > 0);
          const plateTarget =
            mode !== 'strength'
              ? null
              : parseFloat(typed?.weight) || suggest || parseFloat(ex.suggestedWeight) || null;
          // every set ticked: its picture turns green
          return { ex, exI, mode, lastPerf, suggest, plateTarget, done: sets.length > 0 && sets.every((x) => x.done) };
        };

        const dot = (color) => (
          <span
            style={{
              width: 8,
              height: 8,
              borderRadius: 4,
              background: color,
              flexShrink: 0,
              marginRight: 8,
              display: 'inline-block',
            }}
          />
        );

        const renderHeader = (m, dotColor, paired) => {
          const { ex, exI, mode, lastPerf, suggest, plateTarget, done } = m;
          const photo = editingCue !== exI && media[cueKey(ex.name)];
          const lastSets = lastPerf?.sets.map(fmtSet).join('  ');
          const hasTip = !!lastSets || !!ex.notes || (!paired && !!ex.superset);
          const tipOpen = tips.includes(exI);
          const plateInfo =
            platesFor === exI ? plateBreakdown(plateTarget, barKg, plates) : null;
          const tryWeight = suggest
            ? `${suggest}kg`
            : mode === 'strength' && ex.suggestedWeight
            ? ex.suggestedWeight
            : null;
          return (
            <div key={`h${exI}`}>
              {/* the muscles it works (or your own form photo), what to do and
                  the weight to try; last time and the coach's note open with
                  the ⓘ, the rest is in ⋯ */}
              <div className="ex-head">
                {photo ? (
                  <button className="media-thumb" aria-label={`Form reference for ${ex.name}`} onClick={() => setViewer(photo)}>
                    {photo.type.startsWith('video') ? <video src={photo.url} muted playsInline preload="metadata" /> : <img src={photo.url} alt="" />}
                    {photo.type.startsWith('video') && <span className="media-thumb__icon"><Icon name="play_arrow" size={24} fill /></span>}
                  </button>
                ) : (
                  <ExercisePicture name={ex.name} sessionType={mode === 'check' ? 'stretch' : undefined} size={60} done={done} />
                )}
                <div style={{ flex: 1, minWidth: 0 }}>
                  <div className="row-between" style={{ alignItems: 'flex-start', gap: 6 }}>
                    <div className="ex-name">
                      {dotColor ? dot(dotColor) : null}
                      {ex.name}
                    </div>
                    <button
                      className="icon-btn"
                      style={{ width: 32, height: 26 }}
                      aria-label={`Options for ${ex.name}`}
                      onClick={() => setSheet({ exI, mode: 'menu' })}
                    >
                      <Icon name="more" size={22} />
                    </button>
                  </div>
                  <div className="stats-wrap" style={{ marginTop: 6 }}>
                    <b className="ex-dose">{ex.sets} × {ex.reps}</b>
                    {tryWeight && (
                      <span className="try-pill" role="img" aria-label={`Try ${tryWeight}`}>
                        {suggest && lastPerf ? <Icon name="arrow_upward" size={14} /> : null}{tryWeight}
                      </span>
                    )}
                    {ex.rest && parseInt(ex.rest, 10) !== 0 && <IconStat icon="rest" value={ex.rest} label="Rest" word="rest" />}
                    {ex.rpe && <IconStat icon="effort" value={ex.rpe} label="RPE" word="effort" />}
                    {plateTarget ? (
                      <SmallIcon icon="weight" word="plates" on={platesFor === exI} label={`Plate breakdown for ${plateTarget}kg`} onClick={() => setPlatesFor(platesFor === exI ? null : exI)} />
                    ) : null}
                    {hasTip && (
                      <SmallIcon icon="info" word="tips" on={tipOpen} label={`Tip for ${ex.name}`} onClick={() => setTips(tipOpen ? tips.filter((x) => x !== exI) : [...tips, exI])} />
                    )}
                  </div>
                </div>
              </div>
              {plateInfo && (
                <div className="plate-line">
                  {plateInfo.perSide.length
                    ? `${plateTarget}kg → ${plateInfo.bar}kg bar + ${plateInfo.perSide.join(' + ')} per side`
                    : `${plateTarget}kg → bar only (${plateInfo.bar}kg${
                        plateTarget < plateInfo.bar ? ' — lighter than the bar' : ''
                      })`}
                  {plateInfo.perSide.length && !plateInfo.exact
                    ? ` · closest load ${plateInfo.loaded}kg`
                    : ''}
                </div>
              )}
              {tipOpen && hasTip && (
                <div className="ex-tips">
                  {lastSets && <span role="img" aria-label={`Last time: ${lastSets}`}><Icon name="history" size={18} /> {lastSets}</span>}
                  {ex.notes && <span style={{ color: 'var(--text-body)' }}><Icon name="coach" size={18} /> {ex.notes}</span>}
                  {!paired && ex.superset && <span style={{ color: 'var(--green)' }}><Icon name="link" size={18} /> Superset {ex.superset}</span>}
                </div>
              )}
              {editingCue === exI ? (
                <div>
                  <textarea
                    className="input textarea"
                    style={{ minHeight: 60, marginTop: 8 }}
                    placeholder="Note to self, e.g. seat height 4"
                    value={cueDraft}
                    onChange={(e) => setCueDraft(e.target.value)}
                  />
                  <div style={{ display: 'flex', gap: 8, marginTop: 8, flexWrap: 'wrap' }}>
                    <button className="chip chip-on" onClick={() => saveCue(ex.name)}>
                      Save
                    </button>
                    <button
                      className="chip"
                      onClick={() => {
                        fileForRef.current = ex.name;
                        fileRef.current?.click();
                      }}
                    >
                      {media[cueKey(ex.name)] ? 'Replace' : 'Add'} photo
                    </button>
                    {media[cueKey(ex.name)] && (
                      <button className="chip" onClick={() => removeMedia(ex.name)}>
                        Remove photo
                      </button>
                    )}
                    <button className="chip" onClick={() => setEditingCue(null)}>
                      Cancel
                    </button>
                  </div>
                  <p className="local-only"><Icon name="lock" size={14} fill /> Photos stay on this device</p>
                </div>
              ) : cues[cueKey(ex.name)] ? (
                <p
                  className="body cue-note"
                  onClick={() => {
                    setCueDraft(cues[cueKey(ex.name)]);
                    setEditingCue(exI);
                  }}
                >
                  <Icon name="edit" size={16} /> {cues[cueKey(ex.name)]}
                </p>
              ) : null}
            </div>
          );
        };

        const renderRow = (m, setI, dotColor) => {
          const { ex, exI, mode, lastPerf, suggest } = m;
          const set = t.log[exI]?.[setI];
          if (!set) return null;
          return (
            <div key={`${exI}-${setI}`} className="set-row">
              {dotColor ? dot(dotColor) : null}
              <button
                className={'set-chk' + (set.done ? ' set-chk-on' : '')}
                aria-label={set.done ? `Set ${setI + 1} done` : `Set ${setI + 1}`}
                aria-pressed={!!set.done}
                onClick={() => toggleSet(exI, setI, set)}
              >
                {set.done ? '✓' : setI + 1}
              </button>
              {mode === 'check' ? (
                <span
                  className="set-x"
                  style={{ flex: 1, fontSize: 13.5 }}
                  onClick={() => toggleSet(exI, setI, set)}
                >
                  {ex.reps}
                </span>
              ) : mode === 'cardio' ? (
                <>
                  <input
                    className="set-input"
                    inputMode="decimal"
                    placeholder={lastPerf?.sets?.[setI]?.time || 'min'}
                    value={set.time || ''}
                    onChange={(e) => updateSet(exI, setI, 'time', e.target.value)}
                  />
                  <span className="set-x">min</span>
                  <input
                    className="set-input"
                    inputMode="decimal"
                    placeholder={lastPerf?.sets?.[setI]?.dist || 'km'}
                    value={set.dist || ''}
                    onChange={(e) => updateSet(exI, setI, 'dist', e.target.value)}
                  />
                  <span className="set-x">km</span>
                </>
              ) : (
                <>
                  <input
                    className="set-input"
                    inputMode="decimal"
                    placeholder={
                      suggest ? String(suggest) : lastPerf?.sets?.[setI]?.weight || 'kg'
                    }
                    value={set.weight}
                    onChange={(e) => updateSet(exI, setI, 'weight', e.target.value)}
                  />
                  <span className="set-x">×</span>
                  <input
                    className="set-input"
                    inputMode="numeric"
                    placeholder={lastPerf?.sets?.[setI]?.reps || 'reps'}
                    value={set.reps}
                    onChange={(e) => updateSet(exI, setI, 'reps', e.target.value)}
                  />
                </>
              )}
              {mode !== 'check' && (
                // how it felt, as a face (easy · good · grind), once the set is
                // ticked — its space stays reserved
                <button
                  className="set-face"
                  style={set.done || set.effort ? undefined : { visibility: 'hidden' }}
                  aria-label={`Effort for set ${setI + 1}: ${set.effort || 'not rated'}`}
                  onClick={() =>
                    updateSet(
                      exI,
                      setI,
                      'effort',
                      EFFORTS[(EFFORTS.indexOf(set.effort || '') + 1) % EFFORTS.length]
                    )
                  }
                >
                  <Face mood={EFFORT_MOOD[set.effort] ?? 0} size={28} blank={!set.effort} />
                </button>
              )}
            </div>
          );
        };

        // Superset flow: two exercises sharing a letter merge into one
        // card with rows interleaved A1 B1 A2 B2 — tick straight down,
        // no scrolling between cards.
        const renderedIdx = new Set();
        const cards = [];
        (p.exercises || []).forEach((ex, exI) => {
          if (renderedIdx.has(exI)) return;
          const partnerI = ex.superset
            ? p.exercises.findIndex((e, i2) => i2 !== exI && e?.superset === ex.superset)
            : -1;
          if (partnerI > exI) {
            renderedIdx.add(exI);
            renderedIdx.add(partnerI);
            const a = exMeta(exI);
            const b = exMeta(partnerI);
            const rounds = Math.max((t.log[exI] || []).length, (t.log[partnerI] || []).length);
            const rows = [];
            for (let r = 0; r < rounds; r++) {
              rows.push(renderRow(a, r, 'var(--green)'));
              rows.push(renderRow(b, r, 'var(--amber)'));
            }
            cards.push(
              <div key={`ss-${exI}`} className="ex-card card--animate">
                {renderHeader(a, 'var(--green)', true)}
                {/* the two are done back to back */}
                <div className="superset-link" role="img" aria-label={`Superset ${ex.superset}`}>
                  <Icon name="link" size={17} /> <Caption color="inherit">superset</Caption>
                </div>
                {renderHeader(b, 'var(--amber)', true)}
                <div className="sets-list">{rows}</div>
              </div>
            );
          } else {
            renderedIdx.add(exI);
            const m = exMeta(exI);
            cards.push(
              <div key={exI} className="ex-card card--animate">
                {renderHeader(m, null, false)}
                <div className="sets-list">
                  {(t.log[exI] || []).map((set, setI) => renderRow(m, setI, null))}
                </div>
              </div>
            );
          }
        });
        return cards;
      })()}

      {p.cardio && (p.cardio.desc || p.cardio.duration) && (
        <Step figure={figureFor(p.cardio.desc, 'cardio')} lines={[p.cardio.desc, p.cardio.duration].filter(Boolean)} spoken="Cardio" />
      )}
      {p.cooldown?.length > 0 && <Step figure="self_improvement" lines={p.cooldown} spoken="Cool-down" />}

      {!harder && (
        <button className="harder-btn" aria-label="Make it harder" onClick={openHarder}>
          <Icon name="flame" size={21} fill /> Harder
        </button>
      )}

      {harder && (
        <div className="card card--animate">
          <div className="row-between">
            <span role="img" aria-label="Push harder"><Icon name="flame" size={24} fill style={{ color: 'var(--amber)' }} /></span>
            <button className="icon-btn" style={{ height: 28 }} aria-label="Close" onClick={() => setHarder(null)}>
              <Icon name="x" size={18} />
            </button>
          </div>

          {harder.caution && <p className="harder-note">{harder.caution}</p>}

          {harder.loading && (
            <div className="spinner" role="status" aria-label="Picking upgrades" />
          )}

          {harder.error && <p className="body body--warn">{harder.error}</p>}

          {(harder.options || []).map((o, i) => {
            const done = harder.applied?.includes(i);
            return (
              <div key={i} className="harder-opt">
                <ExercisePicture name={o.exercise?.name || o.target || ''} size={40} />
                <div style={{ flex: 1, minWidth: 0 }}>
                  <div className="body">{harderLabel(o)}</div>
                  {o.why && <div className="harder-why">{o.why}</div>}
                </div>
                <button
                  className="icon-btn"
                  aria-label={done ? 'Added' : 'Add it'}
                  style={{ color: done ? 'var(--muted)' : 'var(--green)' }}
                  disabled={done}
                  onClick={() => {
                    if (applyHarder?.(o)) {
                      setHarder((h) => ({ ...h, applied: [...(h.applied || []), i] }));
                    }
                  }}
                >
                  <Icon name={done ? 'check_circle' : 'add_circle'} size={27} fill={done} />
                </button>
              </div>
            );
          })}

          {!harder.loading && !harder.error && !(harder.options || []).length && (
            <p className="body" style={{ color: 'var(--muted)' }}>
              Nothing to add today — finish strong.
            </p>
          )}
        </div>
      )}

      <button className="big-btn" onClick={onFinish}>
        Finish session
      </button>

      <div style={{ height: timer ? 84 : 24 }} />

      {sheet && (() => {
        const ex = p.exercises[sheet.exI];
        if (!ex) return null;
        const rows = t.log[sheet.exI] || [];
        const canDrop = rows.length > 1 && !setLogged(rows[rows.length - 1]);
        return (
          <ActionSheet title={<span className="ex-cell"><ExercisePicture name={ex.name} size={44} /> {ex.name}</span>} label={ex.name} onClose={() => setSheet(null)}>
            {sheet.mode === 'menu' && (
              <>
                {ex.alt && (
                  <button
                    className="action-sheet__item action-sheet__item--green"
                    onClick={() => {
                      setSheet(null);
                      swapExercise(sheet.exI);
                    }}
                  >
                    <Icon name="swap" /> Swap to {ex.alt}
                  </button>
                )}
                <button
                  className="action-sheet__item action-sheet__item--green"
                  onClick={() => {
                    setSwapDraft('');
                    setSheet({ ...sheet, mode: 'swap' });
                  }}
                >
                  <Icon name="note" /> Did something else…
                </button>
                <a
                  className="action-sheet__item"
                  style={{ textDecoration: 'none' }}
                  href={`https://www.youtube.com/results?search_query=${encodeURIComponent(
                    `how to ${ex.name} proper form`
                  )}`}
                  target="_blank"
                  rel="noopener noreferrer"
                  onClick={() => setSheet(null)}
                >
                  <Icon name="play" /> How-to video
                </a>
                <button
                  className="action-sheet__item"
                  onClick={() => {
                    setSheet(null);
                    adjustSets?.(sheet.exI, +1);
                  }}
                >
                  <Icon name="plus" /> Add set
                </button>
                <button
                  className="action-sheet__item"
                  disabled={!canDrop}
                  onClick={() => {
                    setSheet(null);
                    adjustSets?.(sheet.exI, -1);
                  }}
                >
                  <Icon name="minus" /> Remove set
                </button>
                <button
                  className="action-sheet__item"
                  onClick={() => {
                    setCueDraft(cues[cueKey(ex.name)] || '');
                    setEditingCue(sheet.exI);
                    setSheet(null);
                  }}
                >
                  <Icon name="note" /> {cues[cueKey(ex.name)] ? 'Edit note' : 'Note or photo'}
                </button>
                <button
                  className="action-sheet__item action-sheet__item--danger"
                  onClick={() => setSheet({ ...sheet, mode: 'remove' })}
                >
                  <Icon name="trash" /> Remove exercise
                </button>
              </>
            )}

            {sheet.mode === 'swap' && (
              <>
                <input
                  className="input"
                  aria-label="What did you do instead?"
                  placeholder="What did you do instead?"
                  value={swapDraft}
                  autoFocus
                  onChange={(e) => setSwapDraft(e.target.value.slice(0, 60))}
                  onKeyDown={(e) => e.key === 'Enter' && saveSwap(sheet.exI)}
                />
                <button
                  className="action-sheet__go"
                  disabled={!swapDraft.trim()}
                  onClick={() => saveSwap(sheet.exI)}
                >
                  Swap it in
                </button>
              </>
            )}

            {sheet.mode === 'remove' && (
              <>
                {rows.some(setLogged) && <p className="action-sheet__note"><Icon name="alert" size={18} /> Its logged sets go too.</p>}
                <button
                  className="action-sheet__go action-sheet__go--danger"
                  onClick={() => {
                    setSheet(null);
                    removeExercise?.(sheet.exI);
                  }}
                >
                  Remove exercise
                </button>
              </>
            )}
          </ActionSheet>
        );
      })()}

      <input
        ref={fileRef}
        type="file"
        accept="image/*,video/*"
        style={{ display: 'none' }}
        onChange={onMediaFile}
      />

      {viewer && (
        <div className="media-viewer" onClick={() => setViewer(null)}>
          {viewer.type.startsWith('video') ? (
            <video src={viewer.url} controls autoPlay playsInline onClick={(e) => e.stopPropagation()} />
          ) : (
            <img src={viewer.url} alt="Form reference" />
          )}
          <button className="media-viewer__close" aria-label="Close photo" onClick={() => setViewer(null)}>
            <Icon name="x" size={22} />
          </button>
        </div>
      )}

      {timer && (
        <div className={'rest-bar' + (remaining <= 0 ? ' rest-bar--go' : '')}>
          <div className="rest-bar__fill" style={{
            width: `${Math.max(0, Math.min(100, (remaining / timer.total) * 100))}%`,
          }} />
          <div className="rest-bar__content">
            <span className="rest-bar__time">
              {remaining <= 0 ? 'GO' : fmtClock(remaining)}
            </span>
            <span className="rest-bar__label">
              {remaining <= 0 ? `Next set · ${timer.exName}` : timer.exName}
            </span>
            <button className="ghost-btn" onClick={() => { setTimer(null); releaseWake(); }}>
              Skip
            </button>
          </div>
        </div>
      )}
    </div>
  );
}

/** Warm-up, cardio, cool-down: a figure doing it and what to do. */
function Step({ figure, lines, spoken }) {
  return (
    <div className="card card--animate step-card">
      <span className="icon-well" style={{ width: 40, height: 40, color: 'var(--green)' }}><Icon name={figure} size={24} /></span>
      <p className="body"><span className="sr-only">{spoken}: </span>{lines.join(' · ')}</p>
    </div>
  );
}

/** A small icon button with its word, among an exercise's numbers. */
function SmallIcon({ icon, word, on, label, onClick }) {
  return (
    <button className="small-icon" aria-label={label} aria-pressed={on} style={{ color: on ? 'var(--amber)' : 'var(--muted)' }} onClick={onClick}>
      <Icon name={icon} size={18} />
      <Caption color="inherit" size={12}>{word}</Caption>
    </button>
  );
}

/** Two lines of text; tap to read the rest. */
function Clamped({ text }) {
  const [open, setOpen] = useState(false);
  return <p className={'body clamp' + (open ? ' clamp--open' : '')} style={{ '--lines': 2 }} onClick={() => setOpen(!open)}>{text}</p>;
}
