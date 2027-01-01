import React, { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import Icon from './Icon';
import { parseHealthNumbers } from '../utils/stats';
import { WEEKDAYS, WEEK_ORDER } from '../utils/workouts';

// Pictures that stand in for words: faces for how something feels, rings
// for how far along you are, an icon and one short word beside a number —
// and an ⓘ for the explanations that used to sit on the screen. The iOS
// twins are in Components/Pictures.swift.

/** 1 good … 0 so-so … −1 bad → its colour */
export const moodColor = (mood) => (mood > 0.33 ? 'var(--green)' : mood < -0.33 ? 'var(--red)' : 'var(--amber-text)');

/** How it feels, as a face. `blank`: not answered yet. */
export function Face({ mood = 0, size = 32, color, blank = false }) {
  const ink = color || (blank ? 'var(--dim)' : moodColor(mood));
  const y = 65.5 - 5 * mood;
  return (
    <svg width={size} height={size} viewBox="0 0 100 100" fill="none" stroke={ink} strokeWidth="7.5" strokeLinecap="round" aria-hidden="true" style={{ display: 'block' }}>
      <circle cx="50" cy="50" r="45.5" strokeDasharray={blank ? '11 13' : undefined} />
      <rect x="31.8" y="33" width="8.4" height="15" rx="4.2" fill={ink} stroke="none" />
      <rect x="59.8" y="33" width="8.4" height="15" rx="4.2" fill={ink} stroke="none" />
      {!blank && <path d={`M31 ${y} Q50 ${y + 27 * mood} 69 ${y}`} />}
    </svg>
  );
}

/** How far along, as a ring around a picture. */
export function Ring({ fraction, color = 'var(--amber)', size = 44, line = 4, children }) {
  const r = (size - line) / 2;
  const c = 2 * Math.PI * r;
  const f = Math.max(0, Math.min(1, fraction || 0));
  return (
    <span className="ring" style={{ width: size, height: size }}>
      <svg width={size} height={size} aria-hidden="true">
        <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke="var(--bg-high)" strokeWidth={line} />
        {f > 0 && (
          <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke={color} strokeWidth={line} strokeLinecap="round" strokeDasharray={`${c * f} ${c}`} transform={`rotate(-90 ${size / 2} ${size / 2})`} />
        )}
      </svg>
      <span className="ring__in">{children}</span>
    </span>
  );
}

/** The one small word that names an icon. */
export function Caption({ children, color, size }) {
  return <span className="cap-word" style={{ color, fontSize: size }}>{children}</span>;
}

/** A number with a picture and a small word: ⏱ 55 min. Screen readers get
 *  the full `label`. */
export function IconStat({ icon, value, label, word = '', tint = 'var(--muted)', color, size = 14 }) {
  return (
    <span className="icon-stat" role="img" aria-label={`${label} ${value}`} style={{ fontSize: size }}>
      <Icon name={icon} size={Math.round(size * 1.2)} style={{ color: tint }} />
      <span className="icon-stat__value" style={{ color }}>{value}</span>
      {word && <Caption size={size * 0.88}>{word}</Caption>}
    </span>
  );
}

/** An icon with its word under it: the buttons of the top bar. */
export function BarIcon({ icon, word, size = 21 }) {
  return (
    <span className="bar-icon">
      <Icon name={icon} size={size} />
      <span className="bar-icon__word">{word}</span>
    </span>
  );
}

/** A round glass button: an icon, and its word inside. */
export function RoundIconButton({ icon, word, label, size = 52, onClick, disabled }) {
  return (
    <button className="round-btn" style={{ width: size, height: size }} aria-label={label} onClick={onClick} disabled={disabled}>
      <Icon name={icon} size={Math.round(size * (word ? 0.4 : 0.46))} fill />
      {word && <span className="round-btn__word" style={{ fontSize: Math.max(size * 0.19, 9.5) }}>{word}</span>}
    </button>
  );
}

/** An explanation that stays out of the way: a small ⓘ that opens it in a
 *  bubble. Escape, or a click anywhere else, closes it. */
export function InfoButton({ text, label = "What's this?", icon = 'info', word = '', color = 'var(--muted)' }) {
  const [at, setAt] = useState(null); // where the button is, while open
  const btn = useRef(null);
  const bubble = useRef(null);
  useLayoutEffect(() => {
    const el = bubble.current;
    if (!at || !el) return;
    const w = el.offsetWidth;
    const h = el.offsetHeight;
    el.style.left = `${Math.max(12, Math.min(at.left + at.width / 2 - w / 2, window.innerWidth - w - 12))}px`;
    el.style.top = `${at.bottom + 8 + h > window.innerHeight - 12 && at.top - h - 8 > 12 ? at.top - h - 8 : at.bottom + 8}px`;
  }, [at]);
  useEffect(() => {
    if (!at) return undefined;
    const close = () => setAt(null);
    const onDown = (e) => !bubble.current?.contains(e.target) && !btn.current?.contains(e.target) && close();
    const onKey = (e) => {
      if (e.key !== 'Escape') return;
      e.stopPropagation(); // the bubble only, not the sheet under it
      close();
      btn.current?.focus();
    };
    document.addEventListener('pointerdown', onDown);
    document.addEventListener('keydown', onKey, true);
    window.addEventListener('scroll', close, true);
    window.addEventListener('resize', close);
    return () => {
      document.removeEventListener('pointerdown', onDown);
      document.removeEventListener('keydown', onKey, true);
      window.removeEventListener('scroll', close, true);
      window.removeEventListener('resize', close);
    };
  }, [at]);
  return (
    <>
      <button
        ref={btn}
        type="button"
        className="info-btn"
        aria-label={label}
        aria-expanded={!!at}
        style={{ color }}
        onClick={(e) => {
          e.stopPropagation();
          setAt(at ? null : btn.current.getBoundingClientRect());
        }}
      >
        <Icon name={icon} size={18} />
        {word && <Caption color={color} size={13}>{word}</Caption>}
      </button>
      {at && createPortal(<div ref={bubble} className="info-bubble" role="tooltip">{text}</div>, document.body)}
    </>
  );
}

// ── Questions answered with pictures ──

/** One question on one line: its icon (with its name in small letters) and
 *  the answers beside it. */
export function AskRow({ icon, title, tint = 'var(--amber-text)', children }) {
  return (
    <div className="ask-row">
      <div className="ask-row__q">
        <Icon name={icon} size={25} fill style={{ color: tint }} />
        <span className="caps">{title}</span>
      </div>
      <div className="ask-row__a">{children}</div>
    </div>
  );
}

/** Good · so-so · bad as three faces: [[value, mood]], best first. */
export function FaceChoice({ options, value, onChange, label }) {
  return (
    <div className="face-choice" role="group" aria-label={label}>
      {options.map(([v, mood]) => {
        const on = v === value;
        const tint = moodColor(mood);
        return (
          <button
            key={v}
            type="button"
            className="face-choice__btn"
            aria-label={v}
            aria-pressed={on}
            style={on ? { borderColor: tint, background: `color-mix(in srgb, ${tint} 14%, transparent)` } : undefined}
            onClick={() => onChange(v)}
          >
            <Face mood={mood} size={30} color={on ? tint : 'var(--dim)'} />
            <Caption color={on ? tint : undefined}>{v}</Caption>
          </button>
        );
      })}
    </div>
  );
}

/** Choices as pictures, each with its word: [[value, label, icon]]. */
export function IconChoice({ options, value, onChange, label }) {
  return (
    <div className="icon-choice" role="group" aria-label={label}>
      {options.map(([v, l, icon]) => (
        <button key={v} type="button" className={'icon-choice__btn' + (v === value ? ' icon-choice__btn--on' : '')} aria-label={l} aria-pressed={v === value} onClick={() => onChange(v)}>
          <Icon name={icon} size={21} />
          <Caption size={10.5}>{l}</Caption>
        </button>
      ))}
    </div>
  );
}

/** 1–4 easy, 7 working, 10 all out */
export const effortMood = (rpe) => Math.max(-1, Math.min(1, (7 - rpe) / 3));

/** How hard it was: a face that goes from relaxed to wrecked as you slide. */
export function EffortSlider({ rpe, onChange }) {
  const tint = moodColor(effortMood(rpe));
  return (
    <div className="effort">
      <span className="effort__face">
        <Face mood={effortMood(rpe)} size={44} />
        <Caption>Effort</Caption>
      </span>
      <input type="range" className="slider" min="1" max="10" step="1" aria-label="Effort" aria-valuetext={`${rpe} of 10`} value={rpe} style={{ accentColor: tint }} onChange={(e) => onChange(Number(e.target.value))} />
      <span className="effort__value" style={{ color: tint }} aria-hidden="true">{rpe}</span>
    </div>
  );
}

/** Mon–Sun as seven dots, the days it's on lit (0 = Sunday … 6 = Saturday). */
export function DayDots({ days }) {
  const on = WEEK_ORDER.filter((d) => days.includes(d));
  return (
    <span className="day-dots" role="img" aria-label={on.length ? on.map((d) => WEEKDAYS[d]).join(', ') : 'Not scheduled'}>
      {WEEK_ORDER.map((d) => (
        <span key={d} className={'day-dots__d' + (days.includes(d) ? ' day-dots__d--on' : '')}>{WEEKDAYS[d][0]}</span>
      ))}
    </span>
  );
}

const round1 = (n) => String(Math.round(n * 10) / 10);

/** A day's health numbers, each with its picture: from the watch's `text`,
 *  or a stored day's `numbers`. */
export function HealthChips({ text, numbers }) {
  const n = numbers || parseHealthNumbers(text || '') || {};
  const all = [
    n.sleepH && ['bed', `${round1(n.sleepH)} h`, 'Sleep', 'sleep'],
    n.hrv && ['ecg_heart', `${round1(n.hrv)} ms`, 'HRV', 'HRV'],
    n.rhr && ['favorite', `${Math.round(n.rhr)}`, 'Resting heart rate', 'resting'],
    n.steps && ['footprint', Math.round(n.steps).toLocaleString(), 'Steps', 'steps'],
    n.kcal && ['bolt', `${Math.round(n.kcal)} cal`, 'Active calories', 'active'],
    n.exerciseMin && ['directions_run', `${Math.round(n.exerciseMin)} min`, 'Exercise', 'exercise'],
    n.distKm && ['route', `${round1(n.distKm)} km`, 'Distance', 'distance'],
    n.vo2max && ['pulmonology', round1(n.vo2max), 'VO2 max', 'VO2'],
    n.spo2 && ['water_drop', `${round1(n.spo2)}%`, 'Blood oxygen', 'oxygen'],
    n.respRate && ['air', `${round1(n.respRate)}/min`, 'Breathing rate', 'breaths'],
    n.wristC && ['device_thermostat', `${round1(n.wristC)}°`, 'Wrist temperature', 'wrist'],
  ].filter(Boolean);
  // words it can't read as numbers still reach the coach: show them
  if (!all.length) return text ? <span className="health-chips__text">{text}</span> : null;
  return (
    <span className="stats-wrap">
      {all.map(([icon, value, label, word]) => <IconStat key={label} icon={icon} value={value} label={label} word={word} tint="var(--green)" />)}
    </span>
  );
}

/** A trend as one bare line ending in a dot. */
export function Sparkline({ values, height = 40, color = 'var(--green)' }) {
  if (values.length < 2) return <span style={{ flex: 1, height }} />;
  const lo = Math.min(...values);
  const span = Math.max(...values) - lo || 1;
  const pts = values.map((v, i) => [(i / (values.length - 1)) * 92 + 2, 34 - ((v - lo) / span) * 28]);
  const [x, y] = pts[pts.length - 1];
  return (
    <span className="sparkline" style={{ height }} aria-hidden="true">
      <svg width="100%" height="100%" viewBox="0 0 100 40" preserveAspectRatio="none">
        <polyline points={pts.map((p) => p.join(',')).join(' ')} fill="none" stroke={color} strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" vectorEffect="non-scaling-stroke" />
      </svg>
      <i style={{ left: `${x}%`, top: `${(y / 40) * 100}%`, background: color }} />
    </span>
  );
}
