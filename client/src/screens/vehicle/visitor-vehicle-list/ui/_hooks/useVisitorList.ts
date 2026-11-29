'use client';

import {
  useEffect,
  useState
} from 'react';
import {
  useRouter,
  useSearchParams
} from 'next/navigation';
import { useQuery } from '@tanstack/react-query';
import { useVehicleNavigation } from '@/features/vehicle-management';
import { useSession } from '@/entities/session';
import { getSortedBuildings } from '@/entities/property';
import { getUnits } from '@/features/unit-management';
import {
  getVisitorVehicleDirectory,
  getVisitStatus,
  useVisitDate
} from '@/features/vehicle-management';
import { getVisitorListView } from '../../model/visitorList';
import {
  VISIT_STATUS_OPTIONS,
  VISIT_SUMMARY_OPTIONS
} from '../../constant/visitorListOptions';

/** 전체 방문 자료를 검색·집계하며 한국 날짜가 바뀌면 상태를 즉시 갱신하고 원본도 다시 조회합니다. */
export function useVisitorList(propertyId: string) {
  const session = useSession();
  const router = useRouter();
  const navigation = useVehicleNavigation(propertyId, 'visitor');
  const params = useSearchParams();
  const status = VISIT_STATUS_OPTIONS.find((option) => option.value === params.get('status'))?.value ?? '';
  const size = [10, 20, 50].includes(Number(params.get('size'))) ? Number(params.get('size')) : 20;
  const rawPage = Number(params.get('page'));
  const page = Number.isSafeInteger(rawPage) && rawPage > 0 ? rawPage : 1;
  const buildingId = params.get('building') ?? '';
  const [search, setSearch] = useState('');
  const [message, setMessage] = useState(params.get('released') === '1' ? '방문 차량 등록을 해제했어요.' : params.get('extended') === '1' ? '방문 기간을 연장했어요.' : params.get('saved') === '1' ? '방문 차량 정보를 저장했어요.' : '');
  const base = `/manage/${propertyId}/vehicles/visitors`;
  const query = useQuery({
    queryKey: ['visitor-vehicles', session.data?.id, propertyId],
    queryFn: ({
      signal
    }) => getVisitorVehicleDirectory(propertyId, signal),
    enabled: Boolean(session.data),
    retry: false,
    gcTime: 0
  });
  const units = useQuery({
    queryKey: ['vehicle-units', session.data?.id, propertyId],
    queryFn: ({
      signal
    }) => getUnits(propertyId, signal),
    enabled: Boolean(session.data),
    retry: false,
    gcTime: 0
  });
  const refetch = query.refetch;
  const userId = session.data?.id;
  const today = useVisitDate(query.data?.generatedAt, query.dataUpdatedAt);
  const rows = (query.data?.items ?? []).map((row) => ({
    ...row,
    status: getVisitStatus(row, today)
  }));
  const summaries = VISIT_SUMMARY_OPTIONS.map((item) => ({
    ...item,
    count: query.data && !query.error ? rows.filter((row) => row.status === item.value).length : '—'
  }));
  const list = getVisitorListView(rows.filter((row) => !status || row.status === status), search, buildingId, page, size);
  const buildingOptions = getSortedBuildings(units.data?.buildings ?? []).map((building) => ({
    value: building.clientId,
    label: building.name
  }));

  useEffect(() => {
    if (params.has('saved') || params.has('released') || params.has('extended')) {
      const next = new URLSearchParams(params);
      for (const key of ['saved', 'released', 'extended']) {
        next.delete(key);
      }
      router.replace(`${base}${next.size ? `?${next}` : ''}`, {
        scroll: false
      });
    }
  }, [params, base, router]);

  useEffect(() => {
    if (!query.data || query.isFetching || page <= list.pageCount) {
      return;
    }
    const next = new URLSearchParams(params);
    next.set('page', String(list.pageCount));
    router.replace(`${base}?${next}`, {
      scroll: false
    });
  }, [query.data, query.isFetching, list.pageCount, page, params, base, router]);

  /** 상태가 날짜만으로 전환된 후에도 권한과 최신 원본을 서버에서 다시 확인합니다. */
  useEffect(() => {
    if (userId) {
      void refetch();
    }
  }, [today, userId, refetch]);

  function change(key: string, value: string) {
    const next = new URLSearchParams(params);
    if (value) {
      next.set(key, value);
    } else {
      next.delete(key);
    }
    if (key !== 'page') {
      next.delete('page');
    }
    router.replace(`${base}${next.size ? `?${next}` : ''}`, {
      scroll: false
    });
  }

  function changeSearch(value: string) {
    setSearch(value);
    if (page !== 1) {
      change('page', '1');
    }
  }

  function resetFilters() {
    setSearch('');
    const next = new URLSearchParams(params);
    next.delete('building');
    next.delete('page');
    router.replace(`${base}${next.size ? `?${next}` : ''}`, {
      scroll: false
    });
  }

  function retry() {
    void query.refetch();
    void units.refetch();
  }

  return {
    query,
    units,
    status,
    size,
    page,
    buildingId,
    buildingOptions,
    search,
    changeSearch,
    resetFilters,
    list,
    summaries,
    message,
    setMessage,
    change,
    open: navigation.open,
    closeDetail: navigation.close,
    edit: navigation.edit,
    selectedId: navigation.selectedId,
    retry
  };
}
