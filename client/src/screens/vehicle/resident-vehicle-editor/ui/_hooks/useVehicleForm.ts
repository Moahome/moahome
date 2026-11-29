'use client';

import {
  useEffect,
  useRef,
  useState,
  type FormEvent
} from 'react';
import { ApiError } from '@/shared/api';
import {
  getSortedBuildings,
  getSortedUnits,
  getUnitLabel
} from '@/entities/property';
import type { UnitList } from '@/features/unit-management';
import type { ResidentRow } from '@/features/resident-management';
import {
  saveVehicle,
  isVehicleResultUncertain,
  getVehicleError,
  type ResidentVehicle,
  type VehicleSaveInput,
} from '@/features/vehicle-management';
import {
  initialVehicleValues,
  validateVehicle,
  createVehicleInput
} from '../../model/vehicleForm';
import type { VehicleFormValues } from '../../model/vehicleFormTypes';

/** 확정되지 않은 저장의 요청 본문·ID를 메모리에 유지하고 수정·해제를 중복 실행하지 않습니다. */
export function useVehicleForm(propertyId: string, units: UnitList, residents: ResidentRow[], vehicle: ResidentVehicle | undefined, onSaved: (released?: boolean) => void) {
  const [values, setValues] = useState(() => initialVehicleValues(vehicle));
  const [attempted, setAttempted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [conflict, setConflict] = useState(false);
  const [message, setMessage] = useState('');
  const pendingRef = useRef(false);
  const activeRef = useRef(false);
  useEffect(() => {
    activeRef.current = true;

    return () => {
      activeRef.current = false;
    };
  }, []);
  const saveRef = useRef<VehicleSaveInput | null>(null);
  const buildings = getSortedBuildings(units.buildings);
  const unitRows = getSortedUnits(units.units.filter((unit) => unit.status !== 'INACTIVE' && (!units.hasBuildings || unit.buildingClientId === values.buildingId)), buildings, units.hasBuildings);
  const residentRows = residents.filter((resident) => resident.unitId === values.unitId);
  const errors = validateVehicle(values, unitRows.map((unit) => unit.clientId), residentRows.map((resident) => resident.id));
  const buildingOptions = buildings.map((item) => ({
    value: item.clientId,
    label: item.name
  }));
  const unitOptions = unitRows.map((item) => ({
    value: item.clientId,
    label: getUnitLabel(item)
  }));
  const residentOptions = [{
    value: '',
    label: '연결 안 함'
  }, ...residentRows.map((item) => ({
    value: item.id,
    label: item.name
  }))];

  /** 동·세대를 바꿀 때 기존 주민을 새 소속의 사람으로 추정하지 않고 선택을 해제합니다. */
  function change(key: keyof VehicleFormValues, value: string) {
    if (pendingRef.current || busy || uncertain || conflict) {
      return;
    }
    setValues((current) => ({
      ...current,
      [key]: value,
      ...(key === 'buildingId' ? {
        unitId: '',
        residentId: ''
      } : {}),
      ...(key === 'unitId' ? {
        residentId: ''
      } : {})
    }));
    saveRef.current = null;
  }

  /** 확정 실패와 결과 미확정을 구분해 재시도에 필요한 원 요청을 유지합니다. */
  function failed(error: unknown) {
    const unresolved = isVehicleResultUncertain(error);
    setUncertain(unresolved);
    setConflict(error instanceof ApiError && ['VEHICLE_VERSION_CONFLICT', 'VEHICLE_RELEASED', 'VEHICLE_CONFLICT', 'VEHICLE_REQUEST_CONFLICT'].includes(error.code));
    setMessage(getVehicleError(error));
    if (!unresolved) {
      saveRef.current = null;
    }
  }

  /** 필수값을 검증한 뒤 원본 버전과 작업 ID를 고정하고 같은 저장의 재실행을 차단합니다. */
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setAttempted(true);
    if (pendingRef.current || conflict || vehicle?.status === 'RELEASED' || (!saveRef.current && Object.keys(errors).length)) {
      return;
    }
    pendingRef.current = true;
    setBusy(true);
    let succeeded = false;
    try {
      saveRef.current ??= createVehicleInput(values, vehicle);
      await saveVehicle(propertyId, vehicle?.id, saveRef.current);
      saveRef.current = null;
      succeeded = true;
      if (activeRef.current) {
        onSaved();
      }
    } catch (error) {
      if (activeRef.current) {
        failed(error);
      }
    } finally {
      // 성공 후 목록 이동이 끝나기 전의 추가 클릭도 같은 폼의 새 작업으로 처리하지 않습니다.
      pendingRef.current = succeeded;
      if (activeRef.current && !succeeded) {
        setBusy(false);
      }
    }
  }

  return {
    values,
    change,
    errors,
    attempted,
    busy,
    uncertain,
    conflict,
    message,
    setMessage,
    submit,
    buildingOptions,
    unitOptions,
    residentOptions
  };
}
