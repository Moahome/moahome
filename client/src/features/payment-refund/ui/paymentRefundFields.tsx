'use client';

import { SelectDropdown } from '@/shared/ui/form-controls';
import { formatWon } from '@/shared/lib/format';
import { Button } from '@/shared/ui/button';
import { ServiceIcon } from '@/shared/ui/service-icon';
import { refundError } from '../api/paymentRefundApi';
import type { RefundSelection } from '../api/paymentRefundTypes';
import { useRefundSelection } from './_hooks/useRefundSelection';
import styles from './paymentRefundFields.module.css';

/** 사용자 시안에 맞춰 환급 대상 카드와 금액을 구분하고 조회·직접 선택은 같은 카드 안에서 처리합니다. */
export function PaymentRefundFields({
  propertyId, date, amount, payer, value, onChange, disabled = false, showAccount = true
}: {
  propertyId: string; date: string; amount: string; payer: string; value: RefundSelection | null;
  onChange: (value: RefundSelection | null) => void; disabled?: boolean; showAccount?: boolean;
}) {
  const {
    manual, changeMode, match, candidates, selected
  } = useRefundSelection(propertyId, {
    date,
    amount,
    payer
  }, value, onChange, disabled);
  const options = (candidates.data ?? []).filter((r) => BigInt(r.available) >= BigInt(amount));
  const descriptions = {
    MATCHED: '같은 이름·금액의 반환 가능한 입금을 찾았습니다.',
    NO_MATCH: '같은 이름의 반환 가능한 입금이 없습니다.',
    AMOUNT_MISMATCH: '반환 가능액과 출금액이 달라 자동 매칭하지 않았습니다.',
    AMBIGUOUS: '동명이인 또는 여러 입금이 있어 원입금을 특정할 수 없습니다.'
  };
  let description = descriptions[match.data?.status ?? 'NO_MATCH'];
  if (match.isPending)
    description = '같은 이름·금액의 입금을 찾고 있어요.';
  const query = manual ? candidates : match;

  return <section
    className={styles.fields}
    data-refund-fields
    aria-label={'관리비 환급 설정'}
         >
    {showAccount && <dl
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
    </dl>}
    <section
      className={styles.target}
      aria-labelledby={'refund-target-title'}
    >
      <header
        className={styles['section-heading']}
      >
        <h3
          id={'refund-target-title'}
        >
          환급 대상
        </h3>
        {!manual && selected && <span
          className={styles['match-label']}
                                >
          <ServiceIcon
            name={'check'}
            size={14}
          />
          자동 매칭
        </span>}
      </header>
      <div
        className={styles.card}
      >
        {!manual && <div
          className={styles['matched-source']}
          data-matched={Boolean(selected)}
                    >
          {selected && <div
            className={styles['target-row']}
                       >
            <ServiceIcon
              name={'building'}
              size={24}
            />
            <div
              className={styles['target-name']}
            >
              <strong>
                {selected.label}
              </strong>
              <p>
                {selected.payer}
                {' '}
                ·
                {' '}
                {selected.date}
                {' '}
                입금
              </p>
            </div>
          </div>}
          <p
            className={styles.description}
            role={match.isPending ? 'status' : undefined}
          >
            {description}
          </p>
        </div>}
        {manual && <SelectDropdown
          label={'환급할 입금'}
          placeholder={'세대·입금자·입금일 검색'}
          options={options.map((r) => ({
            value: r.paymentId,
            label: `${r.label} · ${r.date} · ${r.payer} · 반환 가능 ${formatWon(r.available)}`
          }))}
          value={value?.paymentId ?? ''}
          disabled={disabled || candidates.isPending || candidates.isError}
          emptyMessage={'이 출금액을 반환할 수 있는 입금이 없습니다.'}
          onChange={(paymentId) => onChange(paymentId ? {
            paymentId,
            requestId: crypto.randomUUID()
          } : null)}
                   />}
        {manual && candidates.isPending && <p
          className={styles.description}
          role={'status'}
                                           >
          반환 가능한 입금을 불러오고 있어요.
        </p>}
        {query.isError && <p
          className={styles.error}
          role={'alert'}
                          >
          <ServiceIcon
            name={'info'}
            size={16}
          />
          {refundError(query.error)}
        </p>}
        <div
          className={styles.actions}
        >
          <Button
            variant={'outline'}
            size={'sm'}
            tone={'neutral'}
            disabled={disabled || query.isFetching}
            leadingIcon={<ServiceIcon
              name={'refresh'}
              size={17}
                         />}
            onClick={() => void query.refetch()}
          >
            다시 조회
          </Button>
          <Button
            size={'sm'}
            disabled={disabled}
            onClick={() => changeMode(!manual)}
          >
            {manual ? '자동 매칭' : '직접 선택'}
          </Button>
        </div>
      </div>
    </section>
    <section
      className={styles.amounts}
      aria-labelledby={'refund-amount-title'}
    >
      <header
        className={styles['section-heading']}
      >
        <h3
          id={'refund-amount-title'}
        >
          환급 금액
        </h3>
      </header>
      <dl
        className={styles.summary}
      >
        <div>
          <dt>
            원입금
          </dt>
          <dd>
            {selected ? formatWon(selected.amount) : '—'}
          </dd>
        </div>
        <div>
          <dt>
            반환 가능액
          </dt>
          <dd>
            {selected ? formatWon(selected.available) : '—'}
          </dd>
        </div>
        <div
          className={styles.total}
        >
          <dt>
            이번 환급
          </dt>
          <dd>
            {formatWon(amount)}
          </dd>
        </div>
      </dl>
      <p
        className={styles['amount-note']}
      >
        세대의 납부 상태와 관계없이 실제 입금액에서 이미 환급한 금액을 뺀 만큼 돌려줄 수 있습니다. 환급 후 납부 반영액과 미수금을 다시 계산합니다.
      </p>
    </section>
  </section>;
}
