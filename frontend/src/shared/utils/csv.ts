// CSV text for downloads (exports of series, temperature history ...): RFC 4180 quoting, CRLF lines.

import { saveBlob } from './download';

export type CsvCell = string | number | boolean | null | undefined;

function cell(value: CsvCell): string {
  if (value == null) return '';
  const text = typeof value === 'number' ? (Number.isFinite(value) ? String(value) : '') : String(value);
  return /[",\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
}

export function toCsv(rows: CsvCell[][]): string {
  return rows.map(r => r.map(cell).join(',')).join('\r\n') + '\r\n';
}

/** Saves the rows as a .csv file; the UTF-8 BOM makes Excel read the Chinese headers correctly. */
export function downloadCsv(rows: CsvCell[][], fileName: string): void {
  saveBlob(new Blob(['\uFEFF', toCsv(rows)], { type: 'text/csv;charset=utf-8' }), fileName);
}
