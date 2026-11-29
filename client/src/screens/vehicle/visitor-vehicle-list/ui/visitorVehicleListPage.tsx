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
import { useVisitorList } from './_hooks/useVisitorList';
import { VisitorTable } from './_components/visitor-table/visitorTable';
import { VISIT_STATUS_OPTIONS } from '../constant/visitorListOptions';
import styles from './visitorVehicleListPage.module.css';

/** 기존 주민 목록과 동일한 공통 카드·표·버튼으로 차량 조회와 편집 진입을 구성합니다. */
export function VisitorVehicleListPage({
  propertyId
}: { propertyId: string }) {
  const view = useVisitorList(propertyId);
  const error = view.query.error ?? view.units.error;

  return (
    <section
      className={styles.page}
      aria-labelledby={'visitor-list-title'}
    >
      <ListHeader
        menu={'차량 관리'}
        title={'방문 차량'}
        description={'손님 차량의 방문 세대와 주차 허용 기간을 관리해요.'}
        titleId={'visitor-list-title'}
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
            방문 등록
          </Button>
        )}
      />
      <div
        className={styles.summary}
      >
        {view.summaries.map((item) => (
          <SummaryCard
            key={item.value}
            label={item.label}
            value={item.count}
            unit={'대'}
            icon={<ServiceIcon
              name={'car'}
                  />}
            density={'compact'}
            tone={item.tone}
          />
        ))}
      </div>
      <ListCard>
        <FilterTabs
          label={'방문 등록 상태'}
          items={VISIT_STATUS_OPTIONS}
          value={view.status}
          onChange={(value) => view.change('status', value)}
        />
        <div
          className={styles.filters}
          data-has-buildings={Boolean(view.units.data?.hasBuildings && view.buildingOptions.length)}
        >
          <Input
            aria-label={'방문 차량 검색'}
            placeholder={view.units.data?.hasBuildings ? '차량번호·동·호수 검색' : '차량번호·호수 검색'}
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
        kind={'visitor'}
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
}: { view: ReturnType<typeof useVisitorList>; error: unknown }) {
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
      <VisitorTable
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
