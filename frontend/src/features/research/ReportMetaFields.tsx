import type { Sector } from '../../api';
import { ALL_REPORT_CATEGORIES, type ReportForm } from './researchQueries';
import docList from '../docs/DocList.module.css';

interface ReportMetaFieldsProps {
  form: ReportForm;
  setField: <K extends keyof ReportForm>(key: K, value: ReportForm[K]) => void;
  categories: readonly string[];
  sectors: readonly Sector[];
  /** Existing reports can be moved to another sector; new ones are created in the selected sector. */
  showSectorPicker: boolean;
}

/** Source / date / category / sector inputs of the report edit modal. */
export function ReportMetaFields({
  form,
  setField,
  categories,
  sectors,
  showSectorPicker,
}: Readonly<ReportMetaFieldsProps>) {
  return (
    <>
      <input
        className={docList.modalMetaInput}
        placeholder="来源（如：中信证券）"
        value={form.source}
        onChange={e => setField('source', e.target.value)}
      />
      <input
        className={docList.modalMetaInput}
        placeholder="报告日期（如：2026-04-01）"
        value={form.reportDate}
        onChange={e => setField('reportDate', e.target.value)}
      />
      <input
        className={docList.modalMetaInput}
        placeholder="分类（如：宏观 / 科技 / 消费…）"
        list="rp-category-presets"
        value={form.category}
        onChange={e => setField('category', e.target.value)}
      />
      <datalist id="rp-category-presets">
        {categories
          .filter(c => c !== ALL_REPORT_CATEGORIES)
          .map(c => (
            <option key={c} value={c} />
          ))}
      </datalist>
      {showSectorPicker && (
        <select
          className={docList.modalMetaInput}
          value={form.sectorId ?? ''}
          onChange={e => setField('sectorId', Number(e.target.value))}
          title="所属行业"
        >
          {sectors
            .filter(s => !s.archived || s.id === form.sectorId)
            .map(s => (
              <option key={s.id} value={s.id}>
                {s.name}
              </option>
            ))}
        </select>
      )}
    </>
  );
}
