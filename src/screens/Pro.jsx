import React, { useEffect, useState } from 'react';
import Icon from '../components/Icon';
import { StatusPill } from '../components/Shell';
import { cloudPro, cloudProActive, cloudRefreshPro, currentAccount, REVENUECAT_WEB_KEY, PRO_PLAN } from '../db/cloud';
import { logEvent } from '../db/db';
import { getApiKey, setApiKey, canSetApiKey } from '../utils/storage';
import { proRegion, money, perMonth, saving } from '../utils/proPrices';
import { PanelSheet } from '../components/Shell';

// COACH Pro: the AI coach, answered by the COACH server with the owner's
// Gemini key (functions/index.js).
// Sold here through RevenueCat Web Billing (Stripe) and on iPhone through
// Apple; either way one entitlement, entitlements/{accountId}, written by
// the server. docs/subscriptions.md has the setup.

const fmtDate = (ms) => new Date(ms).toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: 'numeric' });

export const PRO_FEATURES = [
  'The AI coach, with nothing to set up',
  'Session plans, check-ins, coach chat, reviews and “Build with coach”',
  `Up to ${PRO_PLAN.dailyLimit} coach requests a day`,
  'Everything else in COACH stays free',
];

/** The plans on offer, yearly first. Until Pro is on sale: the prices planned
 *  for this country. */
function plannedPlans() {
  const { currency, yearly, monthly } = proRegion();
  return [['yearly', yearly], ['monthly', monthly]].map(([id, amount]) => (
    { id, amount, currency, price: money(amount, currency), trialDays: PRO_PLAN.trialDays }
  ));
}

/** On sale: RevenueCat's plans, in the currency and at the price this customer
 *  pays — with the free trial only if they can still have one. */
async function storePlans() {
  const { Purchases } = await import('@revenuecat/purchases-js');
  const purchases = Purchases.configure({ apiKey: REVENUECAT_WEB_KEY, appUserId: currentAccount().accountId });
  const { current } = await purchases.getOfferings();
  const plans = [['yearly', current?.annual], ['monthly', current?.monthly]].filter(([, pkg]) => pkg).map(([id, pkg]) => {
    const { price, freeTrialPhase } = pkg.webBillingProduct;
    const trial = freeTrialPhase?.period;
    return {
      id,
      amount: price.amountMicros / 1e6,
      currency: price.currency,
      price: price.formattedPrice,
      trialDays: trial ? trial.number * { day: 1, week: 7, month: 30, year: 365 }[trial.unit] : 0,
      buy: () => purchases.purchase({ rcPackage: pkg }),
    };
  });
  if (!plans.length) throw new Error('no plans in the current offering');
  return plans;
}

export default function ProSection({ onChange }) {
  const pro = cloudPro();
  const active = cloudProActive();
  const onSale = !!REVENUECAT_WEB_KEY;
  const [plans, setPlans] = useState(() => (onSale ? null : plannedPlans())); // null = loading, [] = the store didn't answer
  const [picked, setPicked] = useState('yearly');
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState('');

  useEffect(() => {
    if (!onSale || active) return;
    storePlans().then(setPlans, (e) => { console.warn('[COACH] no Pro plans', e); setPlans([]); });
  }, [onSale, active]);

  const plan = plans?.find((p) => p.id === picked) || plans?.[0];
  const planPrice = plan && `${plan.price} a ${plan.id === 'yearly' ? 'year' : 'month'}`;
  const saved = plans?.length === 2 ? saving(...plans) : 0;

  const subscribe = async () => {
    setBusy(true);
    setMsg('');
    try {
      logEvent('pro_checkout_started', {});
      await plan.buy();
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
          The AI coach runs on COACH's server.{' '}
          {pro.expiresAt ? `${pro.willRenew ? 'Renews' : 'Ends'} ${fmtDate(pro.expiresAt)}.` : ''}
        </p>
        <p className="body consent__small">Up to {PRO_PLAN.dailyLimit} coach requests a day.</p>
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
        <div className="pro-offer__head">
          <span className="hero-title" style={{ fontSize: 26 }}>COACH Pro</span>
          {plan?.trialDays > 0 && <StatusPill text={`${plan.trialDays}-day free trial`} color="var(--green)" dot={false} />}
        </div>
        {plan && (
          <div className="pro-plans" role="radiogroup" aria-label="Plan">
            {plans.map((p) => (
              <label key={p.id} className={`pro-plan${p === plan ? ' pro-plan--on' : ''}`}>
                <input type="radio" name="pro-plan" checked={p === plan} onChange={() => setPicked(p.id)} />
                <span className="caps pro-plan__name">{p.id}</span>
                <span className="hero-title pro-plan__price">{p.price}</span>
                <span className="pro-plan__per">{p.id === 'yearly' ? `${perMonth(p)} a month` : 'a month'}</span>
                {p.id === 'yearly' && saved > 0 && <StatusPill text={`Save ${saved}%`} color="var(--amber-text)" dot={false} />}
              </label>
            ))}
          </div>
        )}
        <ul className="pro-offer__list">
          {PRO_FEATURES.map((f) => (
            <li key={f}><Icon name="check_circle" size={16} fill style={{ color: 'var(--green)' }} /> {f}</li>
          ))}
        </ul>
      </div>
      {!onSale ? (
        <p className="body" style={{ marginTop: 12, color: 'var(--amber-text)' }}>Coming soon.</p>
      ) : plan ? (
        <button className="big-btn" disabled={busy} onClick={subscribe}>
          {busy ? 'Opening checkout…' : plan.trialDays ? `Start ${plan.trialDays}-day free trial` : `Subscribe for ${planPrice}`}
        </button>
      ) : (
        <p className="body" style={{ marginTop: 12 }}>{plans ? 'COACH Pro isn’t available right now — try again later.' : 'Loading prices…'}</p>
      )}
      {msg && <p className="body" style={{ marginTop: 8, color: 'var(--amber-text)' }}>{msg}</p>}
      <p className="body consent__small" style={{ marginTop: 10 }}>
        {!plan ? '' : plan.trialDays
          ? `Free for ${plan.trialDays} days, then ${planPrice}. Renews automatically until you cancel — cancel any time before the trial ends and you won't be charged. `
          : `${planPrice}. Renews automatically until you cancel. `}
        <a className="link" href="./terms.html" target="_blank" rel="noopener noreferrer">Terms</a> ·{' '}
        <a className="link" href="./privacy.html" target="_blank" rel="noopener noreferrer">Privacy</a>
      </p>
    </>
  );
}

/** The bring-your-own-key form (Settings → AI Coach → Advanced, and the
 *  bottom of ProSheet) — hidden for now: OWN_KEY_FORM in utils/storage.js.
 *  Self-serve accounts set their own key; the admin sets the one invited
 *  accounts share. */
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

/** Shown when someone without the AI coach reaches for it (generating a
 *  session, the chat, "Build with coach"): the Pro offer. */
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
