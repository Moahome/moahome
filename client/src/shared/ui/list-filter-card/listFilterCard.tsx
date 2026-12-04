import type { ReactNode } from 'react';
import { ListCard } from '@/shared/ui/list-card';
import styles from './listFilterCard.module.css';

/** 목록의 조회 기간과 검색 조건을 같은 위치에 배치하고 선택 동작은 각 화면의 입력에 맡깁니다. */
export function ListFilterCard({
  label,
  period,
  scope,
  search,
  filter,
  pageSize,
  divided = false
}: {
  label: string;
  period: ReactNode;
  scope?: ReactNode;
  search: ReactNode;
  filter?: ReactNode;
  pageSize: ReactNode;
  divided?: boolean;
}) {
  return (
    <ListCard
      className={styles.card}
    >
      <section
        className={styles.filters}
        aria-label={label}
      >
        <div
          className={styles['period-row']}
          data-has-scope={Boolean(scope)}
        >
          <div
            className={styles.period}
          >
            {period}
          </div>
          {scope && (
            <div
              className={styles.scope}
            >
              {scope}
            </div>
          )}
        </div>
        <div
          className={styles['search-row']}
          data-has-filter={Boolean(filter)}
          data-divided={divided}
        >
          <div
            className={styles.search}
          >
            {search}
          </div>
          {filter}
          {pageSize}
        </div>
      </section>
    </ListCard>
  );
}
