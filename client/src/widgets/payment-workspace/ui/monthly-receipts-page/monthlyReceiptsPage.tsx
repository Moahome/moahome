'use client';

import { formatWon } from '@/shared/lib/format';
import { Button } from '@/shared/ui/button';
import { DataTable } from '@/shared/ui/data-table';
import {
  Dropdown,
  Input
} from '@/shared/ui/form-controls';
import { ListHeader } from '@/shared/ui/list-header';
import { Pagination } from '@/shared/ui/pagination';
import { StateMessage } from '@/shared/ui/state-message';
import { ServiceIcon } from '@/shared/ui/service-icon';
import { PaymentBadge } from '../_components/payment-badge/paymentBadge';
import styles from './monthlyReceiptsPage.module.css';
import { useMonthlyReceiptsPage } from './_hooks/useMonthlyReceiptsPage';

/** 세대의 확정 입금을 최신순으로 조회하며 연도·표시 개수는 조회 결과만 제한하고 수납 계산은 변경하지 않습니다. */
export function MonthlyReceiptsPage({
  month,
  unitId,
  listPath
}: {
  month: string;
  unitId: string;
  listPath: string;
}) {
  const {
    unit, year, years, query, changeQuery, filtered, visible, pageSize, pageCount, currentPage, setPage, changeYear, changePageSize, returnToDetail, download
  } = useMonthlyReceiptsPage(month, unitId, listPath);
  let emptyTitle = '확정된 입금 내역이 없습니다.';
  if (year !== 'ALL')
    emptyTitle = '선택한 연도의 입금 내역이 없습니다.';
  if (query.trim())
    emptyTitle = '검색 결과가 없습니다.';

  return (
    <section
      className={styles.page}
      aria-labelledby={'monthly-receipts-title'}
    >
      <ListHeader
        className={styles.header}
        actionsClassName={styles.actions}
        menu={'통장 관리'}
        title={'전체 입금 내역'}
        titleId={'monthly-receipts-title'}
        description={unit ? `${unit.label} · ${month} 말 기준` : '세대 없음'}
        actions={(
          <>
            <Button
              variant={'outline'}
              disabled={download.disabled || !filtered.length}
              leadingIcon={(
                <ServiceIcon
                  name={'download'}
                />
              )}
              onClick={download.download}
            >
              다운로드
            </Button>
            <Button
              className={styles['desktop-back']}
              variant={'outline'}
              onClick={returnToDetail}
            >
              목록
            </Button>
          </>
        )}
      />
      {unit ? (
        <div
          className={styles.card}
        >
          <div
            className={styles['list-heading']}
          >
            <h2>
              {`입금 기록 ${filtered.length}건`}
            </h2>
            <span>
              최신 입금순
            </span>
          </div>
          <div
            className={styles.filters}
          >
            <Input
              fieldClassName={styles['search-field']}
              aria-label={'입금 내역 검색'}
              placeholder={'입금자명, 입금일, 금액으로 검색'}
              leadingIcon={<ServiceIcon
                name={'search'}
                           />}
              value={query}
              maxLength={200}
              onChange={(event) => changeQuery(event.target.value)}
            />
            <Dropdown
              aria-label={'입금 연도'}
              value={year}
              options={[
                {
                  value: 'ALL',
                  label: '전체 연도'
                },
                ...years.map((value) => ({
                  value,
                  label: `${value}년`
                }))
              ]}
              onChange={changeYear}
            />
            <Dropdown
              aria-label={'입금 내역 표시 개수'}
              value={String(pageSize)}
              options={[10, 20, 50].map((value) => ({
                value: String(value),
                label: `${value}개씩 보기`
              }))}
              onChange={changePageSize}
            />
          </div>
          <DataTable
            label={'전체 입금 내역'}
            rows={visible}
            getRowKey={(payment) => payment.id}
            minWidth={520}
            emptyState={(
              <StateMessage
                variant={year === 'ALL' && !query.trim() ? 'empty-data' : 'no-results'}
                layout={'inline'}
                title={emptyTitle}
              />
            )}
            columns={[
              {
                key: 'date',
                header: '입금일',
                render: (payment) => payment.date
              },
              {
                key: 'payer',
                header: '입금자',
                render: (payment) => payment.payer
              },
              {
                key: 'amount',
                header: '입금액',
                align: 'right',
                render: (payment) => formatWon(payment.amount)
              },
              {
                key: 'status',
                header: '상태',
                align: 'center',
                render: () => (
                  <PaymentBadge
                    tone={'success'}
                  >
                    확정
                  </PaymentBadge>
                )
              }
            ]}
          />
          <Pagination
            label={'전체 입금 내역 페이지'}
            unit={'건'}
            total={filtered.length}
            page={currentPage}
            pageCount={pageCount}
            pageSize={pageSize}
            onPageChange={setPage}
          />
        </div>
      ) : (
        <StateMessage
          variant={'empty-data'}
          title={'세대를 찾을 수 없습니다.'}
        />
      )}
    </section>
  );
}
