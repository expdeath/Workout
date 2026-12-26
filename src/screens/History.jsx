import React, { useEffect, useRef, useState } from 'react';
import ActionSheet from '../components/ActionSheet';
import Icon from '../components/Icon';
import { TabHeader, ProgressLine, IconWell, PageHero, useDesktop } from '../components/Shell';
import { Caption, EffortSlider, IconStat, RoundIconButton, effortMood, moodColor } from '../components/Pictures';
import { ExercisePicture, SessionPicture } from '../components/BodyMap';
import { SessionStats } from './HistoryDetail';
import { figureFor } from '../utils/muscles';
import { fmtDate, fmtSet, setLogged, cleanWeight, cleanReps, cleanTime, cleanDist, isoDay, isFromHealth, todayStr } from '../utils/helpers';
import { logMode, sessionVolume, weekStats, mondayOf } from '../utils/stats';
import { weeklyTarget } from '../utils/dashboard';
import { getAISettings } from '../utils/storage';

const sid = (s) => s.id || s.date;

const DAY = 86400000;
/** Every exercise logged as time/distance (quick cardio, a run…). */
const isCardio = (h) =>
  (h.plan?.exercises || []).length > 0 && h.plan.exercises.every((e) => logMode(e.name, h.plan.sessionType) === 'cardio');
const cardioName = (h) => h.plan.exercises[0]?.name || h.plan.sessionType;
const round1 = (n) => Math.round(n * 10) / 10;
const cardioTotals = (h) => {
  const sets = h.log.flat().filter(setLogged);
  const sum = (k) => sets.reduce((a, x) => a + (parseFloat(x[k]) || 0), 0);
  return { km: sum('dist'), min: sum('time') };
};

/** It was recorded by a watch or another app, and came in through Health. */
const HealthMark = () => (
  <span className="from-health" role="img" aria-label="From Health">
    <Icon name="favorite" size={14} fill /> <Caption>Health</Caption>
  </span>
);

const Effort = ({ rpe }) => <IconStat icon="effort" value={rpe} label="RPE" word="effort" tint={moodColor(effortMood(rpe))} />;

/** Long lists a screenful at a time: years of history only build the cards
 *  near the screen. → [how many to show, the element that asks for more] */
function useMore(total, resetKey, step = 24) {
  const [n, setN] = useState(step);
  const ref = useRef(null);
  useEffect(() => setN(step), [resetKey, step]);
  useEffect(() => {
    if (!ref.current || n >= total) return undefined;
    const io = new IntersectionObserver((es) => es.some((e) => e.isIntersecting) && setN((x) => x + step), { rootMargin: '900px' });
    io.observe(ref.current);
    return () => io.disconnect();
  }, [n, total, step]);
  return [n, n < total ? <div ref={ref} style={{ height: 1 }} /> : null];
}

export default function History({ history, onDelete, onUpdate, onOpen, onAddPast }) {
  const desktop = useDesktop();
  const [selId, setSelId] = useState(null); // desktop: the session shown on the right
  // every session in the DB, newest first
  const rev = [...history].reverse();
  const [filter, setFilter] = useState('all'); // all | strength | cardio
  const [weekOffset, setWeekOffset] = useState(0);
  const [day, setDay] = useState(null);
  // the three newest sessions start expanded
  const [open, setOpen] = useState(() => new Set(rev.slice(0, 3).map(sid)));
  const toggle = (id) => {
    const n = new Set(open);
    n.has(id) ? n.delete(id) : n.add(id);
    setOpen(n);
  };
  const target = weeklyTarget(getAISettings());
  const { thisWeek } = weekStats(history, target);
  const hit = thisWeek >= target;
  const monday = new Date(mondayOf(todayStr()) + 'T12:00:00');
  const weekStart = new Date(monday.getTime() + weekOffset * 7 * DAY);
  const logged = new Set(history.map((h) => h.date));
  const shown = rev.filter((h) => (!day || h.date === day) && (filter === 'all' || (filter === 'cardio') === isCardio(h)));
  const [showing, more] = useMore(shown.length, `${filter}|${day}`);
  // per-session ⋯ menu as a bottom sheet: null | { id, mode: 'menu' | 'delete' }
  const [sheet, setSheet] = useState(null);
  const [editing, setEditing] = useState(null); // session id
  const [draft, setDraft] = useState(null);

  const startEdit = (h) => {
    setEditing(sid(h));
    setSheet(null);
    setDraft(JSON.parse(JSON.stringify(h)));
  };

  const setDraftSet = (exI, setI, field, val) => {
    if (field === 'weight') val = cleanWeight(val);
    if (field === 'reps') val = cleanReps(val);
    if (field === 'time') val = cleanTime(val);
    if (field === 'dist') val = cleanDist(val);
    const d = JSON.parse(JSON.stringify(draft));
    d.log[exI][setI][field] = val;
    setDraft(d);
  };

  const setFin = (field, val) => {
    setDraft({ ...draft, fin: { ...(draft.fin || {}), [field]: val } });
  };

  const saveEdit = () => {
    // only what this form edits (sets + RPE/pain/feedback), onto the
    // latest copy — a debrief or another device's change that arrived
    // while editing must survive
    const latest = history.find((h) => sid(h) === sid(draft)) || draft;
    onUpdate({ ...latest, log: draft.log, fin: draft.fin });
    setEditing(null);
    setDraft(null);
  };

  // per-session ⋯ menu: Edit / Delete (bottom sheet on phones, a dialog on desktop)
  const actionSheet = sheet && (() => {
    const s = rev.find((h) => sid(h) === sheet.id);
    if (!s) return null;
    return (
      <ActionSheet
        title={`${s.plan?.sessionType || 'Session'} · ${fmtDate(s.date)}`}
        onClose={() => setSheet(null)}
      >
        {sheet.mode === 'menu' && (
          <>
            <button className="action-sheet__item" onClick={() => startEdit(s)}>
              <Icon name="edit" /> Edit
            </button>
            <button
              className="action-sheet__item action-sheet__item--danger"
              onClick={() => setSheet({ ...sheet, mode: 'delete' })}
            >
              <Icon name="trash" /> Delete
            </button>
          </>
        )}
        {sheet.mode === 'delete' && (
          <>
            <p className="action-sheet__note">Gone from your log and stats, for good.</p>
            <button
              className="action-sheet__go action-sheet__go--danger"
              onClick={() => {
                setSheet(null);
                onDelete(s);
              }}
            >
              Delete
            </button>
          </>
        )}
      </ActionSheet>
    );
  })();

  // the edit form: sets + RPE/pain/feedback of the session being edited
  const editFields = () => (
    <>
      {(draft.plan.exercises || []).map((ex, exI) => (
        <div key={exI} style={{ marginTop: 10 }}>
          <span className="ex-cell" style={{ fontSize: 15, fontWeight: 600, color: 'var(--text-body)' }}>
            <ExercisePicture name={ex.name} sessionType={draft.plan.sessionType} size={36} /> {ex.name}
          </span>
          {(draft.log?.[exI] || []).map((s, setI) =>
            logMode(ex.name, draft.plan?.sessionType) === 'check' ? (
              <div key={setI} className="set-row">
                <span className="mono set-x" style={{ width: 20 }}>{setI + 1}</span>
                <span className="set-x" style={{ fontSize: 13 }}>
                  {s.done ? 'Done' : 'Skipped'}
                </span>
              </div>
            ) : logMode(ex.name, draft.plan?.sessionType) === 'cardio' ? (
              <div key={setI} className="set-row">
                <span className="mono set-x" style={{ width: 20 }}>{setI + 1}</span>
                <input
                  className="set-input"
                  inputMode="decimal"
                  placeholder="min"
                  value={s.time || ''}
                  onChange={(e) => setDraftSet(exI, setI, 'time', e.target.value)}
                />
                <span className="set-x">min</span>
                <input
                  className="set-input"
                  inputMode="decimal"
                  placeholder="km"
                  value={s.dist || ''}
                  onChange={(e) => setDraftSet(exI, setI, 'dist', e.target.value)}
                />
                <span className="set-x">km</span>
              </div>
            ) : (
              <div key={setI} className="set-row">
                <span className="mono set-x" style={{ width: 20 }}>{setI + 1}</span>
                <input
                  className="set-input"
                  inputMode="decimal"
                  placeholder="kg"
                  value={s.weight}
                  onChange={(e) => setDraftSet(exI, setI, 'weight', e.target.value)}
                />
                <span className="set-x">×</span>
                <input
                  className="set-input"
                  inputMode="numeric"
                  placeholder="reps"
                  value={s.reps}
                  onChange={(e) => setDraftSet(exI, setI, 'reps', e.target.value)}
                />
              </div>
            )
          )}
        </div>
      ))}
      <div style={{ marginTop: 16 }}>
        <EffortSlider rpe={Number(draft.fin?.rpe) || 7} onChange={(v) => setFin('rpe', v)} />
      </div>
      {[['pain', 'pain', 'Pain'], ['words', 'feedback', 'Feedback']].map(([icon, field, label]) => (
        <div key={field} className="ask-line" style={{ border: 'none', margin: '10px 0 0', padding: 0 }}>
          <Icon name={icon} size={23} style={{ color: 'var(--muted)' }} />
          <input
            className="input"
            style={{ marginTop: 0 }}
            aria-label={label}
            placeholder={label}
            value={draft.fin?.[field] ?? ''}
            onChange={(e) => setFin(field, e.target.value)}
          />
        </div>
      ))}
      <div style={{ display: 'flex', gap: 10, marginTop: 12 }}>
        <button className="big-btn" style={{ marginTop: 0, padding: 12, fontSize: 16 }} onClick={saveEdit}>
          Save changes
        </button>
        <button
          className="ghost-btn"
          onClick={() => { setEditing(null); setDraft(null); }}
        >
          Cancel
        </button>
      </div>
    </>
  );

  const strip = (
    <div className="week-strip">
      <button className="icon-btn" style={{ width: 24 }} aria-label="Previous week" onClick={() => setWeekOffset(weekOffset - 1)}>
        <Icon name="back" size={20} />
      </button>
      {Array.from({ length: 7 }, (_, i) => {
        const d = new Date(weekStart.getTime() + i * DAY);
        const iso = isoDay(d);
        return (
          <button
            key={iso}
            className={'week-strip__day' + (day === iso ? ' week-strip__day--on' : '') + (iso === todayStr() ? ' week-strip__day--today' : '')}
            aria-label={`${fmtDate(iso)}${logged.has(iso) ? ', trained' : ''}`}
            aria-pressed={day === iso}
            disabled={iso > todayStr()}
            onClick={() => setDay(day === iso ? null : iso)}
          >
            <span className="caps" style={{ fontSize: 11, color: 'var(--dim)' }}>{d.toLocaleDateString(undefined, { weekday: 'narrow' })}</span>
            <span className="week-strip__num">{d.getDate()}</span>
            <span className="week-strip__dot" style={{ background: logged.has(iso) ? 'var(--amber)' : 'transparent' }} />
          </button>
        );
      })}
      <button className="icon-btn" style={{ width: 24, visibility: weekOffset < 0 ? 'visible' : 'hidden' }} aria-label="Next week" onClick={() => setWeekOffset(Math.min(weekOffset + 1, 0))}>
        <Icon name="right" size={20} />
      </button>
    </div>
  );

  // this week against your target: a bar and 2/3
  const targetRow = (
    <div className="target-row" role="img" aria-label={`Weekly target: ${thisWeek} of ${target} sessions`}>
      <Icon name={hit ? 'verified' : 'target'} size={23} fill={hit} style={{ color: hit ? 'var(--green)' : 'var(--amber-text)' }} />
      <span style={{ flex: 1 }}><ProgressLine fraction={thisWeek / Math.max(target, 1)} color={hit ? 'var(--green)' : 'var(--amber)'} height={7} /></span>
      <b style={{ color: hit ? 'var(--green)' : undefined }}>{thisWeek}/{target}</b>
      <Caption>this week</Caption>
    </div>
  );

  const filters = (
    <div className="log-filters">
      {[['all', 'All'], ['strength', 'Strength', 'dumbbell'], ['cardio', 'Cardio', 'run']].map(([v, l, icon]) => (
        <button key={v} className={'chip' + (filter === v ? ' chip-on' : '')} aria-pressed={filter === v} onClick={() => setFilter(v)}>
          {icon && <Icon name={icon} size={16} fill />} {l}
        </button>
      ))}
      {day && (
        <button className="chip" style={{ marginLeft: 'auto' }} onClick={() => setDay(null)}>
          <Icon name="event_busy" size={16} /> Every day
        </button>
      )}
    </div>
  );

  const empty = shown.length === 0 && (
    <div className="empty">
      <Icon name={rev.length ? 'event_busy' : 'dumbbell'} size={44} />
      <span>{rev.length ? 'No sessions here' : 'Nothing logged yet'}</span>
    </div>
  );

  // ── desktop: filters + session list on the left, the picked session on the right ──
  if (desktop) {
    const sel = shown.find((h) => sid(h) === selId) || shown[0];
    const isEditing = sel && editing === sid(sel);
    const weekVolume = history.filter((h) => h.date >= isoDay(monday)).reduce((a, h) => a + sessionVolume(h), 0);
    return (
      <div className="screen screen--fade-in">
        <TabHeader title="Log" />
        <PageHero
          kicker={weekStart.toLocaleDateString(undefined, { month: 'long', year: 'numeric' })}
          title="Workout log"
          sub={
            <span className="stats-wrap">
              <IconStat icon="dumbbell" value={history.length} label="Sessions" word="sessions" size={15} />
              <IconStat icon="scale" value={`${weekVolume.toLocaleString()} kg`} label="Lifted this week" word="this week" size={15} />
            </span>
          }
        >
          <button className="big-btn" onClick={onAddPast}>
            <Icon name="add" size={20} /> Log past
          </button>
        </PageHero>

        <div className="log-desk">
          <div>
            <div className="card">
              {strip}
              {targetRow}
            </div>
            {filters}
            {empty}
            <div className="log-list">
              {shown.slice(0, showing).map((h) => {
                const cardio = isCardio(h);
                const { km, min } = cardioTotals(h);
                const name = cardio ? cardioName(h) : h.plan.title || h.plan.sessionType;
                return (
                  <button key={sid(h)} className={'log-item' + (h === sel ? ' log-item--on' : '')} onClick={() => setSelId(sid(h))}>
                    {cardio ? <IconWell icon={figureFor(name, 'cardio')} tint="var(--green)" size={46} /> : <span className="log-item__pic"><SessionPicture session={h} height={52} /></span>}
                    <span className="log-item__text">
                      <span className="log-item__title">{name}</span>
                      <span className="log-item__sub">{fmtDate(h.date)}{isFromHealth(h) && <HealthMark />}</span>
                    </span>
                    <span className="log-item__val">
                      <b>{cardio ? (km ? `${round1(km)} km` : `${round1(min)} min`) : sessionVolume(h) > 0 ? `${(sessionVolume(h) / 1000).toFixed(1)}t` : h.durationMin ? `${h.durationMin} min` : ''}</b>
                      {h.fin?.rpe ? <Effort rpe={h.fin.rpe} /> : null}
                    </span>
                  </button>
                );
              })}
            </div>
            {more}
          </div>

          <div>
            {sel && (
              <div className="card">
                <div className="row-between" style={{ alignItems: 'flex-start', gap: 16 }}>
                  <div className="hero-title" style={{ fontSize: 34, minWidth: 0 }}>
                    {isCardio(sel) ? cardioName(sel) : sel.plan.title || sel.plan.sessionType}
                  </div>
                  {!isEditing && (
                    <div style={{ display: 'flex', gap: 8, flexShrink: 0 }}>
                      <button className="small-btn" onClick={() => onOpen?.(sel)}>
                        <Icon name="chat" size={16} /> Ask the coach
                      </button>
                      <button className="outline-btn" onClick={() => startEdit(sel)}>
                        <Icon name="edit" size={16} /> Edit
                      </button>
                      <button className="outline-btn outline-btn--danger" onClick={() => setSheet({ id: sid(sel), mode: 'delete' })}>
                        <Icon name="trash" size={16} /> Delete
                      </button>
                    </div>
                  )}
                </div>

                {isEditing ? (
                  <div style={{ maxWidth: 560 }}>{editFields()}</div>
                ) : (
                  <>
                    <SessionStats s={sel} height={132} />
                    <table className="pr-table log-sets">
                      <thead>
                        <tr><th>Exercise</th><th>Sets</th><th>Best</th></tr>
                      </thead>
                      <tbody>
                        {(sel.plan.exercises || []).map((ex, exI) => {
                          const all = sel.log?.[exI] || [];
                          const done = all.filter(setLogged);
                          const best = [...done].sort((a, b) => (parseFloat(b.weight) || 0) - (parseFloat(a.weight) || 0))[0];
                          return (
                            <tr key={exI}>
                              <td>
                                <span className="ex-cell">
                                  <ExercisePicture name={ex.name} sessionType={sel.plan.sessionType} size={40} />
                                  <span className="pr-row__name">{ex.name}</span>
                                </span>
                              </td>
                              <td>
                                <div className="set-chips">
                                  {all.length ? all.map((x, k) => (
                                    <span key={k} className={'set-chip' + (setLogged(x) ? '' : ' set-chip--skip')}>{fmtSet(x)}</span>
                                  )) : '—'}
                                </div>
                              </td>
                              <td><b className="pr-row__num">{best ? fmtSet(best) : '—'}</b></td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                    {(sel.fin?.pain || sel.fin?.feedback) && (
                      <div className="log-notes">
                        {sel.fin.pain && <div className="icon-line" style={{ color: 'var(--red)' }}><Icon name="pain" size={20} fill /> {sel.fin.pain}</div>}
                        {sel.fin.feedback && <div className="icon-line"><Icon name="words" size={20} fill /> {sel.fin.feedback}</div>}
                      </div>
                    )}
                  </>
                )}
              </div>
            )}
          </div>
        </div>
        {actionSheet}
      </div>
    );
  }

  return (
    <div className="screen screen--slide-in">
      <TabHeader title="Log" />

      <div className="row-between" style={{ alignItems: 'center' }}>
        <span className="caps" style={{ color: 'var(--amber-text)', fontSize: 15 }}>
          {weekStart.toLocaleDateString(undefined, { month: 'long', year: 'numeric' })}
        </span>
        <RoundIconButton icon="add" word="Add" label="Add past workout" size={48} onClick={onAddPast} />
      </div>
      {strip}
      {targetRow}
      {filters}
      {empty}

      {shown.slice(0, showing).map((h) => {
        const isEditing = editing === sid(h);
        const view = isEditing ? draft : h;
        const menuBtn = (
          <button
            className="icon-btn"
            style={{ width: 30, height: 30 }}
            aria-label="Session options"
            onClick={(e) => {
              e.stopPropagation();
              setSheet({ id: sid(h), mode: 'menu' });
            }}
          >
            <Icon name="more" size={20} />
          </button>
        );
        if (!isEditing && isCardio(h)) {
          const { km, min } = cardioTotals(h);
          const name = cardioName(h);
          return (
            <div key={sid(h)} className="card card--animate card--tappable" onClick={() => onOpen?.(h)}>
              <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
                <IconWell icon={figureFor(name, 'cardio')} tint="var(--green)" size={46} />
                <div style={{ flex: 1, minWidth: 0 }}>
                  <div style={{ fontWeight: 700, fontSize: 17 }}>{name}</div>
                  <div className="log-sub">
                    {fmtDate(h.date)}
                    {km > 0 && min > 0 && <IconStat icon="time" value={`${round1(min)} min`} label="Time" />}
                    {isFromHealth(h) && <HealthMark />}
                  </div>
                </div>
                <div style={{ textAlign: 'right' }}>
                  <div className="hero-title" style={{ fontSize: 20 }}>{km ? `${round1(km)} km` : `${round1(min)} min`}</div>
                  {h.fin?.rpe ? <Effort rpe={h.fin.rpe} /> : null}
                </div>
                {menuBtn}
              </div>
            </div>
          );
        }
        const isOpen = open.has(sid(h));
        const setsDone = (view.log || []).flat().filter(setLogged).length;
        return (
          <div
            key={sid(h)}
            className={'card card--animate' + (isEditing ? '' : ' card--tappable')}
            onClick={isEditing ? undefined : () => onOpen?.(h)}
          >
            <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <SessionPicture session={view} height={62} />
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ fontWeight: 700, fontSize: 17 }}>{view.plan.sessionType}</div>
                <div className="log-sub">{fmtDate(view.date)}{isFromHealth(view) && <HealthMark />}</div>
              </div>
              {!isEditing && (
                <button
                  className="icon-btn"
                  style={{ width: 30, height: 30, borderRadius: '50%', background: 'var(--bg-high)' }}
                  aria-label={isOpen ? 'Collapse' : 'Expand'}
                  onClick={(e) => {
                    e.stopPropagation();
                    toggle(sid(h));
                  }}
                >
                  <Icon name="down" size={20} style={{ transform: isOpen ? 'rotate(180deg)' : 'none', transition: 'transform 0.2s' }} />
                </button>
              )}
              {!isEditing && menuBtn}
            </div>

            {!isEditing && (
              <>
                <div className="stats-wrap" style={{ marginTop: 12 }}>
                  {view.durationMin ? <IconStat icon="time" value={`${view.durationMin} min`} label="Time" /> : null}
                  {sessionVolume(view) > 0 && <IconStat icon="scale" value={`${sessionVolume(view).toLocaleString()} kg`} label="Volume" word="lifted" />}
                  {setsDone > 1 && <IconStat icon="sets" value={setsDone} label="Sets" word="sets" />}
                  {view.fin?.rpe ? <Effort rpe={view.fin.rpe} /> : null}
                </div>
                {isOpen &&
                  (view.plan.exercises || []).map((ex, exI) => {
                    const sets = (view.log?.[exI] || []).filter(setLogged);
                    const best = [...sets].sort((a, b) => (parseFloat(b.weight) || 0) - (parseFloat(a.weight) || 0))[0];
                    return (
                      <div key={exI} className="ex-row" aria-label={`${ex.name}: ${sets.length ? sets.map(fmtSet).join('  ') : '—'}`}>
                        <ExercisePicture name={ex.name} sessionType={view.plan.sessionType} size={36} />
                        <span className="ex-row__name">{ex.name}</span>
                        <span className="ex-row__val">{best ? (best.weight || best.reps ? `${best.weight || '—'}kg × ${best.reps || '?'}` : fmtSet(best)) : '—'}</span>
                      </div>
                    );
                  })}
              </>
            )}

            {isEditing && editFields()}
          </div>
        );
      })}

      {more}
      {actionSheet}
    </div>
  );
}
