import { useRef, useState, type DragEvent } from 'react';
import { getErrorMessage, getIdeaAttachmentDownloadUrl, type IdeaAttachment } from '../../api';
import { useConfirm, useToast } from '../../shared/ui/feedback/useFeedback';
import { formatFileSize } from './formatFileSize';
import { useIdeaAttachments } from './ideaQueries';

/** Attachment list of a saved idea in the edit modal: upload via button or drag & drop, download, delete. */
export function IdeaAttachmentsSection({ ideaId }: Readonly<{ ideaId: number }>) {
  const confirm = useConfirm();
  const toast = useToast();
  const { attachments, upload, remove } = useIdeaAttachments(ideaId);
  const [uploading, setUploading] = useState(false);
  const [dragOver, setDragOver] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);

  const uploadFile = async (file: File | undefined) => {
    if (!file) return;
    setUploading(true);
    try {
      await upload(file);
    } catch (err) {
      toast.error(getErrorMessage(err, '附件上传失败，请重试。'));
    } finally {
      setUploading(false);
      if (inputRef.current) inputRef.current.value = '';
    }
  };

  const handleDelete = async (att: IdeaAttachment) => {
    if (!await confirm({ message: `确定删除附件「${att.fileName}」？`, confirmText: '删除', danger: true })) return;
    try {
      await remove(att);
    } catch (err) {
      toast.error(getErrorMessage(err, '删除附件失败。'));
    }
  };

  const stop = (e: DragEvent) => { e.preventDefault(); e.stopPropagation(); };

  return (
    <div
      className={`idea-attachments-section${dragOver ? ' drag-over' : ''}`}
      onDrop={e => { stop(e); setDragOver(false); void uploadFile(e.dataTransfer.files?.[0]); }}
      onDragOver={e => { stop(e); setDragOver(true); }}
      onDragLeave={e => { stop(e); setDragOver(false); }}
    >
      <div className="idea-attachments-header">
        <span className="idea-attachments-title">📎 附件{attachments.length > 0 ? ` (${attachments.length})` : ''}</span>
        <button
          className="idea-attach-upload-btn"
          onClick={() => inputRef.current?.click()}
          disabled={uploading}
        >
          {uploading ? '⏳ 上传中…' : '＋ 上传附件'}
        </button>
        <input
          ref={inputRef}
          type="file"
          style={{ display: 'none' }}
          onChange={e => void uploadFile(e.target.files?.[0])}
        />
      </div>
      {attachments.length > 0 ? (
        <div className="idea-attachments-list">
          {attachments.map(att => (
            <div key={att.id} className="idea-attachment-item">
              <a
                href={getIdeaAttachmentDownloadUrl(att.ideaId, att.id)}
                className="idea-attachment-link"
                download={att.fileName}
                title={`下载 ${att.fileName}`}
              >
                <span className="idea-attachment-icon">📄</span>
                <span className="idea-attachment-name">{att.fileName}</span>
                <span className="idea-attachment-size">{formatFileSize(att.fileSize)}</span>
              </a>
              <button
                className="chip-edit-btn"
                style={{ color: 'var(--danger)' }}
                title="删除附件"
                onClick={() => handleDelete(att)}
              >✕</button>
            </div>
          ))}
        </div>
      ) : (
        <div className="idea-attachments-empty">将文件拖拽到此处，或点击上方按钮上传</div>
      )}
    </div>
  );
}
