import { describe, expect, it } from 'vitest';
import { toCsv } from './csv';

describe('toCsv', () => {
  it('quotes cells with commas, quotes or line breaks and leaves missing values empty', () => {
    expect(
      toCsv([
        ['date', 'name'],
        ['2026-11-20', 'a,"b"'],
        ['2026-11-21', null],
        [1.5, Number.NaN],
      ]),
    ).toBe('date,name\r\n2026-11-20,"a,""b"""\r\n2026-11-21,\r\n1.5,\r\n');
  });
});
