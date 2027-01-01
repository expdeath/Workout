import React, { useState } from 'react';
import Icon from './Icon';
import { BodyWorks, ExercisePicture, SessionPicture } from './BodyMap';
import { Caption, IconStat } from './Pictures';

// A workout as a picture: the muscles it works lit up on a body, its name
// and a few icons. The iOS twin is WorkoutCard in Components/CoachUI.swift.

/** `exercises`: names, for the picture (or the `session` itself: a run shows
 *  a runner). `list` (saved exercises) can be unfolded with the chevron. */
export default function WorkoutCard({ name, exercises, session, list = [], color, badges, corner, actions, height = 136, onClick }) {
  const [open, setOpen] = useState(false);
  return (
    <div className={'card wo-card' + (onClick ? ' card--tappable' : '')} onClick={onClick}>
      <div className="wo-card__row" style={{ minHeight: height }}>
        {session ? <SessionPicture session={session} height={height} color={color} /> : <BodyWorks names={exercises} height={height} color={color} />}
        <div className="wo-card__text">
          <div className="wo-card__top">
            <span className="hero-title wo-card__name">{name}</span>
            {corner}
          </div>
          {badges && <div className="stats-wrap">{badges}</div>}
          <div className="wo-card__foot">
            {list.length > 0 && (
              <button
                className="fold-btn"
                aria-label={open ? 'Hide the exercises' : `Show the ${list.length} exercises`}
                aria-expanded={open}
                onClick={(e) => {
                  e.stopPropagation();
                  setOpen(!open);
                }}
              >
                <Icon name="format_list_bulleted" size={18} />
                <b>{list.length}</b>
                <Caption>exercises</Caption>
                <Icon name="down" size={17} style={{ transform: open ? 'rotate(180deg)' : 'none' }} />
              </button>
            )}
            <span style={{ flex: 1 }} />
            {actions}
          </div>
        </div>
      </div>
      {open && <ExerciseSummary exercises={list} />}
    </div>
  );
}

/** Whose it is and whether the coach may change it: a person with a name,
 *  and a wand (adapts) or a lock (kept as written). */
export function WorkoutBadges({ w }) {
  return (
    <>
      {w.source === 'trainer' && <IconStat icon="person" value={w.trainer || 'Trainer'} label="Trainer" tint="var(--green)" />}
      {w.kind !== 'addon' && (
        <span className="icon-stat" role="img" aria-label={w.adapt ? 'The coach adapts it' : 'Kept exactly as written'} style={{ color: w.adapt ? 'var(--amber-text)' : 'var(--muted)', fontSize: 14 }}>
          <Icon name={w.adapt ? 'adapts' : 'lock'} size={17} />
          <Caption color="inherit" size={12}>{w.adapt ? 'adapts' : 'fixed'}</Caption>
        </span>
      )}
    </>
  );
}

/** Each exercise: its picture, its name and what to do. */
export function ExerciseSummary({ exercises }) {
  return (
    <div className="wk-ex">
      {exercises.map((e, i) => (
        <div key={i} className="ex-row">
          <ExercisePicture name={e.name} size={36} />
          <span className="ex-row__name">{e.name}</span>
          <span className="caps wk-ex__dose">
            {e.sets} × {e.reps}{e.weight ? ` · ${e.weight}` : ''}
          </span>
        </div>
      ))}
    </div>
  );
}
