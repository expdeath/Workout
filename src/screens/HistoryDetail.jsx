import React, { useState, useEffect } from 'react';
import Header from '../components/Header';
import Icon from '../components/Icon';
import { IconStat, effortMood, moodColor } from '../components/Pictures';
import { BodyWorks, ExercisePicture } from '../components/BodyMap';
import { IconWell } from '../components/Shell';
import { fmtDate, fmtSet, isFromHealth, setLogged } from '../utils/helpers';
import { askCoach } from '../api/gemini';
import { getAllHealth } from '../db/db';
import { estimateSessionCalories, latestBodyWeightKg } from '../utils/calories';

/** What a session worked, as a picture, and its numbers beside it. */
export function SessionStats({ s, kcal = s.kcal, height = 128 }) {
  const all = [
    ['calendar_month', fmtDate(s.date), 'Date'],
    s.durationMin && ['time', `${s.durationMin} min`, 'Time'],
    kcal > 0 && ['calories', `${kcal.toLocaleString()} cal`, s.kcal ? 'Calories' : 'Calories, estimated'],
    s.avgHr && ['favorite', s.avgHr, 'Average heart rate', 'avg bpm'],
    isFromHealth(s) && ['watch', s.originName || 'Health', 'Recorded by'],
    s.fin?.rpe && ['effort', s.fin.rpe, 'RPE', 'effort', moodColor(effortMood(s.fin.rpe))],
  ].filter(Boolean);
  return (
    <div className="session-stats">
      <BodyWorks names={(s.plan?.exercises || []).map((e) => e.name)} height={height} />
      <div>
        {all.map(([icon, value, label, word, tint]) => (
          <IconStat key={label} icon={icon} value={value} label={label} word={word} tint={tint} size={15} />
        ))}
      </div>
    </div>
  );
}

// Full view of one logged session, with a chat scoped to just it.
// The chat is ephemeral — questions about an old session rarely
// matter next time you open it.
export default function HistoryDetail({ session, history, onBack }) {
  const s = session;
  const [messages, setMessages] = useState([]);
  const [input, setInput] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [healthLog, setHealthLog] = useState([]);

  useEffect(() => {
    getAllHealth().then(setHealthLog).catch(() => {});
  }, []);

  const send = async () => {
    const text = input.trim();
    if (!text || busy) return;
    const next = [...messages, { role: 'user', text }];
    setMessages(next);
    setInput('');
    setError('');
    setBusy(true);
    try {
      const reply = await askCoach(next, { history, healthLog, focusSession: s });
      setMessages([...next, { role: 'coach', text: reply }]);
    } catch (e) {
      setError(
        /status|empty/i.test(e.message || '')
          ? 'The coach didn’t answer — check your API key in Settings, then try again.'
          : e.message || 'The coach is unreachable — try again.'
      );
    }
    setBusy(false);
  };

  const kcal = estimateSessionCalories(s, latestBodyWeightKg(healthLog));

  const exercises = (s.plan?.exercises || [])
    .map((ex, exI) => ({
      name: ex.name,
      sets: (s.log?.[exI] || []).filter(setLogged),
    }))
    .filter((ex) => ex.sets.length > 0);

  return (
    <div className="screen screen--slide-in">
      <Header title={s.plan?.sessionType} onBack={onBack} />

      <SessionStats s={s} kcal={kcal} />
      {s.fin?.pain && <div className="icon-line" style={{ color: 'var(--red)' }}><Icon name="pain" size={20} fill /> {s.fin.pain}</div>}

      {/* every exercise in one card: name, then its sets on one line */}
      {exercises.length > 0 && (
        <div className="card">
          {exercises.map((ex, i) => (
            <div key={i} className="ex-cell" style={i ? { borderTop: '1px solid var(--border)', marginTop: 10, paddingTop: 10 } : undefined}>
              <ExercisePicture name={ex.name} sessionType={s.plan?.sessionType} size={44} />
              <div style={{ minWidth: 0 }}>
                <div style={{ fontSize: 15, fontWeight: 600 }}>{ex.name}</div>
                <div style={{ fontSize: 13.5, color: 'var(--muted)' }}>{ex.sets.map(fmtSet).join('  ·  ')}</div>
              </div>
            </div>
          ))}
        </div>
      )}

      {exercises.length === 0 && (
        <p className="body" style={{ fontSize: 13.5, color: 'var(--muted)', marginTop: 10 }}>
          {s.fin?.feedback || 'No sets were logged for this session.'}
        </p>
      )}

      {s.fin?.feedback && exercises.length > 0 && (
        <div className="icon-line"><Icon name="words" size={20} fill /> {s.fin.feedback}</div>
      )}

      {s.debrief && (
        <div className="card step-card">
          <span role="img" aria-label="Coach debrief"><IconWell icon="coach" size={34} /></span>
          <p className="body">{s.debrief}</p>
        </div>
      )}

      <div style={{ display: 'flex', flexDirection: 'column', gap: 10, marginTop: 16 }}>
        {messages.map((m, i) => (
          <div key={i} className={'chat-bubble' + (m.role === 'user' ? ' chat-bubble--user' : '')}>
            {m.text}
          </div>
        ))}
        {busy && <div className="chat-bubble pulse">…</div>}
        {error && <div className="err-box" style={{ marginTop: 0 }}>{error}</div>}
      </div>
      <div style={{ display: 'flex', gap: 8, alignItems: 'center', marginTop: 12 }}>
        <input
          className="input"
          style={{ marginTop: 0, flex: 1 }}
          placeholder="Ask about this session…"
          value={input}
          onChange={(e) => setInput(e.target.value.slice(0, 500))}
          onKeyDown={(e) => e.key === 'Enter' && send()}
        />
        <button className="chat-send" aria-label="Send" onClick={send} disabled={busy || !input.trim()}>
          <Icon name="arrow_upward" size={22} />
        </button>
      </div>
      <div style={{ height: 24 }} />
    </div>
  );
}
