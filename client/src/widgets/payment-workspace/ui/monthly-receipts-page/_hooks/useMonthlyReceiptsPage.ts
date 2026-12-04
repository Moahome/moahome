import { useState } from 'react';
import {
  usePathname,
  useRouter,
  useSearchParams
} from 'next/navigation';
import {
  filterUnitReceipts,
  getConfirmedUnitReceipts
} from '../../../model/paymentPreview';
import { usePaymentWorkspace } from '../../payment-workspace-provider/paymentWorkspaceProvider';
import { useMonthlyReceiptsDownload } from './useMonthlyReceiptsDownload';

/** 세대 입금의 연도·페이지 조회와 상세 복귀를 관리하고 다운로드에는 전체 조회 조건을 전달합니다. */
export function useMonthlyReceiptsPage(month: string, unitId: string, listPath: string) {
  const router = useRouter();
  const pathname = usePathname();
  const {
    ledger
  } = usePaymentWorkspace();
  const search = useSearchParams();
  const initialYear = search.get('year') ?? '';
  const [year, setYear] = useState(/^\d{4}$/.test(initialYear) ? initialYear : 'ALL');
  const [query, setQuery] = useState((search.get('q') ?? '').slice(0, 200));
  const download = useMonthlyReceiptsDownload(month, unitId, year, query);
  const [pageSize, setPageSize] = useState(10);
  const [page, setPage] = useState(1);
  const unit = ledger.units.find((item) => item.id === unitId);
  const receipts = getConfirmedUnitReceipts(ledger, unitId, month);
  const years = [...new Set(receipts.map((payment) => payment.date.slice(0, 4)))].sort().reverse();
  const filtered = filterUnitReceipts(receipts, year, query);
  const pageCount = Math.max(1, Math.ceil(filtered.length / pageSize));
  const currentPage = Math.min(page, pageCount);
  const visible = filtered.slice((currentPage - 1) * pageSize, currentPage * pageSize);

  /** PC는 조회월·세대를 보존해 상세 모달을 복원하고 모바일은 기존 상세 페이지로 복귀합니다. */
  function returnToDetail() {
    const href = window.matchMedia('(max-width: 767px)').matches
      ? `${listPath}/${month}/${encodeURIComponent(unitId)}`
      : `${listPath}?month=${month}&unit=${encodeURIComponent(unitId)}`;
    router.push(href);
  }

  /** 조회 조건을 현재 이력에도 반영해 다운로드에서 복귀해도 같은 결과를 확인합니다. */
  function replaceFilters(nextYear: string, nextQuery: string) {
    const params = new URLSearchParams(search);
    params.set('year', nextYear);
    if (nextQuery)
      params.set('q', nextQuery);
    else
      params.delete('q');
    router.replace(`${pathname}?${params}`, {
      scroll: false
    });
  }

  /** 연도를 바꾸면 첫 페이지에서 다시 표시하고 검색어는 유지합니다. */
  function changeYear(value: string) {
    setYear(value);
    setPage(1);
    replaceFilters(value, query);
  }

  /** 입력 즉시 검색하고 결과가 줄어들어 빈 페이지에 남지 않도록 첫 페이지로 이동합니다. */
  function changeQuery(value: string) {
    setQuery(value);
    setPage(1);
    replaceFilters(year, value);
  }

  /** 표시 개수만 바꾸며 다운로드 대상 전체 입금은 유지합니다. */
  function changePageSize(value: string) {
    setPageSize(Number(value));
    setPage(1);
  }

  return {
    unit,
    year,
    years,
    query,
    changeQuery,
    filtered,
    visible,
    pageSize,
    pageCount,
    currentPage,
    setPage,
    changeYear,
    changePageSize,
    returnToDetail,
    download
  };
}
