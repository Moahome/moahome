'use client';

import {
  useEffect,
  useRef,
  useState
} from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { ApiError } from '@/shared/api';
import { useSession } from '@/entities/session';
import { releaseVehicle } from '../../api/vehicleApi';
import {
  releaseVisitorVehicle,
  extendVisitorVehicle
} from '../../api/visitorVehicleApi';
import type { ResidentVehicle } from '../../api/vehicleApiTypes';
import type { VisitorVehicle } from '../../api/visitorVehicleApiTypes';
import type {
  VehicleKind,
  VehicleDetailCommand
} from '../../model/vehicleDetailTypes';
import {
  getVehicleError,
  isVehicleResultUncertain
} from '../../model/vehicleError';
import {
  addVisitDays,
  getVisitorError,
  validateVisitExtension
} from '../../model/visitPeriod';

/** 상세의 해제·연장이 같은 잠금과 요청 보존 수명을 공유하며 수정 저장과 역할을 분리합니다. */
export function useVehicleDetailActions(propertyId: string, vehicleId: string, kind: VehicleKind, vehicle: ResidentVehicle | VisitorVehicle | undefined, canEdit: boolean, canExtend: boolean, reload: () => Promise<unknown>) {
  const session = useSession();
  const cache = useQueryClient();
  const [panel, setPanel] = useState<'release' | 'extend' | null>(null);
  const [days, setDays] = useState('1');
  const [attempted, setAttempted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [conflict, setConflict] = useState(false);
  const [message, setMessage] = useState('');
  const [errorMessage, setErrorMessage] = useState(false);
  const pending = useRef(false);
  const request = useRef<VehicleDetailCommand | null>(null);
  const active = useRef(false);
  const visitor = vehicle && 'startDate' in vehicle ? vehicle : undefined;
  const extensionError = visitor ? validateVisitExtension(days, visitor.allowedDays) : '';
  const extendedEndDate = visitor && !extensionError ? addVisitDays(visitor.endDate, Number(days)) : '';
  useEffect(() => {
    active.current = true;

    return () => {
      active.current = false;
    };
  }, []);

  // 성공한 원본이 새 revision으로 화면에 반영된 뒤에만 다음 연장·해제를 허용합니다.
  useEffect(() => {
    if (!request.current && pending.current) {
      pending.current = false;
      setBusy(false);
    }
  }, [vehicle?.revision]);

  function showRelease() {
    if (!pending.current && canEdit) {
      setPanel('release');
    }
  }

  function showExtension() {
    if (!pending.current && canExtend) {
      setDays('1');
      setAttempted(false);
      setPanel('extend');
    }
  }

  function close() {
    if (!pending.current && !uncertain) {
      setPanel(null);
    }
  }

  /** 최초 버전·작업 종류·본문을 고정해 응답 유실 뒤에도 같은 연장을 두 번 더하지 않습니다. */
  async function confirm(action: 'release' | 'extend') {
    if (!vehicle || pending.current || conflict || (request.current && request.current.action !== action)) {
      return;
    }
    if (action === 'extend') {
      setAttempted(true);
    }
    if (!uncertain && (!canEdit || (action === 'extend' && (!canExtend || extensionError)))) {
      return;
    }
    pending.current = true;
    setBusy(true);
    let succeeded = false;
    try {
      request.current ??= action === 'release'
        ? {
          action,
          input: {
            requestId: crypto.randomUUID(),
            expectedRevision: vehicle.revision
          }
        }
        : {
          action,
          input: {
            requestId: crypto.randomUUID(),
            expectedRevision: vehicle.revision,
            additionalDays: Number(days)
          }
        };
      const command = request.current;
      let result;
      if (command.action === 'extend') {
        result = await extendVisitorVehicle(propertyId, vehicleId, command.input);
      } else {
        result = kind === 'resident'
          ? await releaseVehicle(propertyId, vehicleId, command.input)
          : await releaseVisitorVehicle(propertyId, vehicleId, command.input);
      }
      succeeded = true;
      if (!active.current) {
        return;
      }
      request.current = null;
      cache.setQueryData([kind === 'resident' ? 'resident-vehicle' : 'visitor-vehicle', session.data?.id, propertyId, vehicleId], result.vehicle);
      void cache.invalidateQueries({
        predicate: (query) => ['resident-vehicles', 'vehicle-count', 'visitor-vehicles'].includes(String(query.queryKey[0])) && query.queryKey[1] === session.data?.id && query.queryKey[2] === propertyId
      });
      setPanel(null);
      setUncertain(false);
      setErrorMessage(false);
      setMessage(command.action === 'release' ? '차량 등록을 해제했어요.' : '방문 기간을 연장했어요.');
    } catch (error) {
      if (active.current) {
        const unresolved = isVehicleResultUncertain(error);
        setUncertain(unresolved);
        setConflict(error instanceof ApiError && ['VEHICLE_VERSION_CONFLICT', 'VEHICLE_RELEASED', 'VISITOR_VEHICLE_EXPIRED', 'VISITOR_VEHICLE_RELEASED', 'VEHICLE_CONFLICT', 'VEHICLE_REQUEST_CONFLICT'].includes(error.code));
        setErrorMessage(true);
        setMessage(kind === 'resident' ? getVehicleError(error) : getVisitorError(error));
        if (!unresolved) {
          request.current = null;
        }
      }
    } finally {
      pending.current = succeeded;
      if (active.current && !succeeded) {
        setBusy(false);
      }
    }
  }

  /** 확정 충돌은 최신 상세로 검토하고 미확정 요청은 동일 명령의 확인 수단을 보존합니다. */
  async function refresh() {
    if (pending.current || uncertain) {
      return;
    }
    await reload();
    if (active.current) {
      setConflict(false);
      setPanel(null);
    }
  }

  return {
    panel,
    showRelease,
    showExtension,
    close,
    confirm,
    refresh,
    busy,
    uncertain,
    conflict,
    message,
    errorMessage,
    setMessage,
    days,
    setDays,
    extensionError: attempted ? extensionError : undefined,
    extendedEndDate
  };
}
