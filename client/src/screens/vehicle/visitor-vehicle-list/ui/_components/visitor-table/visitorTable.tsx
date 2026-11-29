import { getUnitLabel } from '@/entities/property';
import {
  DataTable,
  type DataTableColumn
} from '@/shared/ui/data-table';
import { StateMessage } from '@/shared/ui/state-message';
import type { VisitorVehicle } from '@/features/vehicle-management';
import { VISIT_STATUS_OPTIONS } from '../../../constant/visitorListOptions';
import styles from './visitorTable.module.css';

/** 등록·해제 상태와 소속 확인 필요를 구분하고 행 선택으로 정보 화면을 엽니다. */
export function VisitorTable({
  rows, onOpen, hasFilters
}: { rows: VisitorVehicle[]; onOpen: (id: string) => void; hasFilters: boolean }) {
  const columns: DataTableColumn<VisitorVehicle>[] = [
    {
      key: 'plate',
      header: '차량번호',
      rowHeader: true,
      render: (row) => (
        <strong>
          {row.plateNumber}
        </strong>
      )
    },
    {
      key: 'unit',
      header: '소속 세대',
      render: (row) => [row.buildingName, row.unitNumber ? getUnitLabel({
        unitNumber: row.unitNumber,
        displayName: null
      }) : '삭제된 세대'].filter(Boolean).join(' ')
    },
    {
      key: 'period',
      header: '허용 기간',
      render: (row) => `${row.startDate} ~ ${row.endDate}`
    },
    {
      key: 'days',
      header: '허용 일수',
      render: (row) => `${row.allowedDays}일`
    },
    {
      key: 'model',
      header: '차종',
      render: (row) => row.model ?? '—'
    },
    {
      key: 'color',
      header: '색상',
      render: (row) => row.color ?? '—'
    },
    {
      key: 'state',
      header: '상태',
      render: (row) => (
        <div
          className={styles.badges}
        >
          <span
            className={styles.badge}
            data-state={row.status}
          >
            {VISIT_STATUS_OPTIONS.find((item) => item.value === row.status)?.label}
          </span>
          {row.needsReview && (
          <span
            className={styles.badge}
            data-state={'REVIEW'}
          >
            소속 확인
          </span>
          )}
        </div>
      )
    },
  ];

  return (
    <DataTable
      label={'방문 차량'}
      rows={rows}
      columns={columns}
      getRowKey={(row) => row.id}
      onRowClick={(row) => onOpen(row.id)}
      minWidth={1050}
      emptyState={(
        <StateMessage
          variant={hasFilters ? 'no-results' : 'empty-data'}
          layout={'inline'}
          title={hasFilters ? '검색 조건에 맞는 차량이 없어요.' : '등록된 차량이 없어요.'}
          description={hasFilters ? '검색어나 동 선택을 변경해주세요.' : '차량을 등록하면 이곳에서 확인할 수 있어요.'}
        />
      )}
    />
  );
}
