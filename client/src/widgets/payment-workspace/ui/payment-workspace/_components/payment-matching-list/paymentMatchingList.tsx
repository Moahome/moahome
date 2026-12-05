import { BuildingFilter } from '@/entities/property';
import {
  formatInteger,
  formatWon
} from '@/shared/lib/format';
import { Button } from '@/shared/ui/button';
import { DataTable } from '@/shared/ui/data-table';
import { DateRangePicker } from '@/shared/ui/date-range-picker';
import { FilterTabs } from '@/shared/ui/filter-tabs';
import {
  Dropdown,
  Input
} from '@/shared/ui/form-controls';
import { Pagination } from '@/shared/ui/pagination';
import { ServiceIcon } from '@/shared/ui/service-icon';
import { StateMessage } from '@/shared/ui/state-message';
import { SummaryCard } from '@/shared/ui/summary-card';
import { PaymentBadge } from '../../../_components/payment-badge/paymentBadge';
import { getPaymentStatusLabel } from '../../../_components/payment-editor/paymentEditor';
import type { PreviewPayment } from '../../../../model/paymentPreviewTypes';
import {
  PAYMENT_PAGE_SIZE_OPTIONS,
  PAYMENT_STATUS_TONES
} from '../../_constants/paymentWorkspace';
import type { usePaymentMatchingList } from '../../_hooks/usePaymentMatchingList';
import workspaceStyles from '../../paymentWorkspace.module.css';
import styles from './paymentMatchingList.module.css';

/** 입금 조회 결과와 현재 페이지의 미확정 거래 선택을 표시합니다. */
export function PaymentMatchingList({
  list,
  busy,
  onOpenPayment: openPayment,
  onDelete
}: {
  list: ReturnType<typeof usePaymentMatchingList>;
  busy: boolean;
  onOpenPayment: (id: string) => void;
  onDelete: () => void;
}) {
  const {
    dateRange,
    query,
    tab,
    tabs,
    building,
    buildings,
    isFiltered,
    selectableUnits,
    units,
    visible,
    rowCount,
    currentPage,
    pageCount,
    pageSize,
    pendingCount,
    holdCount,
    total,
    otherCount,
    otherTotal,
    unallocated,
    isSelecting,
    selectedIds,
    deletable,
    selected,
    setDateRange,
    changeQuery,
    changeBuilding,
    changeTab,
    changePage,
    changePageSize,
    toggleSelecting,
    toggleSelection,
    selectPage
  } = list;

  return (
    <div
      className={styles.workspace}
    >
      <div
        className={styles['list-area']}
      >
        <div
          className={styles.kpis}
        >
          <SummaryCard
            density={'compact'}
            label={'확인 필요'}
            value={pendingCount}
            unit={'건'}
            tone={'warning'}
            icon={(
              <ServiceIcon
                name={'info'}
              />
            )}
          />
          <SummaryCard
            density={'compact'}
            label={'보류'}
            value={holdCount}
            unit={'건'}
            tone={'warning'}
            icon={(
              <ServiceIcon
                name={'clock'}
              />
            )}
          />
          <SummaryCard
            density={'compact'}
            label={tab === 'OTHER' ? '기간 내 기타 입금 확정액' : '기간 내 수납 확정액'}
            value={formatInteger(tab === 'OTHER' ? otherTotal : total)}
            unit={'원'}
            tone={'success'}
            icon={(
              <ServiceIcon
                name={'coins'}
              />
            )}
          />
          <SummaryCard
            density={'compact'}
            label={tab === 'OTHER' ? '기타 입금 건수' : '선입금 잔액'}
            value={formatInteger(tab === 'OTHER' ? otherCount : unallocated)}
            unit={tab === 'OTHER' ? '건' : '원'}
            tone={'danger'}
            icon={(
              <ServiceIcon
                name={'receipt'}
              />
            )}
          />
        </div>
        <section
          className={styles.list}
          aria-label={'입금 목록'}
        >
          <FilterTabs
            label={'입금 처리 상태'}
            items={tabs}
            value={tab}
            onChange={changeTab}
          />
          <div
            className={styles.filters}
          >
            <DateRangePicker
              label={'조회 기간'}
              labelHidden
              value={dateRange}
              onChange={setDateRange}
            />
            <Input
              aria-label={'입금 검색'}
              placeholder={'입금자명, 세대, 금액, 항목, 메모로 검색하세요'}
              leadingIcon={(
                <ServiceIcon
                  name={'search'}
                />
              )}
              value={query}
              onChange={(event) => changeQuery(event.target.value)}
            />
            <BuildingFilter
              aria-label={'입금 세대 동 필터'}
              disabled={tab === 'OTHER'}
              value={building}
              buildings={buildings}
              onChange={changeBuilding}
            />
            <Dropdown
              aria-label={'입금 표시 개수'}
              required
              value={String(pageSize)}
              options={PAYMENT_PAGE_SIZE_OPTIONS}
              onChange={changePageSize}
            />
          </div>
          <div
            className={styles['edit-heading']}
          >
            <span>
              총
              {rowCount}
              건
            </span>
            <Button
              variant={'text'}
              size={'sm'}
              aria-pressed={isSelecting}
              disabled={busy || (!deletable.length && !isSelecting)}
              onClick={toggleSelecting}
            >
              {isSelecting ? '완료' : '편집'}
            </Button>
          </div>
          {isSelecting && (
            <div
              className={workspaceStyles['selection-bar']}
            >
              <span
                role={'status'}
              >
                {selected.length}
                건 선택
              </span>
              <Button
                variant={'outline'}
                tone={'danger'}
                size={'sm'}
                disabled={busy || !selected.length}
                onClick={onDelete}
              >
                선택 삭제
              </Button>
            </div>
          )}
          <DataTable
            label={'입금 거래'}
            rows={visible}
            getRowKey={(payment) => payment.id}
            onRowClick={(payment) => isSelecting ? toggleSelection(payment) : openPayment(payment.id)}
            minWidth={650}
            emptyState={(
              <StateMessage
                variant={isFiltered ? 'no-results' : 'empty-data'}
                layout={'inline'}
                title={'조건에 맞는 입금 거래가 없습니다.'}
              />
            )}
            columns={[
              ...(isSelecting ? [{
                key: 'selection',
                width: 48,
                header: (
                  <input
                    type={'checkbox'}
                    aria-label={'현재 페이지 전체 선택'}
                    checked={deletable.length > 0 && selected.length === deletable.length}
                    ref={(element) => {
                      if (element)
                        element.indeterminate = selected.length > 0 && selected.length < deletable.length;
                    }}
                    onChange={(event) => selectPage(event.target.checked)}
                  />
                ),
                render: (payment: PreviewPayment) => (
                  <input
                    type={'checkbox'}
                    aria-label={`${payment.date} ${payment.payer} ${formatWon(payment.amount)} 선택`}
                    checked={selectedIds.includes(payment.id)}
                    disabled={busy || !['PENDING', 'ON_HOLD'].includes(payment.status)}
                    onChange={() => toggleSelection(payment)}
                  />
                )
              }] : []),
              {
                key: 'date',
                header: '입금일',
                render: (payment) => payment.date.slice(5).replace('-', '.')
              },
              {
                key: 'payer',
                header: '입금자명 / 출처',
                rowHeader: true,
                render: (payment) => (
                  <div
                    className={styles.payer}
                  >
                    <strong>
                      {payment.payer}
                    </strong>
                    <span>
                      {payment.source === 'MANUAL' ? '수동' : '엑셀'}
                    </span>
                  </div>
                )
              },
              {
                key: 'amount',
                header: '입금액',
                align: 'right',
                render: (payment) => formatWon(payment.amount)
              },
              {
                key: 'unit',
                header: tab === 'OTHER' ? '입금 항목' : '세대 후보',
                render: (payment) => {
                  if (payment.receiptType === 'OTHER')
                    return payment.incomeCategory;
                  const candidates = payment.status === 'PENDING' || payment.status === 'ON_HOLD' ? selectableUnits : units;
                  const unit = candidates.find((item) => item.id === payment.unitId);

                  return (
                    <PaymentBadge
                      tone={unit ? 'teal' : 'danger'}
                    >
                      {unit?.label ?? '후보 없음'}
                    </PaymentBadge>
                  );
                }
              },
              {
                key: 'status',
                header: '상태',
                render: (payment) => (
                  <PaymentBadge
                    tone={PAYMENT_STATUS_TONES[payment.status]}
                  >
                    {getPaymentStatusLabel(payment)}
                  </PaymentBadge>
                )
              }
            ]}
          />
          <div
            className={styles.pagination}
          >
            <Pagination
              label={'입금 목록 페이지'}
              unit={'건'}
              total={rowCount}
              page={currentPage}
              pageCount={pageCount}
              pageSize={pageSize}
              onPageChange={changePage}
            />
          </div>
          <p
            className={styles.footer}
          >
            {isSelecting ? '삭제할 입금을 선택해주세요.' : '거래를 선택하면 상세에서 처리할 수 있습니다.'}
          </p>
        </section>
      </div>
    </div>
  );
}
