'use client';

import {
  useState,
  type FormEvent
} from 'react';
import {
  getSortedBuildings,
  getSortedUnits,
  getUnitLabel
} from '@/entities/property';
import type { UnitList } from '@/features/unit-management';
import {
  addVisitDays,
  getVisitStatus,
  useVisitDate,
  type VisitorVehicle
} from '@/features/vehicle-management';
import {
  initialVisitorValues,
  validateVisitor,
  createVisitorInput
} from '../../model/visitorForm';
import type { VisitorFormValues } from '../../model/visitorFormTypes';
import { useVisitorMutation } from './useVisitorMutation';

/** 입력 초안과 기간 미리보기를 관리하며 소속·기간을 서버 정책에 맞게 검증합니다. */
export function useVisitorForm(propertyId: string, units: UnitList, vehicle: VisitorVehicle | undefined, receivedAt: number, onSaved: (action: 'saved' | 'extended' | 'released') => void) {
  const today = useVisitDate(vehicle?.generatedAt, receivedAt);
  const [values, setValues] = useState(() => initialVisitorValues(vehicle));
  const [attempted, setAttempted] = useState(false);
  const mutation = useVisitorMutation(propertyId, vehicle?.id, onSaved);
  const status = vehicle ? getVisitStatus(vehicle, today) : undefined;
  const readOnly = status === 'EXPIRED' || status === 'RELEASED';
  const locked = mutation.busy || mutation.uncertain || mutation.conflict;
  const buildings = getSortedBuildings(units.buildings);
  const rows = getSortedUnits(units.units.filter((unit) => unit.status !== 'INACTIVE' && (!units.hasBuildings || (unit.buildingClientId === values.buildingId && buildings.some((building) => building.clientId === unit.buildingClientId)))), buildings, units.hasBuildings);
  const errors = validateVisitor(values, rows.map((row) => row.clientId), today, vehicle);
  const endDate = !errors.startDate && !errors.allowedDays ? addVisitDays(values.startDate, Number(values.allowedDays) - 1) : '';
  const buildingOptions = buildings.map((building) => ({
    value: building.clientId,
    label: building.name
  }));
  const unitOptions = rows.map((row) => ({
    value: row.clientId,
    label: getUnitLabel(row)
  }));

  function change(key: keyof VisitorFormValues, value: string) {
    if (locked || readOnly) {
      return;
    }
    setValues((current) => ({
      ...current,
      [key]: value,
      ...(key === 'buildingId' ? {
        unitId: ''
      } : {})
    }));
  }

  /** 새 저장은 유효한 소속·기간만 제출하고 결과 미확정 재시도는 날짜가 지나도 유지합니다. */
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setAttempted(true);
    if (!mutation.uncertain && (readOnly || Object.keys(errors).length)) {
      return;
    }
    await mutation.execute(createVisitorInput(values, vehicle));
  }

  return {
    ...mutation,
    values,
    change,
    errors,
    attempted,
    readOnly,
    status,
    today,
    locked,
    startLocked: Boolean(vehicle && vehicle.startDate <= today),
    buildingOptions,
    unitOptions,
    endDate,
    submit
  };
}
