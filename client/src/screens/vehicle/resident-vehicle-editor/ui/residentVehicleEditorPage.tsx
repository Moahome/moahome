'use client';

import { ListHeader } from '@/shared/ui/list-header';
import { Button } from '@/shared/ui/button';
import { LoadingState } from '@/shared/ui/state-message';
import { RequestError } from '@/shared/ui/server-connection-error';
import { useVehicleEditor } from './_hooks/useVehicleEditor';
import { VehicleForm } from './_components/vehicle-form/vehicleForm';
import styles from './residentVehicleEditorPage.module.css';

/** 독립 등록·수정 경로를 같은 폼으로 구성하고 해제 기록은 읽기 상태로 표시합니다. */
export function ResidentVehicleEditorPage({
  propertyId, vehicleId
}: { propertyId: string; vehicleId?: string }) {
  const view = useVehicleEditor(propertyId, vehicleId);
  const error = view.units.error ?? view.residents.error ?? (vehicleId ? view.detail.error : null);
  const title = vehicleId ? '차량 수정' : '차량 등록';

  return (
    <section
      className={styles.page}
      aria-labelledby={'vehicle-editor-title'}
    >
      <ListHeader
        menu={'차량 관리'}
        title={title}
        titleId={'vehicle-editor-title'}
        description={'차량 정보와 소속 세대를 입력해주세요.'}
        actions={(
          <div
            className={styles.back}
          >
            <Button
              variant={'outline'}
              onClick={view.leave}
            >
              목록
            </Button>
          </div>
        )}
      />
      <VehicleEditorBody
        propertyId={propertyId}
        vehicleId={vehicleId}
        view={view}
        error={error}
      />
    </section>
  );
}

function VehicleEditorBody({
  propertyId, vehicleId, view, error
}: { propertyId: string; vehicleId?: string; view: ReturnType<typeof useVehicleEditor>; error: unknown }) {
  if (error) {
    return (
      <RequestError
        error={error}
        onRetry={view.retry}
      />
    );
  }
  if (!view.units.data || !view.residents.data || (vehicleId && !view.detail.data)) {
    return (
      <LoadingState
        title={'차량 정보를 불러오고 있어요.'}
      />
    );
  }

  return (
    <VehicleForm
      key={`${vehicleId ?? 'new'}:${view.detail.data?.revision ?? 0}:${view.reloadVersion}`}
      propertyId={propertyId}
      units={view.units.data}
      residents={view.residents.data.residents}
      vehicle={vehicleId ? view.detail.data : undefined}
      onSaved={view.saved}
      onReload={view.retry}
    />
  );
}
