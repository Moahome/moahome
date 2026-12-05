import { formatWon } from '@/shared/lib/format';
import { ServiceIcon } from '@/shared/ui/service-icon';
import { getExpenseAccountLabel } from '@/entities/banking';
import type { BankingTransaction } from '../../../api/bankingApiTypes';
import styles from './expenseTransactionSummary.module.css';

/** 출금 원본을 처리 입력 바로 위에 표시해 같은 거래를 확인하며 분류하게 합니다. */
export function ExpenseTransactionSummary({
  row
}: { row: BankingTransaction }) {
  return <section
    className={styles.card}
    data-refund-transaction
    aria-label={'거래 정보'}
         >
    <header
      className={styles.header}
    >
      <span
        className={styles.icon}
      >
        <ServiceIcon
          name={'arrow'}
          size={22}
        />
      </span>
      <div
        className={styles.name}
      >
        <p>
          거래 상대방
        </p>
        <strong>
          {row.payer}
        </strong>
      </div>
      <div
        className={styles['amount-column']}
      >
        <p>
          출금액
        </p>
        <strong
          className={styles.amount}
        >
          {formatWon(row.amount)}
        </strong>
      </div>
    </header>
    <dl
      className={styles.details}
    >
      <div>
        <dt>
          거래일시
        </dt>
        <dd>
          {row.date}
          {row.time ? ` ${row.time}` : ''}
        </dd>
      </div>
      <div>
        <dt>
          기존 계정과목
        </dt>
        <dd>
          {getExpenseAccountLabel(row.expense)}
        </dd>
      </div>
    </dl>
    {row.expense?.refundPaymentId && <p
      className={styles.confirmed}
                                     >
      환급 확정 완료
    </p>}
  </section>;
}
