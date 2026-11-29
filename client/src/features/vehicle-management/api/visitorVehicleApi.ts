import { authenticatedAPI } from '@/entities/session';
import { isPropertyId } from '@/entities/property';
import { ApiError } from '@/shared/api';
import {
  addVisitDays,
  getVisitToday,
  getVisitStatus
} from '../model/visitPeriod';
import type { VehicleReleaseInput } from './vehicleApiTypes';
import type {
  VisitorVehicle,
  VisitorVehicleListInput,
  VisitorVehicleList,
  VisitorVehicleSaveInput,
  VisitorVehicleExtendInput,
  VisitorVehicleMutation,
  VisitorVehicleDirectory
} from './visitorVehicleApiTypes';

function invalidResponse() {
  return new ApiError(200, 'INVALID_RESPONSE', '방문 차량 정보를 확인할 수 없습니다.');
}

/** 날짜·만료 경계·서버 기준 상태를 함께 검증하고 주민·연락처·암호문 유입을 차단합니다. */
function readVehicle(value: VisitorVehicle): VisitorVehicle {
  if (!value || !isPropertyId(value.id) || !isPropertyId(value.unitId)
    || typeof value.plateNumber !== 'string' || !value.plateNumber
    || typeof value.needsReview !== 'boolean'
    || (value.buildingId !== null && !isPropertyId(value.buildingId))
    || [value.buildingName, value.unitNumber, value.model, value.color, value.memo].some((text) => text !== null && typeof text !== 'string')
    || !Number.isSafeInteger(value.revision) || value.revision < 1
    || !Number.isInteger(value.allowedDays) || value.allowedDays < 1 || value.allowedDays > 365
    || typeof value.startDate !== 'string' || !/^(?!0000)\d{4}-\d{2}-\d{2}$/.test(value.startDate) || value.startDate >= '9999-01-01'
    || addVisitDays(value.startDate, value.allowedDays - 1) !== value.endDate
    || ![value.createdAt, value.updatedAt, value.generatedAt].every((date) => typeof date === 'string' && Number.isFinite(Date.parse(date)))
    || Date.parse(value.startsAt) !== Date.parse(`${value.startDate}T00:00:00+09:00`)
    || Date.parse(value.expiresAt) !== Date.parse(`${addVisitDays(value.startDate, value.allowedDays)}T00:00:00+09:00`)
    || (value.releasedAt !== null && (typeof value.releasedAt !== 'string' || !Number.isFinite(Date.parse(value.releasedAt))))
    || getVisitStatus(value, getVisitToday(Date.parse(value.generatedAt))) !== value.status
    || ['residentId', 'residentName', 'phone', 'phoneEncrypted', 'phoneHmac', 'plateEncrypted', 'plateHmac', 'userId'].some((key) => Object.hasOwn(value, key))) {
    throw invalidResponse();
  }

  return value;
}

/** 서버의 상태·세대·페이지 계약을 확인하고 조회 실패를 빈 목록으로 표시하지 않습니다. */
export async function getVisitorVehicles(property: string, input: VisitorVehicleListInput, signal?: AbortSignal): Promise<VisitorVehicleList> {
  const result = await authenticatedAPI<VisitorVehicleList>({
    url: `/api/properties/${property}/visitor-vehicles`,
    data: input,
    signal
  });
  if (!result || !Array.isArray(result.items) || result.page !== input.page || result.size !== input.size
    || !Number.isSafeInteger(result.totalElements) || result.totalElements < 0
    || result.totalPages !== Math.ceil(result.totalElements / input.size)
    || result.items.length !== Math.min(input.size, Math.max(0, result.totalElements - input.page * input.size))
    || typeof result.generatedAt !== 'string' || !Number.isFinite(Date.parse(result.generatedAt))) {
    throw invalidResponse();
  }
  const ids = new Set<string>();
  for (const item of result.items) {
    readVehicle(item);
    if (ids.has(item.id) || (input.status && item.status !== input.status)
      || (input.unitId && item.unitId !== input.unitId) || item.generatedAt !== result.generatedAt) {
      throw invalidResponse();
    }
    ids.add(item.id);
  }

  return result;
}

/** 전체 페이지를 읽어 번호·동·호수 검색과 상태 집계가 첫 페이지에만 제한되지 않게 합니다. */
export async function getVisitorVehicleDirectory(property: string, signal?: AbortSignal): Promise<VisitorVehicleDirectory> {
  const first = await getVisitorVehicles(property, {
    page: 0,
    size: 100
  }, signal);
  const rows = [...first.items];
  let generatedAt = first.generatedAt;
  for (let page = 1; page < first.totalPages; page++) {
    const next = await getVisitorVehicles(property, {
      page,
      size: 100
    }, signal);
    if (next.totalElements !== first.totalElements || next.totalPages !== first.totalPages
      || getVisitToday(Date.parse(next.generatedAt)) !== getVisitToday(Date.parse(first.generatedAt))) {
      throw invalidResponse();
    }
    rows.push(...next.items);
    // 페이지 수집에 걸린 시간만큼 자정 상태 전환이 늦어지지 않도록 마지막 조회의 서버 시각을 사용합니다.
    generatedAt = next.generatedAt;
  }
  if (rows.length !== first.totalElements || new Set(rows.map((row) => row.id)).size !== rows.length) {
    throw invalidResponse();
  }

  return {
    items: rows,
    generatedAt
  };
}

/** 요청한 방문 ID와 현재 관리대상에 맞는 상세만 표시합니다. */
export async function getVisitorVehicle(property: string, id: string, signal?: AbortSignal) {
  const result = readVehicle(await authenticatedAPI<VisitorVehicle>({
    url: `/api/properties/${property}/visitor-vehicles/${id}`,
    signal
  }));
  if (result.id !== id) {
    throw invalidResponse();
  }

  return result;
}

/** 최초 적용 버전과 재시도 시점의 현재 자료를 구분하며 다른 작업의 성공 응답은 거부합니다. */
function readMutation(result: VisitorVehicleMutation, request: string, vehicle: string) {
  if (!result || result.requestId !== request || typeof result.replayed !== 'boolean'
    || !Number.isSafeInteger(result.appliedRevision) || result.appliedRevision < 1) {
    throw invalidResponse();
  }
  readVehicle(result.vehicle);
  if (result.vehicle.id !== vehicle || result.vehicle.revision < result.appliedRevision) {
    throw invalidResponse();
  }

  return result;
}

/** 제출 시 확정한 날짜·일수·작업 ID를 인증 갱신과 통신 재시도에서도 그대로 사용합니다. */
export async function saveVisitorVehicle(property: string, id: string | undefined, input: VisitorVehicleSaveInput) {
  const result = await authenticatedAPI<VisitorVehicleMutation>({
    url: `/api/properties/${property}/visitor-vehicles${id ? `/${id}` : ''}`,
    method: id ? 'PUT' : 'POST',
    data: input
  });

  return readMutation(result, input.requestId, id ?? input.requestId);
}

/** 연장은 추가 일수·원본 버전을 고정해 응답이 유실되어도 한 번만 적용되게 합니다. */
export async function extendVisitorVehicle(property: string, id: string, input: VisitorVehicleExtendInput) {
  const result = await authenticatedAPI<VisitorVehicleMutation>({
    url: `/api/properties/${property}/visitor-vehicles/${id}/extend`,
    method: 'POST',
    data: input
  });

  return readMutation(result, input.requestId, id);
}

/** 원본을 보존하면서 작업 ID와 기대 버전으로 방문 허용을 해제합니다. */
export async function releaseVisitorVehicle(property: string, id: string, input: VehicleReleaseInput) {
  const result = await authenticatedAPI<VisitorVehicleMutation>({
    url: `/api/properties/${property}/visitor-vehicles/${id}/release`,
    method: 'POST',
    data: input
  });

  return readMutation(result, input.requestId, id);
}
