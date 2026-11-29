import { forwardRef, useEffect, useImperativeHandle, useRef, useState } from 'react';
import { imageFilesFrom, replaceDataImages } from './shared/imageUpload';
import { getErrorMessage, uploadDocImage } from './api';
import { useToast } from './shared/ui/feedback/useFeedback';
import { useEditor, EditorContent, type Editor } from '@tiptap/react';
import StarterKit from '@tiptap/starter-kit';
import Placeholder from '@tiptap/extension-placeholder';
import { Table, TableHeader, TableCell } from '@tiptap/extension-table';
import TableRow from '@tiptap/extension-table-row';
import { ResizableImage } from './editor/extensions/ResizableImage';
import { FixedInlineMath, FixedBlockMath } from './editor/extensions/math';
import { hasFencedCode, renderMarkdown } from './editor/paste/markdown';
import { tagMarkdownCards } from './editor/paste/markdownCards';
import { normalizePastedHTML, stripPastedNoise } from './editor/paste/copilot';
import { LOOKS_LIKE_MARKDOWN, htmlHasText } from './editor/paste/clipboard';
import { usePasteMode } from './editor/pasteMode';
import { usePasteOffers } from './editor/usePasteOffers';
import { buildMoreMenuActions } from './editor/moreMenuActions';
import { MoreMenu } from './editor/MoreMenu';
import { EditorToolbar, PasteHintBar, PasteModeSwitch } from './editor/EditorToolbar';
import styles from './editor/Editor.module.css';

export interface DocEditorHandle {
  insertImage: (src: string) => void;
}

interface Props {
  value: string;
  onChange: (html: string) => void;
  readonly?: boolean;
}

export const DocEditor = forwardRef<DocEditorHandle, Props>(
  ({ value, onChange, readonly = false }, ref) => {
    const suppressSyncRef = useRef(false);
    const [, forceUpdate] = useState(0);
    const toast = useToast();
    const editorRef = useRef<Editor | null>(null);

    const [pasteMode, setPasteMode] = usePasteMode();
    const pasteModeRef = useRef(pasteMode);
    pasteModeRef.current = pasteMode;
    const offers = usePasteOffers(pasteMode);

    const emitChange = (ed: Editor) => {
      suppressSyncRef.current = true;
      onChange(ed.getHTML());
      requestAnimationFrame(() => { suppressSyncRef.current = false; });
    };

    // Inserting a block image leaves it node-selected, so the next paste/typing would replace it.
    // Put the cursor in a paragraph after it instead.
    const moveCursorPastSelectedNode = (ed: Editor) => {
      if ('node' in ed.state.selection) ed.commands.createParagraphNear();
    };

    const insertPasted = (ed: Editor, content: string) => {
      ed.chain().focus().insertContent(content).run();
      moveCursorPastSelectedNode(ed);
    };

    // Pasted / dropped images go to /api/images; the document only keeps the URL.
    const uploadAndInsert = async (files: File[], pos?: number) => {
      for (const file of files) {
        try {
          const src = await uploadDocImage(file);
          const ed = editorRef.current;
          if (!ed || ed.isDestroyed) return;
          ed.chain().focus(pos ?? null).setImage({ src }).run();
          moveCursorPastSelectedNode(ed);
          pos = undefined;
        } catch (err) {
          toast.error(getErrorMessage(err, '图片上传失败，请重试'));
        }
      }
    };

    /**
     * Paste rich clipboard HTML. Base64 images (Word, web pages, AI "Markdown
     * card" screenshots) are uploaded first so the document only stores
     * /api/images URLs; the uploaded HTML is what the offers keep, so a later
     * re-parse or code-block render doesn't bring the base64 back.
     * Returns false to let Tiptap's native paste handle it.
     */
    const pasteRich = (ed: Editor, html: string, richHtml: string, plain: string, offerMarkdown: boolean): boolean => {
      const hintFor = (h: string) => (offerMarkdown && (plain || h) ? { plain, html: h, toMode: 'markdown' as const } : null);
      if (richHtml.includes('data:image/')) {
        void (async () => {
          const { html: uploaded, failed } = await replaceDataImages(stripPastedNoise(richHtml));
          if (failed > 0) toast.error(`${failed} 张图片上传失败，已保留为内嵌图片`);
          const cur = editorRef.current;
          if (!cur || cur.isDestroyed) return;
          offers.armOffers(cur, hintFor(uploaded), uploaded);
          insertPasted(cur, normalizePastedHTML(uploaded));
        })();
        return true;
      }
      offers.armOffers(ed, hintFor(richHtml), richHtml);
      if (richHtml !== html) {
        insertPasted(ed, normalizePastedHTML(richHtml));
        return true;
      }
      // Native paste; transformPastedHTML applies the same normalization.
      return false;
    };

    const editor = useEditor({
      extensions: [
        StarterKit,
        ResizableImage.configure({ inline: false, allowBase64: true }),
        Placeholder.configure({ placeholder: '开始记录…支持粘贴图片、加粗、标题、列表、表格等' }),
        Table.configure({ resizable: false }),
        TableRow,
        TableHeader,
        TableCell,
        FixedInlineMath,
        FixedBlockMath,
      ],
      content: value || '',
      // Always start editable so NodeViews (KaTeX) initialize properly.
      // We switch to non-editable below via setEditable() after mounting.
      editable: true,
      onUpdate: ({ editor }) => {
        offers.onEditorUpdate(editor);
        emitChange(editor);
      },
      onSelectionUpdate: () => {
        forceUpdate(n => n + 1);
      },
      editorProps: {
        transformPastedHTML: normalizePastedHTML,
        handlePaste: (_, event) => {
          const ed = editorRef.current;
          if (!ed) return false;
          const plain = event.clipboardData?.getData('text/plain') ?? '';
          const html = event.clipboardData?.getData('text/html') ?? '';

          // A bare image (screenshot, "copy image"): upload the file. Anything
          // with real HTML content (Word, web pages, AI answers) goes through the
          // HTML paths below, which keep the images it carries.
          const files = imageFilesFrom(event.clipboardData);
          if (files.length > 0 && !htmlHasText(html)) {
            event.preventDefault();
            void uploadAndInsert(files);
            return true;
          }

          const mode = pasteModeRef.current;
          // Rich HTML whose AI "Markdown card" screenshots are tagged with their source.
          const richHtml = tagMarkdownCards(html, plain);

          // Markdown: always render the plain text ourselves so the source's own
          // HTML (loose lists, empty paragraphs) can't leak in.
          if (mode === 'markdown') {
            if (!plain) return false;
            event.preventDefault();
            insertPasted(ed, renderMarkdown(plain));
            return true;
          }
          if (mode === 'rich') {
            if (!html) return false;
            if (pasteRich(ed, html, richHtml, plain, false)) {
              event.preventDefault();
              return true;
            }
            return false;
          }

          // Auto. Fenced code blocks can't survive the clipboard's own HTML
          // (whitespace in ASCII/box-art diagrams collapses), and raw .md source
          // has no HTML at all: render the Markdown ourselves. Either way offer
          // to re-parse the block the other way.
          if (plain && (hasFencedCode(plain) || (!html && LOOKS_LIKE_MARKDOWN.test(plain)))) {
            event.preventDefault();
            offers.armOffers(ed, { plain, html, toMode: 'rich' }, null);
            insertPasted(ed, renderMarkdown(plain));
            return true;
          }
          // Otherwise keep the pasted formatting. `$…$` stays literal; the "…"
          // menu renders formulas on demand.
          if (html) {
            if (pasteRich(ed, html, richHtml, plain, true)) {
              event.preventDefault();
              return true;
            }
            return false;
          }
          if (plain) offers.armOffers(ed, { plain, html, toMode: 'markdown' }, null);
          return false;
        },
        handleDrop: (view, event, _slice, moved) => {
          if (moved) return false;
          const files = imageFilesFrom(event.dataTransfer);
          if (files.length === 0) return false;
          event.preventDefault();
          const pos = view.posAtCoords({ left: event.clientX, top: event.clientY })?.pos;
          void uploadAndInsert(files, pos);
          return true;
        },
      },
    });
    editorRef.current = editor;

    useImperativeHandle(ref, () => ({
      insertImage: (src: string) => {
        if (!editor) return;
        editor.chain().focus().setImage({ src }).run();
      },
    }));

    // Switch editable state after editor mounts so NodeViews always initialise.
    useEffect(() => {
      if (!editor || editor.isDestroyed) return;
      editor.setEditable(!readonly, false);
    }, [editor, readonly]);

    // Sync external value changes (e.g. initial load, image inserted via file picker)
    useEffect(() => {
      if (!editor || editor.isDestroyed || suppressSyncRef.current) return;
      const current = editor.getHTML();
      const normalized = value || '';
      if (current !== normalized && normalized !== '<p></p>') {
        editor.commands.setContent(normalized, { emitUpdate: false });
      }
    }, [value, editor]);

    return (
      <div className={`${styles.tiptapWrap}${readonly ? ' readonly' : ''}`}>
        {!readonly && editor && (
          <EditorToolbar
            editor={editor}
            right={<>
              <PasteModeSwitch mode={pasteMode} onChange={setPasteMode} />
              <MoreMenu getActions={() => buildMoreMenuActions(editor, offers)} />
            </>}
          />
        )}
        <div className={styles.editorScroll}>
          <EditorContent editor={editor} className={styles.editorContent} />
        </div>
        {!readonly && editor && pasteMode === 'auto' && offers.pasteHint && (
          <PasteHintBar
            hint={offers.pasteHint}
            onReparse={() => offers.reparse(editor)}
            onDismiss={offers.dismissHint}
          />
        )}
      </div>
    );
  }
);
