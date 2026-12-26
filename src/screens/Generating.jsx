import React, { useState, useEffect } from 'react';
import { BodyPair } from '../components/BodyMap';
import { litColors, musclesOfGroup } from '../utils/muscles';

const GROUPS = ['Shoulders', 'Chest', 'Back', 'Arms', 'Core', 'Legs'].map((g) => litColors(musclesOfGroup(g)));

/** Shown while the coach builds the session: the body lights up one muscle
 *  group after the other. */
export default function Generating({ statusMsg }) {
  const [step, setStep] = useState(0);

  useEffect(() => {
    const id = setInterval(() => setStep((s) => (s + 1) % GROUPS.length), 700);
    return () => clearInterval(id);
  }, []);

  return (
    <div className="center-fill screen--fade-in">
      <div className="brand pulse">COACH</div>
      <div style={{ marginTop: 28 }}>
        <BodyPair lit={GROUPS[step]} height={260} label="Building your session" />
      </div>
      {/* only speaks up when there's something to say (a retry, a wait) */}
      <div className="generating-msg" role="status">{statusMsg}</div>
    </div>
  );
}
