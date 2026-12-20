'use client';

import {
  ModalCloseButton,
  ClientModal
} from '@/shared/ui/client-modal';

import { LoadingState } from '@/shared/ui/state-message';

import {
  BankImportEditor,
  getExpenseAccountLabel
} from '@/entities/banking';
import { useSession } from '@/entities/session';
import { useManagementContext } from '@/features/enter-service';
import { formatWon } from '@/shared/lib/format';
import { Button } from '@/shared/ui/button';

import { ListHeader } from '@/shared/ui/list-header';
import { RequestError } from '@/shared/ui/server-connection-error';
import { ServiceIcon } from '@/shared/ui/service-icon';
import { Toast } from '@/shared/ui/toast';
import { useQuery } from '@tanstack/react-query';
import {
  useState,
  type ReactNode
} from 'react';
import { getBankingWorkspace } from '../../api/bankingApi';
import type { ExpenseDraft } from '../../api/bankingApiTypes';
import {
  createExpenseDraft,
  sortExpenseLabels
} from '../../model/expenseAllocation';
import { TransferDetail } from '../_components/transfer-detail/transferDetail';
import { Dropdown } from '@/shared/ui/form-controls';
import { ExpenseTransactionSummary } from '../_components/expense-transaction-summary/expenseTransactionSummary';
import { BankRefund } from '../_components/bank-refund/bankRefund';
import { ManualExpenseLink } from '../_components/manual-expense-link/manualExpenseLink';
import { getManualExpenseLinkCandidates } from '../../model/manualExpenseLink';
import { ExpenseAccountReview } from './_components/expense-account-review/expenseAccountReview';
import { useExpenseConfirmation } from './_hooks/useExpenseConfirmation';
import { useBankRefundOwner } from './_hooks/useBankRefundOwner';
import styles from './bankingExpensePage.module.css';

/** PC 모달과 모바일 상세에서 같은 원본·확정 지출을 조회하고 저장 중에는 닫기를 막습니다. */
export function BankingExpensePage({
  propertyId,
  transactionId,
  presentation = 'page',
  onClose
}: {
  propertyId: string;
  transactionId: string;
  presentation?: 'page' | 'modal';
  onClose?: () => void;
}) {
  const session = useSession();
  const management = useManagementContext(session.data?.id, propertyId, false);
  const queryKey = ['banking-workspace', session.data?.id, propertyId];
  const workspace = useQuery({
    queryKey,
    queryFn: ({
      signal
    }) => getBankingWorkspace(propertyId, signal),
    enabled: Boolean(session.data),
    retry: false,
    gcTime: 0
  });
  const [refundSelected, setRefundSelected] = useState(false);
  const [transferSelected, setTransferSelected] = useState(false);
  const [edited, setEdited] = useState<ExpenseDraft | null>(null);
  const [separateExpense, setSeparateExpense] = useState(false);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const [editingAccount, setEditingAccount] = useState(false);
  const confirmation = useExpenseConfirmation(propertyId, setBusy, (message) => {
    setEdited(null);
    setSeparateExpense(false);
    setNotice(message);
  });
  const row = workspace.data?.rows.find((item) => (item.id === transactionId || item.expense?.id === transactionId) && item.direction === 'EXPENSE');
  const editing = confirmation.editing;
  const title = editing ? '지출 수정' : '지출 상세';
  const savedRefundId = row?.expense?.refundPaymentId ? row.expense.id : undefined;
  const refundOwner = useBankRefundOwner(propertyId, row?.expense);

  function present(content: ReactNode, refundMode = false) {
    const description = workspace.data?.buildings.length ? '거래 내용과 각 동의 지출액을 확인합니다.' : '거래 내용과 지출액을 확인합니다.';
    if (presentation === 'page')
      return (
        <section
          className={styles.page}
          data-refund={refundMode}
          aria-labelledby={'expense-title'}
        >
          <ListHeader
            className={styles['page-header']}
            menu={'통장 관리'}
            title={title}
            titleId={'expense-title'}
            description={savedRefundId ? undefined : description}
          />
          <div
            className={styles.body}
            data-refund={refundMode}
          >
            {content}
          </div>
        </section>
      );

    return (
      <ClientModal
        className={styles.modal}
        data-refund={refundMode}
        aria-labelledby={'expense-title'}
        onClose={() => onClose?.()}
        busy={busy}
        closeOnOutsideClick
      >
        <header
          className={styles.header}
        >
          {refundMode && <span
            className={styles['header-icon']}
                         >
            <ServiceIcon
              name={'coins'}
              size={26}
            />
          </span>}
          <div>
            <p>
              {refundMode ? '통장 관리 › 지출 내역' : '통장 관리'}
            </p>
            <h2
              id={'expense-title'}
            >
              {refundMode ? '거래 상세' : title}
            </h2>
          </div>
          <ModalCloseButton
            aria-label={`${title} 닫기`}
            disabled={busy}
            onClick={onClose}
          />
        </header>
        <div
          key={editing?.id ?? 'detail'}
          className={styles.body}
          data-refund={refundMode}
        >
          {content}
        </div>
      </ClientModal>
    );
  }

  if (workspace.isPending)
    return present(
      <LoadingState
        title={'거래 정보를 불러오고 있어요.'}
      />
    );
  if (!workspace.data)
    return present(
      <RequestError
        error={workspace.error}
        onRetry={() => void workspace.refetch({
          cancelRefetch: false
        })}
      />
    );
  const transfer = workspace.data.rows.find((item) => item.id === transactionId && (item.transferCandidate || transferSelected));
  if (transfer)
    return (
      <TransferDetail
        propertyId={propertyId}
        row={transfer}
        data={workspace.data}
        presentation={presentation}
        onClose={onClose}
      />
    );
  if (!row)
    return present(
      <section>
        <h3>
          출금 내역을 찾을 수 없습니다.
        </h3>
        <p>
          현재 관리대상의 거래를 확인해주세요.
        </p>
      </section>
    );
  const draft = edited ?? editing ?? createExpenseDraft(row, workspace.data);
  // 환급 입력 중에만 원입금 선택 화면을 열고 확정된 거래는 일반 지출 상세에서 확인합니다.
  const editingRefund = refundSelected && !row.expense;
  const refundView = editingRefund || Boolean(savedRefundId);
  const canReviewAccount = management.data?.role === 'ADMIN' && Boolean(row.expense)
    && row.status === 'CONFIRMED' && !refundView && row.expense?.accountCode !== '103';
  const hasManualCandidate = getManualExpenseLinkCandidates(row, workspace.data.rows).length > 0;

  // 103 이체·환급·수동 지출은 각 원천의 연결 및 취소 절차를 유지합니다.
  const changeableId = row.status === 'CONFIRMED' && row.expense && !refundView && !editingAccount
    && row.sourceType !== 'MANUAL' && !row.expense.manualBankLinked && row.expense.accountCode !== '103'
    ? row.expense.id : undefined;
  const canceling = Boolean(changeableId && confirmation.cancelId === changeableId);
  const submit = () => void confirmation.submit(row, draft, separateExpense, workspace.data.expenseRevisions?.[row.id]);

  const expenseEditor = (
    <BankImportEditor
      direction={'EXPENSE'}
      accountDisabled={Boolean(editing) && !canReviewAccount}
      expenseAccounts={workspace.data.expenseAccounts}
      amount={row.amount}
      receipt={{
        kind: 'AUTO',
        unitId: '',
        category: '',
        note: ''
      }}
      onReceiptChange={() => {}}
      units={[]}
      expense={draft}
      buildings={workspace.data.buildings}
      disabled={busy}
      onExpenseChange={(value) => {
        confirmation.clearError();
        setEdited(value);
      }}
    />
  );

  // 편집 중에는 거래 원본을 읽기 전용으로 표시하고 기존 지출의 설정과 배분만 수정합니다.
  if (editing) {
    const stale = changeableId !== editing.id || (row.expense?.accountCode ?? null) !== (editing.accountCode ?? null);

    return present(
      <>
        <ExpenseTransactionSummary
          row={row}
        />
        {expenseEditor}
        <footer
          className={styles.cancellation}
        >
          {(stale || confirmation.error) && (
            <p
              role={'alert'}
            >
              {stale ? '다른 곳에서 지출이 변경됐어요. 닫고 최신 내역을 확인해주세요.' : confirmation.error}
            </p>
          )}
          <div
            className={styles.actions}
          >
            {presentation === 'page' && (
              <Button
                variant={'outline'}
                tone={'neutral'}
                disabled={busy}
                onClick={() => {
                  confirmation.selectEdit(null);
                  setEdited(null);
                }}
              >
                닫기
              </Button>
            )}
            <Button
              disabled={busy || stale}
              loading={busy}
              onClick={submit}
            >
              저장
            </Button>
          </div>
        </footer>
      </>
    );
  }

  const expenseName = row.expense?.category ?? row.payer;
  const accountAction = row.expense?.accountCode ? '과목 변경' : '과목 지정';
  const originalDetails = [
    {
      label: savedRefundId ? '환급 대상' : '계정과목',
      icon: savedRefundId ? 'building' : 'expense',
      value: savedRefundId ? refundOwner : getExpenseAccountLabel(row.expense),
      kind: savedRefundId ? 'recipient' : 'account'
    },
    {
      label: '출금액',
      icon: 'coins',
      value: formatWon(row.amount),
      kind: 'amount'
    },
    {
      label: row.sourceType === 'MANUAL' ? '등록 방식' : '거래 후 잔액',
      icon: 'bank',
      value: row.sourceType === 'MANUAL' ? '수동 등록' : row.balance === null ? '원본에 없음' : formatWon(row.balance),
      kind: 'balance'
    },
    {
      label: '거래일시',
      icon: 'closing',
      value: `${row.date}${row.time ? ` ${row.time}` : ''}`,
      kind: 'date'
    }
  ] as const;

  const processingControl = row.expense ? null : (
    <Dropdown
      label={editingRefund ? undefined : '출금 처리'}
      aria-label={editingRefund ? '출금 처리' : undefined}
      value={refundSelected ? 'REFUND' : 'EXPENSE'}
      options={[{
        value: 'EXPENSE',
        label: '일반 지출'
      }, {
        value: 'REFUND',
        label: '관리비 환급'
      }]}
      disabled={busy}
      onChange={(value) => setRefundSelected(value === 'REFUND')}
    />
  );

  return present(
    <>
      {editingRefund ? (
        <ExpenseTransactionSummary
          row={row}
        />
      ) : <>
        <header
          className={styles['expense-header']}
        >
          <span
            className={styles['expense-icon']}
            aria-hidden={'true'}
          >
            <ServiceIcon
              name={'building'}
              size={30}
            />
          </span>
          <div
            className={styles['expense-title']}
          >
            <h3>
              {expenseName}
            </h3>
            {!savedRefundId && expenseName !== row.payer && (
            <p>
              {row.payer}
            </p>
            )}
          </div>
          {row.expense && (
          <span
            className={styles.status}
          >
            <ServiceIcon
              name={'check'}
              size={16}
            />
            {savedRefundId ? '환급 확정 완료' : '지출 확정 완료'}
          </span>
          )}
        </header>
        <dl
          className={styles['transaction-cards']}
          data-refund={Boolean(savedRefundId)}
          aria-label={'거래 정보'}
        >
          {originalDetails.map((item) => (
            <div
              key={item.label}
              data-kind={item.kind}
            >
              <dt>
                <ServiceIcon
                  name={item.icon}
                  size={20}
                />
                {item.label}
              </dt>
              <dd>
                <span>
                  {item.value}
                </span>
                {item.kind === 'account' && canReviewAccount && (
                  <Button
                    className={styles['account-edit']}
                    variant={'outline'}
                    tone={'neutral'}
                    size={'sm'}
                    iconOnly
                    aria-label={accountAction}
                    aria-expanded={editingAccount}
                    title={accountAction}
                    disabled={busy || canceling}
                    onClick={() => setEditingAccount((open) => !open)}
                  >
                    <ServiceIcon
                      name={'pen'}
                      size={18}
                    />
                  </Button>
                )}
              </dd>
            </div>
          ))}
        </dl>
      </>}
      {editingAccount && canReviewAccount && row.expense && (
        <ExpenseAccountReview
          key={row.expense.id}
          propertyId={propertyId}
          expenseId={row.expense.id}
          onBusyChange={setBusy}
          onClose={() => setEditingAccount(false)}
          onSaved={() => {
            setEditingAccount(false);
            setNotice('계정과목을 저장했어요.');
          }}
        />
      )}
      {row.expense?.manualBankLinked && (
        <p>
          기존 수동 지출과 연결된 은행 출금입니다. 은행 원본을 삭제해도 기존 지출·동별 배분·회수 이력은 유지됩니다.
        </p>
      )}
      {!refundView && (
        <ManualExpenseLink
          key={row.id}
          propertyId={propertyId}
          row={row}
          rows={workspace.data.rows}
          busy={busy}
          onBusyChange={setBusy}
          onLinked={() => setNotice('기존 지출에 연결했어요.')}
        />
      )}
      {!refundView && processingControl}
      {refundView && <BankRefund
        key={row.expense?.id ?? row.id}
        propertyId={propertyId}
        transactionId={row.id}
        date={row.date}
        amount={row.amount}
        payer={row.payer}
        processing={processingControl}
        savedId={savedRefundId}
        onBusyChange={setBusy}
                     />
      }
      {!refundView && row.expense && (
      <>
        {row.expense.mode !== 'PROPERTY' && (
        <section
          className={styles.confirmed}
          aria-labelledby={'expense-allocation-title'}
        >
          <h4
            id={'expense-allocation-title'}
            className={styles['allocation-title']}
          >
            <ServiceIcon
              name={'building'}
              size={21}
            />
            동별 배분 내역
          </h4>
          <ul
            className={styles['allocation-list']}
            aria-label={'동별 배분 내역'}
          >
            {sortExpenseLabels(row.expense.allocations).map((part, index) => (
              <li
                key={part.buildingId ?? `external-${index}`}
              >
                <span
                  className={styles['target-icon']}
                  aria-hidden={'true'}
                >
                  <ServiceIcon
                    name={'building'}
                    size={24}
                  />
                </span>
                <div
                  className={styles.target}
                >
                  <strong>
                    {part.label}
                  </strong>
                  {part.percentage && (
                  <small>
                    {`${Number(part.percentage)}%`}
                  </small>
                  )}
                </div>
                <strong
                  className={styles.amount}
                >
                  {formatWon(part.amount)}
                </strong>
              </li>
            ))}
          </ul>
          {row.expense.note && (
          <p
            className={styles.note}
          >
            {row.expense.note}
          </p>
          )}
        </section>
        )}
        {row.expense.mode === 'PROPERTY' && row.expense.note && (
        <p
          className={styles.note}
        >
          {row.expense.note}
        </p>
        )}
      </>
      )}
      {changeableId && (
        <footer
          className={styles.cancellation}
        >
          {canceling && (
            <p
              role={'status'}
            >
              은행 출금은 그대로 두고 지출 확정을 취소할까요? 배분과 손익 반영이 해제되고 다시 분류할 수 있어요.
              {row.expense?.allocations.some((part) => !part.buildingId) && ' 연결된 외부 회수액도 정산에서 빠집니다.'}
            </p>
          )}
          {canceling && confirmation.error && (
            <p
              role={'alert'}
            >
              {confirmation.error}
            </p>
          )}
          <div
            className={styles.actions}
          >
            {canceling ? (
              <>
                <Button
                  variant={'outline'}
                  tone={'neutral'}
                  disabled={busy}
                  onClick={() => confirmation.selectCancellation('')}
                >
                  유지
                </Button>
                <Button
                  tone={'danger'}
                  loading={busy}
                  onClick={submit}
                >
                  취소 확인
                </Button>
              </>
            ) : (
              <>
                <Button
                  tone={'success'}
                  disabled={busy}
                  onClick={() => {
                    setEdited(null);
                    confirmation.selectEdit(row.expense);
                  }}
                >
                  수정
                </Button>
                <Button
                  variant={'outline'}
                  tone={'danger'}
                  disabled={busy}
                  onClick={() => confirmation.selectCancellation(changeableId)}
                >
                  취소
                </Button>
              </>
            )}
          </div>
        </footer>
      )}
      {!refundView && !row.expense && (
      <>
        {(workspace.data.accounts ?? []).filter((account) => account.status === 'ACTIVE').length > 1 && (
        <label
          className={styles.transfer}
        >
          <input
            type={'checkbox'}
            checked={false}
            disabled={busy}
            onChange={(event) => setTransferSelected(event.target.checked)}
          />
          계좌 이체
        </label>
        )}
        {expenseEditor}
        {hasManualCandidate && (
        <label>
          <input
            type={'checkbox'}
            checked={separateExpense}
            disabled={busy}
            onChange={(event) => setSeparateExpense(event.target.checked)}
          />
          기존 수동 지출과 서로 다른 지출임을 확인했습니다.
        </label>
        )}
        {confirmation.error && (
        <p
          role={'alert'}
        >
          {confirmation.error}
        </p>
        )}
        <div
          className={styles.actions}
        >
          <Button
            disabled={busy || (hasManualCandidate && !separateExpense)}
            loading={busy}
            onClick={submit}
          >
            지출 확정
          </Button>
        </div>
      </>
      )}
      {notice && (
        <Toast
          message={notice}
          onClose={() => setNotice('')}
        />
      )}
    </>, editingRefund
  );
}
