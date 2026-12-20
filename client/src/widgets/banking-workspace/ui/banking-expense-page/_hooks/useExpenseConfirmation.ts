import {
  useRef,
  useState
} from 'react';
import { useQueryClient } from '@tanstack/react-query';
import {
  capturePropertyQueryScope,
  setPropertyQueryData
} from '@/entities/property';
import { useSession } from '@/entities/session';
import {
  bankingError,
  cancelBankingExpense,
  confirmBankingExpense,
  editBankingExpense
} from '../../../api/bankingApi';
import type {
  BankingExpense,
  BankingTransaction,
  ExpenseDraft
} from '../../../api/bankingApiTypes';
import { calculateExpenseAllocation } from '../../../model/expenseAllocation';

/** 확정·수정·취소의 실행 잠금을 공유하고 결과가 불명확하면 같은 확정 건으로 재시도합니다. */
export function useExpenseConfirmation(propertyId: string, onBusyChange: (busy: boolean) => void, onSaved: (message: string) => void) {
  const cache = useQueryClient();
  const userId = useSession().data?.id;
  const scope = capturePropertyQueryScope(userId, propertyId);
  const inFlight = useRef(false);
  const [cancelId, setCancelId] = useState('');
  const [editing, setEditing] = useState<BankingExpense | null>(null);
  const [error, setError] = useState('');

  /** 백그라운드 재조회가 발생해도 수정 요청에는 편집을 시작한 확정본을 사용합니다. */
  function selectEdit(expense: BankingExpense | null) {
    if (inFlight.current)
      return;
    setError('');
    setCancelId('');
    setEditing(expense);
  }

  function selectCancellation(expenseId: string) {
    if (inFlight.current)
      return;
    setError('');
    setCancelId(expenseId);
  }

  /** 편집·취소 대상이 바뀌면 기존 요청을 차단하고, 확정과 수정 모두 원본 금액에 배분을 검증합니다. */
  async function submit(row: BankingTransaction, draft: ExpenseDraft, separateExpense: boolean, expenseRevision?: number) {
    if (inFlight.current || (editing && editing.id !== row.expense?.id)
      || (!editing && row.expense && row.expense.id !== cancelId))
      return;
    const calculated = row.expense && !editing ? null : calculateExpenseAllocation(row.amount, draft);
    if (calculated?.error) {
      setError(calculated.error);

      return;
    }
    inFlight.current = true;
    onBusyChange(true);
    setError('');
    const queryKey = ['banking-workspace', userId, propertyId];
    try {
      await cache.cancelQueries({
        queryKey
      });
      let saved;
      let message;
      if (!calculated) {
        saved = await cancelBankingExpense(propertyId, cancelId);
        message = '지출 확정을 취소했어요.';
      } else if (editing) {
        saved = await editBankingExpense(propertyId, editing.id, editing.accountCode ?? null, {
          ...draft,
          allocations: calculated.allocations
        });
        message = '지출을 수정했어요.';
      } else {
        saved = await confirmBankingExpense(propertyId, row.id, {
          ...draft,
          separateExpense,
          expenseRevision,
          allocations: calculated.allocations
        });
        message = '지출을 확정했어요.';
      }
      setPropertyQueryData(cache, queryKey, saved, scope);
      // 배분·외부 회수·손익에 같은 변경이 반영되도록 현재 관리대상만 갱신합니다.
      for (const key of ['banking-balances', 'monthly-settlement', 'dashboard', 'income-statement', 'account-ledger', 'payables']) {
        void cache.invalidateQueries({
          queryKey: [key, userId, propertyId]
        });
      }
      setCancelId('');
      setEditing(null);
      onSaved(message);
    } catch (failure) {
      setError(bankingError(failure));
    } finally {
      inFlight.current = false;
      onBusyChange(false);
    }
  }

  return {
    editing,
    selectEdit,
    clearError: () => setError(''),
    cancelId,
    selectCancellation,
    error,
    submit
  };
}
