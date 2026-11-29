import { useRef, useState, type DragEvent } from 'react';
import { getErrorMessage, getIdeaAttachmentDownloadUrl, type IdeaAttachment } from '../../api';
import { useConfirm, useToast } from '../../shared/ui/feedback/useFeedback';
import { formatFileSize } from './formatFileSize';
import { useIdeaAttachments } from './ideaQueries';
import styles from './Ideas.module.css';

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
    if (!(await confirm({ message: `确定删除附件「${att.fileName}」？`, confirmText: '删除', danger: true }))) return;
    try {
      await remove(att);
    } catch (err) {
      toast.error(getErrorMessage(err, '删除附件失败。'));
    }
  };

  const stop = (e: DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
  };

  return (
    <div
      className={`${styles.attachmentsSection}${dragOver ? ' drag-over' : ''}`}
      onDrop={e => {
        stop(e);
        setDragOver(false);
        void uploadFile(e.dataTransfer.files?.[0]);
      }}
      onDragOver={e => {
        stop(e);
        setDragOver(true);
      }}
      onDragLeave={e => {
        stop(e);
        setDragOver(false);
      }}
    >
      <div className={styles.attachmentsHeader}>
        <span className={styles.attachmentsTitle}>
          📎 附件{attachments.length > 0 ? ` (${attachments.length})` : ''}
        </span>
        <button className={styles.attachUploadBtn} onClick={() => inputRef.current?.click()} disabled={uploading}>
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
        <div className={styles.attachmentsList}>
          {attachments.map(att => (
            <div key={att.id} className={styles.attachmentItem}>
              <a
                href={getIdeaAttachmentDownloadUrl(att.ideaId, att.id)}
                className={styles.attachmentLink}
                download={att.fileName}
                title={`下载 ${att.fileName}`}
              >
                <span className={styles.attachmentIcon}>📄</span>
                <span className={styles.attachmentName}>{att.fileName}</span>
                <span className={styles.attachmentSize}>{formatFileSize(att.fileSize)}</span>
              </a>
              <button
                className="chip-edit-btn"
                style={{ color: 'var(--danger)' }}
                title="删除附件"
                onClick={() => handleDelete(att)}
              >
                ✕
              </button>
            </div>
          ))}
        </div>
      ) : (
        <div className={styles.attachmentsEmpty}>将文件拖拽到此处，或点击上方按钮上传</div>
      )}
    </div>
  );
}
