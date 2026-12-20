import { ListHeader } from '@/shared/ui/list-header';
import { MonthlyCollection } from '../../../_components/monthly-collection/monthlyCollection';
import { useMonthlyCollectionWorkspace } from '../../_hooks/useMonthlyCollectionWorkspace';

/** 월별 수납 표에 조회 월과 필터, 세대 선택 상태를 전달합니다. */
export function MonthlyCollectionWorkspace({
  propertyId,
  banking,
  headerClassName
}: {
  propertyId: string;
  banking: boolean;
  headerClassName: string;
}) {
  const {
    selectedMonth,
    monthlyFilters,
    monthlySelectedKeys,
    updateMonthlyFilters,
    setMonthlyCollectionMonth,
    selectRows,
    toggleSelecting
  } = useMonthlyCollectionWorkspace(propertyId);

  return (
    <>
      <ListHeader
        className={headerClassName}
        menu={'통장 관리'}
        title={'월별 수납 현황'}
        titleId={'payment-title'}
        description={'세대별 납부 상태와 미납액을 확인합니다.'}
      />
      <MonthlyCollection
        key={selectedMonth}
        filters={monthlyFilters}
        onFiltersChange={updateMonthlyFilters}
        selectedRowKeys={monthlySelectedKeys}
        onSelectionChange={selectRows}
        onToggleSelection={toggleSelecting}
        propertyId={propertyId}
        month={selectedMonth}
        onMonthChange={setMonthlyCollectionMonth}
        detailPath={banking ? `/manage/${propertyId}/banking/monthly` : undefined}
      />
    </>
  );
}
