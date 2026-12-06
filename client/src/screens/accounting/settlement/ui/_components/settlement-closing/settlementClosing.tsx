'use client';

import {
  useId,
  useState
} from 'react';
import Link from 'next/link';
import { formatReportTimestamp } from '@/shared/lib/pdf-report';
import { Button } from '@/shared/ui/button';
import { ClientModal } from '@/shared/ui/client-modal';
import { Input } from '@/shared/ui/form-controls';
import { InfoTooltip } from '@/shared/ui/info-tooltip';
import { ServiceIcon } from '@/shared/ui/service-icon';
import { Toast } from '@/shared/ui/toast';
import type {
  MonthlySettlementClosing,
  SettlementAction
} from '../../../api/monthlySettlementApiTypes';
import { useSettlementClosingAction } from '../../_hooks/useSettlementClosingAction';
import styles from './settlementClosing.module.css';

const ISSUE_DETAILS = {
  classification: {
    label: '처리 대기 거래',
    path: 'banking/transactions'
  },
  accounts: {
    label: '장부 잔액 확인 필요',
    path: 'banking/balances'
  },
  buildings: {
    label: '동별 보유금 확인 필요',
    path: 'banking/balances'
  }
};

/** 조회 월의 현재 마감 상태와 확정본을 표시하고 해당 월에서만 마감·해제를 시작합니다. */
export function SettlementClosing({
  propertyId,
  month,
  closing,
  viewingHistory,
  onRefresh,
  onSelectReport
}: {
  propertyId: string;
  month: string;
  closing: MonthlySettlementClosing;
  viewingHistory: boolean;
  onRefresh: () => void;
  onSelectReport: (revision?: number) => void;
}) {
  const [dialog, setDialog] = useState<SettlementAction | 'history' | null>(null);
  const [notice, setNotice] = useState('');
  const monthLabel = `${month.slice(0, 4)}년 ${Number(month.slice(5))}월`;
  const status = viewingHistory ? '확정 보고서' : closing.closed ? '마감 완료' : closing.locked ? '이월 자료 잠금' : '미마감';
  const action = closing.closed ? 'REOPEN' : 'CLOSE';
  const actionAllowed = action === 'CLOSE' ? closing.canClose : closing.canReopen;

  return (
    <section
      className={styles.bar}
      aria-label={'월 마감 상태'}
    >
      <div
        className={styles.status}
      >
        <InfoTooltip
          label={'월 마감 도움말'}
          title={'월 마감'}
          note={'가장 최근에 마감한 달부터 해제할 수 있어요.'}
        >
          선택한 달의 정산을 확정하고 그달의 거래 변경을 잠급니다.
        </InfoTooltip>
        <strong>
          {monthLabel}
        </strong>
        <span
          data-closed={closing.closed || viewingHistory}
        >
          {status}
        </span>
      </div>
      <div
        className={styles.actions}
      >
        {closing.history.length > 0 && (
          <Button
            variant={'outline'}
            onClick={() => setDialog('history')}
          >
            마감 이력
          </Button>
        )}
        {viewingHistory && (
          <Button
            variant={'outline'}
            onClick={() => onSelectReport()}
          >
            현재 정산 보기
          </Button>
        )}
        {!viewingHistory && actionAllowed && (
          <Button
            variant={action === 'CLOSE' ? 'primary' : 'outline'}
            onClick={() => setDialog(action)}
          >
            {action === 'CLOSE' ? '월 마감' : '마감 해제'}
          </Button>
        )}
      </div>
      {dialog === 'history' && (
        <ClientModal
          className={`${styles['decorated-modal']} ${styles['history-modal']}`}
          heading={`${monthLabel} 마감 이력`}
          headingDecoration={(
            <span
              className={styles['history-art']}
              aria-hidden={'true'}
            >
              <ServiceIcon
                name={'document'}
                size={60}
              />
              <span
                className={styles['art-check']}
              >
                <ServiceIcon
                  name={'check'}
                  size={21}
                />
              </span>
            </span>
          )}
          onClose={() => setDialog(null)}
        >
          <ol
            className={styles.events}
          >
            {closing.history.map((event) => (
              <li
                key={event.revision}
              >
                <SettlementCalendar
                  month={month}
                />
                <div
                  className={styles['event-details']}
                >
                  <div
                    className={styles['event-title']}
                  >
                    <strong>
                      {event.action === 'CLOSE' ? '월 마감' : '마감 해제'}
                    </strong>
                    {event.action === 'CLOSE' && (
                      <span
                        className={styles['event-badge']}
                      >
                        <ServiceIcon
                          name={'check'}
                          size={16}
                        />
                        마감 완료
                      </span>
                    )}
                  </div>
                  <p>
                    {event.actorName}
                    {' '}
                    ·
                    {' '}
                    {formatReportTimestamp(event.actedAt)}
                  </p>
                  {event.reason && <p>
                    {event.reason}
                  </p>}
                </div>
                {event.action === 'CLOSE' && (
                  <Button
                    className={styles['report-button']}
                    variant={'outline'}
                    leadingIcon={(
                      <ServiceIcon
                        name={'document'}
                      />
                    )}
                    onClick={() => {
                      setDialog(null);
                      onSelectReport(event.revision);
                    }}
                  >
                    확정본 보기
                  </Button>
                )}
              </li>
            ))}
          </ol>
        </ClientModal>
      )}
      {(dialog === 'CLOSE' || dialog === 'REOPEN') && (
        <SettlementActionDialog
          propertyId={propertyId}
          month={month}
          monthLabel={monthLabel}
          action={dialog}
          closing={closing}
          onClose={() => setDialog(null)}
          onRefresh={onRefresh}
          onSaved={() => {
            setNotice(dialog === 'CLOSE' ? `${monthLabel} 마감을 완료했어요.` : `${monthLabel} 마감을 해제했어요.`);
            setDialog(null);
            onRefresh();
          }}
        />
      )}
      {notice && <Toast
        message={notice}
        onClose={() => setNotice('')}
                 />}
    </section>
  );
}

/** 확인·이력의 달력에는 현재 조회 월을 표시하고 제목과 중복 낭독되지 않게 합니다. */
function SettlementCalendar({
  month,
  showCheck = false
}: {
  month: string;
  showCheck?: boolean;
}) {
  return (
    <span
      className={styles.calendar}
      aria-hidden={'true'}
    >
      <span
        className={styles['calendar-page']}
      >
        <span>
          {`${month.slice(0, 4)}년`}
        </span>
        <strong>
          {`${Number(month.slice(5))}월`}
        </strong>
      </span>
      {showCheck && (
        <span
          className={styles['art-check']}
        >
          <ServiceIcon
            name={'check'}
            size={23}
          />
        </span>
      )}
    </span>
  );
}

/** 확정 전에 서버가 계산한 차단 항목을 보여주고 해제의 업무 사유를 필수로 받습니다. */
function SettlementActionDialog({
  propertyId,
  month,
  monthLabel,
  action,
  closing,
  onClose,
  onSaved,
  onRefresh
}: {
  propertyId: string;
  month: string;
  monthLabel: string;
  action: SettlementAction;
  closing: MonthlySettlementClosing;
  onClose: () => void;
  onSaved: () => void;
  onRefresh: () => void;
}) {
  const formId = useId();
  const [reason, setReason] = useState('');
  const {
    busy, retrying, error, submit
  } = useSettlementClosingAction(propertyId, month, onSaved, onRefresh);
  const isClose = action === 'CLOSE';
  const issues = closing.checks.filter((check) => check.blocking && check.count > 0);
  const allowed = isClose ? closing.canClose && issues.length === 0 : closing.canReopen && reason.trim().length > 0;

  /** 응답을 받지 못한 상태에서 모달을 닫아도 정산을 다시 조회해 최신 처리 상태를 확인합니다. */
  function close() {
    if (retrying)
      onRefresh();
    onClose();
  }

  return (
    <ClientModal
      className={isClose ? styles['decorated-modal'] : undefined}
      heading={`${monthLabel} ${isClose ? '마감' : '마감 해제'}`}
      headingDecoration={isClose && (
        <SettlementCalendar
          month={month}
          showCheck
        />
      )}
      busy={busy}
      onClose={close}
      actions={(
        <Button
          className={isClose ? styles['confirm-button'] : undefined}
          type={'submit'}
          form={formId}
          loading={busy}
          disabled={!allowed && !retrying}
          leadingIcon={isClose && !retrying ? (
            <ServiceIcon
              name={'check'}
            />
          ) : undefined}
        >
          {retrying ? '처리 결과 다시 확인' : isClose ? '마감 확정' : '마감 해제 확인'}
        </Button>
      )}
    >
      <form
        id={formId}
        className={styles.form}
        onSubmit={(event) => {
          event.preventDefault();
          if (allowed || retrying) {
            void submit({
              action,
              revision: closing.revision,
              ...(isClose ? {} : {
                reason: reason.trim()
              })
            });
          }
        }}
      >
        <p
          className={isClose ? styles['closing-row'] : undefined}
        >
          {isClose && (
            <span
              className={styles['row-icon']}
            >
              <ServiceIcon
                name={'info'}
                size={25}
              />
            </span>
          )}
          {isClose ? '이 달의 정산과 보고서를 확정합니다. 이 달의 금액에 영향을 주는 거래를 수정하려면 마감을 해제해야 합니다.'
            : '이 달의 자료를 다시 수정할 수 있습니다. 해제 사유와 기존 확정 보고서는 이력에 남습니다.'}
        </p>
        {isClose && (issues.length > 0 ? (
          <ul
            className={styles.issues}
            aria-label={'마감 전 확인 항목'}
          >
            {issues.map((issue) => (
              <li
                key={issue.code}
              >
                <Link
                  href={`/manage/${propertyId}/${ISSUE_DETAILS[issue.code].path}?month=${month}`}
                >
                  {ISSUE_DETAILS[issue.code].label}
                  {' '}
                  {issue.count}
                  건 확인
                </Link>
              </li>
            ))}
          </ul>
        ) : (
          <p
            className={styles['closing-row']}
          >
            <span
              className={`${styles['row-icon']} ${styles['passed-icon']}`}
            >
              <ServiceIcon
                name={'check'}
                size={25}
              />
            </span>
            마감을 막는 월말 점검 항목이 없어요.
          </p>
        ))}
        {!isClose && (
          <Input
            label={'해제 사유'}
            value={reason}
            maxLength={500}
            required
            disabled={busy || retrying}
            onChange={(event) => setReason(event.target.value)}
          />
        )}
        {error && <p
          role={'alert'}
                  >
          {error}
        </p>}
      </form>
    </ClientModal>
  );
}
