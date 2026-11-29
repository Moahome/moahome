'use client';

import { ListHeader } from '@/shared/ui/list-header';
import { Button } from '@/shared/ui/button';
import { LoadingState } from '@/shared/ui/state-message';
import { RequestError } from '@/shared/ui/server-connection-error';
import { useVisitorEditor } from './_hooks/useVisitorEditor';
import { VisitorForm } from './_components/visitor-form/visitorForm';
import styles from './visitorVehicleEditorPage.module.css';

/** 독립 등록·수정 경로를 같은 폼으로 구성하고 해제 기록은 읽기 상태로 표시합니다. */
export function VisitorVehicleEditorPage({
  propertyId, vehicleId
}: { propertyId: string; vehicleId?: string }) {
  const view = useVisitorEditor(propertyId, vehicleId);
  const error = view.units.error ?? (vehicleId ? view.detail.error : null);
  const title = vehicleId ? '방문 차량 수정' : '방문 등록';

  return (
    <section
      className={styles.page}
      aria-labelledby={'vehicle-editor-title'}
    >
      <ListHeader
        menu={'차량 관리'}
        title={title}
        titleId={'vehicle-editor-title'}
        description={'방문 세대와 시작일·허용 일수를 입력해주세요.'}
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
}: { propertyId: string; vehicleId?: string; view: ReturnType<typeof useVisitorEditor>; error: unknown }) {
  if (error) {
    return (
      <RequestError
        error={error}
        onRetry={view.retry}
      />
    );
  }
  if (!view.units.data || (vehicleId && !view.detail.data)) {
    return (
      <LoadingState
        title={'차량 정보를 불러오고 있어요.'}
      />
    );
  }

  return (
    <VisitorForm
      key={`${vehicleId ?? 'new'}:${view.detail.data?.revision ?? 0}:${view.reloadVersion}`}
      propertyId={propertyId}
      units={view.units.data}
      vehicle={vehicleId ? view.detail.data : undefined}
      receivedAt={view.detail.dataUpdatedAt}
      onSaved={view.saved}
      onReload={view.retry}
    />
  );
}
