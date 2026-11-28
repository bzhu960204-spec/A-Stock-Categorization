import { useState } from 'react';
import type { AxiosResponse } from 'axios';
import { getErrorMessage } from '../../../api';
import { saveBlob } from '../../utils/download';
import { useToast } from '../feedback/useFeedback';
import styles from './Macro.module.css';

interface Props {
  /** Requests the CSV from the server (never thinned, unlike the chart data). */
  fetchCsv: () => Promise<AxiosResponse<Blob>>;
  fileName: string;
  disabled?: boolean;
}

/** "导出 CSV" link for a chart panel. */
export function ExportCsvButton({ fetchCsv, fileName, disabled }: Props) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);

  async function run() {
    setBusy(true);
    try {
      const res = await fetchCsv();
      saveBlob(res.data, fileName);
    } catch (err) {
      toast.error(getErrorMessage(err, '导出失败，请重试。'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <button type="button" className={styles.linkButton} disabled={disabled || busy} onClick={() => void run()}
            title="导出当前区间的原始数据（不降采样）">
      {busy ? '导出中…' : '导出 CSV'}
    </button>
  );
}
