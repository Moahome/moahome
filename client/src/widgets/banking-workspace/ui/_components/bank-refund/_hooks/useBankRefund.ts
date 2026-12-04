import {
  useRef,
  useState
} from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { useSession } from '@/entities/session';
import {
  confirmPaymentRefund,
  cancelPaymentRefund,
  refundError,
  type RefundSelection
} from '@/features/payment-refund';

/** 입력과 요청 ID를 실패 시 유지하고 중복 클릭을 즉시 차단하며 같은 관리대상의 조회만 갱신합니다. */
export function useBankRefund({
  propertyId, transactionId, savedId, onBusyChange
}: {
  propertyId: string; transactionId: string; savedId?: string; onBusyChange: (busy: boolean) => void;
}) {
  const [selection, setSelection] = useState<RefundSelection | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const busyRef = useRef(false);
  const cache = useQueryClient();
  const session = useSession();

  async function save() {
    if (busyRef.current || (!savedId && !selection))
      return;
    busyRef.current = true;
    setBusy(true);
    onBusyChange(true);
    setError('');
    try {
      if (savedId)
        await cancelPaymentRefund(propertyId, savedId);
      else if (selection)
        await confirmPaymentRefund(propertyId, transactionId, selection);
      await Promise.all(['banking-workspace', 'banking-balances', 'payment-workspace', 'income-statement',
        'account-ledger', 'monthly-settlement', 'dashboard', 'refund-candidates'].map((key) =>
        cache.invalidateQueries({
          queryKey: [key, session.data?.id, propertyId]
        })));
    } catch (failure) {
      setError(refundError(failure));
    } finally {
      busyRef.current = false;
      setBusy(false);
      onBusyChange(false);
    }
  }

  return {
    selection,
    setSelection,
    error,
    busy,
    save
  };
}
