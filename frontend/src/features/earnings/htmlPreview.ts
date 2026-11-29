function escapeHtml(s: string) {
  return s.replace(
    /[&<>"']/g,
    c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c] as string,
  );
}

// 阅读模式：固定白底深字，专注长文阅读，不跟随 App 主题。
const PREVIEW_STYLE = `
  :root { color-scheme: light; --bg:#ffffff; --fg:#1f2328; --fg2:#57606a; --accent:#0969da; --accent2:#116329; --border:#d0d7de; --stripe:#f6f8fa; }
  * { box-sizing: border-box; }
  html { background:var(--bg); }
  body { margin:0; background:var(--bg); color:var(--fg); font-family:'Inter',-apple-system,'Segoe UI',sans-serif; font-size:17px; line-height:1.85; -webkit-font-smoothing:antialiased; }
  .doc { max-width:720px; margin:0 auto; padding:56px 28px 96px; }
  .doc h1 { font-size:1.7rem; margin:1.2em 0 .4em; line-height:1.35; }
  .doc h2 { font-size:1.35rem; margin:1.1em 0 .35em; border-bottom:1px solid var(--border); padding-bottom:6px; line-height:1.4; }
  .doc h3 { font-size:1.12rem; margin:.9em 0 .3em; }
  .doc p { margin:.85em 0; }
  .doc a { color:var(--accent); }
  .doc strong { font-weight:700; }
  .doc em { color:var(--accent2); }
  .doc code { background:var(--stripe); color:#cf222e; padding:1px 6px; border-radius:4px; font-family:'JetBrains Mono',monospace; font-size:.88em; }
  .doc pre { background:var(--stripe); padding:14px 16px; border-radius:8px; overflow-x:auto; border:1px solid var(--border); }
  .doc pre code { background:none; padding:0; color:var(--fg); }
  .doc blockquote { margin:.9em 0; padding:.4em 1em; border-left:3px solid var(--accent); color:var(--fg2); }
  .doc ul,.doc ol { padding-left:1.5em; }
  .doc li { margin:.35em 0; }
  .doc hr { border:none; border-top:1px solid var(--border); margin:1.6em 0; }
  .doc img { max-width:100%; border-radius:6px; }
  .doc table { border-collapse:collapse; width:100%; margin:1em 0; }
  .doc th,.doc td { border:1px solid var(--border); padding:6px 10px; text-align:left; }
  .doc th { background:var(--stripe); }
  .doc tr:nth-child(even) td { background:var(--stripe); }
`;

/** 把笔记 HTML 包成独立文档，在新标签页打开（固定白底阅读模式）。返回 false 表示弹窗被拦截。 */
export function openHtmlPreview(title: string, html: string): boolean {
  const body = html && html.trim() ? html : '<p><em>（空）</em></p>';
  const doc =
    `<!DOCTYPE html><html data-theme="light"><head>` +
    `<meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">` +
    `<title>${escapeHtml(title)}</title><style>${PREVIEW_STYLE}</style></head>` +
    `<body><article class="doc">${body}</article></body></html>`;
  const url = URL.createObjectURL(new Blob([doc], { type: 'text/html' }));
  const win = window.open(url, '_blank');
  if (!win) {
    URL.revokeObjectURL(url);
    return false;
  }
  setTimeout(() => URL.revokeObjectURL(url), 60000);
  return true;
}
