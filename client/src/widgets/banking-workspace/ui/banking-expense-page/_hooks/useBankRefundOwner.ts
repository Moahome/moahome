import { useQuery } from '@tanstack/react-query';
import { useSession } from '@/entities/session';
import { getRefundReceiptOwner } from '@/features/payment-refund';
import type { BankingExpense } from '../../../api/bankingApiTypes';

/** 확정된 환급의 대상 정보가 빠진 경우에만 원입금 식별자로 수납 원장을 조회합니다. */
export function useBankRefundOwner(propertyId: string, expense?: BankingExpense | null) {
  const session = useSession();
  const paymentId = expense?.refundPaymentId;
  const unitLabel = expense?.refundUnitLabel?.trim();
  const payer = expense?.refundPayer?.trim();
  const owner = useQuery({
    queryKey: ['refund-receipt-owner', session.data?.id, propertyId, paymentId],
    queryFn: ({
      signal
    }) => getRefundReceiptOwner(propertyId, paymentId!, signal),
    enabled: Boolean(session.data && paymentId && (!unitLabel || !payer)),
    retry: false,
    gcTime: 0
  });
  const label = [unitLabel || owner.data?.unitLabel, payer || owner.data?.payer].filter(Boolean).join(' · ');

  return label || (owner.isFetching ? '불러오는 중' : '확인할 수 없음');
}
