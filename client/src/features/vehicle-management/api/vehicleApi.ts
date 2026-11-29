import { authenticatedAPI } from '@/entities/session';
import { isPropertyId } from '@/entities/property';
import { ApiError } from '@/shared/api';
import type {
  ResidentVehicle,
  VehicleList,
  VehicleListInput,
  VehicleStatus,
  VehicleMutation,
  VehicleSaveInput,
  VehicleReleaseInput
} from './vehicleApiTypes';

function invalidResponse() {
  return new ApiError(200, 'INVALID_RESPONSE', '차량 정보를 확인할 수 없습니다.');
}

/** 차량 응답의 식별자·상태·버전을 확인하고 연락처·보호값이 섞인 응답은 표시하지 않습니다. */
function readVehicle(value: ResidentVehicle): ResidentVehicle {
  if (!value || !isPropertyId(value.id) || !isPropertyId(value.unitId)
    || !value.plateNumber || typeof value.plateNumber !== 'string'
    || !['ACTIVE', 'RELEASED'].includes(value.status) || typeof value.needsReview !== 'boolean'
    || !Number.isSafeInteger(value.revision) || value.revision < 1
    || [value.buildingId, value.residentId].some((id) => id !== null && !isPropertyId(id))
    || [value.buildingName, value.unitNumber, value.residentName, value.model, value.color, value.memo].some((text) => text !== null && typeof text !== 'string')
    || !Number.isFinite(Date.parse(value.createdAt)) || !Number.isFinite(Date.parse(value.updatedAt))
    || (value.status === 'ACTIVE' ? value.releasedAt !== null : !value.releasedAt || !Number.isFinite(Date.parse(value.releasedAt)))
    || ['phone', 'phoneEncrypted', 'phoneHmac', 'plateEncrypted', 'plateHmac', 'userId'].some((key) => Object.hasOwn(value, key))) {
    throw invalidResponse();
  }

  return value;
}

/** 페이지·상태·세대 조건에 맞는 응답만 목록에 반영합니다. */
export async function getVehicles(property: string, input: VehicleListInput, signal?: AbortSignal): Promise<VehicleList> {
  const result = await authenticatedAPI<VehicleList>({
    url: `/api/properties/${property}/resident-vehicles`,
    data: input,
    signal
  });
  if (!result || !Array.isArray(result.items) || result.page !== input.page || result.size !== input.size
    || !Number.isSafeInteger(result.totalElements) || result.totalElements < 0
    || result.totalPages !== Math.ceil(result.totalElements / input.size) || result.items.length > input.size) {
    throw invalidResponse();
  }
  const ids = new Set<string>();
  result.items.forEach((item) => {
    readVehicle(item);
    if (ids.has(item.id) || item.status !== input.status || (input.unitId && item.unitId !== input.unitId)) {
      throw invalidResponse();
    }
    ids.add(item.id);
  });

  return result;
}

/** 현재 상태의 전체 페이지를 읽어 화면 검색이 현재 페이지에만 제한되지 않게 합니다. */
export async function getVehicleDirectory(property: string, status: VehicleStatus, signal?: AbortSignal): Promise<ResidentVehicle[]> {
  const first = await getVehicles(property, {
    status,
    page: 0,
    size: 100
  }, signal);
  const rows = [...first.items];
  for (let page = 1; page < first.totalPages; page++) {
    const next = await getVehicles(property, {
      status,
      page,
      size: 100
    }, signal);
    // 조회 중 등록·해제로 건수가 바뀌면 일부만 검색 가능한 목록을 성공으로 표시하지 않습니다.
    if (next.totalElements !== first.totalElements || next.totalPages !== first.totalPages) {
      throw invalidResponse();
    }
    rows.push(...next.items);
  }
  if (rows.length !== first.totalElements || new Set(rows.map((row) => row.id)).size !== rows.length) {
    throw invalidResponse();
  }

  return rows;
}

/** 현재 관리대상의 요청한 등록 ID와 응답 ID가 일치하는 상세만 반환합니다. */
export async function getVehicle(property: string, id: string, signal?: AbortSignal) {
  const result = readVehicle(await authenticatedAPI<ResidentVehicle>({
    url: `/api/properties/${property}/resident-vehicles/${id}`,
    signal
  }));
  if (result.id !== id) {
    throw invalidResponse();
  }

  return result;
}

/** 재시도의 현재 자료와 원래 적용 버전을 구분하고 요청 ID가 다른 성공 응답을 거부합니다. */
function readMutation(result: VehicleMutation, request: string, vehicle: string) {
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

/** 최초 제출에서 확정한 입력 객체를 그대로 전송해 인증 갱신·통신 재시도에도 작업을 구분합니다. */
export async function saveVehicle(property: string, id: string | undefined, input: VehicleSaveInput) {
  const result = await authenticatedAPI<VehicleMutation>({
    url: `/api/properties/${property}/resident-vehicles${id ? `/${id}` : ''}`,
    method: id ? 'PUT' : 'POST',
    data: input
  });

  return readMutation(result, input.requestId, id ?? input.requestId);
}

/** 해제는 삭제로 바꾸지 않으며 원본 버전과 작업 ID로 처리 결과를 확인합니다. */
export async function releaseVehicle(property: string, id: string, input: VehicleReleaseInput) {
  const result = await authenticatedAPI<VehicleMutation>({
    url: `/api/properties/${property}/resident-vehicles/${id}/release`,
    method: 'POST',
    data: input
  });

  return readMutation(result, input.requestId, id);
}
