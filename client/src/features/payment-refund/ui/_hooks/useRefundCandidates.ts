import { useQuery } from '@tanstack/react-query';
import { useSession } from '@/entities/session';
import { getRefundCandidates } from '../../api/paymentRefundApi';

/** 후보는 계정·관리대상·출금일별로 분리하고 화면 종료 후 캐시에 개인정보를 남기지 않습니다. */
export function useRefundCandidates(propertyId: string, date: string, enabled = true) {
  const session = useSession();

  return useQuery({
    queryKey: ['refund-candidates', session.data?.id, propertyId, date],
    queryFn: ({
      signal
    }) => getRefundCandidates(propertyId, date, signal),
    enabled: enabled && Boolean(session.data),
    staleTime: 0,
    gcTime: 0,
    retry: false
  });
}
