// Raw .md source pasted without any rich HTML flavor.
export const LOOKS_LIKE_MARKDOWN = /(?:^#{1,6} |^[-*+] |^\d+\. |^>|^\|.*\||\*\*|__|^---\s*$)/m;

function escapeHtml(s: string): string {
  return s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

/** Plain text → one paragraph per line (what a native plain-text paste produces). */
export function plainTextToHtml(text: string): string {
  return text
    .split(/\r?\n/)
    .map(line => `<p>${escapeHtml(line)}</p>`)
    .join('');
}

/** True if clipboard HTML carries visible text (not just an <img> wrapper of a copied image). */
export function htmlHasText(html: string): boolean {
  return !!html && !!new DOMParser().parseFromString(html, 'text/html').body.textContent?.trim();
}
