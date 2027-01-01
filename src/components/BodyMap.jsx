import React, { memo, useRef } from 'react';
import Icon from './Icon';
import {
  FRONT, BACK, WHOLE, spotName, musclesOf, musclesOfSession, trainedNames, betterSide, cropFor, litColors, figureFor, spotWords, toggleWord,
} from '../utils/muscles';

// The body picture (the iOS app's BodyMap.swift): what an exercise works,
// what today's session covers, where it's sore — instead of a line of text.

/** A person drawn in simple shapes, front or back, with some spots lit. */
export const BodyFigure = memo(function BodyFigure({ side = 'front', lit = {}, crop = WHOLE, style }) {
  return (
    <svg className="body-fig" viewBox={crop.join(' ')} style={style} aria-hidden="true">
      {(side === 'front' ? FRONT : BACK).map((p, i) => (
        <path key={i} d={p.d} fill={(p.spot && lit[p.spot]) || (p.joint ? 'var(--body-skin)' : 'var(--body-idle)')} />
      ))}
    </svg>
  );
});

/** Front and back side by side: a whole workout, or what's sore, in one look.
 *  `label` is what the picture says for screen readers ("" = decoration). */
export function BodyPair({ lit, height = 120, label = '' }) {
  return (
    <span
      className="body-pair"
      style={{ height, gap: height * 0.06 }}
      role={label ? 'img' : undefined}
      aria-label={label || undefined}
      aria-hidden={label ? undefined : true}
    >
      <BodyFigure side="front" lit={lit} />
      <BodyFigure side="back" lit={lit} />
    </span>
  );
}

const listed = (words) => (words.length < 2 ? words.join('') : `${words.slice(0, -1).join(', ')} and ${words[words.length - 1]}`);

/** Everything these exercises work. */
export function BodyWorks({ names, height = 120, color }) {
  const m = musclesOfSession(names);
  const words = [...new Set(m.main.map(spotName))].sort();
  return <BodyPair lit={litColors(m.main, m.helps, color)} height={height} label={words.length ? `Works ${listed(words)}` : ''} />;
}

/** One small figure for a day: the side that shows more of what it works.
 *  No names = a rest day, faded. */
export function DayBody({ names, color }) {
  const m = musclesOfSession(names);
  return <BodyFigure side={betterSide(m.main)} lit={litColors(m.main, m.helps, color)} style={{ opacity: names.length ? 1 : 0.35 }} />;
}

/** The picture of an exercise: the muscles it works, or — for cardio and
 *  anything the map doesn't know — someone doing it. */
export function ExercisePicture({ name, sessionType, size = 46, done = false }) {
  const m = musclesOf(name);
  return (
    <span className="ex-pic" style={{ width: size, height: size }} aria-hidden="true">
      {m ? (
        <BodyFigure side={m.side} crop={cropFor(m)} lit={litColors(m.main, m.helps, done ? 'var(--green)' : 'var(--amber)')} style={{ paddingTop: size * 0.06 }} />
      ) : (
        <Icon name={figureFor(name, sessionType)} size={Math.round(size * 0.56)} style={{ color: done ? 'var(--green)' : 'var(--amber-text)' }} />
      )}
    </span>
  );
}

/** What a session works — or, when it isn't about muscles (a run, yoga, a gym
 *  session only a watch recorded), what it was. */
export function SessionPicture({ session, height = 120, color }) {
  const names = trainedNames(session);
  return names.length && !musclesOfSession(names).main.length
    ? <ExercisePicture name={names[0]} sessionType={session.plan.sessionType} size={Math.round(height * 0.75)} done={color === 'var(--green)'} />
    : <BodyWorks names={names} height={height} color={color} />;
}

/** Tap where it's sore or where it hurts. The answer is kept as words
 *  ("chest, lower back") — what the coach reads. Words typed elsewhere that
 *  aren't on the picture stay in the answer. */
export function BodyPicker({ text, onChange, color = 'var(--red)', height = 210 }) {
  const words = spotWords(text);
  const toggle = (spot) => {
    navigator.vibrate?.(8);
    onChange(toggleWord(spotName(spot), text));
  };
  return (
    <div className="body-picker">
      <div className="body-picker__pair" style={{ height, gap: height * 0.16 }}>
        <PickSide side="front" words={words} color={color} onPick={toggle} />
        <PickSide side="back" words={words} color={color} onPick={toggle} />
      </div>
      {words.length > 0 && <div className="body-picker__words" style={{ color }}>{words.join(' · ')}</div>}
    </div>
  );
}

const FRONT_NAMES = new Set(FRONT.filter((p) => p.spot).map((p) => spotName(p.spot)));

function PickSide({ side, words, color, onPick }) {
  const parts = side === 'front' ? FRONT : BACK;
  const ref = useRef(null);
  const seen = new Set();

  // the shape under the finger, else the closest one near it
  const pick = (e) => {
    const svg = ref.current;
    const p = new DOMPoint(e.clientX, e.clientY).matrixTransform(svg.getScreenCTM().inverse());
    const shapes = [...svg.querySelectorAll('path')];
    for (let i = parts.length - 1; i >= 0; i--) if (parts[i].spot && shapes[i].isPointInFill(p)) return onPick(parts[i].spot);
    let near = null;
    parts.forEach((part, i) => {
      if (!part.spot) return;
      const b = shapes[i].getBBox();
      const gap = Math.hypot(Math.max(b.x - p.x, 0, p.x - b.x - b.width), Math.max(b.y - p.y, 0, p.y - b.y - b.height));
      if (!near || gap < near.gap) near = { gap, spot: part.spot };
    });
    if (near && near.gap < 9) onPick(near.spot);
  };

  return (
    <svg ref={ref} className="body-fig body-fig--pick" viewBox={WHOLE.join(' ')} onClick={pick} role="group" aria-label={side === 'front' ? 'Front of the body' : 'Back of the body'}>
      {parts.map((p, i) => {
        const name = p.spot && spotName(p.spot);
        const on = !!name && words.includes(name);
        // a name shown twice, or on both sides, is offered once to the keyboard
        const offer = name && !seen.has(name) && (side === 'front' || !FRONT_NAMES.has(name));
        if (name) seen.add(name);
        return (
          <path
            key={i}
            d={p.d}
            fill={on ? color : p.joint ? 'var(--body-skin)' : 'var(--body-idle)'}
            {...(offer && {
              role: 'button',
              tabIndex: 0,
              'aria-label': name,
              'aria-pressed': on,
              onKeyDown: (e) => {
                if (e.key !== 'Enter' && e.key !== ' ') return;
                e.preventDefault();
                onPick(p.spot);
              },
            })}
          />
        );
      })}
    </svg>
  );
}
