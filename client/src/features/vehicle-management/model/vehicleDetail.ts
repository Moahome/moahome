import { getUnitLabel } from '@/entities/property';
import type { ResidentVehicle } from '../api/vehicleApiTypes';
import type { VisitorVehicle } from '../api/visitorVehicleApiTypes';
import { getVisitStatus } from './visitPeriod';
import type {
  VehicleKind,
  VehicleDetailField
} from './vehicleDetailTypes';

const STATUS_LABELS = {
  SCHEDULED: '예정',
  ACTIVE: '허용 중',
  EXPIRED: '만료',
  RELEASED: '등록 해제'
} as const;

function dateLabel(value: string) {
  return new Date(value).toLocaleDateString('ko-KR', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit'
  });
}

/** 연락처를 새로 조회하지 않고 현재 차량 응답만으로 읽기 전용 상세를 구성합니다. */
export function getVehicleDetailView(vehicle: ResidentVehicle | VisitorVehicle, kind: VehicleKind, today: string) {
  const visitor = 'startDate' in vehicle ? vehicle : undefined;
  const status = visitor ? getVisitStatus(visitor, today) : vehicle.status;
  const label = kind === 'resident' && status === 'ACTIVE' ? '등록 중' : STATUS_LABELS[status];
  const unit = vehicle.unitNumber ? getUnitLabel({
    unitNumber: vehicle.unitNumber,
    displayName: null
  }) : '삭제된 세대';
  const fields: VehicleDetailField[] = [
    {
      label: '소속 세대',
      value: [vehicle.buildingName, unit].filter(Boolean).join(' ')
    },
    {
      label: '차종',
      value: vehicle.model ?? '—'
    },
    {
      label: '색상',
      value: vehicle.color ?? '—'
    }
  ];
  if ('residentName' in vehicle) {
    fields.splice(1, 0, {
      label: '연결 주민',
      value: vehicle.residentName ?? '연결 안 함'
    });
  }
  if (visitor) {
    fields.push({
      label: '시작일',
      value: visitor.startDate
    }, {
      label: '마지막 허용일',
      value: visitor.endDate
    }, {
      label: '허용 일수',
      value: `${visitor.allowedDays}일`
    });
  }
  fields.push({
    label: '메모',
    value: vehicle.memo ?? '—'
  }, {
    label: '등록일',
    value: dateLabel(vehicle.createdAt)
  });
  if (vehicle.releasedAt) {
    fields.push({
      label: '해제일',
      value: dateLabel(vehicle.releasedAt)
    });
  }

  return {
    status,
    label,
    fields,
    canEdit: status === 'ACTIVE' || status === 'SCHEDULED',
    canExtend: Boolean(visitor && !vehicle.needsReview && visitor.allowedDays < 365 && (status === 'ACTIVE' || status === 'SCHEDULED'))
  };
}
