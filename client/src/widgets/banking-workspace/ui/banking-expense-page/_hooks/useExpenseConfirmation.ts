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
  confirmBankingExpense
} from '../../../api/bankingApi';
import type {
  BankingTransaction,
  ExpenseDraft
} from '../../../api/bankingApiTypes';
import { calculateExpenseAllocation } from '../../../model/expenseAllocation';

/** 확정·취소의 실행 잠금을 공유하고 결과가 불명확하면 같은 확정 건으로 재시도합니다. */
export function useExpenseConfirmation(propertyId: string, onBusyChange: (busy: boolean) => void, onSaved: (message: string) => void) {
  const cache = useQueryClient();
  const userId = useSession().data?.id;
  const scope = capturePropertyQueryScope(userId, propertyId);
  const inFlight = useRef(false);
  const [cancelId, setCancelId] = useState('');
  const [error, setError] = useState('');

  function selectCancellation(expenseId: string) {
    if (inFlight.current)
      return;
    setError('');
    setCancelId(expenseId);
  }

  /** 확인 중 다른 관리자가 재분류하면 새 지출에 기존 취소 의사를 적용하지 않습니다. */
  async function submit(row: BankingTransaction, draft: ExpenseDraft, separateExpense: boolean, expenseRevision?: number) {
    if (inFlight.current || (row.expense && row.expense.id !== cancelId))
      return;
    const calculated = row.expense ? null : calculateExpenseAllocation(row.amount, draft);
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
      onSaved(message);
    } catch (failure) {
      setError(bankingError(failure));
    } finally {
      inFlight.current = false;
      onBusyChange(false);
    }
  }

  return {
    cancelId,
    selectCancellation,
    error,
    submit
  };
}
