// COACH Pro's price in every country.
//
//   npm run prices              compare the prices with today's exchange rates
//   npm run prices -- --write   and update the ones that have moved too far
//
// A price is the US one converted at today's rate, with the local sales tax
// added (shown prices include it outside the US and Canada). Countries the
// World Bank doesn't class as high-income pay a share of that: their price
// level (PPP ÷ exchange rate, 2025), rounded up to the next 5%, and at least
// 33%. Canada and Europe round it up to a price that looks normal there. The
// rest of the world pays 40% more, to the nearest round number, and six times
// that a year: ₹500 and ₹3,000 in India, ¥2,500 and ¥15,000 in Japan.
//
// Writes src/pricing/pro-prices.json, which the website and both apps show
// until Pro is on sale, and docs/pro-prices.md, the list to enter in App
// Store Connect, Google Play and RevenueCat. Once Pro is on sale the apps
// show the store's own price, so change a price there as well.
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const US = [9.99, 59.99]; // a month, a year
const LOWER = [4.99, 29.99]; // lower-income European countries that pay in US dollars
const RAISE = 1.4; // outside the US, Canada and Europe

// currency, countries, sales tax, how far under a round number a price ends, share of the full price
const US_CANADA_EUROPE = [
  ['USD', ''], // and everywhere that isn't listed below
  ['GBP', 'GB GG GI IM JE', 0.2, 0.01],
  ['EUR', 'AD AT AX BE BG BL CY DE EE ES FI FR GF GP GR HR IE IT LT LU LV MC MF MQ MT NL PM PT RE SI SK SM VA YT', 0.21, 0.01],
  ['CAD', 'CA', 0, 0.01],
  ['CHF', 'CH LI', 0.081, 0.1],
  ['SEK', 'SE', 0.25, 1],
  ['NOK', 'NO SJ', 0.25, 1],
  ['DKK', 'DK FO GL', 0.25, 1],
  ['PLN', 'PL', 0.23, 0.01],
  ['CZK', 'CZ', 0.21, 1],
  ['HUF', 'HU', 0.27, 10],
  ['RON', 'RO', 0.21, 0.01],
  ['RSD', 'RS', 0.2, 1, 0.45],
  ['USD', 'AL BA BY MD ME MK UA XK', 0, 0.01, 0.5],
];

// currency, countries, sales tax, share of the full price
const REST_OF_WORLD = [
  ['AUD', 'AU', 0.1],
  ['NZD', 'NZ', 0.15],
  ['ILS', 'IL', 0.18],
  ['AED', 'AE', 0.05],
  ['SAR', 'SA', 0.15],
  ['QAR', 'QA', 0],
  ['JPY', 'JP', 0.1],
  ['KRW', 'KR', 0.1],
  ['TWD', 'TW', 0.05],
  ['HKD', 'HK', 0],
  ['SGD', 'SG', 0.09],
  ['CLP', 'CL', 0.19],
  ['CRC', 'CR', 0.13],
  ['INR', 'IN', 0.18, 0.33],
  ['BRL', 'BR', 0.12, 0.5],
  ['TRY', 'TR', 0.2, 0.45],
  ['CNY', 'CN', 0.06, 0.5],
  ['COP', 'CO', 0.19, 0.4],
  ['EGP', 'EG', 0.14, 0.33],
  ['GEL', 'GE', 0.18, 0.35],
  ['IDR', 'ID', 0.11, 0.33],
  ['JOD', 'JO', 0.16, 0.45],
  ['KES', 'KE', 0.16, 0.35],
  ['KZT', 'KZ', 0.16, 0.35],
  ['MAD', 'EH MA', 0.2, 0.45],
  ['MXN', 'MX', 0.16, 0.55],
  ['MYR', 'MY', 0.08, 0.35],
  ['NGN', 'NG', 0.075, 0.33],
  ['PEN', 'PE', 0.18, 0.55],
  ['PHP', 'PH', 0.12, 0.35],
  ['PKR', 'PK', 0.18, 0.33],
  ['THB', 'TH', 0.07, 0.35],
  ['TZS', 'TZ', 0.18, 0.33],
  ['VND', 'VN', 0.1, 0.33],
  ['ZAR', 'ZA', 0.15, 0.45],
  ['USD', 'AF AM AO AR AZ BD BF BI BJ BO BT BW BZ CD CF CG CI CM CU CV DJ DM DO DZ EC ER ET FJ FM GA GD GH GM GN GQ GT GW HN HT IQ ' +
    'IR JM KG KH KI KM KP LA LB LC LK LR LS LY MG MH ML MM MN MR MU MV MW MZ NA NE NI NP PG PS PY RW SB SD SL SN SO SR SS ST SV SY ' +
    'SZ TD TG TJ TL TM TN TO TV UG UZ VC VE VU WS YE ZM ZW', 0, 0.5],
];

const REGIONS = [
  ...US_CANADA_EUROPE.map(([currency, countries, tax = 0, under = 0, share = 1]) => ({ currency, countries, tax, under, share, raise: 1 })),
  ...REST_OF_WORLD.map(([currency, countries, tax, share = 1]) => ({ currency, countries, tax, share, raise: RAISE })),
].map((r) => ({ ...r, countries: r.countries ? r.countries.split(' ') : [] }));

// Stores that can't charge in some of these (checked 2027-01-01)
const NOT_ON_APP_STORE = ['CRC', 'GEL', 'JOD', 'KES', 'MAD', 'RSD'];
const NOT_ON_WEBSITE = ['EGP', 'INR', 'NGN', 'PKR', 'TRY'];

/** The next price up that looks normal: 11.43 → 11.99, 284.1 → 289, 4339 → 4390. */
function neat(v, under) {
  const steps = [[50, 1], [200, 5], [500, 10], [1000, 50], [5000, 100], [1e4, 500], [5e4, 1000], [1e5, 5000], [5e5, 1e4], [1e6, 5e4], [Infinity, 1e5]];
  const step = Math.max(steps.find(([max]) => v < max)[1], under >= 1 ? under * 10 : 0);
  return Math.round((Math.ceil((v + under) / step) * step - under) * 100) / 100;
}

/** The nearest round number: 23.7 → 25, 183 → 180, 511 → 500, 2494 → 2500. */
function round(v) {
  const digit = 10 ** Math.floor(Math.log10(v)); // 100 for 511
  const step = digit * (v < 2 * digit ? 0.1 : 0.5); // 10, 11 … 20, 25, 30 … 95
  return Math.round(Math.round(v / step) * step * 100) / 100;
}

const root = fileURLToPath(new URL('..', import.meta.url));
const DATA = `${root}src/pricing/pro-prices.json`;
const DOC = `${root}docs/pro-prices.md`;

const res = await fetch('https://open.er-api.com/v6/latest/USD');
const { rates, time_last_update_unix: updated } = await res.json();
if (!rates?.GBP) throw new Error(`no exchange rates (HTTP ${res.status})`);
const day = new Date(updated * 1000).toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' });

const saved = existsSync(DATA) ? JSON.parse(readFileSync(DATA, 'utf8')) : [];
const write = process.argv.includes('--write');
const drifted = [];
const rows = REGIONS.map((r) => {
  const raised = r.raise > 1;
  const fixed = r.currency === 'USD' && !raised && (r.countries.length ? LOWER : US);
  const exact = fixed || US.map((usd) => usd * rates[r.currency] * (1 + r.tax) * r.share * r.raise);
  const month = round(exact[0]);
  const fresh = fixed || (raised ? [month, month * 6] : exact.map((v) => neat(v, r.under)));
  const old = saved.find((s) => s.currency === r.currency && (r.countries.length ? s.countries.includes(r.countries[0]) : !s.countries.length));
  const now = old ? [old.monthly, old.yearly] : fresh;
  // a price starts 0–10% over the exact one, or up to 11% either side as a round number; further off, the currency has moved
  const off = now.map((p, i) => p / exact[i] - 1);
  const moved = fixed ? String(now) !== String(fresh) : off.some((d) => d < (raised ? -0.15 : -0.05) || d > 0.15);
  if (moved) drifted.push(r.currency);
  const [monthly, yearly] = moved && write ? fresh : now;
  return { ...r, monthly, yearly, fresh, off, moved };
});

const num = (v) => v.toLocaleString('en', { minimumFractionDigits: Number.isInteger(v) ? 0 : 2 });
console.log(`COACH Pro against the exchange rates of ${day} (ExchangeRate-API)\n`);
for (const r of rows) {
  console.log(`${r.currency}  ${(r.countries.join(' ') || 'everywhere else').slice(0, 20).padEnd(20)}  ${`${num(r.monthly)} / ${num(r.yearly)}`.padEnd(20)}` +
    `  ${r.off.map((d) => `${d < 0 ? '−' : '+'}${Math.abs(d * 100).toFixed(0)}%`).join(' / ').padEnd(11)}${r.moved ? `  ${write ? 'was off, updated' : `← now ${r.fresh.map(num).join(' / ')}`}` : ''}`);
}
console.log(drifted.length ? `\n${drifted.length} moved too far: ${drifted.join(' ')}${write ? '' : ' — run with --write to update them, then change them in the stores'}` : '\nAll prices still fit.');

if (write) {
  mkdirSync(dirname(DATA), { recursive: true });
  writeFileSync(DATA, `[\n${rows.map(({ currency, monthly, yearly, countries }) => `  ${JSON.stringify({ currency, monthly, yearly, countries })}`).join(',\n')}\n]\n`);
  writeFileSync(DOC, doc());
  console.log('wrote src/pricing/pro-prices.json and docs/pro-prices.md');
}

function doc() {
  const name = new Intl.DisplayNames('en', { type: 'region' });
  const names = (codes) => codes.map((c) => name.of(c)).sort((a, b) => a.localeCompare(b));
  const raised = (share) => { const month = round(US[0] * share * RAISE); return [month, month * 6]; };
  const usd = (r) => { // the US-dollar price nearest to theirs
    const off = ([month]) => Math.abs(Math.log(month / (r.monthly / rates[r.currency])));
    return `US$${[LOWER, raised(0.5), US, raised(1)].sort((a, b) => off(a) - off(b))[0].join(' / ')}`;
  };
  const label = (r) => {
    if (!r.countries.length) return 'United States, and every country not on this page';
    if (r.currency === 'USD') return `${r.countries.length} more, listed below`;
    return r.currency === 'EUR' ? 'Euro countries' : name.of(r.countries.find((c) => c.startsWith(r.currency.slice(0, 2))) || r.countries[0]);
  };
  const table = (list) => `| Country | Currency | A month | A year | App Store instead | Website instead |\n|---|---|---|---|---|---|\n${list.map((r) => `| ${label(r)} | ${r.currency} | ${num(r.monthly)} | ${num(r.yearly)} ` +
    `| ${NOT_ON_APP_STORE.includes(r.currency) ? usd(r) : ''} | ${NOT_ON_WEBSITE.includes(r.currency) ? usd(r) : ''} |`).join('\n')}`;
  const [near, far] = [rows.filter((r) => r.raise === 1), rows.filter((r) => r.raise > 1)];
  const more = (list) => { const { countries } = list.at(-1); return `The ${countries.length}: ${names(countries).join(', ')}.`; };
  return `# COACH Pro prices

Written by \`npm run prices -- --write\` — change \`scripts/pro-prices.mjs\`,
not this file. New prices here use the exchange rates of ${day}
([ExchangeRate-API](https://www.exchangerate-api.com)); others stay until
their currency has moved too far.

The US price is **$${US[0]} a month or $${US[1]} a year**. Everywhere else it is
converted and local sales tax is added. Countries the World Bank doesn't class
as high-income pay less, by how much cheaper life is there. Canada and Europe
then round up to a price that looks normal there. The rest of the world pays
${Math.round((RAISE - 1) * 100)}% on top, in round numbers, and a year costs six months.

“Instead” is for a store that can't charge in that currency: use that price,
or the nearest one the store offers.

## US, Canada and Europe

${table(near)}

${more(near)}

## Rest of the world

${table(far)}

${more(far)}

Skip any country a store doesn't offer.
`;
}
