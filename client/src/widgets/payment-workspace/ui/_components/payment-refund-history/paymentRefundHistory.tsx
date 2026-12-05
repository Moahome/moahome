import { formatWon } from '@/shared/lib/format';
import { getReceiptRefundBalance } from '../../../model/paymentPreview';
import { usePaymentWorkspace } from '../../payment-workspace-provider/paymentWorkspaceProvider';
import styles from './paymentRefundHistory.module.css';

/** 실제 환급이 있는 입금에만 환급 합계와 남은 반환 가능액을 표시합니다. */
export function PaymentRefundHistory({
  paymentId
}: { paymentId: string }) {
  const {
    ledger
  } = usePaymentWorkspace();
  const payment = ledger.payments.find((p) => p.id === paymentId);
  if (!payment || payment.status !== 'CONFIRMED' || payment.receiptType === 'OTHER')
    return null;
  const balance = getReceiptRefundBalance(ledger, paymentId);
  if (balance.returned <= BigInt(0))
    return null;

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
  </section>;
}
