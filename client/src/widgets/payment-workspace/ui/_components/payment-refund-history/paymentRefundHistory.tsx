import Link from 'next/link';
import { formatWon } from '@/shared/lib/format';
import { getReceiptRefundBalance } from '../../../model/paymentPreview';
import { usePaymentWorkspace } from '../../payment-workspace-provider/paymentWorkspaceProvider';
import styles from './paymentRefundHistory.module.css';

/** 운영 중 원입금에서 반환 가능액과 실제 연결 출금을 왕복 확인할 수 있게 표시합니다. */
export function PaymentRefundHistory({
  paymentId
}: { paymentId: string }) {
  const {
    ledger, propertyId
  } = usePaymentWorkspace();
  const payment = ledger.payments.find((p) => p.id === paymentId);
  if (!payment || payment.status !== 'CONFIRMED' || payment.receiptType === 'OTHER')
    return null;
  const balance = getReceiptRefundBalance(ledger, paymentId);

  return <section
    className={styles.history}
    aria-label={'이 입금의 환급 내역'}
         >
    <h3>
      이 입금의 환급 내역
    </h3>
    <dl>
      <div>
        <dt>
          환급한 금액
        </dt>
        <dd>
          {formatWon(balance.returned)}
        </dd>
      </div>
      <div>
        <dt>
          남은 반환 가능액
        </dt>
        <dd>
          {formatWon(balance.available)}
        </dd>
      </div>
    </dl>
    {balance.refunds.length > 0 && <ul>
      {balance.refunds.map((refund) => <li
        key={refund.id}
                                       >
        <Link
          href={`/manage/${propertyId}/banking/transactions/${refund.bankTransactionId}`}
        >
          {refund.date}
          {' '}
          ·
          {formatWon(refund.amount)}
          {' '}
          환급 출금
        </Link>
      </li>)}
    </ul>}
    {balance.available > BigInt(0) && <>
      <p>
        과다입금을 돌려보냈다면 은행 출금을 업로드하고 ‘관리비 환급’으로 이 입금에 연결하세요.
      </p>
      <Link
        href={`/manage/${propertyId}/banking/upload`}
      >
        환급 출금 등록
      </Link>
    </>}
  </section>;
}
