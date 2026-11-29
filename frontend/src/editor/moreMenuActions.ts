import type { Editor } from '@tiptap/react';
import type { Node as PMNode } from '@tiptap/pm/model';
import { collectBrokenCodeOps, collectCardImageOps, collectMathOps } from './paste/docOps';
import type { PasteOffers } from './usePasteOffers';

export interface MenuAction {
  id: string;
  label: string;
  title: string;
  enabled: boolean;
  run: () => void;
}

/**
 * Applies a doc-scanning rewrite: replacements go back-to-front in one
 * transaction (one undo step) so earlier positions stay valid.
 */
function applyOps<T extends { from: number; to: number }>(
  editor: Editor,
  offers: PasteOffers,
  ops: T[],
  toNode: (op: T) => PMNode,
  keepCopilotOffer: boolean,
) {
  if (!ops.length) return;
  let tr = editor.state.tr;
  for (const op of [...ops].sort((a, b) => b.from - a.from)) tr = tr.replaceWith(op.from, op.to, toNode(op));
  offers.converting(() => editor.view.dispatch(tr));
  offers.afterRewrite(tr.mapping, keepCopilotOffer);
  editor.commands.focus();
}

/** The ⋯ menu's one-step fixes, with counts scanned from the live document at the moment the menu opens. */
export function buildMoreMenuActions(editor: Editor, offers: PasteOffers): MenuAction[] {
  const { schema, doc } = editor.state;
  const mathOps = collectMathOps(doc);
  const brokenCodeOps = collectBrokenCodeOps(doc);
  const cardImageOps = collectCardImageOps(doc);
  const copilot = offers.copilotBlocks;

  return [
    {
      id: 'render-copilot-code',
      label: copilot ? `渲染 ${copilot.count} 个代码块` : '渲染代码块',
      title: '把刚粘贴的 Copilot 回答里的伪代码块渲染成真正的代码块',
      enabled: !!copilot,
      run: () => offers.renderCopilotBlocks(editor),
    },
    {
      id: 'convert-formulas',
      label: mathOps.length > 0 ? `渲染 ${mathOps.length} 个公式` : '渲染公式',
      title: '把文中的 $…$ / $$…$$ 渲染成公式（会跳过 $5、$10 这类价格）',
      enabled: mathOps.length > 0,
      // Re-scan on run: the counts were taken when the menu opened.
      run: () =>
        applyOps(
          editor,
          offers,
          collectMathOps(editor.state.doc),
          op =>
            op.kind === 'block'
              ? schema.nodes.blockMath.create({ latex: op.latex })
              : schema.nodes.inlineMath.create({ latex: op.latex }),
          true,
        ),
    },
    {
      id: 'fix-broken-code',
      label: brokenCodeOps.length > 0 ? `修复 ${brokenCodeOps.length} 个损坏的代码块` : '修复损坏的代码块',
      title: '修复从 Copilot「Plain Text」卡片粘贴后变成一行乱码的代码块',
      enabled: brokenCodeOps.length > 0,
      run: () =>
        applyOps(
          editor,
          offers,
          collectBrokenCodeOps(editor.state.doc),
          op => schema.nodes.codeBlock.create(null, schema.text(op.text)),
          true,
        ),
    },
    {
      id: 'convert-card-images',
      label: cardImageOps.length > 0 ? `将 ${cardImageOps.length} 张图片转为 Markdown` : '图片转为 Markdown',
      title: '把 AI 回答里 Markdown 卡片的截图换成它的 Markdown 源码',
      enabled: cardImageOps.length > 0,
      run: () =>
        applyOps(
          editor,
          offers,
          collectCardImageOps(editor.state.doc),
          op => schema.nodes.codeBlock.create({ language: 'markdown' }, schema.text(op.text)),
          false,
        ),
    },
  ];
}
