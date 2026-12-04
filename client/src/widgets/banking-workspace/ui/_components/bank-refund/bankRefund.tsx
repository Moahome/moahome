'use client';

import type { ReactNode } from 'react';
import { PaymentRefundFields } from '@/features/payment-refund';
import { useBankRefund } from './_hooks/useBankRefund';
import styles from './bankRefund.module.css';
import { ServiceIcon } from '@/shared/ui/service-icon';
import { Button } from '@/shared/ui/button';

/** 저장 실패 시 선택·요청 UUID를 보존하고 저장 후 관련 원장과 잔액을 같은 관리대상 범위에서 갱신합니다. */
export function BankRefund({
  propertyId, transactionId, date, amount, payer, savedId, onBusyChange, processing
}: {
  propertyId: string; transactionId: string; date: string; amount: string; payer: string;
  savedId?: string; onBusyChange: (busy: boolean) => void; processing?: ReactNode;
}) {
  const {
    selection, setSelection, error, busy, save
  } = useBankRefund({
    propertyId,
    transactionId,
    savedId,
    onBusyChange
  });

  return <section
    className={styles.refund}
    data-refund-form
    data-saved={Boolean(savedId)}
         >
    {!savedId && (
      <div
        className={styles['editor-card']}
        data-refund-editor
      >
        {processing && <section
          className={styles.processing}
          data-refund-processing
          aria-labelledby={'refund-processing-title'}
                       >
          <h3
            id={'refund-processing-title'}
          >
            <ServiceIcon
              name={'settings'}
              size={20}
            />
            출금 처리
          </h3>
          {processing}
          <dl
            className={styles.account}
          >
            <div>
              <dt>
                처리 계정과목
              </dt>
              <dd>
                102 미수금
              </dd>
            </div>
          </dl>
        </section>}
        <PaymentRefundFields
          propertyId={propertyId}
          date={date}
          amount={amount}
          payer={payer}
          value={selection}
          onChange={setSelection}
          disabled={busy}
          showAccount={false}
        />
      </div>
    )}
    <footer
      className={styles.footer}
      data-refund-footer
    >
      {error && <p
        className={styles.error}
        role={'alert'}
                >
        <ServiceIcon
          name={'info'}
          size={16}
        />
        {error}
      </p>}
      <Button
        disabled={busy || (!savedId && !selection)}
        loading={busy}
        onClick={() => void save()}
      >
        {savedId ? '환급 취소' : '환급 확정'}
      </Button>
    </footer>
  </section>;
}
