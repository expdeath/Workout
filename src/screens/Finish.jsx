import React, { useEffect, useMemo, useState } from 'react';
import Header from '../components/Header';
import Icon from '../components/Icon';
import { EffortSlider } from '../components/Pictures';
import { BodyPicker, ExercisePicture } from '../components/BodyMap';

const CONFETTI_COLORS = ['#F5A623', '#39D0B8', '#F26D5B', '#7EA6F5', '#E4C1F9'];

export default function Finish({ fin, setFin, prs = [], onSave, onBack }) {
  // PR celebration: one confetti burst + a buzz when the screen opens
  const [confetti, setConfetti] = useState(prs.length > 0);
  const pieces = useMemo(
    () =>
      Array.from({ length: 28 }, (_, i) => ({
        left: `${(i * 37 + 13) % 100}%`,
        background: CONFETTI_COLORS[i % CONFETTI_COLORS.length],
        animationDelay: `${(i % 7) * 0.12}s`,
        animationDuration: `${2 + ((i * 13) % 10) / 10}s`,
      })),
    []
  );
  useEffect(() => {
    if (!confetti) return;
    try {
      navigator.vibrate?.([100, 60, 100, 60, 200]);
    } catch { /* no haptics */ }
    const t = setTimeout(() => setConfetti(false), 3200);
    return () => clearTimeout(t);
  }, [confetti]);

  return (
    <div className="screen screen--slide-in">
      {confetti && (
        <div className="confetti-burst" aria-hidden="true">
          {pieces.map((s, i) => (
            <span key={i} style={s} />
          ))}
        </div>
      )}
      <Header title="How did it go?" onBack={onBack} />

      {prs.length > 0 && (
        <div className="pr-banner">
          <div className="pr-banner__title"><Icon name="trophy" size={24} fill /> New record{prs.length > 1 ? 's' : ''}</div>
          {prs.map((p) => (
            <div key={p.name + p.kind} className="ex-row">
              <ExercisePicture name={p.name} size={44} />
              <span className="ex-row__name">{p.name}</span>
              <span className="pr-banner__num">
                <span style={{ color: 'var(--muted)' }}>{p.from}</span>
                <Icon name="arrow_forward" size={16} style={{ color: 'var(--muted)' }} />
                {p.to} kg
                {p.kind !== 'weight' && <span className="caps" style={{ fontSize: 11 }}>1RM</span>}
              </span>
            </div>
          ))}
        </div>
      )}

      <div className="card" style={{ marginTop: 0 }}>
        <EffortSlider rpe={fin.rpe} onChange={(rpe) => setFin({ ...fin, rpe })} />
        <div className="ask-line">
          <Icon name="pain" size={24} fill={!!fin.pain} style={{ color: fin.pain ? 'var(--red)' : 'var(--muted)' }} />
          <span>Pain?</span>
          {fin.pain && (
            <button className="icon-btn" style={{ marginLeft: 'auto', width: 32, height: 28 }} aria-label="No pain" onClick={() => setFin({ ...fin, pain: '' })}>
              <Icon name="x" size={20} />
            </button>
          )}
        </div>
        <BodyPicker text={fin.pain} height={230} onChange={(pain) => setFin({ ...fin, pain })} />
      </div>

      <div className="ask-line" style={{ border: 'none', margin: '14px 0 0', padding: 0 }}>
        <Icon name="words" size={24} fill style={{ color: 'var(--muted)' }} />
        <input
          className="input"
          style={{ marginTop: 0 }}
          aria-label="Too easy? Too hard?"
          placeholder="Too easy? Too hard?"
          value={fin.feedback}
          onChange={(e) => setFin({ ...fin, feedback: e.target.value })}
        />
      </div>

      <button className="big-btn" onClick={onSave} style={{ marginTop: 22 }}>
        Save session
      </button>
    </div>
  );
}
