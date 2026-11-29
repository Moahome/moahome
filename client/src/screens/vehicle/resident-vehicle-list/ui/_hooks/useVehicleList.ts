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
  getVehicles,
  getVehicleDirectory,
  type VehicleStatus
} from '@/features/vehicle-management';
import { getVehicleListView } from '../../model/vehicleList';

/** 필터·페이지를 주소에 보존해 등록·수정과 모바일 뒤로가기에서도 같은 목록으로 돌아옵니다. */
export function useVehicleList(propertyId: string) {
  const session = useSession();
  const router = useRouter();
  const navigation = useVehicleNavigation(propertyId, 'resident');
  const params = useSearchParams();
  const status: VehicleStatus = params.get('status') === 'RELEASED' ? 'RELEASED' : 'ACTIVE';
  const size = [10, 20, 50].includes(Number(params.get('size'))) ? Number(params.get('size')) : 20;
  const rawPage = Number(params.get('page'));
  const page = Number.isSafeInteger(rawPage) && rawPage > 0 ? rawPage : 1;
  const buildingId = params.get('building') ?? '';
  const [search, setSearch] = useState('');
  const [message, setMessage] = useState(params.get('saved') === '1' ? '차량 정보를 저장했어요.' : params.get('released') === '1' ? '차량 등록을 해제했어요.' : '');
  const base = `/manage/${propertyId}/vehicles`;
  const query = useQuery({
    queryKey: ['resident-vehicles', session.data?.id, propertyId, status],
    queryFn: ({
      signal
    }) => getVehicleDirectory(propertyId, status, signal),
    enabled: Boolean(session.data),
    retry: false,
    gcTime: 0,
    refetchOnWindowFocus: false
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
  const activeCount = useQuery({
    queryKey: ['vehicle-count', session.data?.id, propertyId, 'ACTIVE'],
    queryFn: ({
      signal
    }) => getVehicles(propertyId, {
      status: 'ACTIVE',
      page: 0,
      size: 1
    }, signal),
    enabled: Boolean(session.data),
    retry: false,
    gcTime: 0
  });
  const releasedCount = useQuery({
    queryKey: ['vehicle-count', session.data?.id, propertyId, 'RELEASED'],
    queryFn: ({
      signal
    }) => getVehicles(propertyId, {
      status: 'RELEASED',
      page: 0,
      size: 1
    }, signal),
    enabled: Boolean(session.data),
    retry: false,
    gcTime: 0
  });
  const buildingOptions = getSortedBuildings(units.data?.buildings ?? []).map((building) => ({
    value: building.clientId,
    label: building.name
  }));
  const list = getVehicleListView(query.data ?? [], search, buildingId, page, size);

  useEffect(() => {
    if (params.has('saved') || params.has('released')) {
      const next = new URLSearchParams(params);
      next.delete('saved');
      next.delete('released');
      router.replace(`${base}${next.size ? `?${next}` : ''}`, {
        scroll: false
      });
    }
  }, [params, base, router]);

  // 마지막 페이지의 차량을 해제한 뒤에는 남아 있는 마지막 페이지로 돌아갑니다.
  useEffect(() => {
    if (!query.data || query.isFetching) {
      return;
    }
    const lastPage = list.pageCount;
    if (page > lastPage) {
      const next = new URLSearchParams(params);
      next.set('page', String(lastPage));
      router.replace(`${base}?${next}`, {
        scroll: false
      });
    }
  }, [query.data, query.isFetching, list.pageCount, page, params, base, router]);

  function change(key: string, value: string) {
    const next = new URLSearchParams(params);
    next.delete('unit');
    if (value) {
      next.set(key, value);
    } else {
      next.delete(key);
    }
    if (key !== 'page') {
      next.delete('page');
    }
    router.replace(`${base}?${next}`, {
      scroll: false
    });
  }

  /** 검색어는 주소·브라우저 저장소에 남기지 않고 입력 즉시 전체 목록에 반영합니다. */
  function changeSearch(value: string) {
    setSearch(value);
    if (page !== 1) {
      change('page', '1');
    }
  }

  function resetFilters() {
    setSearch('');
    const next = new URLSearchParams(params);
    for (const key of ['unit', 'building', 'page']) {
      next.delete(key);
    }
    router.replace(`${base}${next.size ? `?${next}` : ''}`, {
      scroll: false
    });
  }

  function retry() {
    void query.refetch();
    void units.refetch();
    void activeCount.refetch();
    void releasedCount.refetch();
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
    activeCount,
    releasedCount,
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
