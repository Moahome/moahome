'use client';

import {
  useEffect,
  useRef,
  type RefObject
} from 'react';
import { Toast } from '@/shared/ui/toast';
import { useVehicleDetailActions } from './_hooks/useVehicleDetailActions';
import { VehicleActionPanel } from './_components/vehicle-action-panel/vehicleActionPanel';
import { VEHICLE_DETAIL_TITLES } from './_constants/vehicleDetailLabels';
import {
  ClientModal,
  ModalCloseButton
} from '@/shared/ui/client-modal';
import { ListCard } from '@/shared/ui/list-card';
import { Button } from '@/shared/ui/button';
import { LoadingState } from '@/shared/ui/state-message';
import { RequestError } from '@/shared/ui/server-connection-error';
import type { VehicleKind } from '../model/vehicleDetailTypes';
import { useVehicleDetails } from './_hooks/useVehicleDetails';
import styles from './vehicleDetails.module.css';

/** 상세 조회를 먼저 제공하고 수정은 명시적인 버튼으로만 진입합니다. */
export function VehicleDetails({
  propertyId, vehicleId, kind, onEdit, onClose
}: {
  propertyId: string; vehicleId: string; kind: VehicleKind; onEdit: () => void; onClose?: () => void;
}) {
  const detail = useVehicleDetails(propertyId, vehicleId, kind);
  const titleRef = useRef<HTMLHeadingElement>(null);
  const summaryRef = useRef<HTMLDivElement>(null);
  const actions = useVehicleDetailActions(propertyId, vehicleId, kind, detail.vehicle, Boolean(detail.view?.canEdit), Boolean(detail.view?.canExtend), detail.query.refetch);
  const locked = actions.busy || actions.uncertain;
  const title = VEHICLE_DETAIL_TITLES[actions.panel ?? kind];

  // 같은 모달 안의 단계가 바뀌었음을 키보드·보조기술 사용자가 제목에서 확인합니다.
  useEffect(() => {
    (titleRef.current ?? summaryRef.current)?.focus({
      preventScroll: true
    });
  }, [actions.panel]);

  const heading = (
    <header
      className={styles.heading}
    >
      <h2
        id={'vehicle-details-title'}
        ref={titleRef}
        tabIndex={-1}
      >
        {title}
      </h2>
      {onClose && <ModalCloseButton
        aria-label={'차량 상세 닫기'}
        disabled={locked}
        onClick={onClose}
                  />}
    </header>
  );
  const content = (
    <>
      {!onClose && actions.panel && heading}
      {actions.panel && detail.vehicle ? (
        <VehicleActionPanel
          vehicle={detail.vehicle}
          actions={actions}
          canEdit={Boolean(detail.view?.canEdit)}
        />
      ) : (
        <VehicleDetailsBody
          detail={detail}
          onEdit={onEdit}
          onRelease={actions.showRelease}
          onExtend={actions.showExtension}
          locked={locked}
          summaryRef={summaryRef}
        />
      )}
      {actions.message && <Toast
        message={actions.message}
        tone={actions.errorMessage ? 'error' : 'success'}
        onClose={() => actions.setMessage('')}
                          />}
    </>
  );
  if (!onClose) {
    return <ListCard>
      {content}
    </ListCard>;
  }

  return (
    <ClientModal
      aria-labelledby={'vehicle-details-title'}
      onClose={onClose}
      className={styles.dialog}
      initialFocusRef={titleRef}
      busy={locked}
      closeOnOutsideClick
    >
      {heading}
      {content}
    </ClientModal>
  );
}

function VehicleDetailsBody({
  detail, onEdit, onRelease, onExtend, locked, summaryRef
}: { detail: ReturnType<typeof useVehicleDetails>; onEdit: () => void; onRelease: () => void; onExtend: () => void; locked: boolean; summaryRef: RefObject<HTMLDivElement | null> }) {
  if (detail.query.error) {
    return (
      <RequestError
        error={detail.query.error}
        onRetry={() => void detail.query.refetch()}
        retrying={detail.query.isFetching}
      />
    );
  }
  const {
    vehicle, view
  } = detail;
  if (!vehicle || !view) {
    return (
      <LoadingState
        title={'차량 정보를 불러오고 있어요.'}
      />
    );
  }

  return (
    <>
      <div
        className={styles.summary}
        ref={summaryRef}
        tabIndex={-1}
      >
        <strong>
          {vehicle.plateNumber}
        </strong>
        <span
          className={styles.badge}
          data-status={view.status}
        >
          {view.label}
        </span>
      </div>
      {vehicle.needsReview && <p
        className={styles.notice}
        role={'status'}
                              >
        기존 소속을 확인해주세요. 새 입주자에게 자동으로 연결되지 않아요.
      </p>}
      <dl
        className={styles.fields}
      >
        {view.fields.map((field) => <div
          key={field.label}
                                    >
          <dt>
            {field.label}
          </dt>
          <dd>
            {field.value}
          </dd>
        </div>)}
      </dl>
      {view.canEdit && <footer
        className={styles.actions}
                       >
        <Button
          variant={'outline'}
          tone={'danger'}
          disabled={locked}
          onClick={onRelease}
        >
          등록 해제
        </Button>
        {view.canExtend && <Button
          variant={'outline'}
          disabled={locked}
          onClick={onExtend}
                           >
          기간 연장
        </Button>}
        <Button
          tone={'success'}
          disabled={locked}
          onClick={onEdit}
        >
          수정
        </Button>
      </footer>}
    </>
  );
}
