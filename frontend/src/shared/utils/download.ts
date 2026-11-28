/** Saves {@code text} as a Markdown file through a temporary link. */
export function downloadTextFile(text: string, fileName: string): void {
  saveBlob(new Blob([text], { type: 'text/markdown;charset=utf-8' }), fileName);
}

/** Saves a blob (e.g. a CSV answered by the server) through a temporary link. */
export function saveBlob(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}
