import {
  usePathname,
  useRouter,
  useSearchParams
} from 'next/navigation';
import { useState } from 'react';
import {
  getMonthDateRange,
  getQueryDateRange,
  isDateInRange,
  setDateRangeQuery,
  type DateRange
} from '@/shared/lib/date-range';
import {
  getPreviewBuildingName,
  getPreviewBuildingOptions,
  getPreviewSelectableUnits
} from '../../../model/paymentPreview';
import type { PreviewPayment } from '../../../model/paymentPreviewTypes';
import { usePaymentWorkspace } from '../../payment-workspace-provider/paymentWorkspaceProvider';
import {
  PAYMENT_PAGE_SIZES,
  PAYMENT_TABS
} from '../_constants/paymentWorkspace';

/** 기타 입금의 확정은 별도 탭에 표시하며 취소 이력은 두 종류 모두 보존합니다. */
function matchesPaymentTab(payment: PreviewPayment, tab: string) {
  if (tab === 'OTHER')
    return payment.status === 'CONFIRMED' && payment.receiptType === 'OTHER';
  if (tab === 'CONFIRMED')
    return payment.status === 'CONFIRMED' && payment.receiptType !== 'OTHER';

  return payment.status === tab;
}

/** 입금 조회 조건, 페이지, 요약 금액과 현재 페이지의 선택 범위를 함께 관리합니다. */
export function usePaymentMatchingList(propertyId: string) {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const {
    ledger,
    setMonth: setWorkspaceMonth
  } = usePaymentWorkspace();
  const dateRange = getQueryDateRange(searchParams, ledger.asOf);
  const [query, setQuery] = useState('');
  const [building, setBuilding] = useState('');
  const [tab, setTab] = useState<PreviewPayment['status'] | 'OTHER'>('PENDING');
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState<number>(PAYMENT_PAGE_SIZES[0]);
  const [selection, setSelection] = useState<{
    scope: string;
    ids: string[];
  } | null>(null);
  const selectableUnits = getPreviewSelectableUnits(ledger);
  const unitById = new Map(ledger.units.map((unit) => [unit.id, unit]));
  const filtered = ledger.payments.filter((payment) => {
    const unit = unitById.get(payment.unitId);

    return payment.status !== 'LINKED' && isDateInRange(payment.date, dateRange)
      && (payment.receiptType === 'OTHER' || !building || (unit && getPreviewBuildingName(unit) === building))
      && `${payment.payer} ${unit?.label ?? ''} ${unit?.representativeName ?? ''} ${payment.amount} ${payment.memo ?? ''} ${payment.incomeCategory ?? ''} ${payment.incomeNote ?? ''}`.includes(query.trim());
  });
  // 후보가 없는 거래는 끝에 두고 실제 동·호수를 숫자 순서로 정렬합니다.
  const matches = filtered.filter((payment) => matchesPaymentTab(payment, tab)).sort((left, right) => {
    const leftUnit = unitById.get(left.unitId);
    const rightUnit = unitById.get(right.unitId);
    if (!leftUnit || !rightUnit)
      return Number(Boolean(rightUnit)) - Number(Boolean(leftUnit)) || right.date.localeCompare(left.date);

    return leftUnit.label.localeCompare(rightUnit.label, 'ko', {
      numeric: true
    }) || right.date.localeCompare(left.date);
  });
  // 수납 처리로 목록이 줄어들어도 현재 페이지를 유효 범위로 제한합니다.
  const pageCount = Math.max(1, Math.ceil(matches.length / pageSize));
  const currentPage = Math.min(page, pageCount);
  const visible = matches.slice((currentPage - 1) * pageSize, currentPage * pageSize);
  const selectionScope = JSON.stringify([propertyId, dateRange, tab, query, building, pageSize, currentPage]);
  const isSelecting = selection?.scope === selectionScope;
  const selectedIds = isSelecting ? selection.ids : [];
  const deletable = visible.filter((payment) => payment.status === 'PENDING' || payment.status === 'ON_HOLD');
  const selected = deletable.filter((payment) => selectedIds.includes(payment.id));

  /** 조회 조건·페이지를 벗어난 선택은 사용하지 않고 미확정 입금만 선택 삭제 대상으로 삼습니다. */
  function toggleSelection(payment: PreviewPayment) {
    if (payment.status !== 'PENDING' && payment.status !== 'ON_HOLD')
      return;
    setSelection({
      scope: selectionScope,
      ids: selectedIds.includes(payment.id) ? selectedIds.filter((id) => id !== payment.id) : [...selectedIds, payment.id]
    });
  }

  const confirmed = filtered.filter((payment) => payment.status === 'CONFIRMED' && payment.receiptType !== 'OTHER');
  const total = confirmed.reduce((sum, payment) => sum + BigInt(payment.amount), BigInt(0));
  const otherReceipts = filtered.filter((payment) => matchesPaymentTab(payment, 'OTHER'));
  const otherTotal = otherReceipts.reduce((sum, payment) => sum + BigInt(payment.amount), BigInt(0));
  const unallocated = confirmed.reduce((sum, payment) => sum + BigInt(payment.amount)
    - payment.allocations.reduce((allocated, allocation) => allocated + BigInt(allocation.amount), BigInt(0)), BigInt(0));

  const defaultPeriod = getMonthDateRange(ledger.asOf.slice(0, 7));
  const isFiltered = Boolean(query.trim() || building || tab !== 'PENDING'
    || dateRange.startDate !== defaultPeriod.startDate || dateRange.endDate !== defaultPeriod.endDate);
  const tabs = PAYMENT_TABS.map((item) => ({
    value: item.id,
    label: item.label,
    count: filtered.filter((payment) => matchesPaymentTab(payment, item.id)).length
  }));

  /** 실제 입금은 월별 집계와 구분해 시작일·종료일을 포함한 날짜 범위로 조회합니다. */
  function setDateRange(value: DateRange) {
    setSelection(null);
    setPage(1);
    setWorkspaceMonth(value.endDate.slice(0, 7));
    const query = new URLSearchParams(searchParams.toString());
    query.delete('startMonth');
    query.delete('endMonth');
    setDateRangeQuery(query, value);
    router.replace(`${pathname}?${query}`, {
      scroll: false
    });
  }

  /** 상태 탭을 바꾸면 새 목록의 첫 페이지를 조회합니다. */
  function changeTab(value: typeof tab) {
    setSelection(null);
    setTab(value);
    setPage(1);
  }

  /** 검색을 바꾸면 기존 페이지의 선택을 해제합니다. */
  function changeQuery(value: string) {
    setSelection(null);
    setQuery(value);
    setPage(1);
  }

  /** 동 조건을 바꾸면 새 목록의 첫 페이지를 조회합니다. */
  function changeBuilding(value: string) {
    setSelection(null);
    setBuilding(value);
    setPage(1);
  }

  /** 표시 개수가 바뀌면 이전 페이지에서 선택한 거래를 해제합니다. */
  function changePageSize(value: string) {
    setSelection(null);
    setPageSize(Number(value));
    setPage(1);
  }

  /** 선택 삭제 범위를 현재 페이지로 제한합니다. */
  function changePage(value: number) {
    setSelection(null);
    setPage(value);
  }

  /** 새 선택은 현재 조회 조건과 페이지에만 유효합니다. */
  function toggleSelecting() {
    setSelection(isSelecting ? null : {
      scope: selectionScope,
      ids: []
    });
  }

  /** 전체 선택은 현재 페이지에서 삭제 가능한 미확정 건만 포함합니다. */
  function selectPage(checked: boolean) {
    setSelection({
      scope: selectionScope,
      ids: checked ? deletable.map((payment) => payment.id) : []
    });
  }

  return {
    dateRange,
    query,
    tab,
    tabs,
    building,
    buildings: getPreviewBuildingOptions(ledger),
    isFiltered,
    selectableUnits,
    units: ledger.units,
    visible,
    rowCount: matches.length,
    currentPage,
    pageCount,
    pageSize,
    pendingCount: filtered.filter((payment) => payment.status === 'PENDING').length,
    holdCount: filtered.filter((payment) => payment.status === 'ON_HOLD').length,
    total,
    otherCount: otherReceipts.length,
    otherTotal,
    unallocated,
    isSelecting,
    selectedIds,
    deletable,
    selected,
    setDateRange,
    setQuery,
    setTab,
    setPage,
    setBuilding,
    setSelection,
    changeQuery,
    changeBuilding,
    changeTab,
    changePage,
    changePageSize,
    toggleSelecting,
    toggleSelection,
    selectPage
  };
}
