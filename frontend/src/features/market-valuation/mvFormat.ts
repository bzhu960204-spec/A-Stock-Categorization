// Number formatting and percentile / z-score colours of the market valuation module (split from mvUtils, V-F3).

import type { MvZLabel } from '../../api';
import { formatUsdBn } from '../../shared/utils/macroFormat';

const MINUS = '−';
/** Placeholder for a missing value. */
export const DASH = '—';

// ---------- number formatting ----------

const finite = (value: number | null | undefined): value is number => value != null && Number.isFinite(value);

/** Sign prefix; a value that rounds to zero gets none ("+0.00" / "−0.00" is noise). */
export function signOf(value: number, digits: number, plus: boolean): string {
  if (Number(Math.abs(value).toFixed(digits)) === 0) return '';
  return value < 0 ? MINUS : plus ? '+' : '';
}

function trimNumber(value: number): string {
  return Number(value.toFixed(2)).toString();
}

/** Codes whose level is a spread / growth rate, shown with an explicit + or −. */
const SIGNED_CODES = new Set([
  'ERP_REAL_D',
  'ERP_NOM_D',
  'ERP_FWD',
  'SPX_EPS_YOY',
  'FS_EPS_G_Q',
  'FS_EPS_G_NY',
  'FS_FWD_EPS_CHG_13W',
]);
export const isSignedCode = (code: string) => SIGNED_CODES.has(code);

/** x = multiple (2 decimals), % = 2 decimals, pt = thousands separators, bn picks 十亿 / 万亿美元 by magnitude. */
export function formatMvValue(value: number | null | undefined, unit: string, signed = false): string {
  if (!finite(value)) return DASH;
  const abs = Math.abs(value);
  const sign = signOf(value, 2, signed);
  switch (unit) {
    case 'x':
      return `${sign}${abs.toFixed(2)}x`;
    case '%':
      return `${sign}${abs.toFixed(2)}%`;
    case 'pt':
      return `${sign}${abs.toLocaleString('en-US', { maximumFractionDigits: 2 })}`;
    case 'bn':
      return formatUsdBn(value, signed);
    default:
      return unit ? `${sign}${trimNumber(abs)} ${unit}` : `${sign}${trimNumber(abs)}`;
  }
}

/** A change between two values: always signed and with its unit; percentage-point changes are written "pp". */
export function formatMvChange(change: number | null | undefined, unit: string): string {
  if (!finite(change)) return DASH;
  if (unit === 'bn') return formatUsdBn(change, true);
  const digits = unit === 'pt' ? 1 : 2;
  const suffix = unit === '%' ? ' pp' : unit === 'x' ? 'x' : unit === 'pt' || !unit ? '' : ` ${unit}`;
  return `${signOf(change, digits, true)}${Math.abs(change).toFixed(digits)}${suffix}`;
}

/** Percent text such as "+12.3%" (return decomposition). */
export function formatSignedPercent(value: number | null | undefined, digits = 1): string {
  if (!finite(value)) return DASH;
  return `${signOf(value, digits, true)}${Math.abs(value).toFixed(digits)}%`;
}

export const formatPercentile = (p: number | null | undefined) => (finite(p) ? `${Math.round(p)}%` : DASH);

// ---------- percentile and z-score colouring (design §3.6) ----------

export type Tone = 'red' | 'orange' | 'grey' | 'lightgreen' | 'green' | 'none';

/** ≥ 80 red, 60–80 orange, 40–60 grey, 20–40 light green, < 20 green. The percentile is already direction-adjusted. */
export function percentileTone(p: number | null | undefined): Tone {
  if (!finite(p)) return 'none';
  if (p >= 80) return 'red';
  if (p >= 60) return 'orange';
  if (p >= 40) return 'grey';
  if (p >= 20) return 'lightgreen';
  return 'green';
}

/** Same bands as the backend: > +2 昂贵, +1..+2 高估, −1..+1 合理, −2..−1 低估, < −2 便宜. */
export function zLabel(z: number | null | undefined): MvZLabel | null {
  if (!finite(z)) return null;
  if (z > 2) return '昂贵';
  if (z > 1) return '高估';
  if (z >= -1) return '合理';
  if (z >= -2) return '低估';
  return '便宜';
}

const Z_TONE: Record<MvZLabel, Tone> = { 昂贵: 'red', 高估: 'orange', 合理: 'grey', 低估: 'lightgreen', 便宜: 'green' };
export const zTone = (label: MvZLabel | null | undefined): Tone => (label ? Z_TONE[label] : 'none');

/** CSS colours for the sparkline stroke (the variables are defined on the module body). */
export const TONE_COLOR: Record<Tone, string> = {
  red: 'var(--danger)',
  orange: 'var(--mv-orange)',
  grey: 'var(--text-muted)',
  lightgreen: 'var(--mv-lime)',
  green: 'var(--accent-3)',
  none: 'var(--text-muted)',
};
