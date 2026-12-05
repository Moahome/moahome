import {
  usePathname,
  useRouter,
  useSearchParams
} from 'next/navigation';
import { useState } from 'react';
import {
  getQueryMonthRange,
  setMonthRangeQuery
} from '@/shared/lib/month-range';
import {
  getMonthlyRangeRows,
  getMonthlyRowKey
} from '../../../model/monthlyRange';
import { filterMonthlyPreviewRows } from '../../../model/paymentPreview';
import type { MonthlyCollectionFilters } from '../../../model/paymentPreviewTypes';
import { usePaymentWorkspace } from '../../payment-workspace-provider/paymentWorkspaceProvider';

/** 수납 월과 조회 조건을 관리하고 표·다운로드에 동일한 세대 선택을 전달합니다. */
export function useMonthlyCollectionWorkspace(propertyId: string) {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const {
    ledger,
    month: workspaceMonth,
    setMonth: setWorkspaceMonth
  } = usePaymentWorkspace();
  // 이전 기간 주소도 종료 월의 수납 내역만 엽니다.
  const selectedMonth = getQueryMonthRange(searchParams, workspaceMonth).endMonth;
  const range = {
    startMonth: selectedMonth,
    endMonth: selectedMonth
  };

  const [monthlyFilters, setMonthlyFilters] = useState<MonthlyCollectionFilters>({
    query: '',
    building: '',
    status: '전체'
  });
  const [monthlySelection, setMonthlySelection] = useState<{
    scope: string;
    ids: string[];
  } | null>(null);
  const monthlySelectionScope = JSON.stringify([propertyId, range, monthlyFilters]);
  const monthlySelecting = monthlySelection?.scope === monthlySelectionScope;
  // 취소·명단 갱신으로 조회 결과에서 빠진 세대는 선택 건수와 다운로드에서도 함께 제외합니다.
  const monthlySelectedKeys = monthlySelecting
    ? filterMonthlyPreviewRows(getMonthlyRangeRows(ledger, range), monthlyFilters)
      .map(getMonthlyRowKey).filter((key) => monthlySelection.ids.includes(key))
    : undefined;

  /** 조회 범위가 바뀌면 이전 선택을 지워 다른 월·필터의 세대가 파일에 섞이지 않게 합니다. */
  function updateMonthlyFilters(value: MonthlyCollectionFilters) {
    setMonthlySelection(null);
    setMonthlyFilters(value);
  }

  /** 수납 조회 월을 바꾸고 이전 세대 선택과 상세 지정을 해제합니다. */
  function setMonthlyCollectionMonth(value: string) {
    setMonthlySelection(null);
    setWorkspaceMonth(value);
    const query = setMonthRangeQuery(new URLSearchParams(searchParams.toString()), {
      startMonth: value,
      endMonth: value
    });
    query.delete('unit');
    query.delete('startDate');
    query.delete('endDate');
    router.replace(`${pathname}?${query}`, {
      scroll: false
    });
  }

  /** 현재 월과 조회 조건을 기준으로 세대 선택을 저장합니다. */
  function selectRows(ids: string[]) {
    setMonthlySelection({
      scope: monthlySelectionScope,
      ids
    });
  }

  /** 편집을 시작할 때는 빈 선택으로 두고 완료하면 선택 정보를 해제합니다. */
  function toggleSelecting() {
    if (monthlySelecting) {
      setMonthlySelection(null);

      return;
    }
    selectRows([]);
  }

  return {
    selectedMonth,
    range,
    monthlyFilters,
    monthlySelectedKeys,
    updateMonthlyFilters,
    setMonthlyCollectionMonth,
    selectRows,
    toggleSelecting
  };
}
