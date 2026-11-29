'use client';

import { useQuery } from '@tanstack/react-query';
import { useSession } from '@/entities/session';
import type { ResidentVehicle } from '../../api/vehicleApiTypes';
import type { VisitorVehicle } from '../../api/visitorVehicleApiTypes';
import { getVehicle } from '../../api/vehicleApi';
import { getVisitorVehicle } from '../../api/visitorVehicleApi';
import { useVisitDate } from '../../model/useVisitDate';
import { getVehicleDetailView } from '../../model/vehicleDetail';
import type { VehicleKind } from '../../model/vehicleDetailTypes';

/** 현재 계정·관리대상·차량의 상세를 새로 확인하며 만료만으로 편집 버튼도 즉시 숨깁니다. */
export function useVehicleDetails(propertyId: string, vehicleId: string, kind: VehicleKind) {
  const session = useSession();
  const query = useQuery<ResidentVehicle | VisitorVehicle>({
    queryKey: [kind === 'resident' ? 'resident-vehicle' : 'visitor-vehicle', session.data?.id, propertyId, vehicleId],
    queryFn: ({
      signal
    }) => kind === 'resident' ? getVehicle(propertyId, vehicleId, signal) : getVisitorVehicle(propertyId, vehicleId, signal),
    enabled: Boolean(session.data),
    retry: false,
    gcTime: 0,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false
  });
  const vehicle = query.data;
  const today = useVisitDate(vehicle && 'generatedAt' in vehicle ? vehicle.generatedAt : undefined, query.dataUpdatedAt);
  const view = vehicle ? getVehicleDetailView(vehicle, kind, today) : undefined;

  return {
    query,
    vehicle,
    view
  };
}
