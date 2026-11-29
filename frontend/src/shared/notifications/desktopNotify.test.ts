import { describe, expect, it } from 'vitest';
import { pickNew } from './desktopNotify';

const alert = (id: number, alertType = 'STAGE_CHANGE', acknowledged = false) => ({ id, alertType, acknowledged });
const stage = (a: { alertType: string }) => a.alertType === 'STAGE_CHANGE';

describe('pickNew', () => {
  it('shows nothing on the first run but remembers the newest id', () => {
    expect(pickNew([alert(3), alert(5)], undefined, stage)).toEqual({ show: [], lastId: 5 });
  });

  it('shows only newer, unread, wanted alerts, oldest first', () => {
    const { show, lastId } = pickNew(
      [alert(9), alert(8, 'LIKELIHOOD_CHANGE'), alert(7, 'STAGE_CHANGE', true), alert(6), alert(4)],
      5,
      stage,
    );
    expect(show.map(a => a.id)).toEqual([6, 9]);
    expect(lastId).toBe(9);
  });

  it('keeps the remembered id when nothing is unread', () => {
    expect(pickNew([], 12, stage)).toEqual({ show: [], lastId: 12 });
  });
});
