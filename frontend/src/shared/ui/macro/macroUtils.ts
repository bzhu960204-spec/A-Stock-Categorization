export interface SyncProgress {
  source: string;
  step: number;
  steps: number;
}

/** The sync pill: progress with the source's display name while running, otherwise the data date. */
export function syncPillText(running: boolean, progress: SyncProgress | null | undefined, sourceName: (s: string) => string,
                             asOf: string | null | undefined): string {
  if (running) {
    if (!progress) return '⟳ 同步中…';
    return `⟳ 同步中 · ${sourceName(progress.source)}${progress.steps > 0 ? ` ${progress.step}/${progress.steps}` : ''}`;
  }
  return asOf ? `数据截至 ${asOf}` : '';
}

/** A source failing this many times in a row gets a banner at the top of the module (C4). */
export const FAILURE_BANNER_THRESHOLD = 2;

const MAX_REASON = 160;

/** The useful part of a fetch error: drops the Java exception prefix and cuts long messages. */
export function summarizeError(message: string | null | undefined): string {
  if (!message) return '未记录原因';
  const text = message.replace(/^[\w.$]+(Exception|Error):\s*/, '').replace(/\s+/g, ' ').trim();
  return text.length > MAX_REASON ? `${text.slice(0, MAX_REASON)}…` : text;
}
