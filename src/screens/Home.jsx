import React, { useEffect, useMemo, useState } from 'react';
import { daysAgoStr, fmtDate, fmtSet, isoDay, setLogged, todayStr } from '../utils/helpers';
import { weekStats, sessionVolume, exerciseSeries, prRecords, logMode, lastPerformance, mondayOf, progressions } from '../utils/stats';
import { getAISettings, saveKey } from '../utils/storage';
import { cloudState } from '../db/cloud';
import { scheduledFor, listWorkouts } from '../utils/workouts';
import { getAllHealth } from '../db/db';
import { calorieStats, latestBodyWeightKg } from '../utils/calories';
import {
  readiness as readinessOf,
  toneColor,
  weeklyTarget,
  rangeSummary,
  compliance,
  deltaPercent,
  projectedLoad,
  averageRPE,
  doneStats,
  kgShort,
  milestones,
  nextBenchmark,
} from '../utils/dashboard';
import { figureFor, musclesOfSession, trainedNames } from '../utils/muscles';
import QuickCardioSheet from '../components/QuickCardioSheet';
import Icon from '../components/Icon';
import { LineChart, TrainingHeatmap } from '../components/Charts';
import { TabHeader, ProgressLine, LaunchTile, IconWell, KpiCard, useShell } from '../components/Shell';
import { Face, Ring, Caption, IconStat, RoundIconButton, HealthChips, InfoButton, Sparkline, effortMood, moodColor } from '../components/Pictures';
import { DayBody, ExercisePicture, SessionPicture } from '../components/BodyMap';
import WorkoutCard, { WorkoutBadges } from '../components/WorkoutCard';

const WEEK_MS = 7 * 86400000;
const LAUNCH = [
  ['run', 'run', 'Run'],
  ['cycle', 'ride', 'Ride'],
  ['walk', 'walk', 'Walk'],
  ['hike', 'hike', 'Hike'],
];
const MOOD = { good: 1, ok: 0, low: -1 };
const signed = (n) => `${n >= 0 ? '+' : ''}${Math.round(n * 10) / 10}`;

/** The Today tab. Phones get one column (how you are, start, activities,
 *  today's workout, the week, highlights) like the iPhone app; desktops get
 *  stat cards, the week, today's plan as a table with recent workouts below
 *  it, and a right-hand rail (consistency, recovery, lift progression,
 *  records, health data). */
export default function Home({ todayPlan, history, syncInfo, weeklyReview, monthlyReport, onStart, onQuickStart, onResume, onStartWorkout, onQuickCardio, onOpenSession, onAddPast }) {
  const { displayName, go, openWorkouts, openRecord } = useShell();
  const scheduled = scheduledFor();
  const [quickCardio, setQuickCardio] = useState(null); // null | 'run' | 'cycle' | 'walk' | 'hike'
  const [health, setHealth] = useState([]);
  // the recovery note: null = open by itself when it says to go easier.
  // Dismissing it is account state, so other devices hide it too.
  const [noteOpen, setNoteOpen] = useState(null);
  const [dismissed, setDismissed] = useState(() => cloudState('noticeDismissed', '') === todayStr());
  useEffect(() => {
    getAllHealth().then(setHealth).catch(() => {});
  }, [history]);

  const name = displayName.split(' ')[0];
  const doneToday = todayPlan && todayPlan.finished;
  const inProgress = todayPlan && !todayPlan.finished;
  const target = weeklyTarget(getAISettings());
  const { thisWeek, streak } = useMemo(() => weekStats(history, target), [history, target]);
  const kcal = useMemo(() => calorieStats(history, latestBodyWeightKg(health)).thisWeek, [history, health]);
  const ready = useMemo(() => readinessOf(history, health), [history, health]);
  const showReview = weeklyReview?.text && Date.now() - (weeklyReview.at || 0) < WEEK_MS;
  const showMonthly = monthlyReport?.text && Date.now() - (monthlyReport.at || 0) < 10 * 86400000;

  const title = doneToday
    ? name ? `Nice work, ${name}.` : 'Session done.'
    : inProgress
    ? `${todayPlan.plan.sessionType} in progress`
    : name ? `Ready, ${name}?` : 'Ready?';
  const startLabel = inProgress ? `Resume ${todayPlan.plan.sessionType}` : doneToday ? 'Plan another session' : 'Start workout';
  const start = inProgress ? onResume : onStart;
  const dateCaps = new Date().toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'short' });

  const showNote = !!ready && (noteOpen ?? (ready.tone === 'low' && !dismissed));
  const setNote = (open) => {
    setNoteOpen(open);
    if (open || ready.tone !== 'low' || dismissed) return;
    setDismissed(true);
    saveKey('noticeDismissed', todayStr());
  };

  // ── shared pieces ──

  const note = showNote && (
    <div className="glance-note" style={{ background: `color-mix(in srgb, ${toneColor(ready.tone)} 10%, transparent)` }}>
      <div style={{ flex: 1, minWidth: 0 }}>
        {ready.tone === 'low' && <div className="caps" style={{ fontSize: 12, color: toneColor(ready.tone) }}>Go easier today</div>}
        {ready.note}
      </div>
      <button className="icon-btn" style={{ width: 28, height: 28 }} aria-label="Dismiss" onClick={() => setNote(false)}>
        <Icon name="x" size={18} />
      </button>
    </div>
  );

  const quick = !inProgress && (
    <RoundIconButton icon="fast_forward" word="Quick" label="Quick start, skipping the check-in" size={56} onClick={onQuickStart} />
  );

  // log something you did, in a few taps; + is any past workout
  const launch = (
    <div className="launch-row">
      {LAUNCH.map(([kind, icon, label]) => (
        <LaunchTile key={kind} icon={icon} label={label} tint="var(--green)" onClick={() => setQuickCardio(kind)} />
      ))}
      <LaunchTile icon="add" label="Log a past workout" word="Log past" onClick={onAddPast} />
    </div>
  );

  const library = (
    <button
      className="corner-btn"
      aria-label="My workouts"
      onClick={(e) => {
        e.stopPropagation();
        openWorkouts();
      }}
    >
      <Icon name="library" size={21} />
      <Caption size={10.5}>Library</Caption>
    </button>
  );

  // today's saved workout (yours or your trainer's), else what you've trained lately
  const saved = scheduled.sessions[0];
  const idleCard = saved ? (
    <WorkoutCard
      name={saved.name}
      exercises={[saved, ...scheduled.addOns].flatMap((w) => w.exercises.map((e) => e.name))}
      list={saved.exercises}
      badges={
        <>
          <WorkoutBadges w={saved} />
          {scheduled.addOns.map((a) => <IconStat key={a.id} icon="add_circle" value={a.name} label="Plus" />)}
        </>
      }
      corner={library}
      actions={<RoundIconButton icon="play_arrow" word="Start" label={`Start ${saved.name}`} size={52} onClick={() => onStartWorkout(saved.id)} />}
    />
  ) : (
    <TrainedCard history={history} corner={library} />
  );

  const strip = <WeekStrip history={history} onOpen={onOpenSession} onLibrary={() => openWorkouts()} />;

  const reviews = (
    <>
      {showMonthly && <Review title="Monthly report" icon="calendar_month" count={monthlyReport.sum?.count} text={monthlyReport.text} />}
      {showReview && <Review title="Weekly review" icon="find_in_page" count={weeklyReview.count} text={weeklyReview.text} />}
      {/* sync status lives in Settings; Today only speaks up when it fails */}
      {syncInfo?.state === 'error' && (
        <div className="foot-note" style={{ color: 'var(--red)', display: 'flex', alignItems: 'center', gap: 6 }}>
          <Icon name="cloud_off" size={18} /> Sync error — {syncInfo.message}
        </div>
      )}
    </>
  );

  return (
    <div className="screen screen--fade-in">
      <TabHeader title="Today" />

      {/* ── phone ── */}
      <div className="dash-mobile">
        <div className="glance">
          {ready && (
            <GlanceTile
              label="Recovery"
              word="Recovery"
              value={ready.label}
              color={toneColor(ready.tone)}
              expanded={showNote}
              onClick={() => setNote(!showNote)}
            >
              <Face mood={MOOD[ready.tone]} size={40} />
            </GlanceTile>
          )}
          <GlanceTile label="Sessions this week" word="This week" value={`${thisWeek}/${target}`} color={thisWeek >= target ? 'var(--green)' : undefined}>
            <Ring fraction={thisWeek / Math.max(target, 1)} size={42} color={thisWeek >= target ? 'var(--green)' : undefined}>
              <Icon name="dumbbell" size={18} fill style={{ color: thisWeek >= target ? 'var(--green)' : 'var(--amber-text)' }} />
            </Ring>
          </GlanceTile>
          <GlanceTile label="Streak" word="Streak" value={`${streak} wk`}>
            <Icon name="flame" size={34} fill style={{ color: streak > 0 ? 'var(--amber)' : 'var(--dim)' }} />
          </GlanceTile>
          <GlanceTile label="Active calories this week" word="Calories" value={kcal >= 10000 ? `${Math.floor(kcal / 1000)}k` : kcal}>
            <Icon name="calories" size={33} fill style={{ color: kcal > 0 ? 'var(--green)' : 'var(--dim)' }} />
          </GlanceTile>
        </div>
        {note}
        <div className="start-row">
          <button className="big-btn" onClick={start}>
            <Icon name="play_arrow" size={24} fill /> {startLabel}
          </button>
          {quick}
        </div>
        {launch}
        {todayPlan ? <PlanCard t={todayPlan} history={history} corner={library} onOpen={onResume} /> : idleCard}
        {strip}
        <Highlights history={history} onRecord={openRecord} onRecords={() => go('records')} />
        {reviews}
      </div>

      {/* ── desktop ── */}
      <div className="dash-desktop">
        <div className="dash-hero">
          <div>
            <span style={{ color: 'var(--muted)', fontSize: 14 }}>{dateCaps}</span>
            <div style={{ display: 'flex', alignItems: 'center', gap: 16, marginTop: 4 }}>
              <h1 className="hero-title">{title}</h1>
              {ready && (
                <button className="face-pill" aria-label={`Recovery: ${ready.label}`} aria-expanded={showNote} style={{ color: toneColor(ready.tone) }} onClick={() => setNote(!showNote)}>
                  <Face mood={MOOD[ready.tone]} size={26} /> {ready.label}
                </button>
              )}
            </div>
          </div>
          <div className="dash-hero__actions">
            <button className="small-btn" onClick={() => openWorkouts()}>
              <Icon name="library" size={18} /> Library
            </button>
            {!inProgress && (
              <button className="small-btn" aria-label="Quick start, skipping the check-in" onClick={onQuickStart}>
                <Icon name="fast_forward" size={18} fill /> Quick
              </button>
            )}
            <button className="big-btn" onClick={start}>
              <Icon name="play_arrow" size={22} fill /> {startLabel}
            </button>
          </div>
        </div>
        {note}
        <Kpis history={history} health={health} target={target} streak={streak} thisWeek={thisWeek} kcal={kcal} />
        <div className="desk-grid desk-grid--2-1">
          <div>
            {strip}
            {todayPlan ? <PlanTable t={todayPlan} history={history} onOpen={onResume} /> : idleCard}
            {launch}
            <Recent history={history} onOpen={onOpenSession} onLog={onAddPast} />
            <RecordsCard history={history} onAll={() => go('records')} />
            {reviews}
          </div>
          <div className="desk-stack">
            <Consistency history={history} target={target} />
            <Recovery health={health} ready={ready} />
            <Lift history={history} />
            <HealthCard health={health} />
          </div>
        </div>
      </div>

      {quickCardio && (
        <QuickCardioSheet kind={quickCardio} onClose={() => setQuickCardio(null)} onSave={onQuickCardio} />
      )}
    </div>
  );
}

/** One number of the week: a picture, the value and its word. */
function GlanceTile({ label, word, value, color, onClick, expanded, children }) {
  const Tag = onClick ? 'button' : 'div';
  return (
    <Tag className="glance__tile" aria-label={`${label}: ${value}`} role={onClick ? undefined : 'img'} aria-expanded={onClick ? expanded : undefined} onClick={onClick}>
      <span className="glance__pic">{children}</span>
      <span className="glance__value" style={{ color }}>{value}</span>
      <Caption>{word}</Caption>
    </Tag>
  );
}

/** Today's numbers: what's planned, and once it's finished what you really did. */
function TodayStats({ t, history }) {
  if (t.finished) {
    const d = doneStats(t);
    const round1 = (n) => Math.round(n * 10) / 10;
    return (
      <>
        {d.min > 0 && <IconStat icon="time" value={round1(d.min)} label="Minutes" word="min" />}
        {d.km > 0 && <IconStat icon="route" value={round1(d.km)} label="Distance" word="km" />}
        {d.kg > 0 && <IconStat icon="scale" value={`${kgShort(d.kg)} kg`} label="Lifted" word="lifted" />}
        {d.rpe > 0 && <IconStat icon="effort" value={d.rpe} label="RPE" word="effort" tint={moodColor(effortMood(d.rpe))} />}
      </>
    );
  }
  const load = projectedLoad(t.plan, history);
  const rpe = averageRPE(t.plan);
  return (
    <>
      {t.plan.estTimeMin ? <IconStat icon="time" value={t.plan.estTimeMin} label="Minutes" word="min" /> : null}
      {load > 0 && <IconStat icon="scale" value={`${kgShort(load)} kg`} label="Target load" word="load" />}
      {rpe && <IconStat icon="effort" value={rpe} label="RPE" word="effort" />}
    </>
  );
}

function PlanCard({ t, history, corner, onOpen }) {
  const p = t.plan;
  const total = t.log.reduce((a, r) => a + r.length, 0);
  const done = t.log.reduce((a, r) => a + r.filter((s) => s.done).length, 0);
  return (
    <WorkoutCard
      name={p.title || p.sessionType}
      session={t}
      color={t.finished ? 'var(--green)' : undefined}
      badges={<TodayStats t={t} history={history} />}
      corner={corner}
      actions={
        t.finished ? (
          <span role="img" aria-label="Completed"><Icon name="verified" size={40} fill style={{ color: 'var(--green)' }} /></span>
        ) : (
          <Ring fraction={total ? done / total : 0} size={60}>
            <RoundIconButton icon="play_arrow" word="Open" label={done ? `Resume, ${done} of ${total} sets done` : "Open today's workout"} size={48} onClick={onOpen} />
          </Ring>
        )
      }
      onClick={t.finished ? undefined : onOpen}
    />
  );
}

/** Nothing planned: the muscles you've trained in the last 7 days. */
function TrainedCard({ history, corner }) {
  const names = useMemo(() => {
    const from = daysAgoStr(6);
    return history
      .filter((s) => s.date >= from)
      .flatMap((s) => s.plan.exercises.filter((_, i) => (s.log?.[i] || []).some(setLogged)).map((e) => e.name));
  }, [history]);
  return <WorkoutCard name="Last 7 days" exercises={names} color="var(--green)" corner={corner} />;
}

/** Mon–Sun: green is what you trained, amber what's planned from today on.
 *  A trained day opens its session, a planned one your workouts. */
function WeekStrip({ history, onOpen, onLibrary }) {
  const saved = listWorkouts();
  if (!history.length && !saved.some((w) => w.kind !== 'addon' && w.days?.length)) return null;
  const today = todayStr();
  const monday = new Date(mondayOf(today) + 'T12:00:00');
  return (
    <div className="day-strip">
      {Array.from({ length: 7 }, (_, i) => {
        const date = new Date(monday);
        date.setDate(date.getDate() + i);
        const iso = isoDay(date);
        const trained = history.filter((s) => s.date === iso);
        const planned = iso >= today ? scheduledFor(iso, saved).sessions : [];
        const last = trained[trained.length - 1];
        const names = last ? trained.flatMap(trainedNames) : planned.flatMap((w) => w.exercises.map((e) => e.name));
        const color = last ? 'var(--green)' : 'var(--amber)';
        const what = last
          ? `trained ${trained.map((s) => s.plan.sessionType).join(', ')}`
          : planned.length ? `planned ${planned.map((w) => w.name).join(', ')}` : 'nothing planned';
        return (
          <button
            key={iso}
            className={'day-strip__day' + (iso === today ? ' day-strip__day--today' : '')}
            disabled={!names.length}
            aria-label={`${date.toLocaleDateString(undefined, { weekday: 'long' })}: ${what}`}
            onClick={() => (last ? onOpen(last) : onLibrary())}
          >
            <span className="caps">{date.toLocaleDateString(undefined, { weekday: 'narrow' })}</span>
            <span className="day-strip__pic">
              {/* a run or a stretch lights no muscles: show the activity */}
              {names.length && !musclesOfSession(names).main.length
                ? <Icon name={figureFor(names[0], last?.plan.sessionType)} size={30} style={{ color }} />
                : <DayBody names={names} color={color} />}
            </span>
            <Caption color={last ? 'var(--green)' : planned.length ? 'var(--amber-text)' : 'var(--dim)'}>
              {last ? last.plan.sessionType : planned[0]?.name || (iso <= today ? '–' : 'Rest')}
            </Caption>
          </button>
        );
      })}
    </div>
  );
}

/** The lift that went up most in the last 30 days, and the milestone closest
 *  to done. Each opens its place in Records. */
function Highlights({ history, onRecord, onRecords }) {
  const { best, next } = useMemo(() => {
    const lift = progressions(history, 30)[0];
    const trend = lift && exerciseSeries(history).find((e) => e.name === lift.name)?.points.slice(-12).map((p) => p.w);
    return { best: lift && { ...lift, trend: trend || [] }, next: nextBenchmark(history) };
  }, [history]);
  if (!history.length || (!best && !next)) return null;
  const gain = best && `${signed(best.to - best.from)} kg`;
  const ring = next && (
    <Ring fraction={next.value / Math.max(next.goal, 1)} size={46}>
      <Icon name={next.icon} size={20} fill style={{ color: 'var(--amber-text)' }} />
    </Ring>
  );
  const count = next && <span className="highlight__value" style={{ color: 'var(--amber-text)' }}>{next.value}/{next.goal}</span>;
  return (
    <div className="highlights">
      {best && (
        <button className="highlight" aria-label={`${best.name}: up ${gain} in 30 days`} onClick={() => onRecord(best.name)}>
          <span className="highlight__pic">
            <ExercisePicture name={best.name} size={46} />
            <Sparkline values={best.trend} />
          </span>
          <span className="highlight__value" style={{ color: 'var(--green)' }}>{gain} <Caption>in 30 days</Caption></span>
          <span className="highlight__name">{best.name}</span>
        </button>
      )}
      {next && (
        <button className="highlight" aria-label={`Next milestone, ${next.title}: ${next.value} of ${next.goal}`} onClick={onRecords}>
          {best ? (
            <>
              <span className="highlight__pic">{ring}<Caption size={13}>Next medal</Caption></span>
              {count}
              <span className="highlight__name">{next.title}</span>
            </>
          ) : (
            <span className="highlight__pic">{ring}<span className="highlight__name" style={{ flex: 1 }}>{next.title}</span>{count}</span>
          )}
        </button>
      )}
    </div>
  );
}

/** The coach's report, folded to one line until you want to read it. */
function Review({ title, icon, count, text }) {
  const [open, setOpen] = useState(false);
  return (
    <div className="card review">
      <button className="review__head" aria-expanded={open} onClick={() => setOpen(!open)}>
        <IconWell icon={icon} />
        <span className="review__title">{title}</span>
        {count ? <IconStat icon="dumbbell" value={count} label="Sessions" word="sessions" /> : null}
        <Icon name="down" size={18} style={{ color: 'var(--dim)', transform: open ? 'rotate(180deg)' : 'none' }} />
      </button>
      {open && <p>{text}</p>}
    </div>
  );
}

// ── desktop cockpit cards ──

function Kpis({ history, health, target, streak, thisWeek, kcal }) {
  const cycle = rangeSummary(history, 28, latestBodyWeightKg(health));
  const delta = deltaPercent(cycle.volume, rangeSummary(history, 56, latestBodyWeightKg(health)).volume - cycle.volume);
  return (
    <div className="kpi-grid">
      <KpiCard label="Total sessions" icon="fitness_center" value={history.length} note={`+${thisWeek} this week`} noteColor="var(--green)">
        <ProgressLine fraction={thisWeek / target} height={4} />
      </KpiCard>
      <KpiCard label="Consistency streak" icon="local_fire_department" value={streak} note="Weeks unbroken">
        <div style={{ display: 'flex', gap: 5 }}>
          {Array.from({ length: 8 }, (_, i) => (
            <span key={i} style={{ flex: 1, height: 6, borderRadius: 3, background: i < Math.min(streak, 8) ? 'var(--amber)' : 'var(--bg-high)' }} />
          ))}
        </div>
      </KpiCard>
      <KpiCard
        label="Active volume"
        icon="scale"
        value={(cycle.volume / 1000).toFixed(cycle.volume >= 10000 ? 0 : 1)}
        unit="T"
        note={delta != null ? `${delta >= 0 ? '+' : ''}${delta}% vs prior 4 wks` : 'Last 4 weeks'}
        noteColor={delta == null ? 'var(--muted)' : delta >= 0 ? 'var(--green)' : 'var(--red)'}
      />
      <KpiCard label="Active kcal" icon="bolt" value={kcal >= 10000 ? `${Math.floor(kcal / 1000)}k` : kcal.toLocaleString()} note="This week" />
    </div>
  );
}

/** Desktop: today's plan as a table — target, effort, rest, last time, sets done. */
function PlanTable({ t, history, onOpen }) {
  const p = t.plan;
  const total = t.log.reduce((a, r) => a + r.length, 0);
  const done = t.log.reduce((a, r) => a + r.filter((s) => s.done).length, 0);
  return (
    <div className="card">
      <div className="row-between" style={{ alignItems: 'flex-start', gap: 16 }}>
        <SessionPicture session={t} height={92} color={t.finished ? 'var(--green)' : undefined} />
        <div style={{ flex: 1, minWidth: 0 }}>
          <div className="hero-title" style={{ fontSize: 30 }}>{p.title || p.sessionType}</div>
          <div className="stats-wrap" style={{ marginTop: 10 }}>
            <TodayStats t={t} history={history} />
            <IconStat icon="sets" value={`${done}/${total}`} label="Sets done" word="sets" />
          </div>
        </div>
        <button className="small-btn" style={{ flexShrink: 0 }} disabled={t.finished} onClick={onOpen}>
          {t.finished ? 'Done' : done ? 'Resume' : 'Start'} <Icon name="arrow_forward" size={16} />
        </button>
      </div>
      <div style={{ margin: '14px 0 4px' }}>
        <ProgressLine fraction={total ? done / total : 0} color={t.finished ? 'var(--green)' : 'var(--amber)'} />
      </div>
      <table className="pr-table plan-table">
        <thead>
          <tr><th>Exercise</th><th>Sets × reps</th><th>Target</th><th>Effort</th><th>Rest</th><th>Last time</th><th>Done</th></tr>
        </thead>
        <tbody>
          {p.exercises.map((ex, i) => {
            const last = lastPerformance(history, ex.name);
            const top = last?.sets.reduce((a, s) => ((parseFloat(s.weight) || 0) > (parseFloat(a.weight) || 0) ? s : a), last.sets[0]);
            const sets = t.log[i] || [];
            const n = sets.filter((s) => s.done).length;
            return (
              <tr key={i}>
                <td>
                  <span className="ex-cell">
                    <ExercisePicture name={ex.name} sessionType={p.sessionType} size={40} done={!!n && n === sets.length} />
                    <span className="pr-row__name">{ex.name}</span>
                    {ex.notes && <InfoButton text={ex.notes} label="Coach's note" />}
                  </span>
                </td>
                <td>{ex.sets} × {ex.reps}</td>
                <td>{ex.suggestedWeight ? <b className="pr-row__num">{ex.suggestedWeight}</b> : '—'}</td>
                <td>{ex.rpe || '—'}</td>
                <td>{ex.rest || '—'}</td>
                <td>{top ? <>{fmtSet(top)}<div className="pr-row__group">{fmtDate(last.date)}</div></> : <span style={{ color: 'var(--dim)' }}>First time</span>}</td>
                <td><span className="caps" style={{ color: n && n === sets.length ? 'var(--green)' : 'var(--muted)' }}>{n}/{sets.length}</span></td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

/** The latest day of watch data, each number with its picture. */
function HealthCard({ health }) {
  const last = [...health].sort((a, b) => (a.date < b.date ? 1 : -1))[0];
  if (!last) return null;
  return (
    <div className="card">
      <div className="row-between" style={{ marginBottom: 12 }}>
        <span className="caps">Health</span>
        <span className="caps" style={{ color: last.date === todayStr() ? 'var(--green)' : undefined }}>{last.date === todayStr() ? 'Today' : fmtDate(last.date)}</span>
      </div>
      <HealthChips numbers={last} />
    </div>
  );
}

function Recent({ history, onOpen, onLog }) {
  const recent = [...history].reverse().slice(0, 3);
  if (!recent.length) return null;
  return (
    <>
      <div className="row-between" style={{ alignItems: 'center', margin: '22px 0 10px' }}>
        <span className="hero-title" style={{ fontSize: 24 }}>Recent workouts</span>
        <button className="caps section-head__action" style={{ color: 'var(--amber-text)' }} onClick={onLog}>+ Log past</button>
      </div>
      <div className="recent-row">
        {recent.map((s) => {
          const cardio = s.plan.exercises.every((e) => logMode(e.name, s.plan.sessionType) === 'cardio');
          const km = cardio ? s.log.flat().reduce((a, x) => a + (parseFloat(x.dist) || 0), 0) : 0;
          return (
            <div key={s.id || s.date} className="card card--tappable recent" onClick={() => onOpen(s)}>
              {cardio ? (
                <IconWell icon={figureFor(s.plan.exercises[0]?.name, 'cardio')} tint="var(--green)" size={64} />
              ) : (
                <SessionPicture session={s} height={76} />
              )}
              <div style={{ flex: 1, minWidth: 0 }}>
                <span style={{ color: 'var(--muted)', fontSize: 12.5 }}>{fmtDate(s.date)}</span>
                <div className="recent__name">{cardio ? s.plan.exercises[0]?.name : s.plan.title || s.plan.sessionType}</div>
                <div className="stats-wrap" style={{ marginTop: 6, gap: '4px 10px' }}>
                  {s.durationMin ? <IconStat icon="time" value={s.durationMin} label="Minutes" word="min" size={13} /> : null}
                  {cardio
                    ? km > 0 && <IconStat icon="route" value={Math.round(km * 10) / 10} label="Distance" word="km" size={13} />
                    : sessionVolume(s) > 0 && <IconStat icon="scale" value={`${kgShort(sessionVolume(s))} kg`} label="Lifted" size={13} />}
                  {s.fin?.rpe ? <IconStat icon="effort" value={s.fin.rpe} label="RPE" tint={moodColor(effortMood(s.fin.rpe))} size={13} /> : null}
                </div>
              </div>
            </div>
          );
        })}
      </div>
    </>
  );
}

function Consistency({ history, target }) {
  const days = new Map();
  for (const s of history) {
    const d = days.get(s.date) || { count: 0, volume: 0 };
    days.set(s.date, { count: d.count + 1, volume: d.volume + sessionVolume(s) });
  }
  const pct = compliance(history, 8, target);
  return (
    <div className="card">
      <div className="row-between" style={{ alignItems: 'center', marginBottom: 10 }}>
        <span className="caps" style={{ color: 'var(--text)' }}><Icon name="calendar_month" size={18} style={{ color: 'var(--amber-text)' }} /> Last 8 weeks</span>
        <span role="img" aria-label={`${pct}% of your target of ${target} a week`}>
          <Ring fraction={pct / 100} size={44} color={pct >= 80 ? 'var(--green)' : undefined}>
            <span className="ring__num">{pct}%</span>
          </Ring>
        </span>
      </div>
      <TrainingHeatmap days={days} weeks={8} cellHeight={14} />
    </div>
  );
}

function Lift({ history }) {
  const s = exerciseSeries(history).filter((e) => e.points.length >= 2).sort((a, b) => b.points.length - a.points.length)[0];
  if (!s) return null;
  const vals = s.points.map((p) => p.w);
  const latest = vals[vals.length - 1];
  const first = vals[0];
  return (
    <div className="card">
      <div className="row-between" style={{ alignItems: 'center', gap: 12 }}>
        <ExercisePicture name={s.name} size={52} />
        <div className="hero-title" style={{ fontSize: 20, flex: 1, minWidth: 0 }}>{s.name}</div>
        <div style={{ textAlign: 'right' }}>
          <div className="hero-title" style={{ fontSize: 32, color: 'var(--amber-text)' }}>{latest} <span style={{ fontSize: 18 }}>KG</span></div>
          <div className="caps" style={{ color: latest >= first ? 'var(--green)' : 'var(--red)', fontSize: 11 }}>{latest >= first ? '+' : ''}{Math.round((latest - first) * 10) / 10} kg</div>
        </div>
      </div>
      <LineChart points={s.points.map((p) => ({ label: fmtDate(p.date), value: p.w }))} unit="kg" />
    </div>
  );
}

function Recovery({ health, ready }) {
  const pts = [...health].sort((a, b) => (a.date < b.date ? -1 : 1)).filter((h) => h.hrv > 0).slice(-30);
  if (pts.length < 2) return null;
  const latest = pts[pts.length - 1].hrv;
  const prior = pts.slice(-8, -1).map((h) => h.hrv);
  const avg = prior.reduce((a, b) => a + b, 0) / (prior.length || 1);
  return (
    <div className="card">
      <div className="row-between" style={{ alignItems: 'center' }}>
        <span className="caps"><Icon name="ecg_heart" size={18} style={{ color: 'var(--green)' }} /> Recovery &amp; HRV</span>
        {ready && <span role="img" aria-label={ready.label}><Face mood={MOOD[ready.tone]} size={30} /></span>}
      </div>
      <div className="row-between" style={{ alignItems: 'baseline', marginTop: 6 }}>
        <span><span className="hero-title" style={{ fontSize: 38 }}>{Math.round(latest)}</span> <span className="caps">ms</span></span>
        {prior.length > 0 && <span className="caps" style={{ color: 'var(--green)', fontSize: 11 }}>{latest - avg >= 0 ? '+' : ''}{Math.round(latest - avg)} ms · 7 days</span>}
      </div>
      <LineChart points={pts.map((h) => ({ label: fmtDate(h.date), value: Math.round(h.hrv) }))} unit="ms" color="var(--green)" />
    </div>
  );
}

function RecordsCard({ history, onAll }) {
  const ms = milestones(history);
  const earned = ms.filter((m) => m.earned);
  const next = nextBenchmark(history);
  const prs = prRecords(history).filter((r) => r.weight).sort((a, b) => (b.weight.w || 0) - (a.weight.w || 0)).slice(0, 3);
  return (
    <div className="card">
      <div className="row-between" style={{ alignItems: 'center' }}>
        <span className="caps" style={{ color: 'var(--text)' }}><Icon name="trophy" size={18} fill style={{ color: 'var(--amber-text)' }} /> {earned.length}/{ms.length} medals</span>
        <button className="caps section-head__action" style={{ color: 'var(--amber-text)' }} onClick={onAll}>Records →</button>
      </div>
      {next && (
        <div className="highlight__pic" style={{ margin: '12px 0' }}>
          <Ring fraction={next.value / Math.max(next.goal, 1)} size={42}><Icon name={next.icon} size={18} fill style={{ color: 'var(--amber-text)' }} /></Ring>
          <span style={{ flex: 1, minWidth: 0 }}><Caption>Next medal</Caption><span className="highlight__name" style={{ display: 'block', color: 'var(--text-body)' }}>{next.title}</span></span>
          <span className="highlight__value" style={{ color: 'var(--amber-text)' }}>{next.value}/{next.goal}</span>
        </div>
      )}
      {prs.map((r) => (
        <div key={r.name} className="ex-row">
          <ExercisePicture name={r.name} size={34} />
          <span className="ex-row__name">{r.name}</span>
          <span className="caps" style={{ color: 'var(--amber-text)', fontSize: 15 }}>{r.weight.w} kg × {r.weight.reps || '?'}</span>
        </div>
      ))}
    </div>
  );
}
