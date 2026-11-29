'use client';

import { useState } from 'react';
import {
  useRouter,
  useSearchParams
} from 'next/navigation';
import {
  useQuery,
  useQueryClient
} from '@tanstack/react-query';
import { useSession } from '@/entities/session';
import { getUnits } from '@/features/unit-management';
import { getVisitorVehicle } from '@/features/vehicle-management';

/** 차량·선택지를 현재 계정 범위로 조회하고 저장 후 목록 필터를 유지합니다. */
export function useVisitorEditor(propertyId: string, vehicleId?: string) {
  const session = useSession();
  const router = useRouter();
  const params = useSearchParams();
  const cache = useQueryClient();
  const [reloadVersion, setReloadVersion] = useState(0);
  const units = useQuery({
    queryKey: ['vehicle-units', session.data?.id, propertyId],
    queryFn: ({
      signal
    }) => getUnits(propertyId, signal),
    enabled: Boolean(session.data),
    retry: false,
    gcTime: 0,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false
  });
  const detail = useQuery({
    queryKey: ['visitor-vehicle', session.data?.id, propertyId, vehicleId],
    queryFn: ({
      signal
    }) => getVisitorVehicle(propertyId, vehicleId!, signal),
    enabled: Boolean(session.data && vehicleId),
    retry: false,
    gcTime: 0,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false
  });
  const next = new URLSearchParams();
  for (const key of ['status', 'building', 'page', 'size']) {
    const value = params.get(key);
    if (value) {
      next.set(key, value);
    }
  }
  const listPath = `/manage/${propertyId}/vehicles/visitors${next.size ? `?${next}` : ''}`;

  function leave() {
    router.replace(listPath);
  }

  function saved(action: 'saved' | 'extended' | 'released' = 'saved') {
    void cache.invalidateQueries({
      predicate: (query) => ['visitor-vehicles', 'visitor-vehicle'].includes(String(query.queryKey[0])) && query.queryKey[1] === session.data?.id && query.queryKey[2] === propertyId
    });
    next.set(action, '1');
    router.replace(`/manage/${propertyId}/vehicles/visitors?${next}`);
  }

  async function retry() {
    await Promise.all([units.refetch(), ...(vehicleId ? [detail.refetch()] : [])]);
    setReloadVersion((value) => value + 1);
  }

  return {
    units,
    detail,
    leave,
    saved,
    retry,
    reloadVersion
  };
}
