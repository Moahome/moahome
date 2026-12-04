import { useQuery } from '@tanstack/react-query';
import { useSession } from '@/entities/session';
import { getRefundMatch } from '../../api/paymentRefundApi';
import type { RefundMatchInput } from '../../api/paymentRefundTypes';

/** 조회는 분류 제안만 읽고 환급 저장은 별도 확정 요청에서 실제 은행 원본으로 검증합니다. */
export function useRefundMatch(propertyId: string, input: RefundMatchInput, enabled: boolean) {
  const session = useSession();

  return useQuery({
    queryKey: ['refund-candidates', session.data?.id, propertyId, 'match', input.date, input.amount, input.payer],
    queryFn: ({
      signal
    }) => getRefundMatch(propertyId, input, signal),
    enabled: enabled && Boolean(session.data),
    staleTime: 0,
    gcTime: 0,
    retry: false
  });
}
