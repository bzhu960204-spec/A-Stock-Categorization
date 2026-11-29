import { useContext } from 'react';
import { ConfirmContext, ToastContext, type ConfirmFn, type ToastApi } from './feedbackContext';

export function useToast(): ToastApi {
  const ctx = useContext(ToastContext);
  if (!ctx) throw new Error('useToast must be used inside <FeedbackProvider>');
  return ctx;
}

export function useConfirm(): ConfirmFn {
  const ctx = useContext(ConfirmContext);
  if (!ctx) throw new Error('useConfirm must be used inside <FeedbackProvider>');
  return ctx;
}

/** Returns a handler that asks before discarding unsaved form content, then runs `onDiscard`. */
export function useConfirmDiscard(onDiscard: () => void): () => Promise<void> {
  const confirm = useConfirm();
  return async () => {
    if (await confirm({ message: '有未保存的内容，确定要放弃并关闭？', confirmText: '放弃', danger: true }))
      onDiscard();
  };
}
