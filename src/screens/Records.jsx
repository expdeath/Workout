import React, { useEffect, useMemo, useState } from 'react';
import { fmtDate, daysAgoStr, todayStr } from '../utils/helpers';
import { prRecords, exerciseSeries, weekStats, sessionVolume, muscleGroupOf } from '../utils/stats';
import { getAISettings } from '../utils/storage';
import { milestones, keyMilestones, nextBenchmark, weeklyTarget } from '../utils/dashboard';
import { LineChart } from '../components/Charts';
import { TabHeader, SectionHead, ProgressLine, IconWell, PageHero, KpiCard, StatTile, useDesktop } from '../components/Shell';
import Icon from '../components/Icon';
import { Caption, IconStat, Ring, RoundIconButton } from '../components/Pictures';
import { ExercisePicture } from '../components/BodyMap';

/** The honor roll (milestones unlocked), lifetime stats, the milestone
 *  grid with progress, personal records (tap one for its est. 1RM
 *  trend) and the next benchmark in reach. The iOS RecordsView mirrors
 *  the phone layout; desktops get a PR table with a detail panel. */
export default function Records({ history, pick }) {
  if (useDesktop()) return <RecordsDesktop history={history} pick={pick} />;
  return <RecordsPhone history={history} pick={pick} />;
}

// ── Share / export ──

const csvCell = (v) => (/[",\n]/.test(String(v ?? '')) ? `"${String(v).replace(/"/g, '""')}"` : String(v ?? ''));

/** Every personal record as a spreadsheet. */
function exportRecordsCsv(history) {
  const rows = prRecords(history)
    .filter((r) => r.weight)
    .map((r) => [r.name, muscleGroupOf(r.name), r.weight.w, r.weight.reps || '', r.weight.date, r.e1rm?.v ?? '', r.e1rm?.date ?? '', r.count]);
  const csv = [['Exercise', 'Muscle group', 'Best weight (kg)', 'Reps', 'Best set date', 'Est. 1RM (kg)', 'Est. 1RM date', 'Sets logged'], ...rows]
    .map((r) => r.map(csvCell).join(','))
    .join('\n');
  const a = document.createElement('a');
  a.href = URL.createObjectURL(new Blob([csv], { type: 'text/csv' }));
  a.download = `coach-records-${todayStr()}.csv`;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}

/** A short text summary through the system share sheet, or the clipboard. */
async function shareRecords(history) {
  const records = prRecords(history).filter((r) => r.weight).sort((a, b) => (b.e1rm?.v || b.weight.w) - (a.e1rm?.v || a.weight.w));
  const earned = milestones(history).filter((m) => m.earned);
  const text = [
    `My training records — ${history.length} sessions, ${records.length} PRs, ${earned.length} milestones`,
    ...records.slice(0, 6).map((r) => `• ${r.name}: ${r.weight.w} kg × ${r.weight.reps || '?'}${r.e1rm ? ` (est. 1RM ${r.e1rm.v} kg)` : ''}`),
    earned.length ? `Latest milestone: ${earned[earned.length - 1].title}` : '',
  ]
    .filter(Boolean)
    .join('\n');
  if (navigator.share) {
    try {
      await navigator.share({ title: 'My training records', text });
      return 'Shared';
    } catch (e) {
      if (e.name === 'AbortError') return '';
    }
  }
  await navigator.clipboard.writeText(text);
  return 'Copied to clipboard';
}

/** Share + CSV: round buttons on phones, labelled ones on desktops. */
function ShareExport({ history, compact }) {
  const [msg, setMsg] = useState('');
  const flash = (m) => {
    setMsg(m);
    if (m) setTimeout(() => setMsg(''), 2500);
  };
  const share = () => shareRecords(history).then(flash).catch(() => flash("Couldn't share"));
  const csv = () => {
    exportRecordsCsv(history);
    flash('Downloaded');
  };
  return (
    <>
      {msg && <span className="caps share-msg" role="status">{msg}</span>}
      {compact ? (
        <>
          <RoundIconButton icon="share" word="Share" label="Share" size={50} onClick={share} />
          <RoundIconButton icon="table" word="CSV" label="Export CSV" size={50} onClick={csv} />
        </>
      ) : (
        <>
          <button className="small-btn" onClick={share}><Icon name="share" size={18} /> Share</button>
          <button className="small-btn" onClick={csv}><Icon name="download" size={18} /> Export CSV</button>
        </>
      )}
    </>
  );
}

/** Medals: how many are earned, as a ring around the cup. */
const MedalRing = ({ earned, total, size = 76 }) => (
  <Ring fraction={earned / Math.max(total, 1)} size={size} line={6}><Icon name="trophy" size={Math.round(size * 0.44)} fill style={{ color: 'var(--amber-text)' }} /></Ring>
);

/** Lit once earned, a ring filling up until then. */
function Medal({ m, size = 56 }) {
  return (
    <div className="medal" role="img" aria-label={`${m.title}: ${m.earned ? 'earned' : `${m.value} of ${m.goal}`}`}>
      <Ring fraction={m.earned ? 1 : m.value / Math.max(m.goal, 1)} size={size} line={3} color={m.earned ? undefined : 'rgba(245,158,11,0.5)'}>
        <Icon name={m.icon} size={Math.round(size * 0.44)} fill={m.earned} style={{ color: m.earned ? 'var(--amber-text)' : 'var(--dim)' }} />
      </Ring>
      <span className="medal__title" style={{ color: m.earned ? 'var(--text)' : 'var(--muted)' }}>{m.title}</span>
    </div>
  );
}

function NextMedal({ next }) {
  return (
    <div className="card" style={{ display: 'flex', alignItems: 'center', gap: 12 }} role="img" aria-label={`Next milestone, ${next.title}: ${next.value} of ${next.goal}`}>
      <IconWell icon={next.icon} size={38} fill />
      <div style={{ flex: 1, minWidth: 0 }}>
        <div style={{ fontWeight: 500, fontSize: 15, marginBottom: 7 }}>{next.title}</div>
        <ProgressLine fraction={next.value / Math.max(next.goal, 1)} height={6} />
      </div>
      <b className="next-count">{next.value}/{next.goal}</b>
    </div>
  );
}

function RecordsPhone({ history, pick }) {
  const records = prRecords(history)
    .filter((r) => r.weight)
    .sort((a, b) => (a.weight.date < b.weight.date ? 1 : -1));
  const series = exerciseSeries(history);
  const [openEx, setOpenEx] = useState(pick?.name || null); // exercise name or null
  const [showAll, setShowAll] = useState(!!pick);
  useEffect(() => {
    if (!pick) return;
    setOpenEx(pick.name);
    setShowAll(true);
    setTimeout(() => document.querySelector('.pr-card--open')?.scrollIntoView({ block: 'center' }), 50);
  }, [pick]);
  const totalVolume = history.reduce((a, s) => a + sessionVolume(s), 0);
  const { streak } = weekStats(history, weeklyTarget(getAISettings()));
  const all = milestones(history);
  const earned = all.filter((m) => m.earned).length;
  const next = nextBenchmark(history);
  const newCutoff = daysAgoStr(6);

  return (
    <div className="screen screen--slide-in">
      <TabHeader title="Records" />

      <div className="card honor-card">
        <MedalRing earned={earned} total={all.length} />
        <div role="img" aria-label={`${earned} of ${all.length} milestones, ${records.length} personal records`} style={{ flex: 1, minWidth: 0 }}>
          <div className="hero-title" style={{ fontSize: 34, lineHeight: 1 }}>{earned}/{all.length}</div>
          <Caption size={13}>medals</Caption>
          <div style={{ marginTop: 6 }}><IconStat icon="medal" value={records.length} label="Personal records" word="records" tint="var(--green)" size={16} /></div>
        </div>
        <ShareExport history={history} compact />
      </div>

      <div className="stat-row">
        <StatTile icon="dumbbell" label="Sessions" value={history.length} />
        <StatTile icon="scale" label="Lifted" value={tonnes(totalVolume)} unit="t" />
        <StatTile icon="flame" label="Streak" value={streak} unit="wk" />
      </div>

      <div className="card medals">
        {keyMilestones(history).map((m) => <Medal key={m.id} m={m} />)}
      </div>

      <SectionHead
        title="Personal records"
        trailing={records.length > 6 ? (showAll ? 'Top 6' : 'All PRs') : null}
        onTrailing={() => setShowAll(!showAll)}
      />
      {records.length === 0 && (
        <p className="body" style={{ color: 'var(--muted)' }}>Log a weight to set one.</p>
      )}
      {(showAll ? records : records.slice(0, 6)).map((r) => {
        const isOpen = openEx?.toLowerCase() === r.name.toLowerCase();
        const isNew = r.weight.date >= newCutoff;
        const pts = series.find((e) => e.name === r.name)?.points || [];
        return (
          <div key={r.name} className={'pr-card' + (isOpen ? ' pr-card--open' : '')} onClick={() => setOpenEx(isOpen ? null : r.name)}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <span className="pr-pic">
                <ExercisePicture name={r.name} size={46} />
                {isNew && <span role="img" aria-label="New"><Icon name="star" size={15} fill className="pr-pic__new" /></span>}
              </span>
              <div className="pr-card__name" style={{ flex: 1, minWidth: 0 }}>{r.name}</div>
              <span style={{ whiteSpace: 'nowrap' }}>
                <span className="hero-title" style={{ fontSize: 22, color: 'var(--amber-text)' }}>{r.weight.w}</span>
                <span className="caps" style={{ fontSize: 11, marginLeft: 3 }}>kg × {r.weight.reps || '?'}</span>
              </span>
              <Icon name="down" size={18} style={{ color: 'var(--dim)', transform: isOpen ? 'rotate(180deg)' : 'none' }} />
            </div>
            {isOpen && r.e1rm && <div className="pr-1rm">1RM ≈ {r.e1rm.v} kg</div>}
            {isOpen && pts.length >= 2 && (
              <div style={{ marginTop: 8 }} onClick={(e) => e.stopPropagation()}>
                <LineChart points={pts.map((p) => ({ label: p.date.slice(5), value: p.e || p.w }))} unit="kg" />
              </div>
            )}
            {isOpen && pts.length < 2 && (
              <p style={{ fontSize: 13, color: 'var(--dim)', marginTop: 6 }}>One more session unlocks the trend.</p>
            )}
          </div>
        );
      })}

      {next && <NextMedal next={next} />}
    </div>
  );
}

const tonnes = (kg) => (kg >= 10000 ? Math.round(kg / 1000) : (kg / 1000).toFixed(1));

function RecordsDesktop({ history, pick }) {
  const records = useMemo(
    () => prRecords(history).filter((r) => r.weight).sort((a, b) => (b.e1rm?.v || b.weight.w) - (a.e1rm?.v || a.weight.w)),
    [history]
  );
  const series = useMemo(() => exerciseSeries(history), [history]);
  const [group, setGroup] = useState('All');
  const [picked, setPicked] = useState(pick?.name || null);
  // opened from search: select that lift and bring its row into view
  useEffect(() => {
    if (!pick) return;
    setGroup('All');
    setPicked(pick.name);
    setTimeout(() => document.querySelector('.pr-row--on')?.scrollIntoView({ block: 'center' }), 50);
  }, [pick]);
  const totalVolume = history.reduce((a, s) => a + sessionVolume(s), 0);
  const { streak } = weekStats(history, weeklyTarget(getAISettings()));
  const all = milestones(history);
  const earned = all.filter((m) => m.earned).length;
  const next = nextBenchmark(history);
  const newCutoff = daysAgoStr(6);
  const monthCutoff = daysAgoStr(29);
  const fresh = records.filter((r) => r.weight.date >= monthCutoff).length;

  const groups = ['All', ...new Set(records.map((r) => muscleGroupOf(r.name)))];
  const shown = group === 'All' ? records : records.filter((r) => muscleGroupOf(r.name) === group);
  const sel = shown.find((r) => r.name.toLowerCase() === picked?.toLowerCase()) || shown[0];
  const pts = sel ? series.find((e) => e.name === sel.name)?.points || [] : [];
  const e1 = pts.filter((p) => p.e != null);
  const trend = e1.length >= 2 ? e1.map((p) => ({ label: fmtDate(p.date), value: p.e })) : pts.map((p) => ({ label: fmtDate(p.date), value: p.w }));

  return (
    <div className="screen screen--fade-in">
      <TabHeader title="Records" />
      <PageHero
        title="Records"
      >
        <ShareExport history={history} />
      </PageHero>

      <div className="kpi-grid">
        <KpiCard label="Personal records" icon="emoji_events" value={records.length} note={fresh ? `+${fresh} in 30 days` : null} noteColor="var(--green)" />
        <KpiCard label="Lifetime volume" icon="scale" value={tonnes(totalVolume)} unit="T" />
        <KpiCard label="Sessions" icon="calendar_month" value={history.length} />
        <KpiCard label="Streak" icon="local_fire_department" value={streak} unit="WK" />
      </div>

      <div className="card" style={{ marginTop: 20 }}>
        <div className="honor-line">
          <MedalRing earned={earned} total={all.length} size={64} />
          <span className="hero-title" style={{ fontSize: 28 }}>{earned}/{all.length}</span>
          <Caption size={14}>medals</Caption>
        </div>
        <div className="medal-wall">
          {all.map((m) => <Medal key={m.id} m={m} size={64} />)}
        </div>
      </div>

      <div className="desk-grid desk-grid--2-1">
        <div className="card">
          <div className="row-between" style={{ alignItems: 'center', marginBottom: 6 }}>
            <span className="hero-title" style={{ fontSize: 22 }}>Personal records</span>
            <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap', justifyContent: 'flex-end' }}>
              {groups.map((g) => (
                <button key={g} className={'chip' + (group === g ? ' chip-on' : '')} onClick={() => setGroup(g)}>{g}</button>
              ))}
            </div>
          </div>
          {shown.length === 0 ? (
            <p className="body" style={{ color: 'var(--muted)', padding: '24px 0' }}>Log a weight to set one.</p>
          ) : (
            <table className="pr-table">
              <thead>
                <tr>
                  <th>Exercise</th>
                  <th>Best set</th>
                  <th>Est. 1RM</th>
                  <th>Sets logged</th>
                  <th>Set on</th>
                </tr>
              </thead>
              <tbody>
                {shown.map((r) => (
                  <tr key={r.name} className={'pr-row' + (r === sel ? ' pr-row--on' : '')} onClick={() => setPicked(r.name)}>
                    <td>
                      <span className="ex-cell">
                        <ExercisePicture name={r.name} size={40} />
                        <span className="pr-row__name">
                          {r.weight.date >= newCutoff && <span className="caps pr-row__new">New</span>}
                          {r.name}
                        </span>
                      </span>
                    </td>
                    <td><b className="pr-row__num">{r.weight.w}</b> kg × {r.weight.reps || '?'}</td>
                    <td>{r.e1rm ? <><b className="pr-row__num pr-row__num--dim">{r.e1rm.v}</b> kg</> : '—'}</td>
                    <td>{r.count}</td>
                    <td>{fmtDate(r.weight.date)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>

        <div>
          {sel && (
            <div className="card">
              <span className="ex-cell">
                <ExercisePicture name={sel.name} size={72} />
                <span className="hero-title" style={{ fontSize: 26 }}>{sel.name}</span>
              </span>
              <div className="pr-detail__stats">
                <div><span className="caps">Best set</span><b>{sel.weight.w}<small> kg × {sel.weight.reps || '?'}</small></b></div>
                <div><span className="caps">Est. 1RM</span><b>{sel.e1rm ? sel.e1rm.v : '—'}<small>{sel.e1rm ? ' kg' : ''}</small></b></div>
              </div>
              <div className="caps" style={{ margin: '14px 0 4px' }}>{e1.length >= 2 ? 'Est. 1RM over time' : 'Heaviest set over time'}</div>
              {trend.length >= 2 ? (
                <LineChart points={trend} unit="kg" height={220} />
              ) : (
                <p style={{ fontSize: 13, color: 'var(--dim)' }}>One more session unlocks the trend.</p>
              )}
              {pts.length >= 2 && (
                <div className="row-between" style={{ fontSize: 13, color: 'var(--muted)', marginTop: 8 }}>
                  <span className="icon-line" style={{ margin: 0 }}><Icon name="history" size={18} /> {fmtDate(pts[0].date)}</span>
                  <span style={{ color: pts[pts.length - 1].w >= pts[0].w ? 'var(--green)' : 'var(--red)' }}>
                    {pts[pts.length - 1].w >= pts[0].w ? '+' : ''}{Math.round((pts[pts.length - 1].w - pts[0].w) * 10) / 10} kg
                  </span>
                </div>
              )}
            </div>
          )}
          {next && <NextMedal next={next} />}
        </div>
      </div>
    </div>
  );
}
