import { ApiError } from '@/shared/api';
import { getVehicleError } from './vehicleError';
import type {
  VisitorVehicle,
  VisitStatus
} from '../api/visitorVehicleApiTypes';

/** 한국 날짜를 사용해 브라우저의 현지 시간대와 관계없이 방문 첫날을 계산합니다. */
export function getVisitToday(time: number = Date.now()) {
  const date = new Date(time + 9 * 60 * 60 * 1000);

  return date.toISOString().slice(0, 10);
}

/** UTC 달력 날짜로 더해 월말·윤년·브라우저 시간대에 영향을 받지 않습니다. */
export function addVisitDays(date: string, days: number) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date) || !Number.isInteger(days)) {
    return '';
  }
  const time = Date.parse(`${date}T00:00:00Z`);
  if (!Number.isFinite(time) || new Date(time).toISOString().slice(0, 10) !== date) {
    return '';
  }

  return new Date(time + days * 86400000).toISOString().slice(0, 10);
}

/** 만료는 버전 변경 없이 도래하므로 마지막 조회 이후에도 날짜 경계로 표시 상태를 갱신합니다. */
export function getVisitStatus(vehicle: VisitorVehicle, today: string): VisitStatus {
  if (vehicle.releasedAt) {
    return 'RELEASED';
  }
  if (today < vehicle.startDate) {
    return 'SCHEDULED';
  }

  return today > vehicle.endDate ? 'EXPIRED' : 'ACTIVE';
}

export function getVisitorError(error: unknown) {
  if (error instanceof ApiError) {
    if (error.code === 'VISITOR_VEHICLE_PERIOD_OVERLAP') {
      return '같은 차량번호의 방문 기간이 겹쳐요. 기간을 확인해주세요.';
    }
    if (['VISITOR_VEHICLE_EXPIRED', 'VISITOR_VEHICLE_RELEASED'].includes(error.code)) {
      return '만료되거나 해제된 방문이에요. 최신 정보를 확인해주세요.';
    }
    if (error.code === 'INVALID_VEHICLE_TARGET') {
      return '현재 방문 세대와 동을 다시 선택해주세요.';
    }
    if (error.code === 'INVALID_REQUEST') {
      return '시작일과 허용 일수 등 입력 정보를 다시 확인해주세요.';
    }
  }

  return getVehicleError(error);
}


/** 연장은 기존 총 허용 일수에 추가하므로 최초 시작일부터 365일을 넘기지 않습니다. */
export function validateVisitExtension(days: string, allowedDays: number) {
  if (!/^\d+$/.test(days) || Number(days) < 1 || Number(days) + allowedDays > 365) {
    return `추가 일수를 1~${365 - allowedDays}일로 입력해주세요.`;
  }

  return '';
}
