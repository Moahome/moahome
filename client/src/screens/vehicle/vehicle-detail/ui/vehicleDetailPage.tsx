'use client';

import { ListHeader } from '@/shared/ui/list-header';
import { Button } from '@/shared/ui/button';
import {
  VehicleDetails,
  useVehicleNavigation,
  type VehicleKind
} from '@/features/vehicle-management';
import styles from './vehicleDetailPage.module.css';

/** 모바일 독립 상세는 공통 헤더로 복귀하고 본문은 같은 읽기 전용 차량 상세를 사용합니다. */
export function VehicleDetailPage({
  propertyId, vehicleId, kind
}: { propertyId: string; vehicleId: string; kind: VehicleKind }) {
  const view = useVehicleNavigation(propertyId, kind);

  return <section
    className={styles.page}
         >
    <ListHeader
      menu={'차량 관리'}
      titleId={'vehicle-detail-page-title'}
      description={'차량 정보와 현재 등록 상태를 확인해주세요.'}
      title={kind === 'resident' ? '주민 차량 상세' : '방문 차량 상세'}
      actions={<div
        className={styles.back}
               >
        <Button
          variant={'outline'}
          onClick={view.leave}
        >
          목록
        </Button>
      </div>}
    />
    <VehicleDetails
      propertyId={propertyId}
      vehicleId={vehicleId}
      kind={kind}
      onEdit={() => view.edit(vehicleId)}
    />
  </section>;
}
