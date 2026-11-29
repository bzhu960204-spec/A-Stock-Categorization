import type { ChangeBasis, Freshness } from '../../api';

/** Number formatting shared by the macro monitors (C11): one place decides units, signs and magnitudes. */

export const MINUS = '−';

/** "+" / "−" / ""; a value that rounds to zero gets no sign ("+0.0" / "−0.0" is noise). */
export function signPrefix(value: number, digits: number, plus = true): string {
  if (Number(Math.abs(value).toFixed(digits)) === 0) return '';
  return value < 0 ? MINUS : plus ? '+' : '';
}

/**
 * An amount in billions of dollars with the unit picked by magnitude: "2.97 万亿美元", "923.6 十亿美元", "0.35 十亿美元".
 * {@code signed} adds "+" to positive values (changes).
 */
export function formatUsdBn(value: number, signed = false): string {
  const abs = Math.abs(value);
  const digits = abs >= 1000 || abs < 10 ? 2 : 1;
  const sign = signPrefix(abs >= 1000 ? value / 1000 : value, digits, signed);
  if (abs >= 1000) return `${sign}${(abs / 1000).toFixed(2)} 万亿美元`;
  return `${sign}${abs.toFixed(digits)} 十亿美元`;
}

/**
 * Axis label for billions of dollars. {@code trillions} should be decided once per axis (from its largest value) so one axis
 * never mixes "500十亿" with "3.5万亿"; it defaults to the tick's own magnitude. Zero is just "0".
 */
export function formatAxisUsdBn(value: number, trillions = Math.abs(value) >= 1000): string {
  if (value === 0) return '0';
  const text = trillions ? `${Number((value / 1000).toFixed(2))}万亿` : `${Number(value.toFixed(1))}十亿`;
  return text.replace('-', MINUS);
}

const BASIS_TEXT: Record<ChangeBasis, string> = { WEEK: '较上周', MONTH: '较上月', QUARTER: '较上季' };
export const changeBasisText = (basis: ChangeBasis | null | undefined) => (basis ? BASIS_TEXT[basis] : '');

/** "滞后 3 天（正常 ≤ 5 天）"; irregular series only say how old they are. */
export function formatLag(freshness: Freshness): string {
  const lag = freshness.lagDays === 0 ? '当天数据' : `滞后 ${freshness.lagDays} 天`;
  return freshness.maxLagDays == null ? lag : `${lag}（正常 ≤ ${freshness.maxLagDays} 天）`;
}

/** Which way a change goes relative to "good": worse / better / neutral (unknown polarity or no change). */
export type ChangeTone = 'worse' | 'better' | 'neutral';

/** {@code higherIsWorse}: true = a rise is bad, false = a rise is good, null = no judgement. */
export function changeTone(change: number | null | undefined, higherIsWorse: boolean | null): ChangeTone {
  if (change == null || change === 0 || higherIsWorse == null) return 'neutral';
  return change > 0 === higherIsWorse ? 'worse' : 'better';
}

export const changeArrow = (change: number | null | undefined) =>
  change == null || change === 0 ? '' : change > 0 ? '▲' : '▼';

function signed(value: number, digits: number): string {
  const text = Math.abs(value).toFixed(digits);
  if (Number(text) === 0) return text; // avoid "+0.0" / "−0.0"
  return `${value > 0 ? '+' : MINUS}${text}`;
}

function trimNumber(value: number): string {
  return Number(value.toFixed(2)).toString();
}

/** Value with its unit: bp is signed, bn picks 十亿 / 万亿美元 by magnitude ("2.97 万亿美元", "923.6 十亿美元"). */
export function formatValue(value: number | null | undefined, unit: string): string {
  if (value == null || !Number.isFinite(value)) return '—';
  switch (unit) {
    case 'bp':
      return `${signed(value, 1)} bp`;
    case '%':
      return `${value.toFixed(2)}%`;
    case 'bn':
      return formatUsdBn(value);
    case '天':
      return `${value.toFixed(0)} 天`;
    case 'idx':
    case 'pp':
      return value.toFixed(2);
    case 'stance':
      return signed(value, 1);
    default:
      return unit ? `${trimNumber(value)} ${unit}` : trimNumber(value);
  }
}

/** A change between two values: always signed and with its unit (a change of a percentage is in percentage points). */
export function formatChange(change: number | null | undefined, unit: string): string {
  if (change == null || !Number.isFinite(change)) return '—';
  switch (unit) {
    case 'bp':
      return `${signed(change, 1)} bp`;
    case '%':
    case 'pp':
      return `${signed(change, 2)} pp`;
    case 'bn':
      return formatUsdBn(change, true);
    case '天':
      return `${signed(change, 0)} 天`;
    case 'idx':
    case 'stance':
    case '':
      return signed(change, 2);
    default:
      return `${signed(change, 2)} ${unit}`;
  }
}

/** Compact label for chart axes; {@code bnInTrillions} keeps a whole bn axis in one unit (see formatAxisUsdBn). */
export function formatAxisValue(value: number, unit: string, bnInTrillions?: boolean): string {
  if (unit === 'bn') return formatAxisUsdBn(value, bnInTrillions);
  if (unit === 'bp') return signed(value, 0);
  if (unit === '%') return `${Number(value.toFixed(2))}%`;
  return Number(value.toFixed(2)).toString();
}
