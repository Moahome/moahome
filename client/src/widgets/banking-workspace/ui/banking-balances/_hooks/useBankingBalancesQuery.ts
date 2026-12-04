'use client';

import { useQuery } from '@tanstack/react-query';
import { useSession } from '@/entities/session';
import { useSearchParams } from 'next/navigation';
import { getQueryMonthRange } from '@/shared/lib/month-range';
import { getBankingBalances } from '../../../api/bankingBalanceApi';
/** 조회가 준비된 다음 입력·편집 화면을 마운트해 훅 호출 순서를 고정합니다. */
export function useBankingBalancesQuery(propertyId: string) {
  const session = useSession();
  const params = useSearchParams();
  // 이전 기간 주소로 들어와도 마지막 한 달의 잔고만 요청합니다.
  const month = getQueryMonthRange(params).endMonth;
  const accountId = params.get('account') ?? 'ALL';
  const query = useQuery({
    queryKey: ['banking-balances', session.data?.id, propertyId, month, accountId, month],
    queryFn: ({
      signal
    }) => getBankingBalances(propertyId, month, accountId === 'ALL' ? undefined : accountId, signal),
    enabled: Boolean(session.data),
    retry: false,
    gcTime: 0
  });

  return query;
}
