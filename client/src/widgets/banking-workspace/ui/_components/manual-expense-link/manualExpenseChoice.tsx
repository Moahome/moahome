import {
  MANUAL_EXPENSE_LINK_OPTIONS,
  NEW_EXPENSE_CHOICE
} from '../../../constant/bankingOptions';
import { Dropdown } from '@/shared/ui/form-controls';
import { formatWon } from '@/shared/lib/format';
import { ServiceIcon } from '@/shared/ui/service-icon';
import type { BankingTransaction } from '../../../api/bankingApiTypes';
import { getManualExpenseLinkCandidates } from '../../../model/manualExpenseLink';
import styles from './manualExpenseLink.module.css';

/** 후보가 하나여도 자동 연결하지 않고 관리자가 거래 내용과 기존 배분을 확인하게 합니다. */
export function ManualExpenseChoice({
  row,
  rows,
  value,
  onChange,
  disabled,
  importing = false,
  aligned = false
}: {
  row: BankingTransaction;
  rows: readonly BankingTransaction[];
  value: string;
  onChange: (id: string) => void;
  disabled: boolean;
  importing?: boolean;
  aligned?: boolean;
}) {
  const candidates = getManualExpenseLinkCandidates(row, rows);
  if (!candidates.length && !value)
    return null;
  const selected = candidates.find((candidate) => candidate.id === value);

  return (
    <section
      className={styles.choice}
      data-aligned={aligned}
      aria-label={'기존 지출 연결'}
    >
      <Dropdown
        label={importing ? '기존 지출 연결' : row.sourceType === 'MANUAL' ? '연결할 은행 출금' : '기존 수동 지출'}
        fieldClassName={styles['choice-field']}
        value={value}
        placeholder={'처리 방법 선택'}
        disabled={disabled}
        options={[
          MANUAL_EXPENSE_LINK_OPTIONS[importing ? 'importing' : 'saved'],
          ...candidates.map((candidate, index) => ({
            value: candidate.id,
            label: `${candidate.expense?.category ?? candidate.payer} · ${formatWon(candidate.amount)} · ${candidate.expense?.note || candidate.memo || candidate.date} (${index + 1})`
          }))
        ]}
        onChange={onChange}
      />
      <p
        className={styles.help}
      >
        <ServiceIcon
          name={'info'}
          size={18}
        />
        <span>
          같은 통장·거래일·금액의 지출 기록이 있습니다.
          <br />
          동일한 거래인지 확인한 뒤 연결하면 한 번만 반영됩니다.
        </span>
      </p>
      {selected?.expense && (
        <div
          className={styles['allocation-summary']}
        >
          <span>
            동별 부담 금액
          </span>
          <div>
            {selected.expense.allocations.length ? (
              <ul>
                {selected.expense.allocations.map((part, index) => (
                  <li
                    key={part.buildingId ?? index}
                  >
                    <span>
                      {part.label}
                      {' '}
                    </span>
                    <strong>
                      {formatWon(part.amount)}
                    </strong>
                  </li>
                ))}
              </ul>
            ) : <p>
              관리대상 전체 부담
            </p>}
            {selected.expense.note && <p>
              {selected.expense.note}
            </p>}
          </div>
        </div>
      )}
      {value && value !== NEW_EXPENSE_CHOICE && !selected && (
        <p
          role={'alert'}
        >
          선택한 거래가 변경됐어요. 최신 목록에서 다시 선택해주세요.
        </p>
      )}
    </section>
  );
}
