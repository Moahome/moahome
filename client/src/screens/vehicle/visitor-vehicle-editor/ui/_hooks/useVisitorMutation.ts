'use client';

import {
  useEffect,
  useRef,
  useState
} from 'react';
import { ApiError } from '@/shared/api';
import {
  saveVisitorVehicle,
  getVisitorError,
  isVehicleResultUncertain
} from '@/features/vehicle-management';
import type { VisitorVehicleSaveInput } from '@/features/vehicle-management';

/** 입력 저장의 즉시 잠금과 요청 본문·ID를 보존하며 상세의 연장·해제와 수명을 분리합니다. */
export function useVisitorMutation(propertyId: string, vehicleId: string | undefined, onSaved: (action: 'saved') => void) {
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [conflict, setConflict] = useState(false);
  const [message, setMessage] = useState('');
  const pending = useRef(false);
  const command = useRef<VisitorVehicleSaveInput | null>(null);
  const active = useRef(false);
  useEffect(() => {
    active.current = true;

    return () => {
      active.current = false;
    };
  }, []);

  /** 재시도는 최초 명령을 재사용하며 확정 실패와 저장 결과 미확정을 구분합니다. */
  async function execute(input: VisitorVehicleSaveInput) {
    if (pending.current || conflict) {
      return;
    }
    pending.current = true;
    command.current ??= input;
    setBusy(true);
    let succeeded = false;
    try {
      await saveVisitorVehicle(propertyId, vehicleId, command.current);
      succeeded = true;
      if (active.current) {
        onSaved('saved');
      }
    } catch (error) {
      if (active.current) {
        const unresolved = isVehicleResultUncertain(error);
        setUncertain(unresolved);
        setConflict(error instanceof ApiError && ['VEHICLE_VERSION_CONFLICT', 'VISITOR_VEHICLE_EXPIRED', 'VISITOR_VEHICLE_RELEASED', 'VEHICLE_CONFLICT', 'VEHICLE_REQUEST_CONFLICT'].includes(error.code));
        setMessage(getVisitorError(error));
        if (!unresolved) {
          command.current = null;
        }
      }
    } finally {
      // 성공 후 화면 이동 중에도 새 작업이 생기지 않도록 잠금을 유지합니다.
      pending.current = succeeded;
      if (active.current && !succeeded) {
        setBusy(false);
      }
    }
  }

  return {
    execute,
    busy,
    uncertain,
    conflict,
    message,
    setMessage
  };
}
