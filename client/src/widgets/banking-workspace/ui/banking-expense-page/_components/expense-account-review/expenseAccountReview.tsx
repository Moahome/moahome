'use client';

import {
  useRef,
  useState
} from 'react';
import {
  useQuery,
  useQueryClient
} from '@tanstack/react-query';
import { useSession } from '@/entities/session';
import {
  getExpenseReviewOptions,
  reviewAccountingExpense
} from '@/features/accounting-accounts';
import { ApiError } from '@/shared/api';
import { Button } from '@/shared/ui/button';
import { Dropdown } from '@/shared/ui/form-controls';
import styles from './expenseAccountReview.module.css';

/** 원본 지출의 회계 분류만 정정하고 저장 후 원장과 손익 자료를 함께 갱신합니다. */
export function ExpenseAccountReview({
  propertyId,
  expenseId,
  onBusyChange,
  onClose,
  onSaved
}: {
  propertyId: string;
  expenseId: string;
  onBusyChange: (value: boolean) => void;
  onClose: () => void;
  onSaved: () => void;
}) {
  const userId = useSession().data?.id;
  const cache = useQueryClient();
  const query = useQuery({
    queryKey: ['expense-account-review', userId, propertyId, expenseId],
    queryFn: ({
      signal
    }) => getExpenseReviewOptions(propertyId, expenseId, signal),
    enabled: Boolean(userId),
    retry: false,
    gcTime: 0,
    refetchOnWindowFocus: false
  });
  const [accountId, setAccountId] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [stale, setStale] = useState(false);
  const inFlight = useRef(false);
  const currentId = query.data?.accounts.find((account) => account.code === query.data?.currentCode)?.id;
  const selectedId = accountId ?? currentId ?? '';

  /** 응답 유실 뒤에는 같은 분류를 재시도하고 다른 사람이 바꾼 경우 현재 분류를 다시 확인합니다. */
  async function save() {
    if (!query.data || !selectedId || stale || inFlight.current)
      return;
    inFlight.current = true;
    setBusy(true);
    onBusyChange(true);
    setError('');
    try {
      await reviewAccountingExpense(propertyId, expenseId, {
        accountId: selectedId,
        expectedRevision: query.data.revision
      });
      await Promise.all(['banking-workspace', 'income-statement', 'account-ledger', 'payables'].map((key) => cache.invalidateQueries({
        queryKey: [key, userId, propertyId]
      })));
      onSaved();
    } catch (failure) {
      const code = failure instanceof ApiError ? failure.code : '';
      setStale(code === 'ACCOUNTING_REVIEW_CONFLICT');
      setError(code === 'ACCOUNTING_REVIEW_CONFLICT' ? '다른 관리자가 과목을 변경했습니다. 다시 불러와 확인해주세요.'
        : code === 'ACCOUNTING_BILLING_REQUIRED' ? '첫 관리비 부과 월을 확인해주세요.' : '계정과목을 저장하지 못했습니다. 다시 시도해주세요.');
    } finally {
      inFlight.current = false;
      setBusy(false);
      onBusyChange(false);
    }
  }

  return (
    <section
      className={styles.editor}
      aria-label={'지출 계정과목 변경'}
    >
      {query.isPending && <p>
        계정과목을 불러오고 있어요.
      </p>}
      {query.isError && (
        <p
          role={'alert'}
        >
          계정과목을 불러오지 못했습니다.
        </p>
      )}
      {query.data && (
        <Dropdown
          label={'계정과목'}
          value={selectedId}
          options={query.data.accounts.map((account) => ({
            value: account.id,
            label: `${account.code} ${account.name}`
          }))}
          disabled={busy || stale}
          onChange={setAccountId}
        />
      )}
      {error && <p
        role={'alert'}
                >
        {error}
      </p>}
      <div>
        <Button
          size={'sm'}
          variant={'outline'}
          disabled={busy}
          onClick={onClose}
        >
          취소
        </Button>
        {(query.isError || stale) ? (
          <Button
            size={'sm'}
            disabled={query.isFetching}
            onClick={() => {
              void query.refetch().then((result) => {
                if (!result.isError) {
                  setStale(false);
                  setError('');
                }
              });
            }}
          >
            다시 불러오기
          </Button>
        ) : (
          <Button
            size={'sm'}
            disabled={!selectedId || selectedId === currentId || query.isFetching}
            loading={busy}
            onClick={() => void save()}
          >
            저장
          </Button>
        )}
      </div>
    </section>
  );
}
