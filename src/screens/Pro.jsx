import React, { useState } from 'react';
import Icon from '../components/Icon';
import { StatusPill } from '../components/Shell';
import { cloudPro, cloudProActive, cloudRefreshPro, currentAccount, REVENUECAT_WEB_KEY, PRO_PRICE } from '../db/cloud';
import { logEvent } from '../db/db';
import { getApiKey, setApiKey, canSetApiKey } from '../utils/storage';
import { PanelSheet } from '../components/Shell';

// COACH Pro: the AI coach without bringing your own Gemini key — the
// COACH server answers with the owner's key (functions/index.js).
// Sold here through RevenueCat Web Billing (Stripe) and on iPhone through
// Apple; either way one entitlement, entitlements/{accountId}, written by
// the server. docs/subscriptions.md has the setup.

const fmtDate = (ms) => new Date(ms).toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: 'numeric' });

export const PRO_FEATURES = [
  'The AI coach with no API key to set up',
  'Session plans, check-ins, coach chat, reviews and “Build with coach”',
  `Up to ${PRO_PRICE.dailyLimit} coach requests a day`,
  'Everything else in COACH stays free',
];

export default function ProSection({ onChange }) {
  const pro = cloudPro();
  const active = cloudProActive();
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState('');

  const subscribe = async () => {
    setBusy(true);
    setMsg('');
    try {
      const { Purchases } = await import('@revenuecat/purchases-js');
      const purchases = Purchases.configure(REVENUECAT_WEB_KEY, currentAccount().accountId);
      const offerings = await purchases.getOfferings();
      const pkg = offerings.current?.monthly || offerings.current?.availablePackages?.[0];
      if (!pkg) throw new Error('COACH Pro isn’t on sale yet — try again later.');
      logEvent('pro_checkout_started', {});
      await purchases.purchase({ rcPackage: pkg });
      await cloudRefreshPro();
      logEvent('pro_purchased', { via: 'web' });
      setMsg('Welcome to COACH Pro!');
      onChange?.();
    } catch (e) {
      if (!/cancel/i.test(e?.message || '') && e?.errorCode !== 1) setMsg(e?.message || 'The purchase didn’t go through — you weren’t charged.');
    }
    setBusy(false);
  };

  if (active) {
    return (
      <>
        <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
          <StatusPill text={pro.trial ? 'Pro · free trial' : 'Pro'} color="var(--green)" />
          {pro.store && <span className="caps" style={{ fontSize: 11 }}>{pro.store === 'app_store' ? 'via App Store' : 'via the website'}</span>}
        </div>
        <p className="body" style={{ marginTop: 10 }}>
          The AI coach runs on COACH's server — no key needed.{' '}
          {pro.expiresAt ? `${pro.willRenew ? 'Renews' : 'Ends'} ${fmtDate(pro.expiresAt)}.` : ''}
        </p>
        <p className="body consent__small">Up to {PRO_PRICE.dailyLimit} coach requests a day.</p>
        {pro.store === 'app_store' ? (
          <p className="body consent__small">Bought on iPhone — manage or cancel it in your iPhone's Settings → Apple ID → Subscriptions.</p>
        ) : pro.managementUrl ? (
          <a className="outline-btn" style={{ marginTop: 10, display: 'inline-flex' }} href={pro.managementUrl} target="_blank" rel="noopener noreferrer">
            Manage or cancel
          </a>
        ) : null}
      </>
    );
  }

  return (
    <>
      <div className="pro-offer">
        <div className="hero-title" style={{ fontSize: 26 }}>COACH Pro</div>
        <div style={{ display: 'flex', alignItems: 'baseline', gap: 6, marginTop: 4 }}>
          <span className="hero-title" style={{ fontSize: 34, color: 'var(--amber-text)' }}>{PRO_PRICE.label}</span>
          <span className="caps">/ {PRO_PRICE.period}</span>
          <StatusPill text={`${PRO_PRICE.trialDays}-day free trial`} color="var(--green)" dot={false} />
        </div>
        <ul className="pro-offer__list">
          {PRO_FEATURES.map((f) => (
            <li key={f}><Icon name="check_circle" size={16} fill style={{ color: 'var(--green)' }} /> {f}</li>
          ))}
        </ul>
      </div>
      {REVENUECAT_WEB_KEY ? (
        <button className="big-btn" disabled={busy} onClick={subscribe}>
          {busy ? 'Opening checkout…' : `Start ${PRO_PRICE.trialDays}-day free trial`}
        </button>
      ) : (
        <p className="body" style={{ marginTop: 12, color: 'var(--amber-text)' }}>Coming soon — you can keep using your own key meanwhile.</p>
      )}
      {msg && <p className="body" style={{ marginTop: 8, color: 'var(--amber-text)' }}>{msg}</p>}
      <p className="body consent__small" style={{ marginTop: 10 }}>
        Free for {PRO_PRICE.trialDays} days, then {PRO_PRICE.label} a {PRO_PRICE.period}. Renews automatically until you cancel — cancel any time before the trial ends and you won't be charged.{' '}
        <a className="link" href="./terms.html" target="_blank" rel="noopener noreferrer">Terms</a> ·{' '}
        <a className="link" href="./privacy.html" target="_blank" rel="noopener noreferrer">Privacy</a>
      </p>
    </>
  );
}

/** The bring-your-own-key form (free; Settings → AI Coach → Advanced, and
 *  the bottom of ProSheet). Self-serve accounts set their own key; the
 *  admin sets the one invited accounts share. */
export function OwnKeyForm({ onSaved }) {
  const selfServe = !!currentAccount()?.selfServe;
  const [key, setKey] = useState(getApiKey());
  const [show, setShow] = useState(false);
  const [saved, setSaved] = useState(false);
  const dirty = key.trim() !== getApiKey();
  return (
    <>
      <div className="q-label">{selfServe ? 'Your Gemini API key' : 'Gemini API key (shared)'}</div>
      <div className="settings-key-row">
        <input className="input" type={show ? 'text' : 'password'} placeholder="AIzaSy..." value={key}
          onChange={(e) => setKey(e.target.value)} style={{ marginTop: 0, flex: 1 }} />
        <button className="ghost-btn" onClick={() => setShow(!show)} style={{ flexShrink: 0 }}>{show ? 'Hide' : 'Show'}</button>
      </div>
      <p className="body" style={{ marginTop: 8, fontSize: 12.5, color: 'var(--muted)' }}>
        {selfServe ? 'Only your account uses it.' : 'Shared by everyone you invited.'} Free at{' '}
        <a href="https://aistudio.google.com/apikey" target="_blank" rel="noopener noreferrer" className="link">aistudio.google.com/apikey</a>
      </p>
      <button className="outline-btn" disabled={!dirty} onClick={() => {
        setApiKey(key.trim());
        logEvent('api_key_saved');
        setSaved(true);
        onSaved?.();
        setTimeout(() => setSaved(false), 2000);
      }}>{saved ? '✓ Saved' : 'Save key'}</button>
    </>
  );
}

/** Shown when someone without COACH Pro or a key of their own reaches for
 *  the AI coach (generating a session, the chat, "Build with coach"): the
 *  Pro offer, and underneath it the free alternative — your own key. */
export function ProSheet({ onClose }) {
  return (
    <PanelSheet title="AI Coach" onClose={onClose}>
      <p className="body" style={{ color: 'var(--muted)', marginBottom: 14 }}>
        Planning sessions, the coach chat and reviews run on the AI coach. Saved workouts and everything you log stay free.
      </p>
      <ProSection />
      {canSetApiKey() && !cloudProActive() && (
        <details className="consent__details" style={{ marginTop: 18 }}>
          <summary>Or use your own Gemini key — free</summary>
          <OwnKeyForm />
        </details>
      )}
    </PanelSheet>
  );
}
