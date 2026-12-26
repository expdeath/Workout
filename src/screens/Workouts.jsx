import React, { useEffect, useMemo, useRef, useState } from 'react';
import Header from '../components/Header';
import Icon from '../components/Icon';
import ActionSheet from '../components/ActionSheet';
import WorkoutCard, { ExerciseSummary, WorkoutBadges } from '../components/WorkoutCard';
import { DayBody, ExercisePicture } from '../components/BodyMap';
import { DayDots, InfoButton, RoundIconButton } from '../components/Pictures';
import { TabHeader, PageHero, IconWell, useDesktop, useShell } from '../components/Shell';
import { aiReady } from '../utils/storage';
import { onCloudChange } from '../db/cloud';
import { logEvent } from '../db/db';
import { buildWorkouts } from '../api/gemini';
import { listWorkouts, saveWorkout, deleteWorkout, blankExercise, getWorkout, WEEKDAYS, WEEK_ORDER } from '../utils/workouts';

/** Downscale a photo (≤1600px JPEG) for the coach — it's only sent to
 *  Gemini to read, never stored. */
async function photoForCoach(file) {
  const bmp = await createImageBitmap(file);
  const scale = Math.min(1, 1600 / Math.max(bmp.width, bmp.height));
  const c = document.createElement('canvas');
  c.width = Math.round(bmp.width * scale);
  c.height = Math.round(bmp.height * scale);
  c.getContext('2d').drawImage(bmp, 0, 0, c.width, c.height);
  const url = c.toDataURL('image/jpeg', 0.85);
  return { mimeType: 'image/jpeg', data: url.split(',')[1], preview: url };
}

const newDraft = (kind = 'session') => ({ name: '', kind, source: 'me', trainer: '', notes: '', adapt: false, days: [], exercises: [blankExercise()] });

/**
 * My workouts: the saved-workout library (yours and your trainer's),
 * the weekday schedule, daily add-ons, and the coach that builds them
 * from a program, a photo of one, or a description. Everything is
 * account state in Firestore (src/utils/workouts.js).
 */
export default function Workouts({ history, onBack, onStart, openId }) {
  const { openSheet } = useShell();
  const desktop = useDesktop();
  const [, bump] = useState(0);
  useEffect(() => onCloudChange((what) => what === 'state' && bump((n) => n + 1)), []);
  const all = listWorkouts();

  // view: list | edit | build | review
  const [view, setView] = useState(() => (openId && getWorkout(openId) ? 'edit' : 'list'));
  const [draft, setDraft] = useState(() => (openId ? getWorkout(openId) : null));
  const [drafts, setDrafts] = useState([]); // coach-built, awaiting review
  const [coachMsg, setCoachMsg] = useState('');
  const [menu, setMenu] = useState(null); // null | { w, del: asking to delete }
  const known = useMemo(
    () => [...new Set(history.flatMap((s) => (s.plan?.exercises || []).map((e) => e?.name?.trim()).filter(Boolean)))].sort(),
    [history]
  );

  const edit = (w) => {
    setDraft(JSON.parse(JSON.stringify(w)));
    setView('edit');
  };
  const save = () => {
    const saved = saveWorkout(draft);
    logEvent('workout_saved', { id: saved.id, kind: saved.kind, source: saved.source, exercises: saved.exercises.length, days: saved.days.length });
    setDraft(null);
    setView('list');
  };

  const sessions = all.filter((w) => w.kind === 'session');
  const addOns = all.filter((w) => w.kind === 'addon');

  // ── header (phone: back chevron; desktop: the site nav + page head) ──
  const titles = { list: 'My workouts', edit: draft?.id ? 'Edit workout' : 'New workout', build: 'Build with coach', review: 'Review' };
  const back = view === 'list' ? onBack : () => setView(view === 'review' ? 'build' : 'list');
  const head = desktop ? (
    <>
      <TabHeader title="Workouts" />
      <PageHero
        kicker={view === 'list' ? null : <button className="link-btn" onClick={back}>← Back</button>}
        title={titles[view]}
      >
        {view === 'list' && (
          <>
            <button className="small-btn" onClick={() => edit(newDraft())}>
              <Icon name="add" size={18} /> New
            </button>
            <button className="big-btn" onClick={() => (aiReady() ? setView('build') : openSheet('pro'))}>
              <Icon name="psychology" size={20} /> Build with coach
            </button>
          </>
        )}
      </PageHero>
    </>
  ) : (
    <Header title={titles[view]} onBack={back} />
  );

  if (view === 'edit' && draft) {
    return (
      <div className="screen screen--slide-in">
        {head}
        <Editor draft={draft} setDraft={setDraft} known={known} desktop={desktop} />
        <div className="wk-actions">
          <button className="big-btn" disabled={!draft.name.trim() || !draft.exercises.some((e) => e.name.trim())} onClick={save}>
            Save workout
          </button>
          {desktop && <button className="ghost-btn" onClick={() => setView('list')}>Cancel</button>}
        </div>
        <datalist id="known-exercises">{known.map((n) => <option key={n} value={n} />)}</datalist>
      </div>
    );
  }

  if (view === 'build') {
    return (
      <div className="screen screen--slide-in">
        {head}
        <Builder
          history={history}
          onBuilt={(res) => {
            setDrafts(res.workouts.map((w, i) => ({ ...w, _k: i, source: res.source, trainer: res.trainer })));
            setCoachMsg(res.message);
            setView('review');
          }}
        />
      </div>
    );
  }

  if (view === 'review') {
    const upd = (k, patch) => setDrafts(drafts.map((d) => (d._k === k ? { ...d, ...patch } : d)));
    return (
      <div className="screen screen--slide-in">
        {head}
        {coachMsg && (
          <div className="notice" style={{ marginTop: 0 }}>
            <IconWell icon="coach" size={32} />
            <p className="body" style={{ flex: 1 }}>{coachMsg}</p>
          </div>
        )}
        <div className={desktop ? 'wk-grid' : undefined}>
          {drafts.map((d) => (
            <div key={d._k} className="card">
              <div className="row-between" style={{ gap: 8 }}>
                <input className="input wk-name" aria-label="Name" style={{ marginTop: 0 }} value={d.name} onChange={(e) => upd(d._k, { name: e.target.value })} />
                <button className="icon-btn" aria-label="Remove" onClick={() => setDrafts(drafts.filter((x) => x._k !== d._k))}>
                  <Icon name="x" size={20} />
                </button>
              </div>
              <KindAndDays w={d} onChange={(patch) => upd(d._k, patch)} />
              <ExerciseSummary exercises={d.exercises} />
            </div>
          ))}
        </div>
        <div className="wk-actions">
          <button
            className="big-btn"
            disabled={!drafts.length}
            onClick={() => {
              drafts.forEach(({ _k, ...d }) => saveWorkout(d));
              logEvent('workouts_imported', { count: drafts.length, source: drafts[0]?.source });
              setDrafts([]);
              setView('list');
            }}
          >
            Save {drafts.length > 1 ? `all ${drafts.length}` : 'workout'}
          </button>
          <button className="ghost-btn" onClick={() => (aiReady() ? setView('build') : openSheet('pro'))}>Start over</button>
        </div>
      </div>
    );
  }

  // ── list ──
  const card = (w) => (
    <WorkoutCard
      key={w.id}
      name={w.name}
      exercises={w.exercises.map((e) => e.name)}
      list={w.exercises}
      color={w.kind === 'addon' ? 'var(--green)' : undefined}
      badges={
        <>
          {(w.kind === 'session' || w.source === 'trainer') && <WorkoutBadges w={w} />}
          <DayDots days={w.kind === 'addon' && !w.days.length ? WEEK_ORDER : w.days} />
        </>
      }
      corner={
        <button className="corner-btn" aria-label={`Options for ${w.name}`} onClick={(e) => { e.stopPropagation(); setMenu({ w }); }}>
          <Icon name="more" size={22} />
        </button>
      }
      actions={
        w.kind === 'session' && (
          <RoundIconButton icon="play_arrow" word="Start" label={`Start ${w.name}`} onClick={(e) => { e.stopPropagation(); onStart(w.id); }} />
        )
      }
      onClick={() => edit(w)}
    />
  );
  const menuSheet = menu && (
    <ActionSheet title={menu.w.name} onClose={() => setMenu(null)}>
      {menu.del ? (
        <>
          <p className="action-sheet__note">Gone from your library. Your log keeps every time you did it.</p>
          <button className="action-sheet__go action-sheet__go--danger" onClick={() => { deleteWorkout(menu.w.id); setMenu(null); }}>Delete</button>
        </>
      ) : (
        <>
          <button className="action-sheet__item" onClick={() => { edit(menu.w); setMenu(null); }}><Icon name="edit" /> Edit</button>
          <button className="action-sheet__item action-sheet__item--danger" onClick={() => setMenu({ ...menu, del: true })}><Icon name="trash" /> Delete</button>
        </>
      )}
    </ActionSheet>
  );

  return (
    <div className="screen screen--slide-in">
      {head}
      {!desktop && (
        <div style={{ display: 'flex', gap: 8 }}>
          <button className="big-btn" style={{ marginTop: 0, flex: 1, fontSize: 15 }} onClick={() => (aiReady() ? setView('build') : openSheet('pro'))}>
            <Icon name="coach" size={20} /> Build with coach
          </button>
          <button className="outline-btn" style={{ justifyContent: 'center', padding: '0 18px' }} onClick={() => edit(newDraft())}>
            <Icon name="add" size={18} /> New
          </button>
        </div>
      )}

      <WeekPlan all={all} />

      {!all.length && <HowItWorks />}

      <div className={desktop ? 'wk-grid' : undefined}>
        {sessions.map(card)}
        {addOns.map(card)}
      </div>
      {menuSheet}
    </div>
  );
}

/** What this screen is for, as a picture: a photo of a program → the coach
 *  → your workouts. */
function HowItWorks() {
  return (
    <div className="empty">
      <div className="how" aria-hidden="true">
        <IconWell icon="photo_camera" size={58} fill />
        <Icon name="arrow_forward" size={22} />
        <IconWell icon="coach" size={58} />
        <Icon name="arrow_forward" size={22} />
        <IconWell icon="dumbbell" size={58} tint="var(--green)" />
      </div>
      <span>A photo of a program becomes your workouts.</span>
    </div>
  );
}

/** Mon–Sun: what each day works, on a body; a green dot = add-ons too. */
function WeekPlan({ all }) {
  if (!all.some((w) => w.days.length || w.kind === 'addon')) return null;
  const todayIdx = new Date().getDay();
  return (
    <div className="card wk-week">
      {WEEK_ORDER.map((d) => {
        const s = all.filter((w) => w.kind === 'session' && w.days.includes(d));
        const a = all.filter((w) => w.kind === 'addon' && (!w.days.length || w.days.includes(d)));
        const names = [...s, ...a].map((w) => w.name);
        return (
          <div
            key={d}
            className={'wk-week__day' + (d === todayIdx ? ' wk-week__day--today' : '')}
            role="img"
            aria-label={`${WEEKDAYS[d]}: ${names.join(', ') || 'rest'}`}
          >
            <span className="caps"><span className="wk-week__long">{WEEKDAYS[d]}</span><span className="wk-week__short">{WEEKDAYS[d][0]}</span></span>
            <span className="wk-week__pic"><DayBody names={s.flatMap((w) => w.exercises.map((e) => e.name))} /></span>
            {s.map((w) => <span key={w.id} className="wk-week__item">{w.name}</span>)}
            <span className="day-strip__dot" style={{ background: a.length ? 'var(--green)' : 'transparent' }} />
          </div>
        );
      })}
    </div>
  );
}

/** Workout or add-on, and the weekdays it's on. */
function KindAndDays({ w, onChange }) {
  const toggleDay = (d) => onChange({ days: w.days.includes(d) ? w.days.filter((x) => x !== d) : [...w.days, d] });
  return (
    <>
      <div className="seg-line">
        <div className="seg-group">
          {[['session', 'Workout'], ['addon', 'Add-on']].map(([v, l]) => (
            <button key={v} className={'seg-btn' + (w.kind === v ? ' seg-on' : '')} aria-pressed={w.kind === v} onClick={() => onChange({ kind: v })}>{l}</button>
          ))}
        </div>
        <InfoButton
          label="Workout or add-on?"
          text="A workout shows up on Today on its days, or start it whenever you like. An add-on, like daily core, joins your session on its days — no days picked means every session."
        />
      </div>
      <div className="day-circles" role="group" aria-label="Days">
        {WEEK_ORDER.map((d) => (
          <button key={d} className={'day-circle' + (w.days.includes(d) ? ' day-circle--on' : '')} aria-label={WEEKDAYS[d]} aria-pressed={w.days.includes(d)} onClick={() => toggleDay(d)}>{WEEKDAYS[d][0]}</button>
        ))}
      </div>
    </>
  );
}

function Editor({ draft, setDraft, desktop }) {
  const set = (patch) => setDraft({ ...draft, ...patch });
  const setEx = (i, patch) => set({ exercises: draft.exercises.map((e, j) => (j === i ? { ...e, ...patch } : e)) });
  const move = (i, dir) => {
    const ex = [...draft.exercises];
    const j = i + dir;
    if (j < 0 || j >= ex.length) return;
    [ex[i], ex[j]] = [ex[j], ex[i]];
    set({ exercises: ex });
  };
  return (
    <div className={desktop ? 'wk-editor' : undefined}>
      <div className="card" style={{ marginTop: desktop ? 0 : 14 }}>
        <input className="input" style={{ marginTop: 0 }} aria-label="Name" placeholder="Name, e.g. Leg day" value={draft.name} onChange={(e) => set({ name: e.target.value.slice(0, 60) })} />
        <KindAndDays w={draft} onChange={set} />

        <div className="seg-line">
          <span role="img" aria-label="Who wrote it?" className="seg-line__icon"><Icon name="person" size={22} fill /></span>
          <div className="seg-group">
            {[['me', 'Me'], ['trainer', 'My trainer']].map(([v, l]) => (
              <button key={v} className={'seg-btn' + (draft.source === v ? ' seg-on' : '')} aria-pressed={draft.source === v} onClick={() => set({ source: v })}>{l}</button>
            ))}
          </div>
        </div>
        {draft.source === 'trainer' && (
          <input className="input" aria-label="Trainer's name" placeholder="Trainer's name" value={draft.trainer} onChange={(e) => set({ trainer: e.target.value.slice(0, 40) })} />
        )}

        {draft.kind === 'session' && (
          <div className="toggle-row" style={{ marginTop: 8 }}>
            <label className="toggle-row__label">
              <span className="seg-line__icon" style={{ color: draft.adapt ? 'var(--amber-text)' : undefined }}><Icon name={draft.adapt ? 'adapts' : 'lock'} size={22} /></span>
              <span className="toggle-row__title">Coach adapts it</span>
              <input type="checkbox" role="switch" className="switch" checked={!!draft.adapt} onChange={(e) => set({ adapt: e.target.checked })} />
            </label>
            <InfoButton
              label="What adapting means"
              text={'On: on a tired or sore day the coach may ease or trim it, and tells you what changed.\n\nOff: kept exactly as written — the coach only fills in weights and flags recovery.'}
            />
          </div>
        )}

        <textarea className="input textarea" style={{ minHeight: 60 }} aria-label="Notes" placeholder="Notes" value={draft.notes} onChange={(e) => set({ notes: e.target.value.slice(0, 600) })} />
      </div>

      <div className="card" style={{ marginTop: desktop ? 0 : 14 }}>
        {draft.exercises.map((e, i) => (
          <div key={i} className="wk-row">
            <div className="wk-row__top">
              <ExercisePicture name={e.name} size={40} />
              <input className="input" list="known-exercises" aria-label="Exercise" placeholder="Exercise" value={e.name} onChange={(ev) => setEx(i, { name: ev.target.value.slice(0, 60) })} />
              <button className="icon-btn" aria-label="Move up" disabled={i === 0} onClick={() => move(i, -1)}><Icon name="expand_less" size={20} /></button>
              <button className="icon-btn" aria-label="Move down" disabled={i === draft.exercises.length - 1} onClick={() => move(i, 1)}><Icon name="down" size={20} /></button>
              <button className="icon-btn" aria-label="Remove exercise" onClick={() => set({ exercises: draft.exercises.filter((_, j) => j !== i) })}><Icon name="x" size={18} /></button>
            </div>
            <div className="wk-row__dose">
              <label><span className="caps">Sets</span><input className="input" inputMode="numeric" value={e.sets} onChange={(ev) => setEx(i, { sets: ev.target.value.replace(/\D/g, '').slice(0, 2) })} /></label>
              <label><span className="caps">Reps</span><input className="input" placeholder="8-10" value={e.reps} onChange={(ev) => setEx(i, { reps: ev.target.value.slice(0, 12) })} /></label>
              <label><span className="caps">Weight</span><input className="input" placeholder="auto" value={e.weight} onChange={(ev) => setEx(i, { weight: ev.target.value.slice(0, 16) })} /></label>
              <label><span className="caps">Rest</span><input className="input" placeholder="90s" value={e.rest} onChange={(ev) => setEx(i, { rest: ev.target.value.slice(0, 10) })} /></label>
            </div>
            <input className="input wk-row__notes" aria-label="Cue" placeholder="Cue" value={e.notes} onChange={(ev) => setEx(i, { notes: ev.target.value.slice(0, 120) })} />
          </div>
        ))}
        <button className="outline-btn" style={{ width: '100%', justifyContent: 'center', marginTop: 12 }} onClick={() => set({ exercises: [...draft.exercises, blankExercise()] })}>
          <Icon name="add" size={18} /> Add exercise
        </button>
      </div>
    </div>
  );
}

/** Paste a program, add a photo of it, or describe what you want. */
function Builder({ history, onBuilt }) {
  const [source, setSource] = useState('trainer'); // trainer | me
  const [trainer, setTrainer] = useState('');
  const [text, setText] = useState('');
  const [photo, setPhoto] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const fileRef = useRef(null);

  const pick = async (file) => {
    if (!file) return;
    setError('');
    try {
      setPhoto(await photoForCoach(file));
    } catch {
      setError("Couldn't read that image — try a JPEG or PNG.");
    }
  };

  const go = async () => {
    setBusy(true);
    setError('');
    try {
      const res = await buildWorkouts({ text, image: photo && { mimeType: photo.mimeType, data: photo.data }, source, history });
      onBuilt({ ...res, source, trainer: source === 'trainer' ? trainer : '' });
    } catch (e) {
      setError(e.message || 'The coach couldn’t build that — try again.');
    }
    setBusy(false);
  };

  return (
    <div className="card" style={{ marginTop: 0 }}>
      <div className="seg-line" style={{ marginTop: 0 }}>
        <div className="seg-group">
          {[['trainer', 'Copy a program'], ['me', 'Describe it']].map(([v, l]) => (
            <button key={v} className={'seg-btn' + (source === v ? ' seg-on' : '')} aria-pressed={source === v} onClick={() => setSource(v)}>{l}</button>
          ))}
        </div>
        <InfoButton
          label="How it works"
          text={source === 'trainer'
            ? 'The coach copies the program exactly — every exercise, set and rep — and splits a multi-day plan into separate workouts.'
            : 'The coach builds it around your goals, equipment and history.'}
        />
      </div>
      {source === 'trainer' && (
        <input className="input" aria-label="Trainer's name" placeholder="Trainer's name" value={trainer} onChange={(e) => setTrainer(e.target.value.slice(0, 40))} />
      )}
      <textarea
        className="input textarea"
        style={{ minHeight: 140 }}
        placeholder={source === 'trainer' ? 'Day A — Mon\nBench press 4x6 @ 70kg, rest 2 min\n…' : 'Upper body with dumbbells, 45 min, Mon and Thu'}
        aria-label={source === 'trainer' ? 'The program' : 'What you want'}
        value={text}
        onChange={(e) => setText(e.target.value.slice(0, 6000))}
      />
      <input ref={fileRef} type="file" accept="image/*" style={{ display: 'none' }} onChange={(e) => pick(e.target.files?.[0])} />
      <div style={{ display: 'flex', alignItems: 'center', gap: 10, marginTop: 10 }}>
        <button className="outline-btn" onClick={() => fileRef.current?.click()}>
          <Icon name="photo_camera" size={18} fill /> {photo ? 'Change' : 'Photo'}
        </button>
        {photo && (
          <>
            <img src={photo.preview} alt="Program photo" className="wk-photo" />
            <button className="link-btn" onClick={() => setPhoto(null)}>Remove</button>
          </>
        )}
      </div>
      {photo && <p className="icon-line" style={{ color: 'var(--dim)', fontSize: 12.5 }}><Icon name="lock" size={16} fill /> Read by the coach, not stored</p>}
      {error && <div className="err-box">{error}</div>}
      <button className="big-btn" disabled={busy || (!text.trim() && !photo)} onClick={go}>
        {busy ? 'The coach is reading it…' : 'Build my workouts'}
      </button>
    </div>
  );
}
