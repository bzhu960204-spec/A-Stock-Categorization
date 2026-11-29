// Pasted "date,value" lines for the manual series editors.

export interface ParsedObservations {
  points: { date: string; value: number }[];
  errors: string[];
}

const DATE = /^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})$/;

/** "2026/1/5", "2026.01.05" or "2026-01-05" as ISO, or null when it is not a real calendar day. */
export function normalizeDate(text: string): string | null {
  const m = DATE.exec(text.trim());
  if (!m) return null;
  const [y, mo, d] = [Number(m[1]), Number(m[2]), Number(m[3])];
  const date = new Date(Date.UTC(y, mo - 1, d));
  if (date.getUTCFullYear() !== y || date.getUTCMonth() !== mo - 1 || date.getUTCDate() !== d) return null;
  return `${m[1]}-${String(mo).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
}

/** "1,234.5", "14.9%", " 3 " as a number; NaN for anything else. A trailing % keeps the number as written (14.9% -> 14.9). */
export function parseNumber(text: string): number {
  const cleaned = text
    .trim()
    .replace(/%$/, '')
    .replace(/,(?=\d{3}(\D|$))/g, '');
  return cleaned === '' || !/^[-+]?(\d+\.?\d*|\.\d+)(e[-+]?\d+)?$/i.test(cleaned) ? Number.NaN : Number(cleaned);
}

/**
 * The date and value cells of one line. Tab (Excel / WPS copy) or semicolon separated lines split only on that, so "1,234.5" keeps
 * its thousands separator; otherwise the first comma / run of spaces separates date and value.
 */
function cells(line: string): string[] {
  if (line.includes('\t'))
    return line
      .split('\t')
      .map(s => s.trim())
      .filter(s => s !== '');
  if (line.includes(';'))
    return line
      .split(';')
      .map(s => s.trim())
      .filter(s => s !== '');
  const m = /^(\S+?)\s*[,\s]\s*(.+)$/.exec(line);
  return m ? [m[1], m[2].trim()] : [line];
}

/**
 * Parses pasted lines such as "2026-11-19,257", copied Excel rows ("2026/11/19<TAB>1,257.5") or "2026-11-19;14.9%"; blank lines
 * are ignored, and so is a first line that is a header (no date in its first cell).
 */
export function parseObservationLines(text: string): ParsedObservations {
  const points: ParsedObservations['points'] = [];
  const errors: string[] = [];
  let seenContent = false;
  text.split(/\r?\n/).forEach((raw, i) => {
    const line = raw.trim();
    if (!line) return;
    const parts = cells(line);
    const date = normalizeDate(parts[0] ?? '');
    const value = parts.length === 2 ? parseNumber(parts[1]) : Number.NaN;
    const firstContent = !seenContent;
    seenContent = true;
    if (date && Number.isFinite(value)) {
      points.push({ date, value });
    } else if (
      firstContent &&
      !/^\d/.test(parts[0] ?? '') &&
      parts.length >= 2 &&
      !Number.isFinite(parseNumber(parts[1]))
    ) {
      // A header row such as "日期,数值" copied together with the data.
    } else {
      errors.push(`第 ${i + 1} 行格式不正确：${line}`);
    }
  });
  return { points, errors };
}
