import { useRef, useState } from 'react';
import type { Editor } from '@tiptap/react';
import type { Mapping } from '@tiptap/pm/transform';
import { renderMarkdown } from './paste/markdown';
import { tagMarkdownCards } from './paste/markdownCards';
import { normalizePastedHTML, transformCopilotCodeBlocks } from './paste/copilot';
import { plainTextToHtml } from './paste/clipboard';
import type { PasteMode } from './pasteMode';

/** A just-pasted block the user can re-parse the other way (auto mode only). */
export interface PasteHint {
  from: number;
  to: number;
  plain: string;
  html: string;
  /** The mode to convert the block TO. */
  toMode: 'rich' | 'markdown';
}

/** A just-pasted Copilot answer whose pseudo-code blocks can be rendered as real code blocks. */
export interface CopilotBlocks {
  from: number;
  to: number;
  html: string;
  count: number;
}

// Paste-time follow-up transactions (paste rules etc.) land within this window
// and must not dismiss the offers armed by the paste itself.
const OFFER_GRACE_MS = 400;

/**
 * The two post-paste offers: re-parse the pasted block the other way (the
 * hint bar), and render a pasted Copilot answer's pseudo-code blocks (the ⋯
 * menu). Both are armed by the paste, get their end position from the
 * paste's own update, and are dismissed by the next user edit. The raw
 * clipboard HTML lives only here, not in the document.
 *
 * `armOffers` / `onEditorUpdate` only touch refs and state setters, so stale
 * closures captured by the editor's handlers stay correct.
 */
export function usePasteOffers(pasteMode: PasteMode) {
  // Each offer lives in state (for rendering) and a ref (for editor handlers);
  // both are written together through the setters below.
  const [pasteHint, setPasteHintState] = useState<PasteHint | null>(null);
  const pasteHintRef = useRef<PasteHint | null>(null);
  const setPasteHint = (hint: PasteHint | null) => {
    pasteHintRef.current = hint;
    setPasteHintState(hint);
  };
  const pendingHintRef = useRef<Omit<PasteHint, 'to'> | null>(null);
  const hintSetAtRef = useRef(0);

  const [copilotBlocks, setCopilotBlocksState] = useState<CopilotBlocks | null>(null);
  const copilotBlocksRef = useRef<CopilotBlocks | null>(null);
  const setCopilotBlocks = (blocks: CopilotBlocks | null) => {
    copilotBlocksRef.current = blocks;
    setCopilotBlocksState(blocks);
  };
  const pendingCopilotRef = useRef<Omit<CopilotBlocks, 'to'> | null>(null);
  const copilotSetAtRef = useRef(0);

  // Guards our own rewrites from dismissing the offers.
  const convertingRef = useRef(false);

  // The re-parse hint only applies in auto mode (adjusting state during render).
  const [prevMode, setPrevMode] = useState(pasteMode);
  if (pasteMode !== prevMode) {
    setPrevMode(pasteMode);
    if (pasteMode !== 'auto' && pasteHint) {
      // The ref may keep the old hint; it's harmless because reparse is only reachable from the
      // (now hidden) hint bar, and the next armed hint overwrites it.
      setPasteHintState(null);
    }
  }

  /** Arm the post-paste offers at the current cursor; the end is resolved in onEditorUpdate. */
  const armOffers = (ed: Editor, hint: Omit<PasteHint, 'from' | 'to'> | null, copilotHtml: string | null) => {
    const from = ed.state.selection.from;
    if (hint) pendingHintRef.current = { ...hint, from };
    if (copilotHtml) {
      const { count } = transformCopilotCodeBlocks(copilotHtml);
      if (count > 0) pendingCopilotRef.current = { from, html: copilotHtml, count };
    }
  };

  const onEditorUpdate = (ed: Editor) => {
    if (convertingRef.current) return;
    const selTo = ed.state.selection.to;
    const now = Date.now();
    const pending = pendingHintRef.current;
    if (pending) {
      // This update is the paste itself: capture the inserted range's end.
      pendingHintRef.current = null;
      setPasteHint({ ...pending, to: selTo });
      hintSetAtRef.current = now;
    } else if (pasteHintRef.current && now - hintSetAtRef.current > OFFER_GRACE_MS) {
      setPasteHint(null);
    }
    const pendingC = pendingCopilotRef.current;
    if (pendingC) {
      pendingCopilotRef.current = null;
      setCopilotBlocks({ ...pendingC, to: selTo });
      copilotSetAtRef.current = now;
    } else if (copilotBlocksRef.current && now - copilotSetAtRef.current > OFFER_GRACE_MS) {
      setCopilotBlocks(null);
    }
  };

  /** Runs one of our own document rewrites without dismissing the offers. */
  const converting = (fn: () => void) => {
    convertingRef.current = true;
    try {
      fn();
    } finally {
      convertingRef.current = false;
    }
  };

  /** Replace [from, to) with `content` as one undoable step. */
  const replaceRange = (ed: Editor, from: number, to: number, content: string) =>
    converting(() => {
      ed.chain().focus().insertContentAt({ from, to }, content).run();
    });

  /**
   * Re-parse the just-pasted block the other way, then flip the hint so the
   * user can toggle back. Positions are clamped in case the doc shrank.
   */
  const reparse = (ed: Editor) => {
    const hint = pasteHintRef.current;
    if (!hint) return;
    const size = ed.state.doc.content.size;
    const from = Math.min(hint.from, size);
    const to = Math.min(hint.to, size);
    if (to <= from) {
      setPasteHint(null);
      return;
    }
    let content: string;
    if (hint.toMode === 'markdown') content = renderMarkdown(hint.plain);
    else if (hint.html) content = normalizePastedHTML(tagMarkdownCards(hint.html, hint.plain));
    else content = plainTextToHtml(hint.plain);
    const before = ed.state.doc.content.size;
    replaceRange(ed, from, to, content);
    const after = ed.state.doc.content.size;
    setPasteHint({
      ...hint,
      from,
      to: to + (after - before),
      toMode: hint.toMode === 'markdown' ? 'rich' : 'markdown',
    });
    hintSetAtRef.current = Date.now();
    // Re-parsing rewrites the pasted range, so a Copilot-block offer is stale.
    setCopilotBlocks(null);
  };

  const renderCopilotBlocks = (ed: Editor) => {
    const info = copilotBlocksRef.current;
    if (!info) return;
    const size = ed.state.doc.content.size;
    const from = Math.min(info.from, size);
    const to = Math.min(info.to, size);
    setCopilotBlocks(null);
    if (to <= from) return;
    replaceRange(ed, from, to, normalizePastedHTML(transformCopilotCodeBlocks(info.html).html));
  };

  /** After a doc-wide rewrite: keep the Copilot offer (remapped) or drop it. */
  const afterRewrite = (mapping: Mapping, keepCopilotOffer: boolean) => {
    const offer = copilotBlocksRef.current;
    if (offer) setCopilotBlocks(keepCopilotOffer ? { ...offer, to: mapping.map(offer.to) } : null);
  };

  return {
    pasteHint,
    copilotBlocks,
    armOffers,
    onEditorUpdate,
    converting,
    reparse,
    renderCopilotBlocks,
    afterRewrite,
    dismissHint: () => setPasteHint(null),
  };
}

export type PasteOffers = ReturnType<typeof usePasteOffers>;
