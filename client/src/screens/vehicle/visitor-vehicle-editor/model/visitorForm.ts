import {
  addVisitDays,
  getVisitToday
} from '@/features/vehicle-management';
import type {
  VisitorVehicle,
  VisitorVehicleSaveInput
} from '@/features/vehicle-management';
import type { VisitorFormValues } from './visitorFormTypes';

export function initialVisitorValues(vehicle?: VisitorVehicle): VisitorFormValues {
  return {
    plateNumber: vehicle?.plateNumber ?? '',
    buildingId: vehicle?.buildingId ?? '',
    unitId: vehicle?.unitId ?? '',
    model: vehicle?.model ?? '',
    color: vehicle?.color ?? '',
    memo: vehicle?.memo ?? '',
    startDate: vehicle?.startDate ?? getVisitToday(),
    allowedDays: String(vehicle?.allowedDays ?? 1)
  };
}

/** 정수 일수와 유효한 달력 날짜를 검사하고 이미 시작한 방문의 첫날은 고정합니다. */
export function validateVisitor(values: VisitorFormValues, validUnits: string[], today: string, vehicle?: VisitorVehicle) {
  const errors: Partial<Record<keyof VisitorFormValues, string>> = {};
  const plate = values.plateNumber.normalize('NFC').replace(/\s/gu, '').toUpperCase();
  if (!plate || [...plate].length > 20 || /[\u0000-\u001f\u007f-\u009f]/u.test(plate)) {
    errors.plateNumber = '차량번호를 1~20자로 입력해주세요.';
  }
  if (!validUnits.includes(values.unitId)) {
    errors.unitId = '현재 방문 세대를 선택해주세요.';
  }
  for (const [key, max] of [['model', 50], ['color', 30], ['memo', 500]] as const) {
    if ([...values[key].trim()].length > max) {
      errors[key] = `${max}자 이내로 입력해주세요.`;
    }
  }
  const days = Number(values.allowedDays);
  if (!/^\d+$/.test(values.allowedDays) || !Number.isInteger(days) || days < 1 || days > 365) {
    errors.allowedDays = '허용 일수를 1~365일로 입력해주세요.';
  }
  const start = values.startDate;
  const started = vehicle && vehicle.startDate <= today;
  if (!/^(?!0000)\d{4}-\d{2}-\d{2}$/.test(start) || start >= '9999-01-01' || addVisitDays(start, 0) !== start
    || (started ? start !== vehicle.startDate : start < today)) {
    errors.startDate = started ? '이미 시작한 방문의 시작일은 변경할 수 없어요.' : '시작일은 오늘 또는 이후 날짜를 선택해주세요.';
  }
  const end = !errors.allowedDays && addVisitDays(start, days - 1);
  if (end && end < today) {
    errors.allowedDays = '마지막 허용일은 오늘 또는 이후여야 해요.';
  }

  return errors;
}

/** 제출 시 정규화한 차량 정보와 선택 날짜를 고정하며 새로운 작업 ID를 발급합니다. */
export function createVisitorInput(values: VisitorFormValues, vehicle?: VisitorVehicle): VisitorVehicleSaveInput {
  return {
    requestId: crypto.randomUUID(),
    expectedRevision: vehicle?.revision,
    plateNumber: values.plateNumber.normalize('NFC').replace(/\s/gu, '').toUpperCase(),
    unitId: values.unitId,
    startDate: values.startDate,
    allowedDays: Number(values.allowedDays),
    model: values.model.trim() || null,
    color: values.color.trim() || null,
    memo: values.memo.trim() || null
  };
}
