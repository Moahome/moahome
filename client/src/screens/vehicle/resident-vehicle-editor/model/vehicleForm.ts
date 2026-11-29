import type {
  ResidentVehicle,
  VehicleSaveInput
} from '@/features/vehicle-management';
import type { VehicleFormValues } from './vehicleFormTypes';

export function initialVehicleValues(vehicle?: ResidentVehicle): VehicleFormValues {
  return {
    plateNumber: vehicle?.plateNumber ?? '',
    buildingId: vehicle?.buildingId ?? '',
    unitId: vehicle?.unitId ?? '',
    residentId: vehicle?.residentId ?? '',
    model: vehicle?.model ?? '',
    color: vehicle?.color ?? '',
    memo: vehicle?.memo ?? ''
  };
}

/** 번호의 국가별 형식을 추측하지 않고 서버와 같은 공백·대소문자·길이 기준을 적용합니다. */
export function validateVehicle(values: VehicleFormValues, validUnits: string[], validResidents: string[]) {
  const plate = values.plateNumber.normalize('NFC').replace(/\s/gu, '').toUpperCase();
  const errors: Partial<Record<keyof VehicleFormValues, string>> = {};
  if (!plate || [...plate].length > 20 || /[\u0000-\u001f\u007f-\u009f]/u.test(plate)) {
    errors.plateNumber = '차량번호를 1~20자로 입력해주세요.';
  }
  if (!validUnits.includes(values.unitId)) {
    errors.unitId = '현재 세대를 선택해주세요.';
  }
  if (values.residentId && !validResidents.includes(values.residentId)) {
    errors.residentId = '선택한 세대의 주민을 다시 확인해주세요.';
  }
  for (const [key, max] of [['model', 50], ['color', 30], ['memo', 500]] as const) {
    if ([...values[key].trim()].length > max) {
      errors[key] = `${max}자 이내로 입력해주세요.`;
    }
  }

  return errors;
}

export function createVehicleInput(values: VehicleFormValues, vehicle?: ResidentVehicle): VehicleSaveInput {
  return {
    requestId: crypto.randomUUID(),
    expectedRevision: vehicle?.revision,
    plateNumber: values.plateNumber.normalize('NFC').replace(/\s/gu, '').toUpperCase(),
    unitId: values.unitId,
    residentId: values.residentId || null,
    model: values.model.trim() || null,
    color: values.color.trim() || null,
    memo: values.memo.trim() || null
  };
}
