// What COACH Pro will cost in this visitor's country. The prices come from
// scripts/pro-prices.mjs (one file for the website and both apps) and only
// show until Pro is on sale; from then on the offer shows RevenueCat's own
// price for this customer (screens/Pro.jsx).
import regions from '../pricing/pro-prices.json';

// Safari calls these zones by their new name, but lists them under the old one
const OLD_NAMES = {
  'Africa/Asmara': 'Africa/Asmera',
  'America/Argentina/Buenos_Aires': 'America/Buenos_Aires',
  'America/Argentina/Catamarca': 'America/Catamarca',
  'America/Argentina/Cordoba': 'America/Cordoba',
  'America/Argentina/Jujuy': 'America/Jujuy',
  'America/Argentina/Mendoza': 'America/Mendoza',
  'America/Atikokan': 'America/Coral_Harbour',
  'America/Nuuk': 'America/Godthab',
  'Asia/Ho_Chi_Minh': 'Asia/Saigon',
  'Asia/Kathmandu': 'Asia/Katmandu',
  'Asia/Kolkata': 'Asia/Calcutta',
  'Asia/Yangon': 'Asia/Rangoon',
  'Atlantic/Faroe': 'Atlantic/Faeroe',
  'Europe/Kyiv': 'Europe/Kiev',
  'Pacific/Chuuk': 'Pacific/Truk',
  'Pacific/Kanton': 'Pacific/Enderbury',
  'Pacific/Pohnpei': 'Pacific/Ponape',
};

/** The price region for a time zone. A time zone says where someone is;
 *  the browser's language is “American English” in half the world. */
export function proRegion(zone = Intl.DateTimeFormat().resolvedOptions().timeZone) {
  const zones = (country) => {
    const l = new Intl.Locale(`und-${country}`);
    return l.getTimeZones?.() || l.timeZones;
  };
  const isHere = zones('GB')
    ? (country) => [zone, OLD_NAMES[zone]].some((z) => zones(country).includes(z))
    : (country) => country === new Intl.Locale(navigator.language).region; // Firefox can't list a country's zones
  return regions.find((r) => r.countries.some(isHere)) || regions[0];
}

/** "£59.99", "₹3,000" — whole amounts without decimals. */
export function money(amount, currency) {
  const digits = Number.isInteger(amount) ? 0 : 2;
  return amount.toLocaleString(undefined, { style: 'currency', currency, minimumFractionDigits: digits, maximumFractionDigits: digits });
}

/** A yearly price by the month: "£5", "$3.50", "₹250". */
export function perMonth({ amount, currency }) {
  const month = amount / 12;
  const unit = Number.isInteger(amount) && month >= 30 ? 1 : 100; // "46 kr" is close enough, "$4" isn't
  return money(Math.round(month * unit) / unit, currency);
}

/** What paying yearly saves over twelve months, in percent. */
export const saving = (yearly, monthly) => Math.round((1 - yearly.amount / (monthly.amount * 12)) * 100);
