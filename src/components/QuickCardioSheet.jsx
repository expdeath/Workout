import React, { useState } from 'react';
import ActionSheet from './ActionSheet';
import Seg from './Seg';
import Icon from './Icon';
import { EffortSlider } from './Pictures';
import { cleanTime, cleanDist, daysAgoStr } from '../utils/helpers';

// Bypasses check-in + AI entirely: a run/ride/walk logged straight to
// history in a few taps, from Home. Kept separate from the generated
// strength plan — doing cardio never touches today's AI session.
const META = {
  run: { label: 'Log a run', verb: 'run', icon: 'run' },
  cycle: { label: 'Log a ride', verb: 'ride', icon: 'ride' },
  walk: { label: 'Log a walk', verb: 'walk', icon: 'walk' },
  hike: { label: 'Log a hike', verb: 'hike', icon: 'hike' },
};

export default function QuickCardioSheet({ kind, onClose, onSave }) {
  const meta = META[kind] || META.run;
  const [time, setTime] = useState('');
  const [dist, setDist] = useState('');
  const [rpe, setRpe] = useState(6);
  const [daysAgo, setDaysAgo] = useState('0'); // forgot to log it yesterday → backdate
  const canSave = !!(time || dist);

  const save = () => {
    if (!canSave) return;
    onSave(kind, { time, dist, rpe, date: daysAgoStr(Number(daysAgo)) });
    onClose();
  };

  return (
    <ActionSheet title={meta.label} onClose={onClose}>
      <div style={{ marginTop: 6 }}>
        <Seg
          options={[
            ['0', 'Today'],
            ['1', 'Yesterday'],
            ['2', '2 days ago'],
          ]}
          value={daysAgo}
          onChange={setDaysAgo}
        />
      </div>
      <div className="set-row" style={{ marginTop: 14 }}>
        <input
          className="set-input"
          inputMode="decimal"
          aria-label="Minutes"
          placeholder="0"
          value={time}
          autoFocus
          onChange={(e) => setTime(cleanTime(e.target.value))}
        />
        <span className="set-x">min</span>
        <input
          className="set-input"
          inputMode="decimal"
          aria-label="Kilometres"
          placeholder="0"
          value={dist}
          onChange={(e) => setDist(cleanDist(e.target.value))}
        />
        <span className="set-x">km</span>
      </div>
      <div style={{ marginTop: 18 }}>
        <EffortSlider rpe={rpe} onChange={setRpe} />
      </div>
      <button className="action-sheet__go" disabled={!canSave} onClick={save}>
        <Icon name={meta.icon} size={22} /> Save {meta.verb}
      </button>
    </ActionSheet>
  );
}
