import { ApiError } from '@/shared/api';

/** 저장 여부가 불명확하면 본문을 바꾸지 않고 같은 작업 ID로 다시 확인합니다. */
export function isVehicleResultUncertain(error: unknown) {
  return !(error instanceof ApiError) || error.status === 0 || error.status >= 500 || error.code === 'INVALID_RESPONSE';
}

export function getVehicleError(error: unknown) {
  if (isVehicleResultUncertain(error)) {
    return '처리 결과를 확인하지 못했어요. 다시 확인하면 같은 요청으로 안전하게 재시도해요.';
  }
  if (error instanceof ApiError && error.code === 'VEHICLE_PLATE_DUPLICATE') {
    return '이미 등록 중인 차량번호예요.';
  }
  if (error instanceof ApiError && ['VEHICLE_VERSION_CONFLICT', 'VEHICLE_RELEASED', 'VEHICLE_CONFLICT'].includes(error.code)) {
    return '차량 정보가 변경되었어요. 최신 정보를 확인한 뒤 다시 진행해주세요.';
  }
  if (error instanceof ApiError && error.code === 'INVALID_VEHICLE_TARGET') {
    return '현재 세대와 연결 주민을 다시 선택해주세요.';
  }

  return '차량 정보를 처리하지 못했어요. 입력 정보와 권한을 확인해주세요.';
}
