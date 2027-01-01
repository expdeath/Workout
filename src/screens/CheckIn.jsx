import React, { useState } from 'react';
import Seg from '../components/Seg';
import ReadinessBar from '../components/ReadinessBar';
import Header from '../components/Header';
import Icon from '../components/Icon';
import { AskRow, BarIcon, Caption, FaceChoice, HealthChips, IconChoice, moodColor } from '../components/Pictures';
import { BodyFigure, BodyPicker, BodyWorks, ExercisePicture } from '../components/BodyMap';
import { litColors, musclesOfGroup } from '../utils/muscles';
import { quickReadiness } from '../utils/helpers';
import { storeTodaysHealth } from '../utils/healthIngest';
import { listWorkouts, scheduledFor } from '../utils/workouts';

const FOCUS = [
  ['', 'Auto', 'coach'],
  ['lift', 'Lift', 'dumbbell'],
  ['cardio', 'Cardio', 'run'],
  ['core', 'Core', 'filter_center_focus'],
  ['stretch', 'Stretch', 'self_improvement'],
  ['surprise', 'Surprise', 'casino'],
];

const battery = (e) => (e >= 9 ? 'battery_full' : e >= 7 ? 'battery_5_bar' : e >= 5 ? 'battery_3_bar' : e >= 3 ? 'battery_2_bar' : 'battery_0_bar');

/** The 60-second check-in: pick a workout by its picture, say how you feel
 *  with faces and taps on a body. */
export default function CheckIn({ ci, setCi, error, muscleGap, onCancel, onSubmit, onManageWorkouts }) {
  // Auto-open the extras when the Watch pre-filled health data
  const [autoFilled, setAutoFilled] = useState(!!ci.health);
  const [showMore, setShowMore] = useState(!!ci.health);
  const [typingHealth, setTypingHealth] = useState(false);
  const set = (patch) => setCi({ ...ci, ...patch });

  const pasteHealth = async () => {
    try {
      const text = (await navigator.clipboard.readText())?.trim().slice(0, 2000);
      if (!text) return;
      storeTodaysHealth(text);
      set({ health: text });
      setAutoFilled(true);
    } catch {
      setTypingHealth(true); // paste declined — type it instead
    }
  };

  // the saved-workout library: pick one for today, plus today's add-ons
  const all = listWorkouts();
  const sessions = all.filter((w) => w.kind === 'session');
  const addOns = all.filter((w) => w.kind === 'addon');
  const today = scheduledFor(undefined, all).sessions;
  const picked = sessions.find((w) => w.id === ci.templateId);
  const addOnIds = ci.addOnIds || [];
  const toggleAddOn = (id) => set({ addOnIds: addOnIds.includes(id) ? addOnIds.filter((x) => x !== id) : [...addOnIds, id] });

  const tint = moodColor(ci.energy >= 7 ? 1 : ci.energy >= 4 ? 0 : -1);
  const fromWatch = autoFilled && !!ci.health;

  return (
    <div className="screen screen--slide-in">
      <Header title="Check-in" onBack={onCancel} trailing={{ icon: 'library', word: 'Library', label: 'My workouts', onClick: onManageWorkouts }} />

      {/* why there is no session — up here, because the screen opens at its top */}
      {error && <div className="err-box" style={{ margin: '0 0 14px' }}>{error}</div>}

      {sessions.length > 0 && (
        <div className="pick-strip" role="group" aria-label="Today's workout">
          <PickTile name="Coach" spoken="Coach plans it" on={!picked} onClick={() => set({ templateId: '' })}>
            <Icon name="coach" size={54} style={{ color: 'var(--amber-text)' }} />
          </PickTile>
          {/* today's first, so it's never off the edge */}
          {[...today, ...sessions.filter((w) => !today.includes(w))].map((w) => (
            <PickTile key={w.id} name={w.name} spoken={w.name + (today.includes(w) ? ', today' : '')} today={today.includes(w)} on={picked === w} onClick={() => set({ templateId: w.id })}>
              <BodyWorks names={w.exercises.map((e) => e.name)} height={88} />
            </PickTile>
          ))}
        </div>
      )}
      {addOns.map((a) => {
        const on = addOnIds.includes(a.id);
        return (
          <button key={a.id} className={'addon-row' + (on ? ' addon-row--on' : '')} aria-label={`Add-on: ${a.name}`} aria-pressed={on} onClick={() => toggleAddOn(a.id)}>
            <ExercisePicture name={a.exercises[0]?.name || a.name} size={38} />
            <span className="addon-row__name">{a.name}</span>
            <Icon name={on ? 'check_circle' : 'add_circle'} size={25} fill={on} style={{ color: on ? 'var(--amber)' : 'var(--muted)' }} />
          </button>
        );
      })}

      <div className="card ask-card">
        <AskRow icon={battery(ci.energy)} title="Energy" tint={tint}>
          <input type="range" className="slider" min="1" max="10" step="1" aria-label="Energy" aria-valuetext={`${ci.energy} of 10`} value={ci.energy} style={{ accentColor: tint }} onChange={(e) => set({ energy: Number(e.target.value) })} />
          <span className="ask-row__value" style={{ color: tint }} aria-hidden="true">{ci.energy}</span>
        </AskRow>
        <AskRow icon="bedtime" title="Sleep">
          <FaceChoice label="Sleep" options={[['Great', 1], ['OK', 0], ['Poor', -1]]} value={ci.sleep} onChange={(v) => set({ sleep: v })} />
        </AskRow>
        <AskRow icon="accessibility_new" title="Soreness">
          <FaceChoice label="Soreness" options={[['None', 1], ['Light', 0], ['Very sore', -1]]} value={ci.soreness} onChange={(v) => set({ soreness: v })} />
        </AskRow>
        {ci.soreness !== 'None' && <BodyPicker text={ci.soreAreas} onChange={(v) => set({ soreAreas: v })} />}
        <AskRow icon="time" title="Minutes">
          <Seg options={[['30', '30'], ['45', '45'], ['60', '60'], ['75', '75+']]} value={ci.timeAvail} onChange={(v) => set({ timeAvail: v })} />
        </AskRow>
      </div>

      <button className="more-btn caps" aria-label={showMore ? 'Fewer details' : 'More details'} aria-expanded={showMore} onClick={() => setShowMore(!showMore)}>
        {showMore ? 'Less' : 'More'}
        <Icon name="down" size={18} style={{ transform: showMore ? 'rotate(180deg)' : 'none' }} />
      </button>

      {showMore && (
        <div className="card ask-card" style={{ marginTop: 0 }}>
          <div className="body-toggles">
            <BodyToggle
              title="Tight back"
              spoken={ci.backTight ? '✓ Lower back tight' : 'Lower back tight?'}
              on={ci.backTight}
              color="var(--red)"
              side="back"
              spots={['lowerBack']}
              onClick={() => set({ backTight: !ci.backTight })}
            />
            {muscleGap && (
              <BodyToggle
                title={`${muscleGap.lastDaysAgo} days`}
                spoken={ci.prioritizeMuscle ? `✓ Prioritizing ${muscleGap.group.toLowerCase()}` : `Prioritize ${muscleGap.group.toLowerCase()}? ${muscleGap.lastDaysAgo} days since last trained`}
                on={!!ci.prioritizeMuscle}
                color="var(--amber)"
                side={muscleGap.group === 'Back' ? 'back' : 'front'}
                spots={musclesOfGroup(muscleGap.group)}
                onClick={() => set({ prioritizeMuscle: ci.prioritizeMuscle ? '' : muscleGap.group })}
              />
            )}
          </div>

          {/* a saved workout sets its own focus */}
          {!picked && (
            <AskRow icon="target" title="Focus">
              <IconChoice label="Focus" options={FOCUS} value={ci.wish || ''} onChange={(v) => set({ wish: v })} />
            </AskRow>
          )}

          <div className="ask-row">
            <div className="ask-row__q" role="img" aria-label={fromWatch ? 'Loaded from Watch' : 'Health data'}>
              <Icon name="watch" size={25} fill={fromWatch} style={{ color: fromWatch ? 'var(--green)' : 'var(--muted)' }} />
              <span className="caps">Health</span>
            </div>
            <div className="ask-row__a"><HealthChips text={ci.health} /></div>
            <span style={{ display: 'flex', flexShrink: 0 }}>
              <button className="icon-btn" aria-label="Paste health data" onClick={pasteHealth}><BarIcon icon="content_paste" word="Paste" size={20} /></button>
              <button className="icon-btn" aria-label="Edit health data" aria-expanded={typingHealth} style={typingHealth ? { color: 'var(--amber-text)' } : undefined} onClick={() => setTypingHealth(!typingHealth)}><BarIcon icon="edit" word="Edit" size={20} /></button>
            </span>
          </div>
          {typingHealth && (
            <textarea className="input textarea" style={{ margin: '0 0 8px', minHeight: 72 }} aria-label="Health data" placeholder="Sleep, HRV, resting HR…" value={ci.health} onChange={(e) => set({ health: e.target.value })} />
          )}
          <AskRow icon="weight" title="Weight">
            <input className="input" inputMode="decimal" aria-label="Body weight, kg" placeholder="kg" value={ci.bodyKg || ''} onChange={(e) => set({ bodyKg: e.target.value.replace(/[^\d.]/g, '').slice(0, 6) })} />
          </AskRow>
          <AskRow icon="words" title="Note">
            <input className="input" aria-label="Note for the coach" placeholder="Anything else?" value={ci.notes} onChange={(e) => set({ notes: e.target.value })} />
          </AskRow>
        </div>
      )}

      <div style={{ margin: '20px 4px 0' }}>
        <ReadinessBar value={quickReadiness(ci)} label="Readiness" />
      </div>

      <button className="big-btn" onClick={onSubmit}>
        {picked ? `Start ${picked.name}` : 'Build session'}
      </button>
      <div style={{ height: 24 }} />
    </div>
  );
}

function PickTile({ name, spoken, today = false, on, onClick, children }) {
  return (
    <button className={'pick-tile' + (on ? ' pick-tile--on' : '')} aria-label={spoken} aria-pressed={on} onClick={onClick}>
      <span className="pick-tile__pic">{children}</span>
      <span className="pick-tile__name">{name}</span>
      {today && <Icon name="calendar_month" size={17} className="pick-tile__today" />}
    </button>
  );
}

function BodyToggle({ title, spoken, on, color, side, spots, onClick }) {
  return (
    <button
      className="body-toggle"
      aria-label={spoken}
      aria-pressed={on}
      style={on ? { borderColor: color, background: `color-mix(in srgb, ${color} 12%, transparent)`, color } : undefined}
      onClick={onClick}
    >
      <span style={{ height: 62 }}>
        <BodyFigure side={side} crop={[9, 1, 82, 118]} lit={litColors(on ? spots : [], on ? [] : spots, color)} />
      </span>
      <span className="body-toggle__text">
        <Caption color={on ? color : 'var(--text-body)'} size={14}>{title}</Caption>
        <Icon name={on ? 'check_circle' : 'radio_button_unchecked'} size={21} fill={on} style={{ color: on ? color : 'var(--dim)' }} />
      </span>
    </button>
  );
}
