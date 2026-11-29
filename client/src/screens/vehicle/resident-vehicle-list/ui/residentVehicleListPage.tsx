'use client';

import { VehicleDetails } from '@/features/vehicle-management';
import { ListHeader } from '@/shared/ui/list-header';
import { ListCard } from '@/shared/ui/list-card';
import { ListToolbar } from '@/shared/ui/list-toolbar';
import { SummaryCard } from '@/shared/ui/summary-card';
import { Button } from '@/shared/ui/button';
import { ServiceIcon } from '@/shared/ui/service-icon';
import { Input } from '@/shared/ui/form-controls';
import { BuildingFilter } from '@/entities/property';
import { Pagination } from '@/shared/ui/pagination';
import { FilterTabs } from '@/shared/ui/filter-tabs';
import { LoadingState } from '@/shared/ui/state-message';
import { RequestError } from '@/shared/ui/server-connection-error';
import { Toast } from '@/shared/ui/toast';
import { useVehicleList } from './_hooks/useVehicleList';
import { VehicleTable } from './_components/vehicle-table/vehicleTable';
import { VEHICLE_STATUS_OPTIONS } from '../constant/vehicleListOptions';
import styles from './residentVehicleListPage.module.css';

/** 기존 주민 목록과 동일한 공통 카드·표·버튼으로 차량 조회와 편집 진입을 구성합니다. */
export function ResidentVehicleListPage({
  propertyId
}: { propertyId: string }) {
  const view = useVehicleList(propertyId);
  const error = view.query.error ?? view.units.error;

  return (
    <section
      className={styles.page}
      aria-labelledby={'vehicle-list-title'}
    >
      <ListHeader
        menu={'차량 관리'}
        title={'주민 차량'}
        description={'세대별 차량을 등록하고 소속과 등록 상태를 관리해요.'}
        titleId={'vehicle-list-title'}
        actions={(
          <Button
            className={styles['registration-button']}
            leadingIcon={(
              <ServiceIcon
                name={'plus'}
              />
            )}
            onClick={() => view.open()}
          >
            차량 등록
          </Button>
        )}
      />
      <div
        className={styles.summary}
      >
        <SummaryCard
          label={'등록 차량'}
          value={view.activeCount.data?.totalElements ?? '—'}
          unit={'대'}
          icon={(
            <ServiceIcon
              name={'car'}
            />
          )}
          density={'compact'}
          tone={'primary'}
        />
        <SummaryCard
          label={'해제 차량'}
          value={view.releasedCount.data?.totalElements ?? '—'}
          unit={'대'}
          icon={(
            <ServiceIcon
              name={'car'}
            />
          )}
          density={'compact'}
        />
      </div>
      <ListCard>
        <FilterTabs
          label={'차량 등록 상태'}
          items={VEHICLE_STATUS_OPTIONS}
          value={view.status}
          onChange={(value) => view.change('status', value)}
        />
        <div
          className={styles.filters}
          data-has-buildings={Boolean(view.units.data?.hasBuildings && view.buildingOptions.length)}
        >
          <Input
            aria-label={'차량 검색'}
            placeholder={view.units.data?.hasBuildings ? '차량번호·동·호수·주민 이름 검색' : '차량번호·호수·주민 이름 검색'}
            value={view.search}
            onChange={(event) => view.changeSearch(event.target.value)}
            leadingIcon={<ServiceIcon
              name={'search'}
                         />}
          />
          {view.units.data?.hasBuildings && (
            <BuildingFilter
              aria-label={'동 필터'}
              value={view.buildingId}
              buildings={view.buildingOptions}
              onChange={(value) => view.change('building', value)}
            />
          )}
          <Button
            variant={'outline'}
            disabled={!view.search && !view.buildingId}
            onClick={view.resetFilters}
            leadingIcon={<ServiceIcon
              name={'reset'}
                         />}
          >
            초기화
          </Button>
        </div>
        <VehicleListBody
          view={view}
          error={error}
        />
      </ListCard>
      {view.selectedId && <VehicleDetails
        propertyId={propertyId}
        vehicleId={view.selectedId}
        kind={'resident'}
        onClose={view.closeDetail}
        onEdit={() => view.edit(view.selectedId)}
                          />}
      {view.message && (
      <Toast
        message={view.message}
        onClose={() => view.setMessage('')}
      />
      )}
    </section>
  );
}


function VehicleListBody({
  view, error
}: { view: ReturnType<typeof useVehicleList>; error: unknown }) {
  if (error) {
    return (
      <RequestError
        error={error}
        onRetry={view.retry}
        retrying={view.query.isFetching || view.units.isFetching}
      />
    );
  }
  const data = view.query.data;
  const list = view.list;
  if (!data || view.units.isPending) {
    return (
      <LoadingState
        title={'차량 목록을 불러오고 있어요.'}
      />
    );
  }

  return (
    <>
      <ListToolbar
        total={list.total}
        unit={'대'}
        sizeLabel={'차량 표시 개수'}
        pageSize={view.size}
        onSizeChange={(size) => view.change('size', String(size))}
      />
      <VehicleTable
        rows={list.rows}
        onOpen={view.open}
        hasFilters={Boolean(view.search || view.buildingId)}
      />
      <Pagination
        label={'차량 목록 페이지'}
        unit={'대'}
        total={list.total}
        page={list.currentPage}
        pageCount={list.pageCount}
        pageSize={view.size}
        onPageChange={(page) => view.change('page', String(page))}
        showCount={false}
      />
    </>
  );
}
